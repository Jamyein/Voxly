package com.voxly.data.local.cover

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/** Source image for a palette that is not cached yet. */
sealed interface CoverPaletteSource {
    data class Bytes(val bytes: ByteArray) : CoverPaletteSource
    data class ImageUri(val uri: Uri) : CoverPaletteSource
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CoverPaletteEntryPoint {
    fun coverPaletteRepository(): CoverPaletteRepository
}

/** Process-wide accessor for composables that are not Hilt-injected (e.g. cover rows). */
fun Context.coverPaletteRepository(): CoverPaletteRepository =
    EntryPointAccessors.fromApplication(applicationContext, CoverPaletteEntryPoint::class.java)
        .coverPaletteRepository()

/**
 * Single source of truth for cover-derived editor palettes.
 *
 * Why this exists: the metadata editor used to resolve its palette inside a `produceState`
 * composable. On first entry the palette landed one or two frames into the shared-element
 * transition, swapping the whole `MaterialTheme.colorScheme` and recomposing every editor
 * composable mid-animation — visible jank and a shape morph that couldn't keep up. Here the
 * palette is:
 * - resolved once on [Dispatchers.Default], off the main thread;
 * - keyed by [CoverPaletteIdentity] and shared by list prewarm, editor lookup and later visits;
 * - prewarmed from the already-decoded list/grid cover (`prewarm`), so the editor's first frame
 *   already carries the final colors (no theme swap during the transition);
 * - persisted (debounced, atomic replace) so a cold start still gets the palette from memory;
 * - computed in-flight once per identity, with the work hosted on the application scope so a
 *   cancelled caller (ViewModel cleared) can never strand other waiters.
 */
@Singleton
class CoverPaletteRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @Named("ApplicationScope") private val applicationScope: CoroutineScope,
) {
    private data class PrewarmRequest(val identity: String, val bitmap: Bitmap)

    @Serializable
    private data class PersistedEntry(
        val key: String,
        val light: CoverPalette,
        val dark: CoverPalette,
    )

    private val lock = Any()
    private val memory = object : LinkedHashMap<String, CoverPaletteVariants>(MAX_MEMORY_ENTRIES, 0.75f, true) {}
    private val inFlight = HashMap<String, CompletableDeferred<CoverPaletteVariants?>>()
    private val pendingPrewarm = HashSet<String>()
    private val prewarmChannel = Channel<PrewarmRequest>(capacity = PREWARM_BUFFER)
    private val cacheFile = File(context.applicationContext.filesDir, CACHE_FILE_NAME)
    private val json = Json { ignoreUnknownKeys = true }
    private val persistMutex = Mutex()
    // Completed once the persisted cache has been merged into memory, so `variants()` never
    // recomputes an identity that is merely still being read from disk.
    private val diskLoaded = CompletableDeferred<Unit>()

    @Volatile
    private var persistJob: Job? = null

    init {
        // Eagerly hydrate the memory LRU so the first tap after a cold start can `peek` the
        // palette synchronously. Runs on IO; never blocks composition.
        applicationScope.launch(Dispatchers.IO) {
            try {
                loadFromDisk()
            } finally {
                diskLoaded.complete(Unit)
            }
        }
        // One low-priority worker processes prewarm requests serially: scroll-time CPU stays
        // bounded, and the list/grid never pays for palette work on the main thread.
        applicationScope.launch(Dispatchers.Default.limitedParallelism(1)) {
            for (request in prewarmChannel) {
                try {
                    if (peek(request.identity) == null) {
                        val variants = CoverPaletteResolver.variantsFromBitmap(request.bitmap)
                        if (variants != null) {
                            store(request.identity, variants)
                            // Persist prewarmed entries too: otherwise only colors resolved on
                            // demand (in the editor) would survive a restart, and every other
                            // track would have to load its dynamic color after the page opened.
                            persistSoon()
                        }
                    }
                } catch (e: Throwable) {
                    // Best-effort warmup; a recycled/hardware bitmap must never crash the app.
                    Timber.tag(TAG).w(e, "prewarm failed")
                } finally {
                    synchronized(lock) { pendingPrewarm.remove(request.identity) }
                }
            }
        }
    }

    /** Synchronous memory-cache lookup — never blocks, never touches disk. */
    fun peek(identity: String?): CoverPaletteVariants? {
        if (identity == null) return null
        return synchronized(lock) { memory[identity] }
    }

    /**
     * Fire-and-forget warmup from an already-decoded cover bitmap shown in a list/grid.
     * Skips duplicates and identities already cached; bounded queue drops overflow.
     */
    fun prewarm(identity: String?, bitmap: Bitmap?) {
        if (identity == null || bitmap == null) return
        if (peek(identity) != null) return
        synchronized(lock) {
            if (identity in pendingPrewarm) return
            pendingPrewarm += identity
        }
        val sent = prewarmChannel.trySend(PrewarmRequest(identity, bitmap)).isSuccess
        if (!sent) synchronized(lock) { pendingPrewarm.remove(identity) }
    }

    /**
     * Returns the cached palette or resolves it once on a background thread. Concurrent callers
     * for the same identity share one in-flight computation.
     */
    suspend fun variants(identity: String, source: CoverPaletteSource): CoverPaletteVariants? {
        // Wait for the disk cache merge before deciding this is a miss.
        diskLoaded.await()
        peek(identity)?.let { cached ->
            // The entry may have come from session-only prewarm; make sure it survives restart.
            persistSoon()
            return cached
        }
        val deferred: CompletableDeferred<CoverPaletteVariants?>
        val owner: Boolean
        synchronized(lock) {
            val existing = inFlight[identity]
            if (existing != null) {
                deferred = existing
                owner = false
            } else {
                deferred = CompletableDeferred()
                inFlight[identity] = deferred
                owner = true
            }
        }
        if (owner) {
            applicationScope.launch(Dispatchers.Default) {
                val variants = try {
                    resolve(identity, source)
                } catch (e: Throwable) {
                    Timber.tag(TAG).w(e, "palette resolve failed")
                    null
                }
                synchronized(lock) { inFlight.remove(identity) }
                deferred.complete(variants)
            }
        }
        return deferred.await()
    }

    private suspend fun resolve(identity: String, source: CoverPaletteSource): CoverPaletteVariants? {
        val bitmap = when (source) {
            is CoverPaletteSource.Bytes -> CoverPaletteResolver.decodeBitmap(source.bytes)
            is CoverPaletteSource.ImageUri -> loadBitmap(source.uri)
        } ?: return null
        val variants = CoverPaletteResolver.variantsFromBitmap(bitmap) ?: return null
        store(identity, variants)
        persistSoon()
        return variants
    }

    private suspend fun loadBitmap(uri: Uri): Bitmap? = runCatching {
        val request = ImageRequest.Builder(context).data(uri).size(SAMPLE_SIZE_PX).build()
        val image = context.imageLoader.execute(request).image
        val bitmap = (image as? BitmapImage)?.bitmap ?: return@runCatching null
        if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }
    }.getOrNull()

    private fun store(identity: String, variants: CoverPaletteVariants) {
        synchronized(lock) {
            memory[identity] = variants
            while (memory.size > MAX_MEMORY_ENTRIES) {
                val oldest = memory.keys.firstOrNull() ?: break
                memory.remove(oldest)
            }
        }
    }

    private fun persistSoon() {
        if (persistJob?.isActive == true) return
        synchronized(lock) {
            if (persistJob?.isActive == true) return
            persistJob = applicationScope.launch(Dispatchers.IO) {
                delay(PERSIST_DEBOUNCE_MS)
                persistSnapshot()
            }
        }
    }

    private suspend fun persistSnapshot() {
        persistMutex.withLock {
            val snapshot = synchronized(lock) {
                memory.entries.map { PersistedEntry(it.key, it.value.light, it.value.dark) }
            }
            runCatching {
                val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
                tmp.writeText(json.encodeToString(snapshot))
                if (!tmp.renameTo(cacheFile)) {
                    // Cross-volume or hostile filesystem: fall back to a direct replace.
                    cacheFile.writeText(tmp.readText())
                    tmp.delete()
                }
            }.onFailure { Timber.tag(TAG).w(it, "persist failed") }
        }
    }

    private fun loadFromDisk() {
        runCatching {
            if (!cacheFile.exists()) return
            val entries = json.decodeFromString<List<PersistedEntry>>(cacheFile.readText())
            synchronized(lock) {
                // Entries already in memory (prewarmed during startup) are newer; keep them.
                for (entry in entries) {
                    if (!memory.containsKey(entry.key)) {
                        memory[entry.key] = CoverPaletteVariants(entry.light, entry.dark)
                    }
                }
                while (memory.size > MAX_MEMORY_ENTRIES) {
                    val oldest = memory.keys.firstOrNull() ?: break
                    memory.remove(oldest)
                }
            }
        }.onFailure { Timber.tag(TAG).w(it, "load failed") }
    }

    private companion object {
        const val TAG = "CoverPalette"
        const val CACHE_FILE_NAME = "cover_palette_cache.json"
        const val MAX_MEMORY_ENTRIES = 512
        const val PREWARM_BUFFER = 48
        const val SAMPLE_SIZE_PX = 300
        const val PERSIST_DEBOUNCE_MS = 1000L
    }
}
