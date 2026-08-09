package com.voxly

import android.app.Application
import android.content.Context
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.runtime.ComposeRuntimeFlags
import androidx.compose.runtime.ExperimentalComposeApi
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.voxly.core.util.CrashHandler
import com.voxly.core.util.CrashReporter
import com.voxly.core.util.FileLoggingTree
import com.voxly.core.util.LogManager
import com.voxly.core.util.MainThreadWatchdog
import com.voxly.data.local.MusicLibraryCache
import com.voxly.data.local.SettingsDataStore
import com.voxly.data.local.cover.CoverUriProvider
import com.voxly.presentation.ui.CoverPreloadManager
import com.voxly.presentation.ui.coil.VoxlyImageLoader
import com.voxly.presentation.viewmodel.MediaStoreChangeWatcher
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Named

/**
 * Application class for MP3 Tag Editor.
 * Annotated with @HiltAndroidApp to enable Hilt dependency injection.
 */
@HiltAndroidApp
class MP3TagApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    private lateinit var fileLoggingTree: FileLoggingTree

    @Inject
    @Named("ApplicationScope")
    lateinit var applicationScope: CoroutineScope

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var musicLibraryCache: MusicLibraryCache

    @Inject
    lateinit var mediaStoreChangeWatcher: MediaStoreChangeWatcher

    @Inject
    lateinit var coverPreloadManager: CoverPreloadManager

    override fun onCreate() {
        super.onCreate()
        @OptIn(ExperimentalComposeApi::class)
        ComposeRuntimeFlags.isLinkBufferComposerEnabled = true

        // Styles API: propagate contentColor/textStyle from styleable parents to children
        // (SourceTag label inherits labelSmall/onTertiaryContainer from its Style).
        @OptIn(ExperimentalFoundationApi::class)
        ComposeFoundationFlags.isInheritedTextStyleEnabled = true

        Timber.tag("Voxly").i("Application created")

        // Crash / freeze catching: install the handler, then record any crash or ANR
        // from the previous run before MainActivity draws, so the report page can
        // replace the normal UI on cold start.
        Thread.setDefaultUncaughtExceptionHandler(CrashHandler(applicationContext))
        MainThreadWatchdog(applicationContext).start()
        CrashReporter.checkPreviousExit(applicationContext)

        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }

        applicationScope.launch(Dispatchers.IO) {
            initLogging()
        }

        warmUpCache()
        VoxlyImageLoader.getInstance(this)

        // Semi-automatic scanning layers (phased rollout):
        mediaStoreChangeWatcher.start()

        // Keep the first screen of Albums/Artists covers hot in Coil's memory
        // cache (reactively — driven by the unified display flows), so the first
        // entry to those tabs renders covers synchronously with no loading flash.
        coverPreloadManager.start()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when (level) {
            TRIM_MEMORY_RUNNING_LOW,
            TRIM_MEMORY_RUNNING_CRITICAL,
            TRIM_MEMORY_UI_HIDDEN,
            TRIM_MEMORY_COMPLETE,
            TRIM_MEMORY_MODERATE -> {
                CoverUriProvider.clearCaches()
            }
        }
    }

    companion object {
        private const val TAG = "MP3TagApplication"
    }

    override fun newImageLoader(context: Context): ImageLoader {
        return VoxlyImageLoader.getInstance(context).imageLoader
    }

    private suspend fun initLogging() {
        LogManager.init(this)
        loadLoggingSettings()

        fileLoggingTree = FileLoggingTree()
        Timber.plant(fileLoggingTree)

        if (LogManager.isLoggingEnabled) {
            fileLoggingTree.cleanupExcessLogs()
        }

        Timber.i("Application started - Version ${BuildConfig.VERSION_NAME}")
    }

    private suspend fun loadLoggingSettings() {
        try {
            val settings = SettingsDataStore(this@MP3TagApplication)
            LogManager.isLoggingEnabled = settings.loggingEnabled.first()
            // File logging, console logging and crash reporting have no user-facing
            // toggles anymore — they are always enabled (LogManager defaults).
        } catch (e: Exception) {
            Timber.w(e, "Failed to load logging settings, using defaults")
        }
    }

    private fun warmUpCache() {
        applicationScope.launch(Dispatchers.IO) {
            try {
                musicLibraryCache.warmUp()
            } catch (e: Exception) {
                Timber.w(e, "Failed to warm up music library cache")
            }
        }
    }
}
