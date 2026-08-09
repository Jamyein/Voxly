# Lessons Learned

> Compressed 2026-08-01: 46 entries merged into 18 themes. Old numbering in git history.

## 1. JNI/native exports & release verification
- `@CriticalNative` on `companion object` methods is instance-level → release ART verifier rejects. Use `@FastNative` or a Java static-native class (JNI sig `(JNIEnv*, jobject, ...)`).
- Name-discovered Companion natives resolve as `..._Foo_00024Companion_...` (add `00024Companion`); prefer `RegisterNatives` in `JNI_OnLoad` (errors surface at load; only `JNI_OnLoad` needs `global:`).
- A linker version script `local: *;` strips JNI symbols from `.dynsym`, which ART `dlsym` searches — `strings` lies. Verify with `llvm-nm --dynamic --defined-only | grep Java_` (flag `T`), never `strings`. Keep `-keep class Foo$Companion`.
- ART verification is stricter in release: verify JNI with `minifyReleaseWithR8` + running the release APK; debug-only checks miss failures.

## 2. Hilt/DI
- `@AssistedInject` VM: never default `= hiltViewModel()` (created without the factory callback) — pass the VM from the nav entry.
- `Context` in a `@HiltViewModel` must be `@ApplicationContext` (ViewModel scope binds only that).
- VMs can't inject VMs (`ViewModelValidationPlugin`): stateful helpers are plain `@Inject` classes with their own `CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)`.
- Hilt AP bundles an old `kotlin-metadata-jvm` → after every Kotlin major, force-upgrade via `resolutionStrategy.eachDependency` (fails `hiltJavaCompile`). Verify: `:app:dependencies --configuration kspGithubDebug | findstr metadata-jvm`.

## 3. Coroutine scopes
- Never `viewModelScope.launch(context: Job)` — work becomes a child of that Job, not the scope; `onCleared()` won't cancel it. Use `launch { supervisorScope { ... } }`.
- Post-save side effects (DB writes, event emissions, cache invalidation) must run on `@Named("ApplicationScope")` — `viewModelScope` dies with `onCleared()`, leaving the cache stale.
- Helpers with their own scope leak across VM recreation: expose `dispose()`/`clear()` that cancels the Job and resets StateFlows; the owner calls it in `onCleared()`.

## 4. Flow/event discipline
- Events → `MutableSharedFlow(replay=1, extraBufferCapacity=64, DROP_OLDEST)` + `tryEmit`; `MutableStateFlow` conflates (faster emissions get overwritten). No seed → subscribers trigger their own initial load.
- Never `.sample()` a flow carrying terminal state (a COMPLETED just before completion is dropped); use `debounce`.
- Emit the terminal event in every path (empty/all-failed batches too) or the UI stays in-progress forever.
- `x.let { state.update { it } }` — the inner `it` is the StateFlow's current value (shadowed), silently no-ops. Use a named param: `info -> _flow.update { info }`.

## 5. coerce/index pitfalls
- `coerceIn(min, 0)` throws when a bound is 0 at first composition — guard `if (containerHeight <= 0f)`.
- `indexOfFirst().coerceAtLeast(0)` turns "not found" (-1) into slot 0 — handle -1 explicitly (score lowest priority on miss), never coerce the index.
- Unbounded similarity scaling (`1 + (sim*10).toInt()`) lets partial matches outrank exact — clamp tier scores with `.coerceIn(...)`.

## 6. MediaCodec decode
- `KEY_SAMPLE_RATE` on the input format is ignored; decoders output native rate. Decimate PCM post-decode and init the scanner at the actual rate (or `KEY_OUTPUT_SAMPLE_RATE`, API 35+).
- `flush()` throws unless Started — reuse after `stop()` = `configure()` + `start()`; on stop failure `release()` (native cleanup), don't pool; `closeAll()` after scans.
- Vendor bug: some FLAC extractors report `audio/raw` for compressed data — try the extension-based MIME decoder FIRST, fall back to raw on failure, recreating BOTH extractor + scanner (histogram is poisoned). Detect failure via exceptions AND null/non-finite gain.
- Genuine `audio/raw` → read directly via `readSampleData()`/`advance()`; raw-decoder passthrough is ~20x slower.
- `MediaCodecList.findDecoderForFormat` returns first match (may be software) — iterate `codecInfos`: pass 1 HW-accelerated non-alias `isFormatSupported`, pass 2 software fallback.
- Offline/batch decode: async `setCallback()` (dequeue* polling blocks 10ms/iter); `onInputBufferAvailable`→queue, `onOutputBufferAvailable`→process PCM, `onError`→latch. No dequeue* in async mode; `flush()` in async mode needs `start()` after.

## 7. Material3 1.5.0-alpha25
- `ToggleButtonDefaults.shapes()` is `@Deprecated(level=HIDDEN)` (JVM method exists, Kotlin-source invisible) → build `ToggleButtonShapes` from composable `val` properties (`ToggleButtonDefaults.shape`, no parens). On a bump, `javap` the AAR class and check for `DeprecationLevel.HIDDEN` before assuming a rename.
- `MenuDefaults.itemColors()` renamed `trailingIconColor` → `trailingContentColor` (also `disabledTrailing*`). "No parameter with name 'X'" = param rename — read the compiler's candidate list.
- Tooltip APIs (`TooltipBox`, `PlainTooltip`, ...) are `@RequiresOptIn(level=ERROR)` gated by `ExperimentalMaterial3Api` (≠ Expressive) — `e:` = hard failure; opt into all families; `javap -v` shows the gating annotation.

## 8. Room/SQL performance
- Never put expressions (`COALESCE`, `SUBSTR`, arithmetic) in indexed `ORDER BY`/`WHERE` (full scan + in-memory sort, ~50ms/10k) — add a write-time-computed column + index. Prefix matching → range queries (`path >= :dir AND path < :dir || 'zzzzzzzz'`), not `GLOB`/`LIKE`.
- `withContext(IO)` around Room suspend DAOs and self-threading suspend fns is redundant — use it only for blocking Java I/O (`File`, `java.io`), `contentResolver.query`, non-suspend I/O utils.
- `stateIn()` only when something collects the flow directly; a `combine()` uiState sole consumer should reference the DataStore flow directly (~49 wrappers → ~33% bloat).

## 9. Room PK identity
- A PK must be an immutable deterministic function of the natural identity, generated identically at every site. `AudioFile.id` came from 3 algorithms (MediaStore `_ID` / 32-bit `path.hashCode()`), mutating the PK on first save + `INSERT OR REPLACE` clobbering distinct files on hash collision.
- Per-file cache identity is `path` (v15: no `id`; FTS4 joins on base `rowid`; paths normalized at the persistence boundary). Any future `id` field needs a written argument; `CachedAudioFileIdentityTest` asserts no `id` field.

## 10. Metadata fallback & selection
- Album selection must filter by the source file's `ALBUM = ?` (optionally `ARTIST = ?`) — `IS NOT NULL` returns the whole library; always include the source `filePath`.
- Same-field cross-source fallback (`album = lightweightResult ?: cached`) is mandatory KEEP; cross-field fallback (`albumArtist → artist`) is a removal candidate. Audit: `grep -rn "album = lightweightResult\|album = cachedFile\|albumArtist = " app/src/main/java/`.

## 11. AGP 9 build config
- Do NOT apply `kotlin("android")` on AGP 9+ (fatal config error); the `kotlin { }` block still works. Compose/Serialization/KSP/Hilt plugins still apply.
- `applicationVariants.all` is deleted → use `androidComponents.onVariants` (read ABI from `output.filters`, versionName from `defaultConfig`).
- `-Pandroid.injected.build.abi` is an internal Studio flag — breaks ABI splits in AGP 9 (100KB stub APK). Use a custom property (`-PbuildAbi`) wired into `splits.abi.include(...)`; search `app/build/outputs/apk/`, sort by mtime.
- CI: PR builds must fall back to `assembleDebug` when signing secrets are absent (fork PRs have none); never loosen the Gradle signing assertion.

## 12. Edit discipline — batch coordinated changes
- Switching to an experimental API (`FlowRow` → `FlexBox`) needs import + `@OptIn` + usage in one batch; after a `git checkout` revert, re-verify all three.
- Deleting an import → grep remaining usages (params, returns, generics) before recompiling.
- Replacing one collector with another: grep for pre-existing collectors of the same flow first. A replacement that happens to duplicate an existing collector's shape (e.g. two identical `scanState.collect` blocks) silently double-emits errors/toasts.

## 13. Retrofit `@Body` must be `@Serializable`
- Every `@Body` data class (and nested types) needs the annotation — the converter is built from it at runtime; the compiler accepts unannotated bodies but Retrofit throws on first call. Compile success ≠ runtime.

## 14. Cache-serving short-circuits must respect `bypassVersionCache`
- A refresh that "succeeds" without scanning hides staleness. Whitelist cache-serve returned without `scanDirectoriesIncremental` (the only path that diffs current paths + purges deleted rows), and the start gate compared two pre-deletion counts (both predated the change → no scan ran). For un-notifiable sources (SAF): incremental scan on resume/start (`bypassVersionCache=true`), coalesced by `collectLatest` + a resume throttle.

## 15. `WindowSizeClass` import source
- `currentWindowAdaptiveInfoV2()`'s `WindowSizeClass` lives in `androidx.window.core.layout`, NOT `material3.adaptive.layout`.

## 16. No `runBlocking` in Composables
- `remember { runBlocking(IO) { ... } }` blocks the main thread during composition → ANR on large album art. Use `produceState(initialValue, key) { value = withContext(IO) { ... } }`; if the loader is already suspend, call it directly.

## 17. Fallback chains must sync the tracking set
- When a fallback mutates a subset copy, sync the original tracking collection after each step (`remaining.clear(); remaining.addAll(remainingSet)`) or the next step re-processes removed items → duplicate groups.

## 18. LazyList scroll metrics = viewport, not content
- `layoutInfo.viewportEndOffset` is the viewport height, so `scrollableRange ≈ 0`. Normalize by index: `firstVisibleIndex / (totalItems - visibleCount)`; never treat `viewportEndOffset` as content size.

## 19. Interface methods carry defaults — moving them loses the defaults
- An override with no explicit default inherits the base's default parameter values; call sites on the subtype compile. When an interface method is removed and its body moves to the concrete class as a standalone (non-override) member, those inherited defaults disappear → `No value passed for parameter 'X'`. Re-declare the default (`= null`) on the concrete member when delisting from the interface.


## 20. KDoc closure when deleting functions
- Deleting a function body while its KDoc stays orphaned above leaves the block unclosed (\*/\ removed with the deleted lines) \Syntax error: Unclosed comment\. When removing a doc'd function, delete its KDoc block in the same edit, or leave the \*/\ intact.

## 21. PowerShell 5.1 `Get-Content`/`Set-Content` default to ANSI (GBK), not UTF-8
- Reading a UTF-8 file with bare `Get-Content` and re-writing with `Set-Content -Encoding UTF8` silently mojibakes every non-ASCII char (GBK round-trip) and can merge lines; the damage is irreversible once written. Never use PowerShell cmdlets to edit UTF-8 files — use the Read/Edit tools (exact-match, byte-preserving). If PowerShell is unavoidable, use `[System.IO.File]::ReadAllLines($p, [Text.Encoding]::UTF8)` / `WriteAllLines` with an explicit UTF8 encoding (no BOM).

## 22. Derived-flow conversion: "map has key" checks silently invert semantics
- Converting a manually-maintained `MutableStateFlow<Map<K,V>>` to a `combine(...).stateIn(...)` derived flow changes the *presence* semantics: a grouping helper that initializes a key for every selected dir (even an empty list) makes `key in derived.value` permanently true. Any `all { it.uri in map }` skip-gate then always fires (skipping the cold-start scan), and `alreadyLoaded` checks flip from "has data" to "is selected". Re-derive the intent, not the expression: check `map[key]?.isNotEmpty() == true` for "has files", and drop skip-gates whose redundancy now lives in the callers.

## 23. M3 Scaffold doesn't auto-pad content away from bottomBar — the content lambda MUST apply innerPadding
- M3 Scaffold (1.2+) does NOT constrain the content area to avoid topBar/bottomBar; the content lambda receives `innerPadding` (topBar/bottomBar heights + contentWindowInsets) but the content must apply it itself. Ignoring it (`{ _ -> ... }`) fills the whole Scaffold and the bottom bar covers the bottom of every screen hosted inside.
- `contentWindowInsets = WindowInsets(0)` only zeroes the *system-inset* part of contentPadding; the bottomBar slot's measured height is ALWAYS included. An outer shell Scaffold hosting a NavDisplay with a bottom NavigationBar must wrap its content in `.padding(innerPadding).consumeWindowInsets(innerPadding)` — the padding collapses to zero automatically when the bar hides (AnimatedBottomBarContainer), which is what gives the list the extra rows the hide animation promises.
- `consumeWindowInsets(innerPadding)` forwards the reservation so inner screens' own `WindowInsets.navigationBars` reads (FAB `navigationBarsPadding()`, list `contentPadding`) return only the remainder — without it those paddings double up.

## 24. State published asynchronously (via a DataStore collector) lags the scan it must filter
- `WhitelistRepositoryImpl.add/removeWhitelistDirectory` mutated a local list + wrote DataStore but NEVER assigned `_whitelistDirectories.value` — the StateFlow updated only via an async collector, so `filterSettings`/`filteredAllAudios` could run with stale whitelist paths when the scan finished writing to Room. Freshly scanned files get filtered out (logs show the scan, UI shows nothing). Rule: when a repo method mutates the state it exposes, publish the StateFlow synchronously in the same call; the DataStore collector is only a fallback sync.
- `AlbumArtistAggregator` read `filteredAllAudios.value` inside cache-event handlers (`FilesBatchUpdated`, filterSettings/separator collectors, `incrementalUpdateFile`). Cache events are emitted synchronously after the DB write, while the Room-flow emission + combine recompute are async → `.value` was the PRE-write list: new albums never added AND `applyFilteredToAlbum(key, emptyList)` REMOVED existing albums touched by the scan. Rule: when reacting to a cache/settings event, read the fresh cache (hot cache is merged before the event fires) + current settings, not the derived `stateIn` flow's `.value`. Helper: `freshFilteredLibrary()`.
- A later LAZY refresh event (ON_RESUME after the folder picker closes) REPLACED a pending INCREMENTAL global in `handleChangeEvent` (unconditional `pendingGlobal = event`), and `loadAudioFiles` cancelled `scanJob` unconditionally — a LAZY no-op could kill a mid-flight whitelist incremental before `updateCache`, producing "scan logged, UI never updated" with no retry. Rule: merge strategies strongest-wins (FORCE > INCREMENTAL > LAZY) and let a LAZY no-op never cancel an in-flight scan.
- `refreshOnResume`/`SnapshotCheck` were downgraded to `RefreshStrategy.LAZY`, which skips the scan whenever cache exists — silently breaking the lesson #14 guarantee that resume/cold-start runs the incremental purge for SAF-only external deletions. Rule: resume/cold-start must stay INCREMENTAL; INCREMENTAL is a diff scan (MediaStore `DATE_MODIFIED > lastScan`, mtime compare), NOT a full rescan — release the skeleton as soon as `hasCache` is confirmed so it runs in the background without flashing the loading state.
- Double-scan in `DirectoryScanStrategy.scanDirectoriesIncremental`: a separate `newPaths`/`newFiles` pass re-read every file that was also in `pathsNeedingRescan` (`getFilesNeedingRescan` = `cached == null || mtime differs`, so new ⊆ needing-rescan). Rule: one rescan pass over `pathsNeedingRescan` covers both new and modified files; don't derive a second "not cached" set from `cachedInDirs`.
- Global path-only purges (`cleanupDeletedFiles(queryAllPaths())` in `IncrementalScanStrategy` and the periodic worker) would delete cached files in selected dirs that MediaStore doesn't index (USB/SD volumes, unindexed files). Rule: a global purge must exclude paths under user-selected directories (per-dir scans own deletion handling there).
- Purge decisions must distinguish "directory is genuinely empty" from "directory is inaccessible": a scoped-storage File-walk failure or missing SAF tree URI yields an empty enumeration, and treating it as empty purges every valid cached file inside. Rule: enumeration APIs return `accessible` + files; only purge against trees that were actually reachable.

## 25. UI state mirroring persisted data must be derived, not snapshotted
- Settings source-priority dialogs copied `enabled`/`extraOptions` from DataStore into a one-shot `MutableStateFlow` snapshot on open; `setSourceEnabled` wrote DataStore but never re-published the snapshot, so switches only reflected their new state after closing/re-opening the dialog. Rule: never copy persisted data into a mutable snapshot — derive it from the source flow (`combine(sourceFlow, interactionState)`); keep ONLY genuinely transient interaction state (e.g. in-drag source-ID order, draggedIndex) in the MutableStateFlow. Deriving makes staleness impossible by construction and removes the sync-collector/guard class of bugs entirely.

## 26. Persisted derived-state fingerprints need deterministic reads; MediaStore-version skips are SAF-gated
- Adding an aggregate snapshot to avoid the cold-start rebuild, the fingerprint that gates hydration was first built from `filterSettings.value` — a `stateIn` whose initial value on cold start is the ALL-DISABLED placeholder until DataStore emits (~100ms later). Hydrate would compare placeholder-fingerprint vs last-session real-fingerprint, never match, and the snapshot would be dead weight (plus a redundant rebuild when the real settings land). Rule: when a persisted derived state is validated by a fingerprint, build the fingerprint AND the state from deterministic reads (`first()` on the raw DataStore flows), never from a `stateIn` placeholder; also keep the stateIn's own collectors skip-guarded by comparing the same fingerprint so the placeholder→real transition doesn't re-run the rebuild it just hydrated from.
- Restoring the MediaStore version short-circuit (`MediaStore.getVersion` equality skips the incremental scan) is only sound when NO SAF whitelist dirs are configured: MediaStore bumps its version on any audio-row change, but external deletions inside SAF trees never touch it, so they need the per-dir filesystem walk on resume/start. Rule: a version-equality skip must be bypassed whenever `selectedDirectoryUris` is non-empty — the SAF path is the guaranteed purge point (lesson #14) and must never be version-gated.

## 27. Incremental mtime diffs must compare like-for-like mtime sources
- The SAF enumeration fallback (`queryDirectoryViaSaf`) returned `DocumentFile.lastModified()` values, while the Room cache stores `File.lastModified()` (written at scan time). SAF providers can round/truncate mtimes differently than the filesystem, so every cached mtime "differed" from the walk → `getFilesNeedingRescan` returned ALL files → full TagLib re-read on every launch (the "full rescan" the user sees as 2s of scanning per cold start, even when nothing changed). Rule: whenever an incremental diff compares mtimes against cached values, both sides must come from the same source — enumerate via SAF but re-stat the real path with `File(path).lastModified()` (fall back to the SAF value only when the file is genuinely unstatable), and keep a defensive tolerance (|a−b| ≤ 1s) in the diff so sub-second precision differences never force a re-read.

## 28. UI availability gates must follow data readiness, not the scan pipeline
- Cold start with a whitelist dir showed a 1s+ skeleton: `_isInitialLoad` (the skeleton gate) flipped false only inside `loadAudioFiles`, which is delayed by the event-bus merge window (400ms) + VM init delay + `hasCachedData()` probes — while the aggregator had ALREADY rendered the cached library (snapshot hydration / filteredAllAudios) at ~700ms. The user saw "can't display data directly": splash → skeleton → data, with the data waiting on a scan that wasn't even needed for display. Rule: any "has content" gate (skeleton, empty-state) must follow the DATA source (cache materialized), not the SCAN pipeline — flip `_isInitialLoad` from a `libraryInitialized && hasCachedData()` collector instead of inside the scan entry point; scans then reconcile in the background without ever hiding cached data. Also: the first ON_RESUME fires during onCreate and duplicates the cold-start SnapshotCheck request — skip it so the merge window doesn't delay the single real scan.

## 29. Screen-facing library flows: one owner, app-scope Eagerly, VMs are proxies
- Albums/Artists flashed an empty first frame on first tab entry while Files didn't: their ViewModels (created LAZILY on first navigation) re-wrapped the aggregator's already-hot StateFlows with `stateIn(WhileSubscribed(), initialValue = emptyList())` — first emission is always the empty initial, then the upstream (DataStore sort-option read / a Default-dispatcher mapping) fills it. Files didn't flash only because its VM is created eagerly in MainActivity and pre-warmed. Rule: never re-wrap an already-hot StateFlow in another `stateIn` with an `emptyList` initial inside a lazily-created ViewModel — instead expose the data as an app-scope `SharingStarted.Eagerly` projection owned by the data layer (AudioFileScanner), hot and correct before any navigation; ViewModels become pure pass-throughs (plus interaction state like sort persistence / scroll). This also kills the per-tab re-computation cost of `WhileSubscribed()` (upstream restarts on every tab return) and structurally removes the empty-first-frame bug class. Side benefit: the Eagerly collectors pre-warm UiStateDataStore at app start, so every DataStore-backed combine emits within a frame.

## 30. Cover flash: resolve-once + layered placeholders + reactive memory pre-warm
- Album/artist covers flashed on first tab entry because `AlbumArtImage` rendered EXCLUSIVE branches (shimmer XOR AsyncImage): the moment the URI resolved, the shimmer vanished into Coil's empty painter (AsyncImage had no placeholder), producing a blank gap before the crossfade — on ~15 cold cards simultaneously. Also, Coil's memory cache is process-lifetime, so every cold start re-decoded all visible covers. Rules: (1) never swap placeholder/image branches — layer the placeholder UNDER the AsyncImage and gate it on an `onSuccess`-tracked `imageLoaded` flag, so there is no blank gap by construction (memory-cache hits set it in the same frame); (2) pre-warm covers reactively — observe the unified display flows (sortedAlbums/artistListItems) and enqueue the first screen into Coil's memory cache with the renderer's EXACT `memoryCacheKey(uri)` and display-size pixels; verified via javap that Coil 3 `MemoryCache.Key` = (memoryCacheKey, extras) with NO size component, so any same-key pre-warm hits; (3) keep the pre-warm's cover-source selection identical to the renderer's (same `firstOrNull { albumId > 0 }` file), or the resolved URI differs and the key misses.

## 31. Floating overlay bars must not reserve Scaffold space; contentPadding ≠ zero with contentWindowInsets=0
- The floating pill nav bar showed a tall near-black band between the list and the pill: the content slot was wrapped in `Modifier.padding(innerPadding)` where `innerPadding.bottom` = the bottomBar slot's measured height (status inset + 56dp pill + 16dp lift + gesture-nav inset ≈ 140-170dp). M3 Scaffold measures content with the FULL window (looseConstraints = `constraints.copy(minWidth=0, minHeight=0)`) and draws the bottomBar ON TOP (`BottomBarZIndex=3 > ContentZIndex=0`), so padding content by the bar height leaves an empty strip showing the Scaffold's `containerColor` (near-black in dark theme) instead of content scrolling under the pill. Also, `contentPadding` includes topBar/bottomBar heights even when `contentWindowInsets = WindowInsets(0)` — it's zero only when those slots are empty. Rule: reserve `innerPadding` only when the bottom slot is OPAQUE (standard NavigationBar); a floating overlay bar must NOT reserve space — keep content edge-to-edge and let the bar draw over it.

## 32. Edge-to-edge: scrollable lists must reserve the dynamic system nav inset, not a fixed dp
- OnlineCoverSearchScreen's results list used a fixed `contentPadding = PaddingValues(bottom = 16.dp)` while its parent Column only applied the Scaffold's TOP inset — on 3-button-nav devices (48dp inset) the last cover-result card was drawn under the system navigation bar. Rule: in an edge-to-edge Scaffold, the bottom of any scrollable content must be `decorativeGap + <dynamic inset>` — either `innerPadding.calculateBottomPadding()` (Scaffold slot) or `WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()` (bare composables) or a ModalBottomSheet's automatic inset. Fixed dp values are acceptable ONLY as the decorative gap above the inset (8/12/16dp) or as space reserved for a fixed-height floating toolbar (80dp); they must never substitute for the system inset itself, which varies by device (gesture 24dp vs 3-button 48dp).

## 33. Wrapping M3 components: mirror the slot API, and mind duplicate imports after refactors
- The thin `VoxlyScaffold` wrapper omitted `floatingActionButton`; `MetadataEditorScreen` passed an empty `floatingActionButton = {}` and broke with "No parameter with name 'floatingActionButton'". In the same refactor, an edit left TWO `import androidx.compose.material3.TopAppBarDefaults` lines in AlbumDetailScreen → "Conflicting import: imported name 'TopAppBarDefaults' is ambiguous". Rule: when wrapping an M3 component for reuse, either mirror its full slot set (topBar/bottomBar/snackbarHost/FAB) or drop the parameter from call sites; after bulk edits, grep for duplicate imports of a symbol the compiler flags as ambiguous — the edit tool cannot detect duplicates, only the compiler can.

## 34. Directory incremental enumeration: MediaStore-first, not a recursive File stat walk
- Cold-start splash was held by a ~1.9s `collectDirectoryFileModificationTimes` File walk for a 676-file whitelist dir (per-file `listFiles`/`isDirectory`/`canRead`/`lastModified` stats on the UI-critical path) when MediaStore already indexes the tree (`RELATIVE_PATH` range query + per-path `File.lastModified()` re-stat is ~50ms). Rule: for primary-storage whitelist dirs, enumerate via MediaStore's `RELATIVE_PATH = ? OR LIKE ?` range query (indexed), then re-stat each real path with `File(path).lastModified()` — mtimes must stay like-for-like with the cache (lesson #27); MediaStore `DATE_MODIFIED` is second-precision AND lags external edits until its scanner observes them, so diffing against it would silently miss edits.
- Safety nets that must stay: (1) fall back to the File walk when the dir is not on primary storage (root dir, USB/SD volumes — MediaStore can't scope the query), when the query returns empty (ambiguous: empty vs unindexed, lesson #24), or when a completeness check finds a cached path missing from MediaStore that still exists on disk (`File(path).exists()` only for the missing set — zero cost when complete); (2) skip MediaStore rows whose real path no longer stats (`mtime <= 0`), so deletions are purged immediately instead of MediaStore's stale row keeping a phantom entry (lesson #14); (3) load the full cached (path, mtime) batch ONCE per scan and reuse it for both the completeness check and `getFilesNeedingRescan` instead of two separate queries.

## 35. Preview-flow operators (`debounce`, `sample`, …) need `FlowPreview`, not just `ExperimentalCoroutinesApi`
- `AlbumArtistAggregator` (3× `debounce`) and `CoverPreloadManager` (1× `debounce`) compiled with warnings: "declaration is in a preview state … mark with '@kotlinx.coroutines.FlowPreview'". `@OptIn(ExperimentalCoroutinesApi::class)` was present on both classes — the opt-in families are separate marker annotations, so it does NOT cover `FlowPreview`-gated operators. Rule: when a class uses preview flow operators, opt into BOTH families explicitly: `@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)` (already the codebase pattern in ReplayGainScanner/MediaStoreChangeWatcher/OnlineMetadataViewModel); grep new/edited files for `debounce|sample|flatMapMerge|conflate` and check the class-level `@OptIn` before compiling.

## 36. FTS4 `MATCH` silently returns nothing for non-ASCII content — and the fix is NOT another search path
- Search returned zero results everywhere (Albums/Artists/Home used a Room `FTS4 MATCH :query || '*'` query; the Files tab used an in-memory `contains` filter; directory contents searched only the current directory). Root cause 1: FTS4's default `simple` tokenizer only emits runs of ASCII alphanumerics — CJK/accented metadata (the norm in Chinese libraries) produces ZERO tokens, so every Chinese query matched nothing; the FTS table also indexed only title/artist/album, never the filename. FTS4 `MATCH` fails silently (empty result, no error) on untokenized content. Root cause 2: THREE divergent search implementations (in-memory, FTS, directory-scoped), each with its own failure mode — two paths meant two bugs.
- Rule: FTS4 needs an explicit language-aware tokenizer AND every searchable field declared as a column, else it silently no-ops; if substring (infix) search across arbitrary scripts is required, FTS4 is the wrong tool. But the bigger rule: **one search path, derived from the data the UI already renders**. The unified fix filters `filteredAllAudios` (the same filtered-library StateFlow the screens display) with a case-insensitive substring check over name/title/artist/album on `Dispatchers.Default`, debounced 250ms in the sheet. This is correct for every language/position, respects whitelist/blacklist/min-duration settings by construction (a SQL query cannot see those settings without duplicating the FilterEngine logic), never touches the main thread, and is reactive to library changes — one implementation, zero divergence. The dead FTS4 table + Room sync triggers were fully dropped (v17→v18 migration must `DROP TRIGGER` the 4 `room_fts_content_sync_*` triggers BEFORE `DROP TABLE`, or the next base-table write throws "no such table").

## 37. `callbackFlow` producer + its `supervisorScope { launch { } }` children run on the COLLECTOR's dispatcher — blocking I/O there freezes the UI
- Online metadata search showed a stuck loader then an ANR ("应用卡死"). Root cause: `OnlineMetadataViewModel.searchInternal` collects the aggregated search flow from `viewModelScope.launch` (Main). `callbackFlow` producers execute in the collector's context, and `supervisorScope { launch { ... } }` children inherit it — so `AggregatedOnlineMetadataRepository.searchByTrackFlow` → each source's `searchByTrackFlow` → `TengxRepositoryImpl.searchSongs/getLyrics` all ran on the **Main thread**. `TengxRepositoryImpl` (QQ Music, commit 1982cd82) was the only network repo whose methods lacked `withContext(Dispatchers.IO)` — iTunes/MusicBrainz/NetEase wrap theirs. Its raw `Response<ResponseBody>` + `response.body()?.string()` blocking reads, `JsonParser` parsing, DESede decrypt and Inflater decompression (`QQMusicLyricCrypto`) froze the main thread; the loader never resolved and the app ANR'd.
- Rule: in any flow-driven online search/lyrics pipeline, the data-layer repository methods that perform blocking I/O or heavy CPU (body `.string()`, JSON parse, crypto, decompression) MUST be wrapped in `withContext(Dispatchers.IO)` themselves — do not rely on the flow being collected off-main, because `callbackFlow` + `launch` inherit the collector's dispatcher (Main in ViewModels). Audit every source repo the same way (`rg -l "callbackFlow" data/` then check each for `withContext`); a raw `Response<ResponseBody>` that is `.string()`-read is the classic main-thread blocker. Also: converting a method to `withContext(Dispatchers.IO) { ... }` makes the lambda `crossinline` — inner non-local `return` statements stop compiling; restructure to expression-style `Result` values.

## 38. Edit-tool deletion: an anchor at the END of oldText that includes the NEXT function's header will delete it too
- Removing the obsolete `SourceItemCard` in SettingsScreen.kt, the deletion `oldText` ended with `...}\n\n@OptIn(...)\n@Composable\nfun PerSourceSearchLimitRow(` and `newText` was empty — the tool matched the whole block and the `PerSourceSearchLimitRow` header (OptIn/Composable/fun + its parameter list start) was silently swallowed with it, leaving an orphaned function body (`title: String, ...` at top level) and cascading "@Composable invocations can only happen..." errors at the next function's site. The fix was a manual re-insertion of the header lines.
- Rule: when deleting a block, the trailing anchor lines of `oldText` MUST be re-emitted verbatim in `newText` unless you intend to delete them too — an anchor is matched and REPLACED, not "checked". Keep anchors minimal (a unique closing `}` or a short unique fragment); if the next symbol (function signature, KDoc, annotation) must survive, put it only in `newText`. Same class as lesson #20 (deleting a function body orphaned its KDoc): deletion edits are exact-text replacement, so anything in `oldText` not reproduced in `newText` is gone.

## 39. Scope extensions shadow top-level functions with the same name — use fully-qualified calls
- `SourceSettingsScreen` renders its card list inside `Column { Box { AnimatedVisibility(...) } }`. The call failed with "`fun ColumnScope.AnimatedVisibility(...)` cannot be called in this context with an implicit receiver" — inside a `ColumnScope` receiver, the scope's `AnimatedVisibility` extension (the expand/collapse variant) shadows the top-level `androidx.compose.animation.AnimatedVisibility`, and the compiler refuses the implicit-receiver dispatch. Also: `PaddingValues.calculateBottomPadding()` is a MEMBER function, not an extension — `import androidx.compose.foundation.layout.calculateBottomPadding` is a compile error (unresolved); the member resolves with no import.
- Rule: when calling a top-level function that has a same-named scope extension (AnimatedVisibility, Scaffold's content, etc.) from inside that scope's receiver, qualify it fully (`androidx.compose.animation.AnimatedVisibility(...)`) or move it out of the scope; and before adding an `import` for something that "looks like" an extension, check whether it is a member of the receiver type (PaddingValues.calculateBottomPadding, IntOffset.x, etc.) — importing a member as an extension is an unresolved-reference error.

## 38. 搜索结果排序：用字典序分层替代加权分数，避免异质维度调参
- 原排序 `relevanceScore × 100 + (maxPriority-1-index) × 2` 把相关性（3-9 分制）和源优先级（4 源最多差 6 分）揉进一个数字：优先级权重被相关性放大系数完全碾压，设置页拖拽的源顺序对结果几乎无感；同时 `sortedByDescending(selector)` 的比较器在每次比较时重算 selector（O(n log n) 次 Levenshtein），且 `searchByArtistAlbum` 时 title 为空导致标题维度全部同分、排序退化为纯优先级。
- Rule: 两个异质维度的排序不要线性加权调参——用**字典序分层**：`compareBy { tier }.thenBy { sourceRank }.thenByDescending { relevance }`。相关性档位（EXACT > PREFIX > CONTAINS > FUZZY > NONE）绝对主导，源优先级只在同档内生效，等价于组合分 `tier × 源数量 + sourceRank`，零魔法数字且可解释。decorate-sort-undecorate（先 map 算键再排序）同时消除比较器内 selector 重算。多个调用方（flow/非 flow 路径）必须复用同一个 Sorter，避免 `AggregatedOnlineMetadataRepository.finalizeReleaseResults`（只按优先级排）与 `OnlineSearchSorter`（相关性主导）两套逻辑分裂。
- 语义分界点需产品确认：低优先级源的 exact match 会排在所有高优先级源的 partial match 之前（tier 绝对主导）；若要求"高优先级源的前缀匹配压过低优先级源的完全匹配"则必须回到加权调参（不推荐）。

## 40. `Modifier.pointerInput(Unit)` captures FIRST-composition callbacks — wrap them in `rememberUpdatedState`
- Source order cards (LazyColumn `items(key = sourceId)`) reuse their composable when the list reorders, and the card's `pointerInput(Unit) { detectDragGesturesAfterLongPress(onDragStart = { onDragStart() }, ...) }` block only runs once — it captured the `onDragStart` lambda from first composition, which had the ORIGINAL displayIndex baked in (`startDragging(0)`). After dragging A from slot 1 to slot 3, the pointer input on A's card still called `startDragging(0)`, so long-pressing A dragged the source that now sat at slot 0 (the "wrong card" bug). `remember { }`-free recomposition updates the lambda parameter but NOT the already-running pointerInput block.
- Rule: any callback read inside a `pointerInput(key)` block must be the latest value — wrap the callback in `val current by rememberUpdatedState(callback)` and invoke `current()` inside the block (or make the callback index-free, e.g. pass a stable id and resolve the index in the ViewModel). This applies to every long-lived gesture handler whose behavior depends on list order / item position.

## 39. 结果列表字段合并：`?:` 不覆盖空字符串 — 空专辑名/空歌名会堵住真实值
- 元数据搜索页网易云/QQ 源结果"歌手旁不显示专辑"。根因 1：`mergeRelease` 里 `albumTitle = old.albumTitle ?: incoming.albumTitle` —— 网易云 track 搜索在 detail 请求失败时产出 `albumName = ""`（空串而非 null），同 id 另一源的 `albumTitle = "真实专辑"` 用 `?:` 无法覆盖空串，专辑名被永久丢弃（`"" ?: "真名"` = `""`）。根因 2：UI 侧 `albumTitle` 缺失时 fallback 到 `release.title`（歌名），而 `songTitle` 也是 `release.title` → `albumTitle == songTitle` → 显示条件误判为"专辑名==歌名"而隐藏。
- Rule: 合并 nullable 字段时，凡是数据源可能产出空字符串的字段（`albumTitle`/`songTitle` 等），必须用 `old.takeIf { it.isNotBlank() } ?: incoming` 而非裸 `?:`（后者只处理 null 不处理空串）；与同函数里 `title`/`artist` 的 `isBlank()` 判断保持一致。UI 侧"有专辑才显示"的判断不要 fallback 到歌名去比较——直接 `albumTitle?.takeIf { it.isNotBlank() }` 取真值，缺失就不显示。

## 40. 增量编译 UP-TO-DATE 不验证工作副本——未提交改动中的编译错误要等全量重编译才暴露
- 会话开始时 `compileGithubDebugKotlin` 显示 "8 tasks UP-TO-DATE / BUILD SUCCESSFUL"，实际工作副本里 `ScanDirectorySettingsScreen.kt`（他人/上一会话未提交的重构）从 `androidx.compose.runtime` 导入了 `MutableInteractionSource`（真实包 `androidx.compose.foundation.interaction`）。改动没触及该文件的依赖时 Gradle 跳过重编译，错误被掩盖；一旦改了 strings.xml 等资源触发 `packageGithubDebugResources` → 全量 Kotlin 重编译，才突然报 3 个 `e:`。Rule: 会话开头的 UP-TO-DATE 编译 ≠ 代码健康；在未提交改动较多的工作副本里做任何修改后，若想确认整个仓库可编译，需要触发一次真正的全量编译（改资源文件、`--rerun-tasks` 或 `clean`），并 grep `^e:` 检查非本文件的错误——增量跳过会隐藏他人遗留的断点，让后续任务在错误的"编译通过"假设上展开。

## 41. 整块删除时 oldText 必须覆盖块的首部（`if`/`fun` 头）到尾部的全部范围
- 删除第二个确认对话框（`if (pendingDeleteSeparator != null) { AlertDialog(...) }`）时，oldText 只匹配了块的**尾部**（`dismissButton = {...}\n        )\n    }\n}`），newText 为一个 `}`——结果尾部四行被压成一个 `}`：`if` 头、未闭合的 `AlertDialog(` 调用和 confirmButton 悬空在函数体内，函数右花括号被吞，下一个 `@Composable` 头被吞进函数体。Read 检查立刻暴露（`if (pendingDeleteSeparator != null) {` 后面直接跟 `}`），需再补一次 edit 删除悬空块。Lesson #38 讲的是"尾锚被吞"；这次是"头被留下"——同一个工具陷阱的反面。
- Rule: 删除一个完整块时，oldText 必须从块的第一行（`if (...) {` / `fun ...` 头）覆盖到最后一个右花括号，newText 只保留必须存活的边界（如外层函数的收尾 `}`）；只匹配尾部会让头部悬空。删除后用 Read 复核块边界，或直接编译。

## 42. ColumnScope.AnimatedVisibility 阴影不只在直接接收者上——外层隐式接收者也触发
- 分隔符对话框里在 `FlexBox` 内容 lambda 中调用 `AnimatedVisibility`，编译报 "'fun ColumnScope.AnimatedVisibility(...)' cannot be called in this context with an implicit receiver"。FlexBox 自身的 `FlexScope` 没有 AnimatedVisibility 扩展，但 `FlexBox` 是 `ColumnScope.FlexBox(...)`（其 content 是 `FlexScope.() -> Unit`），外层 ColumnScope 仍是隐式接收者——阴影来自任何一层的隐式接收者，不限于直接接收者。Lesson #39 的规则正确但没覆盖"外层接收者"这一情况。
- Rule: 只要某 composable 位于 Column/Row（或 ColumnScope/RowScope 扩展如 FlexBox、FlowRow）内部任意层级，调用顶层 `AnimatedVisibility` 时一律完全限定 `androidx.compose.animation.AnimatedVisibility(...)`，不要依赖"直接接收者无同名扩展"的推断。

## 43. Compose Styles API: DSL 扩展函数必须逐个 import；`animate(spec)` 需命名参数绕过接口成员遮蔽
- 迁移设置组件到 foundation `1.12.0-rc01` 的 Styles API 时，`Style { ... }` 的 lambda 接收者是 `StyleScope`，但 `pressed/hovered/selected/disabled/contentPadding/border/scale/animate/state` 这些 DSL 是 `androidx.compose.foundation.style` 包里的**顶层扩展函数**——仅仅 import 接收者类型（`StyleScope`）不会让它们可见，必须为每个用到的扩展单独 `import androidx.compose.foundation.style.pressed` 等（官方 samples 就是逐个 import 的）。接口成员（`background`/`shape`/`alpha`/`textStyle`）无需 import，所以同一段代码里"有的解析有的 Unresolved"就是扩展未 import 的信号。
- 另一个坑：`AnimateStyleScope` 接口有成员 `animate(toSpec, fromSpec, block)`，与顶层扩展 `animate(spec, block)` 同名——Kotlin 成员优先，`animate(spring()) { }` 被解析到成员报 "No value passed for parameter 'fromSpec'/'toSpec'"。官方 samples 用**命名参数** `animate(spec = tween(1000)) { }` 强制命中扩展。规则：调用 Styles API 的 `animate` 时永远写 `animate(spec = ...) { }`（或裸 `animate { }`），不要位置传参。

## 44. 尾 lambda 表达式体转块体+嵌套 Box 时，闭合花括号数量必须随新增 lambda 同步增加
- 把 `fun X(...) = Surface(...) { Column(...) { } }`（尾 lambda 表达式体）改成 `fun X(...) { Box(...) { Column(...) { } } }`：函数块、Box 尾 lambda 是**新增的两个开括号**，而旧文件尾部只有一个 `}` 收尾——只改头部不改尾部导致 "Syntax error: Expecting '}'" 在 EOF 处报错，并**级联**出大量虚假的 "Unresolved reference"（AudioFileActionsMenu、AudioFileStandardRow、ConnectedIconOnlyButtonGroupRow 等本文件其它函数，乃至别的文件引用），全部指向真正的语法错误。
- Rule: 表达式体 `= ComposeX(...) { }` 转块体时，新增几个 lambda 开括号就补几个收尾 `}`；改完先 grep 该函数尾部的 `}` 数量是否等于 `fun`+lambda 开括号数，或直接编译——若同文件/他文件出现大批无关 "Unresolved reference"，优先怀疑括号不配平（同 Lesson #41 的"头被留下"是同一个工具陷阱的第三种形态）。

## 45. M3 Expressive `RoundedPolygon.toShape()` 是 @Composable——不能包进 `remember { }`
- 写共享过渡形状渐变辅助时，`MaterialShapes.Cookie9Sided.toShape()`（`@Composable fun RoundedPolygon.toShape(startAngle)`）被包进 `remember { MaterialShapes.Cookie9Sided.toShape() }` 想缓存，编译报 "@Composable invocations can only happen from the context of a @Composable function"。M3 这个扩展自己内部就是 `remember { object : Shape {...} }`，调用方不需要也不能再包一层。
- Rule: 用 M3 Expressive 的 shape 工厂（`RoundedPolygon.toShape()` / `Morph.toPath()`）时先看签名是否带 `@Composable`——带则直接调用（它自己会 remember），放进 `remember {}`/非 composable lambda 一律编译错误。

## 46. 共享元素过渡：overlay 渲染的是**目标端**内容的实时快照，形状渐变要用 `Transition.animateFloat` 驱动两端 clip
- 读 compose animation 1.11.4 源码（SharedElementEntry/SharedContentNode/BoundsAnimation）确认：`sharedElement`（`renderOnlyWhenVisible=true`）在过渡期间源端完全不渲染，overlay 渲染 `boundsAnimation.target == true` 的那一端（push=目标页，pop=列表页）的实时内容（每帧重测重排 + 录 GraphicsLayer）；`BoundsAnimation.transition` 是目标端 `AnimatedVisibilityScope.transition` 的**子过渡**。因此：(1) 形状跳变发生在 push/pop 的**第一帧**（两端 clip 不同时瞬间切换），不是过渡结束；(2) 给两端 clip 各挂一个 `transition.animateFloat(targetValueByState = { if (Visible) 本端值 else 对端值 })` 用同一条 bounds 弹簧 spec，形状即随 bounds 帧同步渐变——Morph（androidx.graphics.shapes，支持不同顶点数）可做 Cookie9Sided→圆角方形这类跨族形状渐变；(3) 列表端要加 `SharedContentState.isMatchFound` 门控，否则 tab 切换淡出时整个网格所有封面会集体变对端形状。
- 互操作 API 名：`RoundedPolygon.normalized()` 是**成员**（无需 import）；`android.graphics.Path → Compose Path` 是 `asComposePath()`（不是 toComposePath）；`Size.center` 是扩展需 `import androidx.compose.ui.geometry.center`；`Transition.animateFloat` 的 `transitionSpec`/`targetValueByState` 是 **@Composable lambda**（可直接读 CompositionLocal，如 `MaterialTheme.motionScheme.defaultSpatialSpec()`）。
- Rule: 共享元素想平滑变化 clip 形状（而非统一两端形状）时，用两端各自的 `AnimatedVisibilityScope.transition.animateFloat` + 与 `rememberSharedElementBoundsTransform()` 相同的 spec 驱动形状，列表端用 `isMatchFound` 门控；不要试图从内部 API 读过渡进度。

## 47. 显示层永远不要用"预解码的小尺寸 Bitmap"作数据源——直接传 URI/ByteArray 让 Coil 按显示尺寸解码
- 元数据编辑器封面（无内嵌封面时）走 `loadMediaStoreAlbumArt(context, albumId)` → `loadBitmapViaCoil(..., targetSizePx = 300)` 预解码出 **300px Bitmap**，再作为 `displayModel` 喂给 AsyncImage。编辑器封面容器是全宽方形（~340dp ≈ 900px @2.625 密度）→ AsyncImage 把 300px 位图直接放大 3x → 发虚。内嵌封面（ByteArray）路径不发虚，所以症状是"有部分会发虚"（无内嵌封面的那部分）。
- Rule: 任何 AsyncImage 的显示数据源都应是原始数据（URI / ByteArray / file），由 Coil 自行按显示尺寸（viewSizeResolver）解码；**预先降采样的 Bitmap 只能用于非显示用途**（Palette 取色 300px 够用），绝不可直接作为显示 model——小尺寸位图喂给大容器必然上采样。修复：fallback 改为同步构造 `ContentUris.withAppendedId(albumart, albumId)` 的 Uri 传给 AlbumArtSection（Coil 解码到显示尺寸，且与列表行同 URI 可复用内存缓存），300px Bitmap 仅保留给取色。

## 48. `RoundedPolygon(numVertices = N)` 生成的是顶点在轴向的正多边形——N=4 是菱形，不是轴对齐方形
- 实现编辑器稳态封面（Morph 终点圆角方形）时用 `RoundedPolygon(numVertices = 4, radius = 0.5f, rounding = ...)`，4 个顶点落在 0°/90°/180°/270°（右、上、左、下），即**旋转 45° 的方块**——显示成菱形而不是预期的圆角方形封面，用户直接看到形状回归。M3 的 `MaterialShapes.Square` 实际用 `RoundedPolygon.rectangle(width = 1f, height = 1f, rounding = cornerRound30)` 构造（顶点在四角）。
- Rule: 需要轴对齐矩形/方形多边形时，必须用 `RoundedPolygon.rectangle(width, height, rounding)`（companion 扩展，需 `import androidx.graphics.shapes.rectangle`）；`RoundedPolygon(numVertices, ...)` 只适用于中心对称的正多边形（圆、星、cookie 等），其顶点从 0°（正右）起等角分布。构造后 `normalized()` 归一化到 (0,0)-(1,1) 单位空间，与 M3 `MaterialShapes` 各多边形保持同坐标系才能参与 Morph 插值。

## 49. 多层 composable 参数链加参数时，中间层调用处与签名必须同步改；edit 匹配到"同名参数块"可能落在错误的函数
- 给 MetadataEditorScreen（A）→ MetadataEditorScaffoldContent（B）→ MetadataEditorSuccessContent（C）传 `coverUri`：只改了 A 的签名和 C 的调用处，漏了 B —— 编译报 `No parameter with name 'coverUri'`（B 的调用处）与 `Unresolved reference 'coverUri'`（C 的函数体，因为 C 没有该参数）。更迷惑的是 A 文件编译失败会在无关文件（NavHost）产生**级联的虚假错误**（`NavigationStateViewModel` Unresolved），先修根因错误再重新编译才能分辨。
- Rule: 给 A→B→C→D 链式 composable 加参数：从**最顶层调用处 → 每一层签名 → 最内层消费点**逐节点核对，缺一层就编译错；edit 的 oldText 只写重复参数块（`coverTag: String? = null, sharedElementKey: String? = null,`）会命中多个函数的第一个，必须带上**函数签名行**（`private fun X(` + 参数名）保证唯一；出现跨文件"无关"的 Unresolved 错误时，先找本文件真正的语法/签名错误修掉再全量重编译。

## 50. 列表端形状渐变不能用 scope 级 progress + `isMatchFound` 门控——pop 时匹配行会起点跳变，要用行级 Animatable（snapTo 修正起点 + spring 渐变）
- 列表行（源端）第一版用 `animatedVisibilityScope.transition.animateFloat` + `if (isMatchFound) morphShape(progress) else settledShape`：pop 时列表行重新组合（之前被 AnimatedContent dispose），match 形成**前**显示 settled 形状（Cookie/12dp），match 形成瞬间（1-2 帧后）`isMatchFound` 跳到 true → 形状变成 `progress≈0.9` 的中间形态（圆角方形/28dp）→ **从 settled 瞬间跳到对端形状，再渐变回来**——用户看到"准备形变时形状闪一下"。scope 级 progress 是所有行共享的（非匹配行会集体形变，必须 gate），而 gate 是离散的（false→true），与连续形状冲突。
- Rule: 列表端形状动画改用**行级 `Animatable`**：初始 = settled 值（0f/12dp）；`LaunchedEffect(isMatchFound) { if (matching) { anim.snapTo(对端值); anim.animateTo(settled值, bounds同款spring) } }`——match 形成瞬间 `snapTo` 对端形状（此刻匹配行仍被目标页盖住、不可见），再 spring 渐变回 settled，overlay 首帧即连续无跳变。非匹配行 `Animatable` 停在 settled 值，天然不形变（无需 gate）。push 方向目标端保持 `transition.animateFloat`（不 gate、首帧 Initial 值 = 源端形状，天然连续）。

## 47. AppCompat 的"原地换语言"路径（configChanges）不会驱动 Compose 重组——必须叠加组合级 `LocalResources` 覆盖
- 语言切换原实现 = `AppCompatDelegate.setApplicationLocales()` + 手动 `activity?.recreate()`：AppCompat 1.7.1 的 setApplicationLocales 本身就会对所有 Activity 调 `ActivityCompat.recreate`（反编译字节码确认），加上手动 recreate = 双重重建 → 用户感知"完全重载应用"（导航重置 + 扫描重触发）。反编译 appcompat-1.7.1 `AppCompatDelegateImpl.updateAppConfiguration`：只要 Manifest 声明 `android:configChanges="locale|layoutDirection"`，AppCompat 走官方"原地更新"路径——`getActivityHandlesConfigChangesFlags` 检查到 Activity 自行处理变更标志后，直接 `Resources.updateConfiguration(原地)` + `updateActivityConfiguration → Activity.onConfigurationChanged`，**不 recreate**。因此官方无重载方案 = 保留 `setApplicationLocales`（API 33+ 委托 `LocaleManager.setApplicationLocales`，与系统"应用语言"设置同步）+ Manifest 加 configChanges + 删手动 recreate。
- 但 Composer 有个缺口：`stringResource`/`colorResource`/`painterResource`/`stringArrayResource` 全部只消费 `LocalResources`（`staticCompositionLocalOf { LocalContext.current.resources }`，反编译 compose-ui 1.11.4 确认），而 AppCompat 原地更新的是**同一个 Resources 对象的内部 config**——提供值引用没变 → 纯字符串组件不会重组 → 文案卡在旧语言。Rule: 用 AppCompat 原地路径（configChanges）做 Compose 应用的语言切换时，必须在根部 `CompositionLocalProvider(LocalResources provides localizedResources)`，按语言 tag 用 `context.createConfigurationContext(Configuration(...).apply { setLocales(LocaleList.forLanguageTags(tag)) }).resources` 提供新 Resources（tag=null 跟随系统时提供 activity 自己的 resources——对象身份变化本身就会触发重组）；只覆盖 `LocalResources`、不动 `LocalContext`（保持 activity theme，避免 createConfigurationContext 无 theme 的坑）。配套：SettingsScreen 里的 `activity?.recreate()` 必须删除，否则前功尽弃。

## 48. 语言切换"首次重载、后续不重载"：系统首次应用 per-app locale 会强制 relaunch Activity——导航状态必须扛得住重建
- 上一条的 configChanges 方案上线后出现新症状：**第一次**切语言仍重载且回到首页，**后续**切换不重载。根因分两层：(1) 首次重载来自**系统**而非 AppCompat——API 33+ `AppCompatDelegate.setApplicationLocales` 委托 `LocaleManager.setApplicationLocales`，系统**首次**为一个应用应用 per-app locale 时强制 relaunch Activity（后续变更才走尊重 `configChanges` 的原地配置更新；AppCompat 自身路径已用字节码确认不重建）；(2) 项目自定义的 `rememberTopLevelBackStack` 用的是**普通 `remember`**（`TopLevelNavigation.kt`：`return remember { TopLevelBackStack(startRoute) }`），Activity 一旦重建，顶层 tab 选择 + 各 tab 返回栈全部清空 → 回落到起始页 `FileBrowser`（首页）。system relaunch 无法阻止，所以修复只能让导航状态跨重建存活。
- Rule: Navigation3 的顶层返回栈（含多 tab 各自栈）绝不能用普通 `remember` 持有——Activity 重建（旋转、系统 per-app locale 首次应用、深色模式切换等任何 config 触发）即丢导航位置。要么提升到 activity 级 ViewModel（`@HiltViewModel` 持有实例，最简单、零序列化风险、官方 Navigation3 模式），要么用 `rememberSaveable` + `NavKeySerializer`（navigation3-runtime 自带，`Class.forName` 反序列化，官方 multiple-backstacks recipe 的做法，但注意 R8/类重命名风险）。本会话选 ViewModel：重建后 `hiltViewModel()` 返回同一实例，用户停留在原屏幕，配合上一节的 `LocalResources` 覆盖即时换语言。
- 另：会话中 `compileGithubDebugKotlin` 报 `MetadataEditorScreen.kt` 的 `coverUri` 错误，但源码明明已透传完整——是 Kotlin 增量编译缓存持有过期 ABI（上一会话未提交改动的半成品），`--rerun-tasks` 全量重编即通过。这是 lesson #40 的镜像：不仅"UP-TO-DATE 会藏错"，**部分重编译还可能引用过期 ABI 报假错**；先 `--rerun-tasks` 或 clean 排除缓存，再判断是否为真实断点。

## 49. Enter/Exit 过渡对：Exit 函数的 reduced-motion 早退必须用 `ExitTransition.None`，不是 `EnterTransition.None`
- 重构 Motion.kt 过渡词汇表时写了 5 个 `: ExitTransition` 函数（predictiveSlideExit/fadeExit/searchOverlayExit/logDetailExit/logListExit），其 reduced-motion 早退误写成 `return EnterTransition.None`——编译器逐行报 "Return type mismatch: expected 'ExitTransition', actual 'EnterTransition'"。compose-animation 1.11 里 `EnterTransition` 与 `ExitTransition` 是**两个独立的抽象类**（各有自己的 `None` companion），不是同一类型的 typealias，不能互换；旧代码里 Enter/Exit 函数分别用各自 `.None` 是正确的。
- Rule: 成对编写 Enter/Exit 过渡（尤其含 reduced-motion 早退 + remember 缓存的标准模板）时，两个函数的 `return XxxTransition.None` 必须与返回类型匹配；写完 `grep -n "return EnterTransition.None"` 再人工核对是否落在 `: ExitTransition` 函数内（编译器报错列号指向该行，一次全查完再编译，不要逐行猜）。

## 50. @Composable 过渡 getter 不能在非组合 lambda 里调用——transitionSpec/metadata/predictive 都要先在外层预构建
- LogViewerScreen 的 `AnimatedContent(transitionSpec = { ... })` 里直接调 `ExpressiveAnimations.logDetailEnter()`（@Composable），编译报 "@Composable invocations can only happen from the context of a @Composable function"——`transitionSpec` lambda 不是组合上下文。同一类陷阱也出现在 Navigation3 的 `metadata` lambda（`entry<X>(metadata = { key -> ... })` 非组合）和 predictive-back 的 `(swipeEdge) -> ContentTransform` lambda：都不能在里面调 @Composable getter。
- Rule: 任何在**非组合 lambda**（AnimatedContent.transitionSpec、NavEntry metadata、predictive transform）里需要的过渡，必须提升到组合体预构建成 val 再捕获；方向依赖 predictive 的在组合体把两个方向的 ContentTransform 都预构建好，lambda 里只做选择。教训：非组合 lambda 里出现 @Composable 调用是结构性错误，不是修 lambda 内部能解决的。

## 51. adaptive-navigation3 的 pane 角色 metadata 键是按策略区分的——用错策略的 helper 会静默失效
- `supportingPaneExtraMetadata` 一直调 `ListDetailSceneStrategy.extraPane(sceneKey)`，但 NavHost 注册的 scene strategy 是 `rememberSupportingPaneSceneStrategy`。两个策略读**不同的 metadata key**（ListDetail 写 `ListDetailRoleKey`="...ListDetailPaneScaffoldRole"，SupportingPane 读 `SupportingPaneRoleKey`="...SupportingPaneScaffoldRole"），`getPaneMetadata(entries.last())` 恒为 null → calculateScene 返回 null → 落回 SinglePaneSceneStrategy：Online* 屏从未真正进入 supporting-pane 场景，注释声称的"与 MetadataEditor 配对"从未生效（且 MetadataEditor 也缺 `mainPane` metadata，即使 key 对了单 entry 场景 paneCount==1 仍不激活）。
- Rule: 用 adaptive-navigation3 的 ListDetail/SupportingPane 场景时，entry 的 pane 角色 metadata 必须来自**与 sceneStrategies 注册的同一个策略**的 companion（`XxxSceneStrategy.listPane/detailPane/extraPane`），否则静默 no-op；要真正激活双 pane 布局还需给宿主 entry 加 `mainPane/supportingPane` metadata——两者缺一不可，检查时 grep 两处。

## 52. 泛型类型参数只出现在"带默认值的参数"里时无法推断——`fun <T> Row(options: List<X<T>> = emptyList(), selectedValue: T? = null, ...)` 声明能编译，但依赖默认值的调用点全部报 "Cannot infer type for type parameter 'T'"
- 设置行统一组件第一版把开关/按钮/下拉全塞进一个泛型函数：`options/selectedValue/onSelected` 都给了默认值，期望"不传就推断 T=Nothing"。实际 Kotlin **默认参数值不参与类型推断**——开关/信息/可点击行的调用点（只传 `checked` 或 `infoValue` 或 `onClick`，不传任何 T 相关实参）全部报 "Cannot infer type for type parameter 'T'. Specify it explicitly."，且错误出现在每个调用点而非声明处，像"调用方错了"其实根因在 API 设计。
- Rule: 一个函数里泛型 T 只被默认参数引用时，拆成**两个公共重载 + 一个私有泛型实现**：非泛型重载（开关/信息/点击，无 options 参数）内部以显式类型实参调实现（`SettingsRowImpl<Any?>(...)`）；泛型重载（分段按钮/下拉）把 `options/selectedValue/onSelected` 设为**必填**（无默认值），T 由实参推断。两个重载参数集不同（非泛型无 options 参数），重载解析天然不歧义；JVM 签名（10 vs 12 参）不冲突。这是"可选参数风格 API + 泛型"的标准解法。

## 53. `when` 分支值里的花括号体是**块**（Unit）不是 lambda——与函数类型分支混用时 LUB 变 Any，且显式类型标注也救不回来，必须加括号
- 计算行点击回调时写 `val f: () -> Unit = when { onClick != null -> onClick; switchMode -> { doIt() }; else -> {} }`，编译报 "Initializer type mismatch: expected '() -> Unit', actual 'Any'"。分支 1 是 `() -> Unit`，分支 2/3 的 `-> { ... }` 被解析成**块**（Unit）——即便 `val` 已带显式类型 `: () -> Unit`，期望类型也没有把 `when` 分支里的花括号体转成 lambda，LUB(Unit, Unit, `() -> Unit`) = `Any`。
- Rule: 在 `when` 表达式里需要**lambda 字面量作分支值**时，必须写成 `({ ... })` / `({})`（括号强制表达式语义、消除与块的歧义）；不要依赖期望类型传播。同一陷阱的三种形态：`when` 分支值、`if/else` 分支值（这个会传播，when 不会）、以及任何"块/表达式歧义"上下文。写完直接编译验证，别肉眼判断。

## 54. M3 的 `ExposedDropdownMenu` 是 `ExposedDropdownMenuBoxScope` 的**成员**，不是顶层符号——`import androidx.compose.material3.ExposedDropdownMenu` 报 Unresolved reference
- 统一下拉控件里调 `ExposedDropdownMenu(...)` 前想当然加了 import，编译报 `Unresolved reference 'ExposedDropdownMenu'`（错误列号落在 import 行）。同文件里 `SortDropdownMenu.kt` 一直无此 import 就能调用——因为它总是在 `ExposedDropdownMenuBox { }` 的内容 lambda（BoxScope 接收者）里调用，解析到 scope 成员。这是 lesson #39（scope 扩展遮蔽顶层函数）的反面：**scope 成员不能 import**。
- Rule: 调 M3 的 ExposedDropdownMenuBox 系 API（`ExposedDropdownMenu`、`menuAnchor`、`TrailingIcon` 等）前先查它是否是 `ExposedDropdownMenuBoxScope` 成员——是则**不要加 import**，只能在 box 的 content lambda 内调用；加 import 前若编译器报"符号只在接收者里可用"，先删 import 再放回 scope 内。grep 同仓库已有用法（如 SortDropdownMenu.kt）可快速确认。

## 52. 全屏覆盖层要拦截"下层内容"时，必须在覆盖层根部用 MAIN pass 消费；"包住要禁用内容"时才用 Initial pass
- `InlineLibrarySearchOverlay`（4 个库屏幕共用）根是普通 `Surface(fillMaxSize)`——Surface 不是 hit-test 目标，覆盖层空区域（结果列表下方、搜索栏周围）的点击/滑动会**穿透到下层库列表**（在搜索打开时滚动背后的列表）。修复：在覆盖层根部 `pointerInput` 里 `awaitPointerEvent(PointerEventPass.Main)` 消费。为什么是 Main 而不是 Initial：compose 的 pointer 分发按 hit path（最上层优先）逐子树处理，节点的 Initial 先于其子树的 Main——覆盖层根是搜索 UI（TextField/结果项）的**父节点**，若在根的 Initial 消费会先于子节点的 Main，把搜索输入/结果点击全部吞掉；在根的 **Main** 消费则子节点子树已处理完（搜索 UI 正常交互），只剩覆盖层之下的库列表看到 consumed。
- 对照：`transitionInputBlocker`（NavHost）包住的是**要禁用的**退出页内容（Box(blocker){ 退出内容 }，blocker 是父节点），必须用 Initial 消费——Main 消费会晚于退出内容自己的 Main（其可点击节点已处理完，穿透进退出页）。Rule: 拦截层是"叠在自己交互内容之上、要挡住下面别的东西"→ Main 消费；拦截层是"包住要禁用的内容"→ Initial 消费。两者相反，混用会要么吞掉上层交互、要么放行下层。

## 53. edit 工具 oldText 结尾多一个换行：会把下一行拼进上一行
- 给 InlineLibrarySearchOverlay 加 import 时，oldText 以 `...ExpressiveAnimations\n`（含结尾换行）结尾而 newText 没有该换行——匹配命中后删掉了 import 与下一行之间的换行，`import ...ExpressiveAnimations` 与 `import androidx.compose.foundation.layout.Arrangement` 被拼成一行 `import ...ExpressiveAnimationsimport ...Arrangement`，编译报 "Unresolved reference 'ExpressiveAnimationsimport'"。这是 lesson #38/#41 的又一个变体：edit 是精确文本替换，oldText 里被匹配到但 newText 未复现的**任何字符（含换行）都会被删掉**。Rule: oldText 结尾不要带与上下文无关的尾部换行；若必须含换行，newText 必须原样保留它。改完 import 区后先 Read 复核再编译。

## 49. 可空选项值的下拉（如语言"跟随系统"=tag null）：`selectionMode` 的 `selectedValue != null` 守卫会让下拉整个消失
- `SettingsRowImpl` 的 `selectionMode = options.isNotEmpty() && selectedValue != null && onSelected != null` 假设"有选择才有下拉"。语言行把"跟随系统"建模为 `languageTag = null`（`SegmentedOption(value: String?)`），选中它后 `selectedValue = null` → selectionMode=false → 落入普通文本行，**下拉箭头和菜单不渲染**：用户选完"跟随系统"就再也打不开下拉（全新安装默认跟随系统时甚至从一开始就没有下拉，语言功能完全不可用）。
- 修复：(1) `selectionMode` 改为 `options.isNotEmpty() && onSelected != null && (asDropdown || selectedValue != null)` —— 只有按钮组（非下拉）要求真实选择；下拉模式允许 null 选中值（"跟随系统"合法）。按钮组分支补 `&& selectedValue != null` 显式守卫以满足智能转换。(2) `SettingsDropdownTrailing` 的 `selectedValue` 参数改为 `T?` —— 对 T=String? 的实例化，`selectedValue: T` 本就折叠为可空，null==null 匹配"跟随系统"项、菜单勾选也正确。规则：任何"选项值含 null 语义"（跟随系统/自动/无）的下拉，组件的模式判定必须区分下拉与按钮组，不能一刀切要求非空选中值；可空类型实参（`T?` 传给 `T`）在泛型定义处编译不过，需把参数本身声明为 `T?`。
- 另记：本会话两次遇到工作副本被外部并发修改（`InlineLibrarySearchOverlay.kt` 的 import 合并坏行、`MetadataEditorScreen.kt` 的 coverUri 假错）——编译报错先 `git diff` 该文件确认是否外部改动/缓存假错（lesson #40/#48 同族），不要盲目修复或回退他人的在途工作。

## 54. 过渡期触摸拦截必须"按事件实时读 EnterExitState"，不能只依赖安装时的重组快照
- 用户报告"过渡期间点到了退出页面的元素"。`transitionInputBlocker` 原实现把 `val exiting = transition.targetState != Visible` 读在组合期、pointerInput 安装后无条件 `consume()` 所有事件——两个隐患：(1) 安装依赖 `exiting` 的重组触发，一旦退出内容的 EnterExitState 重组晚于首帧（或未按预期触发），整个过渡期退出页裸奔，点哪都能点穿；(2) pointerInput 已安装但状态回退（predictive back 取消）时仍无条件消费。
- Rule: 拦截类 pointerInput 的决策必须做成**事件循环内的实时快照读取**——把 `Transition<EnterExitState>` 对象在组合期捕获（`val transition = LocalNavAnimatedContentScope.current.transition`），在 `awaitPointerEventScope { while(true) { val e = awaitPointerEvent(Initial); if (transition.targetState != Visible) e.changes.forEach { it.consume() } } }` 里逐事件判断。快照读不受组合上下文限制、永远返回当前值：退出瞬间生效（零重组延迟）、取消返回时立即放行。安装条件仍保持"仅 exiting 时安装"——settled 根上不能有闲置 pointerInput（会让 ComposeView 把所有边缘触摸报告为已处理，压制系统第一次 predictive-back 手势，见 0e420fc2 的教训）。

## 55. 可复用的 @Composable helper 必须是顶层函数；放进 object 后调用方无法用普通 import 解引用
- 统一三处展开区段的 chevron 旋转时，把 `rememberChevronRotation` 定义进了 `object ExpressiveAnimations`（因为它与其他过渡函数挨着），但三个调用方按顶层函数写 `import com.voxly.presentation.theme.rememberChevronRotation` 再裸调用——编译报 3 个文件的 `Unresolved reference 'rememberChevronRotation'`。object 成员只能 `ExpressiveAnimations.rememberChevronRotation(...)` 限定调用；普通 import 只能解引用**顶层函数**（`import` 一个 object 成员需要完整限定路径 `import com.voxly.presentation.theme.ExpressiveAnimations.rememberChevronRotation`，且调用处仍不裸用）。同批另一个错：两个新 ExitTransition 函数里 reduced-motion 早退写成 `return EnterTransition.None`（lesson #49 的同一个陷阱，写完没 grep 复查）。
- Rule: 一个 helper 若期望"import 后裸调用"，就定义为**包级顶层函数**（Motion.kt 里 `rememberPaneBoundsAnimationSpec`/`scaleOnPress` 就是这个模式）；定义在 object 里则所有调用点必须限定 `Object.member`。新增成对的 Enter/Exit 函数后，用 lesson #49 的方法 grep `return EnterTransition.None` 核对是否落在 `: ExitTransition` 函数内再编译。另记：工作副本的 TEMP-DEBUG 残留经 `git diff` 确认 100% 是调试改动时，`git checkout HEAD -- file` 是最干净的收尾，随后重放真正需要的修复（本会话重放了 lesson #54 的逐事件读），比手动删改安全。

## 56. Styles API 扩展的坑：`ComposeFoundationFlags` 是 `ExperimentalFoundationApi` 门控 + 需要 proguard `-assumevalues`；styleable 视觉在 M3 组件外层不可见
- 启用 Styles 继承（`ComposeFoundationFlags.isInheritedTextStyleEnabled = true`，让 styleable 父级的 `contentColor`/`textStyle` 下传给子 Text）时，编译报 "This foundation API is experimental"——这个 flag 是 `@ExperimentalFoundationApi` 门控，不是 link-buffer flag 的 `ExperimentalComposeApi`；javap 看 class 只有 `@JvmField` 运行时注解，门控藏在 Kotlin metadata 里。且它与 link-buffer flag 是**同一类 R8 编译期求值风险**：release 下 R8 会把字段写折叠掉，继承静默失效（SourceTag 的标签文字回落默认 typography/color，debug 正常 release 异常）。必须加 `-assumevalues class androidx.compose.foundation.ComposeFoundationFlags { boolean isInheritedTextStyleEnabled return true; }`（app/proguard-rules.pro 紧挨 ComposeRuntimeFlags 那条），R8 任务跑通后 grep 无 "rule not used" 警告确认被消费。
- 另一个结构性约束：`Modifier.styleable` 加在 **M3 组件**（SegmentedListItem/Card/Surface）的 modifier 链外层时，styleable 的 `background`/`shape`/`border` 画在 M3 内部自绘的 Surface 背景**之下**——视觉上完全不可见（现有 `settingsRowStyle` 只放 `disabled { alpha }` 正是因为 alpha 是 graphicsLayer 级属性，作用于整个节点）。只有**自有布局容器**（Box/Column/Row/Text）上的 styleable 视觉完全可见。迁移路径分两叉：自有容器直接把 `Modifier.background/shape/padding` 换成 styleable + Style；M3 包装组件要么只放 alpha/scale/externalPadding，要么把 M3 的 containerColor 置透明并全接管视觉。TrackListItem 的 `Card(shape=0.dp)` → clickable Row + styleable 就是这个模式的参考实现。
- 附：`StyleScope` 继承链 `LayerStyleScope → ClipScope`，所以 `clip()`/`dropShadow(Shadow...)` 可直接在 Style 块内调用（默认参数 `clip()` = clip(true)）；内置 `selected {}` 状态块配合 `rememberUpdatedStyleState(interactionSource) { it.isSelected = selected }` 即可把 `if (selected)` 组合期条件背景改成 layout/draw 阶段免重组的 Style 状态（FloatingNavBarItem 迁移示范）。

## 57. Style 块里复用 motion 词表：`LocalMaterialTheme.currentValue.motionScheme`（`LocalMotionScheme` 已废弃）；Styles 的 `animate` 自身不处理 reduced-motion
- 迁移 `scaleOnPress`（composed + collectIsPressedAsState + animateFloatAsState，5 处调用）到 `Style { pressed { animate(spec = voxlyMotion.fastSpatialSpec()) { scale(0.96f) } } }` 时，需要 Style 块内（非组合上下文）拿到 `MotionScheme`。查 javap：`MaterialTheme.LocalMotionScheme` 带 `@Deprecated`（message: "Use [LocalMaterialTheme.current.motionScheme] instead"），`MaterialTheme.Values.getMotionScheme()` 与 `MotionScheme.fastSpatialSpec()` 都是**非组合普通方法**——所以 `MaterialTheme.LocalMaterialTheme.currentValue.motionScheme` 与现有 `materialColorScheme` 桥完全同构，Style 块内可读。编译通过即确认（当前 `voxlyMotion` 桥已加到 ComponentStyles.kt）。
- reduced-motion 的关键发现：**foundation style 包对 `ReducedMotion` 零引用**（对全部 style 类 javap grep 确认）——Styles 的 `animate {}` 没有内置 reduced-motion 处理。本应用恰好靠 Theme.kt 的机制兜底：reduced-motion 时把整个 `MaterialTheme(motionScheme = InstantMotionScheme)` 换掉，所以 Style 里 `animate(spec = voxlyMotion.fastSpatialSpec())` 拿到的 spec 是 tween(0)，动画自动塌缩为单帧——与应用"所有动画塌缩为单帧"的策略一致。注意与旧 `scaleOnPress` 的行为差异：旧的 reduced-motion 下**完全不缩放**（`if (LocalReducedMotion.current) this`），Styles 版是**瞬时缩放**（单帧到 0.96）——按应用策略这算可接受，但迁移前要意识到这不是逐位等价。
- 另一行为差异：`scaleOnPress` 的 `pressedScale` 参数（目录卡 0.97 vs 默认 0.96）合并到共享 Style 后统一为 0.96；若要保留差异，用 `VoxlyStyles.pressFeedbackStyle then Style { pressed { scale(0.97f) } }` 覆盖（last-write-wins），但 state 块合并语义未验证，默认建议统一。
- 附：M3 Card 上 styleable 的 `pressed { scale }` **有效**（scale 是 graphicsLayer 级属性，作用于整个节点）——Lesson #56"styleable 视觉在 M3 外层不可见"只针对 background/shape/border 这类画在 M3 自绘表面之下的属性，scale/alpha/translation 不受影响。`scaleOnPress` 已从 Motion.kt 删除（5 处调用点全部改为 styleable + pressFeedbackStyle）。

## 58. 自定义 StyleStateKey 的纯状态用法（无 interaction source）+ 多状态共存于一个 Style + M3 elevation→dropShadow 映射
- SourceSettingsScreen 拖拽卡迁移：`isDragging`/`allDisabled` 两个状态驱动的视觉（scale 1.02、elevation 8dp、zIndex 1、alpha 0.55）从组合期条件 + `animateFloatAsState`/`animateDpAsState` 移到 `VoxlyStyles.sourceCardStyle`。关键点：(1) 拖拽是**纯状态**（不是 interaction 驱动）——用 `remember { MutableStyleState(null) }` + 组合体里直接写 `styleState.dragged = isDragging`（官方 MediaPlayer 例子的写法），不是 `rememberUpdatedStyleState(interactionSource)`（那是 interaction 驱动的 pressed/hovered/selected）；(2) 一个 Style 可同时挂多个状态块：`dragged { ... }`（自定义）+ `disabled { alpha(0.55f) }`（内置，靠 `styleState.isEnabled = !allDisabled`）；(3) 拖拽的 **offset 位移**必须留 modifier（连续手势数据），Style 只收状态驱动的离散视觉（scale/zIndex 是离散的）；(4) zIndex 是 StyleScope 成员（LayerStyleScope→ZIndexScope），`alpha` 是 AlphaScope 成员，都无需 import，而 `scale`/`state`/`pressed` 是顶层扩展需要 import——同一 Style 块里"有的成员有的扩展"是常态（同 Lesson #43 的教训）。
- M3 Card `elevation`（平台 elevation 阴影）→ Style `dropShadow(Shadow(offset=4dp, radius=8dp, alpha=.25))` 是**近似映射**：平台阴影是 ambient+spot 双层、按 API 高度计算，Style dropShadow 是单层油漆阴影，视觉有差异且无法单元验证——实现时保留参数可调（radius/offset/alpha），并显式 `CardDefaults.cardElevation(defaultElevation = 0.dp)` 压掉 M3 Card 的默认 1.dp 阴影，否则 idle 卡片会出现淡淡的默认阴影（回归）。若目检不通过，回退方案是保留 M3 elevation 参数、只把 scale/zIndex 移入 Style。
- 又犯 Lesson #12：删 import 时把 `androidx.compose.ui.draw.clip` 删了，但 `RankBadge` 还在用 `.clip(CircleShape)` → "Unresolved reference 'clip'"。每次删 import 前必须 grep 全文件剩余使用（本文件 4 个 import 一起删，只有 clip 有残留使用，其余 3 个真死）。

## 59. `contentColor`/`textStyle` 继承只适用于"容器内全部文本同色"或"子级显式覆盖"——不能一刀切删三元组
- #7 尝试用继承 flag 消除全项目 49 处 `bodySmall + onSurfaceVariant` 重复三元组，结论：**继承无法区分同一容器内不同样式的文本**。优先级是"直接参数 > 继承"，所以父容器 styleable 设 `contentColor`/`textStyle` 后，容器里所有没显式设置 color/style 的 Text 都会继承——标题（onSurface）+ 副标题（onSurfaceVariant）混排的容器不能父级设一个色（标题会被染成 onSurfaceVariant）。**TitleSubtitleContent（title bodyLarge + subtitle bodySmall/onSurfaceVariant）就是反面案例，不能迁移。**
- 唯一安全的形态：**专用 info 块**（Column 里全是次级文本，或一个子级显式覆盖）。已落地的 canary：`AudioFileStandardRow`/`AudioFileStandardRowCompact` 的 supportingContent Column → `Modifier.styleable(null, VoxlyStyles.supportingTextStyle)`（`textStyle(bodySmall) + contentColor(onSurfaceVariant)`），artistAlbum/displayText 删掉显式三元组靠继承，fileInfo 保留显式 `labelSmall + outline`（直接参数赢过继承）、时长 pill 靠 Surface 自带 contentColor 覆盖（Surface 是更近的 provider，胜过 styleable 祖先）。`styleable` 无 lambda 变体（docs 超前 rc01，实际只有 (state, style) / vararg / (state) 三个重载）。
- 机制确认（javap）：`StyleOuterNode implements TextStyleProviderNode + TraversableNode`——子树 Text 靠树遍历从最近 provider 继承，`isInheritedTextStyleEnabled` flag 门控。但**运行时渲染仍需真机/模拟器验证**——SourceTag（上一轮）+ 这两个行是同一机制的 canary，若设备上它们渲染正确（labelSmall 风格、onSurfaceVariant 色），#7 才可放心铺开到其余 info 块；否则 Text 会回落默认 bodyLarge/默认色，需回退为显式参数。rollout 前先跑一次设备验证，不要无验证铺 20 个文件。

## 60. GradientColors tokens 是零生产消费的死配置——#9 桥只能交付"能力"不能交付"迁移"
- 实现 `StyleScope.voxlyGradientColors`（桥）+ `StyleScope.gradientBackground(role: GradientColor)`（Brush 能力）时先审计了消费点：`LocalGradientColors` 全项目只有 Theme.kt（提供）和 ThemePreviews.kt（读取）两个引用，**没有任何组件用 tokens 渲染**；现有 9 处 `Brush.*` 渐变全是功能性渐变（AlbumCard/AlbumDetail 的 scrim 暗色遮罩、SkeletonLoaders 的 shimmer、lyricsposter 海报卡自定义色）——都不是 token 渐变，没有 parity-safe 的接入点。强行把某个 flat `surfaceVariant` 背景换成 SURFACE token 渐变会**改变视觉**（token 渐变色 ≠ 原 flat 色）。
- Rule: 给"桥/能力"类基础设施做交付时，先 grep 该 CompositionLocal 的全部引用——若是零生产消费，交付边界只能是"桥 + 文档说明能力就绪 + 注明 tokens 当前无消费点（未来设计接入或考虑删除）"，不要为了"有迁移成果"而强接一个会改变视觉的消费点。能力先行、消费待命。
- 另记：编译报 `CoverShapeMorph.kt` 的 `Unresolved reference 'Transition'` 等 9 个错误——该文件被并发会话中途重构（改用 OverlayClip 方案，工作副本状态与上次 status 快照不同）。**先 git diff 确认错误文件的归属（lesson #40/#48/#54 同族）再决定是否处理**；我的 ComponentStyles 改动不在错误列表里（编译器逐符号报错，若我的文件有问题会列出），等对方修复后全量编译通过即证明我的改动无误。

## 60. `OverlayClip`（sharedElement 的 `clipInOverlayDuringTransition`）是过渡期 clip 形状渐变的原生正解——AGENTS.md 旧条目"用户代码不可构造"是错的
- 元数据编辑器 pop 时封面"圆角方形瞬变 Cookie9Sided"。根因：列表行 pop 重入后行级 `Animatable(settled值=0f)` 起步，而 `isMatchFound` 到 measure/layout pass（子组合）才置 true（Compose 源码 SharedTransitionScope.kt:877 注释明确）——组合期读取首帧必然 false，过渡首帧以 Cookie 画在编辑器全尺寸 bounds 上（瞬变）；随后 `LaunchedEffect` 里 `snapTo(对端值)` 又跳回一次。行级 Animatable + isMatchFound 门控（旧 lesson #50）只对 **push** 成立（行是源端、被盖住、不可见）；**pop 时行就是 target、可见**，1-2 帧延迟直接暴露成首帧跳变。
- 正解（已落地）：compose-animation 的 `OverlayClip`（`SharedTransitionScope` 内 **public interface + public 工厂 `OverlayClip(clipShape)`**，可随意实现）。`SharedContentNode.draw()` 每帧调 `overlayClip.getClipPath(state, currentBounds, ...)`，`drawInOverlay` 用返回的 Path 裁剪录制的图层（SharedContentNode.kt:438 / SharedElementEntry.kt:86）——框架级、逐帧、且 overlay 只存在于真实共享过渡中 → **零门控**（tab 切换/冷启动无 overlay，不集体形变，lesson #46 的担忧按构造消失）、首帧构造性正确（`transition.animateFloat` 初值 = `targetValueByState(currentState)` = 对端形状）、predictive-back 取消自动跟随反向。
- 关键约束：本地稳态 `Modifier.clip(settledShape)` 必须放 `sharedElement` **外层**（modifier 链在其之前）——内层 clip 会被录制进 overlay，与 OverlayClip 的 morph **求交削形**；同理共享过渡时内层 AsyncImage/AlbumArtImage 的 `clipShape` 传 null（外层 clip 兜底本地渲染）。
- 零分配：`Morph.toPath(progress, path)` 原地重写同一 Path（Shapes.android.kt:53 `path.rewind()`）；`android.graphics.Path.asComposePath()` 是共享实例的包装，remember 一次即可。路径需 offset 到 overlay 坐标系（含 `bounds.topLeft`）。
- 两个小坑：`Transition<S>` 类型在 `androidx.compose.animation.core`（不是 `.animation` 包）；`with(density) { progress.dp.toPx() }` 需 `import androidx.compose.ui.unit.dp`。
- Rule: 需要"共享元素过渡中 clip 形状随进度渐变"时用 `sharedElement(..., clipInOverlayDuringTransition = OverlayClip)`（sharedBounds 同参）——不要组合期 Shape + Animatable 追赶 isMatchFound，更不要 drawWithContent 手工裁剪；本地 settled clip 一律放 sharedElement 外层。

## 61. 编译失败修复后重编报 `Expected compiler error, but got exitCode=OK`——增量 daemon 状态污染的假失败
- 一次失败编译（unresolved import）后立即重编，报 "Expected compiler error, but got exitCode=OK"（incremental runner 期待失败但编译器 exitCode=OK，状态不一致），堆栈指向 `IncrementalCompilerRunner.doCompile`。`--rerun-tasks` 全量重编即通过，代码本身无问题。这是 lesson #40/#48 的第三种形态（前两种：UP-TO-DATE 藏错、部分重编引用过期 ABI）。
- Rule: 编译失败修复后再编出现该异常时，先 `--rerun-tasks` 或 clean 排除增量缓存，不要怀疑代码；grep 到真实 `e:` 才算数。

## 62. 预测性返回手势的"接管接缝"：共享过渡目标端内容必须与源端像素级一致——用 Painter 桥
- 侧边返回手势时，编辑器 pop 的封面在形状变换前"闪一下"。根因（三层）：(1) 共享元素 match 一配置（measure/layout pass），源端（编辑器封面）因 `renderOnlyWhenVisible=true` 立即停画（SharedElementEntry.shouldRenderInPlace 翻 false），overlay 同一帧接管渲染**目标端**（列表行）；(2) 但列表行是 pop 时才重新组合的——`AlbumArtImage` 的 URI 重新解析（CoverUriProvider suspend + IO 调度）→ Coil 异步分发，overlay 首帧画的是行的**占位层**；(3) 行封面按 72dp 解码，被 overlay 拉到编辑器 ~340dp bounds 上**上采样发虚**，且行侧 URI（albumId 解析）与编辑器快速通道 URI（albumId=null）可能不同→图"变了"。按钮返回时整个过渡全速跑完，这 1-2 帧接缝混在运动中不可见；**预测性返回的 progress 由手指控制，手势刚开始手指几乎不动，接缝变成静止可辨的闪烁**——手势会放大过渡首帧的任何不连续。
- 正解（已落地）：**CoverTransitionBridge**——编辑器 AsyncImage `onSuccess` 把 `State.Success.painter`（Coil 3 该回调参数就是 `AsyncImagePainter.State.Success`，直接有 `.painter`）按 filePath 发布到 `mutableStateMapOf`；列表行在封面 Box 里同步读回并 `Image(painter, fillMaxSize, Crop)` 叠在最上层。pop 时 overlay 首帧就是编辑器那**同一张 Painter**（像素级一致、原生解码尺寸、零异步、零 URI 对齐），占位层/发虚/图变全部按构造消失；编辑器销毁时 `DisposableEffect.onDispose` 清理。不依赖 URI 确定性、Coil 缓存键对齐或解码尺寸常量——"编辑器显示什么，行就接过什么"。
- 两个 API 坑：Coil 3 `AsyncImage.onSuccess` 参数是 `AsyncImagePainter.State.Success`（有 `painter: Painter`），不是 `SuccessResult`——后者只有 `image: Image`，需 `coil3.compose.asPainter(context)` 转换（BitmapImage→BitmapPainter、DrawableImage→DrawablePainter）；`animateColorAsState` 在 `androidx.compose.animation` 包（SingleValueAnimation.kt），不在 `.core`。
- Rule: 任何共享元素过渡的**接管瞬间**（源端停画 ↔ overlay 首帧），目标端内容必须与源端视觉一致（同一 Painter/URI/解码尺寸/无占位层），否则在手势驱动的慢速过渡里必然闪；Painter 桥是比"对齐 URI + 解码尺寸"更简单、更不可能漏场景的方案。

## 63. 他人并发未提交改动的级联编译错误：先 `git diff` 定性，机械错误可修、设计重构不替人决定
- 本会话编译暴露的两个非本文件错误：(1) Motion.kt `searchScrimExit`/`searchPanelExit`（`: ExitTransition` 函数）early-return 写成 `EnterTransition.None`——lesson #49 的同款陷阱，另一会话的未提交重构遗留；(2) InlineLibrarySearchOverlay.kt 的 `animateColorAsState` import 包名错（`.animation.core` 实为 `.animation`）且 `searchOverlayEnter/Exit` 调用点未跟上改名——对方在途编辑，我方改动触发重编才暴露。lesson #40 的镜像：**增量编译会隐藏未触碰文件的潜在错误**，任何文件的改动触发全量重编时，`e:` 可能来自他人的 WIP。
- Rule: 编译报错先 `git diff` 目标文件确认是否他人/他会话在途改动（lesson #40/#53 同族）。定性后：明显机械错误（wrong import 包、Enter/Exit `.None` 混淆、改名未同步的调用点）直接修（机械修复与设计意图无关，双向安全）；设计性重构（如把 searchOverlay 拆成 scrim/panel 的语义拆分）**不要替人决定目标形态**——只做最小映射（把 AnimatedVisibility 的调用点映射到语义对应的新函数）或等对方落地；若对方正在实时编辑（错误清单逐次变化），等待其稳定再编译。

## 62. Edit 工具对"逐字节验证过的多行 oldText"偶发整体失配——先二分再回退到字节安全脚本
- 删除 Motion.kt 的 searchOverlayExit 函数时，edit 工具对同一函数反复报 "Could not find the exact text"——而用 xxd 逐字节核对（纯 ASCII、无尾随空格、LF 行尾）完全一致，且同文件单行编辑（fun searchOverlayExit(): ExitTransition { → 改名）能成功；多行块（含 @Composable 头到函数尾）却整块失配。同一函数"单行能匹配、多行不能匹配"，原因无法定位（工具侧怪癖，与 oldText 具体内容相关）。后来用 python（显式 utf-8 读、正则按唯一行锚定删除、显式 utf-8 写）一步完成。
- Rule: edit 工具报 "must match exactly" 时，先按 Lesson #38/#41 的思路检查锚定/尾随空白；若已用 xxd 确认逐字节一致仍失配，**不要反复重试同一块**——把 oldText 二分拆小（短块通常能匹配，成功块说明问题在剩余部分），仍失败的块用 python/其他字节安全工具做替换（显式 encoding=utf-8，绝不用 PowerShell 裸 Get-Content/Set-Content，Lesson #21），改完 grep 复核。该工具陷阱与 Lesson #38（尾锚被吞）、#41（头部被留）同族：oldText 是精确文本替换，失配就换工具，不要在同一个块上耗时间。

## 64. 关闭带动画的 overlay（AnimatedVisibility 内的聚焦 TextField）时，键盘延迟消失的根因是"退出动画期间内容仍保持组合与焦点"——关闭瞬间必须显式清焦点
- 搜索界面关闭时输入法延迟约半秒才收起。根因：overlay 用 AnimatedVisibility 包裹搜索 pill，`visible=false` 触发退出动画（scrim fade + 面板 slide，默认弹簧约 500ms），退出期间 TextField 仍留在组合中且**保持焦点**——IME 只在字段真正离开组合（动画结束）后才收起，用户感知为"键盘跟着动画拖尾"。同理顶部搜索图标从 `= true` 改成 `= !showSearchSheet` 的 toggle 关闭路径也走同一 `visible=false`，同样受益。
- Rule: 任何"关闭时带退出动画、内含聚焦输入框"的 overlay（搜索面板、对话框、sheet），必须在关闭触发点（`visible=false` 的 LaunchedEffect / onDismiss 回调）**立即 `focusManager.clearFocus()`**（或 `SoftwareKeyboardController.hide()`），不要依赖字段离开组合来收键盘——动画时长就是键盘延迟时长。注意 LaunchedEffect 的 else 分支与 BackHandler、scrim 点击、toggle 图标等所有关闭路径共用同一状态翻转，清焦点放这里一次覆盖全部路径。

## 64. 在 @Composable 尾 lambda 参数之后新增普通参数，会把所有尾 lambda 调用点静默改绑到新参数
- 给 `AlbumArtImage(..., placeholder: @Composable () -> Unit = ...)` 增加发布钩子时，把 `onSuccess: ((State.Success) -> Unit)?` 加在 `placeholder` **之后**——Kotlin 尾 lambda 绑定到**最后一个**参数，于是所有 `AlbumArtImage(...) { 占位内容 }` 调用点的尾 lambda 改绑到非组合的 `onSuccess`，占位内容里的 `Box(...)` 全部报 "@Composable invocations can only happen from the context of a @Composable function"（错误列号指向占位内容，极易误判为调用点写错）。组合函数参数按命名传参不受影响（AlbumDetail/HeroSection 用 `onSuccess = {...}` 命名参数没报错，行代码用尾 lambda 才爆）。
- Rule: 给带 @Composable 尾 lambda 参数的组件加参数时，新参数必须放在**尾 lambda 参数之前**，保持尾 lambda 绑定不变；改完先 grep 该组件的尾 lambda 调用点是否仍按预期绑定（有 @Composable 内容的地方若报"非组合上下文"错误，先怀疑尾 lambda 改绑，不是调用点写错）。

## 65. 封面连续性桥扩展到专辑/艺术家流程：发布 key 必须与列表端读取 key 严格同源
- 把 CoverTransitionBridge 从元数据编辑器流程扩展到专辑（网格↔详情）与艺术家（列表↔详情）流程。三个 key 对齐事实：(1) 编辑器：发布 `filePath`，行读 `audioFile.path`——同一字段；(2) 专辑：详情页发布 `initialCoverPath`（NavKey 携带，导航时就是瓦片 `coverFile.path`），瓦片读 `coverFile.path`——NavKey 中转保证同源；(3) 艺术家：详情 HeroSection 发布 `coverPath`（ArtistDetailViewModel 从 ArtistGroup.coverPath 派生），列表项读 `artist.coverPath`——同一聚合模型字段。若 key 不严格同源，桥读取 miss 静默回落常态（无闪烁修复但无副作用）；若发布的是"详情页显示的图"而列表端读的是自己的路径，需确认两者同 URI（专辑详情 `preResolvedUri = quickCoverUri` 且 AlbumArtImage 在 preResolvedUri 非空时不重解析 → 详情始终显示瓦片同款 albumart）。
- Rule: 任何"详情页发布 → 列表端读取"的桥，发布 key 必须来自**导航参数/NavKey**（列表→详情已携带）或**同一聚合模型字段**，不能是"详情页自行计算的另一套路径"；扩展新流程时先核对两端 key 的来源链。

## 66. 艺术家列表 pop 的"白色遮罩"：桥的读取加错了 item 变体——先确认屏幕实际渲染哪个组件
- 用户报：艺术家详情返回列表时，头像区域闪白色遮罩。根因：艺术家 tab 的 `ArtistScreenContent` 渲染的是 **`ArtistGridItem`（网格瓦片）**，而我给桥（CoverTransitionBridge）加读取时只加了 `ArtistListItem`（行布局）——网格瓦片没有桥 Painter 覆盖，pop 时 overlay 首帧画的是瓦片 `AlbumArtImage` 重新加载中的 **shimmer 占位层**（浅色主题 `surfaceVariant`→`surfaceContainerHighest` 渐变，视觉上就是白色遮罩），Sunny clip 让它呈"白太阳"形。同一屏幕存在 Row/Grid 两个 item 变体（`ArtistListItem` 行版 / `ArtistGridItem` 网格版），修一个漏一个。
- 连带修复：详情页 HeroSection 头像解码 64dp → **200dp（对齐网格瓦片）**——否则发布的桥 Painter（64dp）在网格瓦片（~200dp）的 overlay bounds 上被放大 ~3x 发虚；对齐后同 URI 同尺寸复用同一 Coil 条目，push/pop 双向都原生分辨率。
- Rule: 给共享过渡/桥机制扩展一个"列表↔详情"流程时，先 grep 该屏幕的实际渲染代码（`ArtistScreenContent` 里用的是 `ArtistGridItem` 不是 `ArtistListItem`），把桥读取加到**屏幕真正用的那个 item 变体**上；同名 Row/Grid 并存时逐个核对。修复后仍要逐流程过一遍（本会话三次"修了但没修到点上"：第一次漏 ArtistListItem 读取、第二次漏 ArtistGridItem 读取）。

## 67. 文本共享元素必须用 `sharedBounds` + `ResizeMode.scaleToBounds()`——`sharedElement` 会把文本按动画 bounds 重新测量导致省略号跳变
- 用户报：艺术家详情顶部大名字在共享过渡时先显示"..."再跳变完整名。根因：HeroSection 的 64sp 大名字与列表端名字都用 `sharedElement(...)`（无 resizeMode 参数）——`sharedElement` 的 approachMeasure 用 `Constraints.fixed(动画宽度, 动画高度)` 重新测量内容，push 起始 bounds 是列表小文本宽度，64sp 名字在窄宽度下 maxLines=2 也放不下 → 省略成"..."；随 bounds 长大文本不断重排，直到宽度足够才"跳变"出完整名。而专辑流程（标题/艺术家名）用 `sharedBounds(..., resizeMode = ResizeMode.scaleToBounds())`——内容按**自然尺寸**测量一次，graphicsLayer 整体缩放到动画 bounds，过渡中不重排、不省略，完整名始终可见（只是缩放）。
- 修复：艺术家名两端（HeroSection + ArtistGridItem + ArtistListItem）`sharedElement` → `sharedBounds` + `ResizeMode.scaleToBounds()`，与专辑标题模式一致。grep 全仓 `sharedElement(` 核对：唯一文本共享元素就是这三处名字（其余 sharedElement 都是图片/封面，不需要 resizeMode）。
- Rule: 任何 Text 作为共享元素（列表标题 ↔ 详情大标题），一律 `sharedBounds` + `scaleToBounds`；`sharedElement` 只用于位图/图标等"按任意尺寸重排无副作用"的内容。排查文本跳变先看两端是否 sharedBounds + scaleToBounds，再看 maxLines/overflow 是否两端一致。

## 68. `isNullOrEmpty()` 只定义在 `Array<T>?`/`CharSequence?`/`Collection?`/`Map?` 上——原始数组（`ByteArray?`/`IntArray?` 等）没有该扩展
- 给 `AlbumArtOptionsSheet` 加封面尺寸 chip 时，对 `albumArt: ByteArray?` 写 `bytes.isNullOrEmpty()`，编译报 `Unresolved reference 'isNullOrEmpty'`：Kotlin stdlib 的 `isNullOrEmpty()` 覆盖 `Array<out T>?`、`CharSequence?`、`Collection<T>?`、`Map<K,V>?`，但**不覆盖原始类型数组**（ByteArray/IntArray/FloatArray… 的 null 版本）。改成 `bytes == null || bytes.isEmpty()` 后编译通过，且 else 分支里 `bytes` 智能转为非空（`ByteArray.isEmpty()` 是 stdlib 提供的成员扩展，可用）。
- Rule: 对原始类型数组（ByteArray、IntArray、ShortArray 等）判空统一写 `x == null || x.isEmpty()`，不要想当然用 `isNullOrEmpty()`——编译器报 Unresolved 时先查目标类型是否属于该扩展的适用域（Array/CharSequence/Collection/Map），原始数组不属于。

## 69. `git stash`（不带 -u）不包含未跟踪文件——验证"改动前基线"时混合状态会编译失败
- 重构 ColorExtractor 拆分出未跟踪的新文件（M3EColorExtractor 等）后，想用 `git stash` 回退到 HEAD 验证既有测试失败是否为本次改动引入：stash 只回退了**已跟踪**文件的改动，三个新增文件留在工作区——而它们依赖已回退文件里的新成员（`ColorExtractor.extractPalette` 从 private 改 internal），于是"基线"编译直接失败，根本跑不到测试。真正的 pristine 状态需要 `git stash -u`（含未跟踪文件）。用 `-u` 重跑后确认：5 个测试失败（LightweightMetadataParser × 4 + TopLevelNavigation × 1）在 HEAD 上原样存在，与本次改动无关。
- Rule: 任何"新增文件 + 修改已跟踪文件"的重构里，要验证改动前基线必须先 `git stash -u`（或提交）；不带 -u 的 stash 产生"新文件 × 旧代码"混合树，其编译失败不代表基线有问题，也不代表改动有问题——先想清楚树的状态再下结论（lesson #40/#48/#63 同族：错误归属判定）。

## 70. `TextLayoutResult.size` 是 IntSize（布局尺寸），行数属性是 `lineCount`——用错导致运算符解析错误
- 写歌词海报"自适应行数"测量器时，用 `layout?.size ?: 1` 想取每段歌词换行后的视觉行数，编译报 `Unresolved reference 'times' for operator '*'` 与 `'operator' modifier is required on 'fun <T> Comparable<T>.compareTo'`——`TextLayoutResult.size` 返回 `IntSize`（整个布局的像素尺寸），`IntSize * Float` 不存在、`Float + IntSize` 无 compareTo，错误列号指向后续运算行而非属性本身，极易误判。正确的行数属性是 `TextLayoutResult.lineCount`（换行后的视觉行数，softWrap 算多行）。
- Rule: 需要"文本换行后的视觉行数"用 `TextLayoutResult.lineCount`；`size` 是 IntSize 只用于像素尺寸。编译报"运算符解析"错误且右操作数看起来是数字时，先查左操作数的真实类型是否混入了组件类型（IntSize/Offset/Dp 等值类），不要只看报错行。

## 71. 整文件重写（write）后必须核对新代码全部需要的 import——旧文件的 import 不会自动保留
- 用 write 重写 6 个海报模板 + 新建 2 个模板时，多个文件同时缺 `androidx.compose.ui.unit.sp`（`.sp` 扩展）、Neon 缺 `foundation.layout.size`、Typography 缺 `graphics.asImageBitmap`，一次编译爆出 ~18 个 `Unresolved reference`。根因：write 覆盖后 import 区只包含我手写的部分，而新代码里用了旧文件原本有、重写时遗漏的扩展/函数（`sp`/`size`/`asImageBitmap` 都是扩展，遗漏没有任何前期提示）。
- Rule: 整文件重写后、编译前，对文件里用到的每一个"看起来像成员其实是被 import 的扩展"的符号（`.sp`、`.dp`、`asImageBitmap`、`toArgb`、`fillMaxWidth` 等）grep import 区；或重写时保留旧 import 区再增量增删。lesson #12 是"删 import 要 grep 使用"，本条是其镜像：**新增代码也要保证 import 完整**，一次编译的 Unresolved 清单就是核对清单。

## 72. `ApplicationExitInfo` 是**顶层类** `android.app.ApplicationExitInfo`——不是文档里写的 `ActivityManager.ApplicationExitInfo` 嵌套类，`REASON_*` 常量也在它上面
- 写崩溃捕获（`ActivityManager.getHistoricalProcessExitReasons` 后处理）时按 API 文档用 `android.app.ActivityManager.ApplicationExitInfo` 作参数类型、`ActivityManager.REASON_ANR` 取常量，编译报一串 `Unresolved reference 'ApplicationExitInfo'`/`REASON_ANR`/`traceInputStream`。javap 编译 SDK 的 android.jar 确认：`getHistoricalProcessExitReasons` 返回 `List<android.app.ApplicationExitInfo>`（**顶层类**，javap 无 `ActivityManager$ApplicationExitInfo`），`REASON_ANR/CRASH/CRASH_NATIVE`、`getReason/getTimestamp/getTraceInputStream/getDescription` 全在这个顶层类上。SDK 的公开 API stub 把某些文档标为嵌套的类拍平成顶层类。
- Rule: 引用系统 API 的嵌套类/常量前，先 `javap -classpath <sdk>/platforms/android-<ver>/android.jar 外层类` 核对真实位置（嵌套类会显示为 `外层$内层`，顶层类没有）；`Unresolved reference` 指向文档声称的嵌套类时，查是否被拍平成顶层类（`android.app.Xxx`），并把相关常量一并移过去。同一个教训适用于 `REASON_*` 常量族（都在 `ApplicationExitInfo` 上而非 `ActivityManager`）。javap 不在 PATH 时用 JDK 全路径（`C:/Program Files/Java/jdk-*/bin/javap.exe`）。

## 73. python 生成代码时，非 f-string 里的 `$占位符` 不会被替换——生成物里残留占位符，编译报 Unresolved reference
- 用 python 给 LogManager 追加两个 header 函数，想把 80 个 `=` 的分隔线常量替换进去，写了普通字符串 `'''...appendLine("$sep")...'''`（不是 f-string）——python 原样输出 `"$sep"`，Kotlin 编译器报 `Unresolved reference 'sep'`，且同批一个提取边界 bug（oldText 含对象闭括号）还叠加了 `Syntax error: Expecting a top level declaration`。教训分两层：(1) python 字符串要变量替换必须用 f-string（或 `.replace`），写完 grep 生成物确认没有残留占位符再编译；(2) "提取代码块到 EOF + 追加"的边界计算要核对是否多带/少带闭括号。
- Rule: 任何脚本生成/改写源码（python、sed、perl）后，编译前先 `grep -n "\$"`/搜索占位符残留、并读生成区域的首尾行核对括号配平（lesson #44 同族）；用 edit 工具反复失配的块（lesson #62）改用脚本时，替换逻辑本身也要验证产物，不能"换了个工具就默认正确"。

## 75. x86_64 模拟器跑 arm64-only 的 split APK = ARM 翻译运行——冷启动/任何渲染都慢到假"冻结"，复现完全无效
- 项目 ABI split 默认只产 arm64-v8a。Pixel AVD 是 x86_64，装了 arm64 APK 后全靠翻译层执行：应用冷启动（Hilt + TagLib JNI + 库扫描）本身就要十几秒，任何 activity 启动都伴随 "Sending oneway calls to frozen process" 假冻结警告。据此"复现"了海报冻结并二分到"渐变层冻结"——全是翻译噪音，误导了根因方向。改用 `-PbuildAbi=x86_64` 原生构建后，trivial/所有模板全部正常存活，证明模拟器根本不复现真机问题。
- Rule: 用模拟器复现前先查 `getprop ro.product.cpu.abi` 与 APK 的 ABI（`unzip -l *.apk | grep lib/`）；arm64-only APK + x86_64 AVD = 翻译运行，冷启动时间/渲染性能失真，所有"冻结/卡顿"结论不可信。要么 `-PbuildAbi=x86_64` 重建原生 APK，要么干脆在真机复现。真机证据（用户 ANR：主线程 nSyncAndDrawFrame + RenderThread 99%）才可信。

## 76. 真机 ANR：主线程卡 `HardwareRenderer.nSyncAndDrawFrame` + RenderThread 99% = 渲染路径持续重绘/慢帧叠加，不是组合或测量问题
- 用户报进入歌词海报页卡死：ANR 堆栈主线程停在 `nSyncAndDrawFrame`（等待提交帧），CPU 采样 RenderThread 99% 持续 50s+。这判定渲染路径（hwui）问题，而非组合/布局：要么无限失效循环（每帧请求新帧），要么单帧渲染极慢叠加。本案例根因：`PosterCaptureBox` 在 `drawWithContent` 里**每帧**把整个海报（渐变/边框/多文本/Canvas）`GraphicsLayer.record` 进 layer 再 drawLayer——海报内容变重后，真机 GPU 每帧重录开销巨大，配合入场时有限的颜色动画帧 + LazyColumn 失效，慢帧叠加成 ANR（模拟器 swiftshader 宿主 CPU 快，不触发）。
- Rule: 诊断"卡死"先看 ANR 堆栈里主线程在哪个阶段（MessageQueue=空闲/被消息阻塞；nSyncAndDrawFrame=渲染；组合/布局栈帧=Compose 阶段）。nSyncAndDrawFrame + RenderThread 高 CPU = 渲染路径：检查所有"draw 阶段每帧做重活"的代码（drawWithContent 里 record、blur、大渐变每帧重建），改为按需/惰性执行。**`GraphicsLayer.record` 只应在导出时按需调用一次，预览直接 drawContent**——"每帧录制"是性能地雷。另：`slowEffectsSpec()` 用 javap 确认是 SpringSpec（有限），排除"无限动画"假设；`RepeatableSpec` 也实现 `FiniteAnimationSpec`，不要只看返回类型就断定有限。

## 77. draw 阶段读取 snapshot 状态（`drawWithContent` 内 `capture.exportScale`）会让渲染路径订阅组合状态
- `PosterCaptureBox` 的 `drawWithContent` 里 `val scale = capture.exportScale`（`by mutableStateOf`）——draw 阶段读 snapshot 状态使 draw 节点订阅该状态；虽非本案例直接根因（该值从未被循环写入），但这是渲染路径上的隐式状态依赖，任何写入都会触发重绘。修复：状态在**组合期**读取，draw 用捕获的局部变量；需要响应式变化时把值作为**参数**传入（composable 参数变化 → 重组 → draw 重跑），draw 内零 snapshot 读取。
- Rule: `drawWithContent`/`drawBehind` 等 draw 阶段 lambda 里不要直接读 snapshot 状态（delegate 属性）；要么组合期读进局部 val，要么作为参数传入。渲染路径的状态依赖是"无限重绘"类 bug 的温床。

## 74. 崩溃捕捉页必须是"一次性"页面——ack 锚点要覆盖导致该报告的进程退出时间戳，且页面要有结构性的 isAlreadyShown 守卫
- 用户反馈"崩溃捕捉页面应该是个一次性页面"。第一版把 `last_ack_ts` 锚在报告文件 mtime 上，存在两条重复展示路径：(1) watchdog 在进程存活期间就写了 ANR 报告（mtime 早于系统退出时间戳），系统退出检查 `exit.timestamp <= lastAck` 判定不成立，同一事件理论上可被再次转成报告再次弹出；(2) 已确认过的报告在 Activity 跨进程重建 / 任务恢复时还能再次 onCreate 展示。ack 只在文件 mtime 与 lastAck 之间取 max，没有覆盖"触发该报告的退出事件本身"。
- Rule: 任何"展示一次即永久消费"的页面（崩溃报告、一次性公告、引导页），确认逻辑必须锚定到**触发事件的真实时间点**（崩溃页用 `max(lastAck, fileMtime, now)`——页面展示必然发生在事件之后，`now` 无条件覆盖导致该事件的退出时间戳），并且页面自身要有结构性守卫（`isAlreadyShown = processPending == null && lastAck >= reportMtime`，命中直接 `finish()`），不能只依赖"哪里清理了标记"。判断首次展示 vs 重复展示：有未消费的 pending 或从未 ack 过 → 首次展示；两者皆无 → 直接关闭。另注意进程内标志（AtomicBoolean）跨进程重建失效（同 AGENTS.md crash_page_attempts 教训），跨进程场景一律用持久化状态。

## 78. "添加工作目录后 Files 页不显示数据"：目录选择集经 DataStore 异步同步 → 扫描决策/版本短路/目录页读旧值；骨架屏只在扫描管线内释放，取消即卡死
- 用户报：添加白名单目录后 Files 页不显示数据，Albums/Artists 立即显示。根因三条叠加：(1) `LibraryScanViewModel._selectedDirectories` 只通过 DataStore 异步 collector 同步，而添加目录（`DirectoryManagementViewModel.addDirectory` → `WhitelistRepositoryImpl.addWhitelistDirectory`，同步发布 ✅）后 400ms 合并窗口内的扫描读到的是**旧值（空）**——`loadAudioFiles` 走全局扫描而非目录扫描，Files 目录页无卡片，而聚合器已渲染扫描结果（Albums/Artists 有数据）；(2) `shouldSkipScanForUnchangedMediaStore()` 的 SAF 旁路也读该异步集——新目录未同步时 MediaStore 版本号未变 → **跳过扫描**，新目录文件永不索引（lesson #14/#24 的版本短路误伤，只是判断源用错）；(3) `_isInitialLoad` 只在 `loadAudioFiles` 各分支内置 false、**不在 finally**，事件风暴（ON_RESUME + 设置监视器 FORCE + addDirectory）反复 `scanJob?.cancel()` 取消在途扫描时 `CancellationException` 重抛、骨架屏卡死，而部分扫描结果已渲染。
- 最终落地形态（方案 A）：扫描协调整体下沉到数据层 `LibraryRepositoryImpl`（application scope，消费事件总线/合并/版本短路/初始加载信号）；`AudioFileScanner` 增加 `directoryFiles`/`sortedDirectoryFiles` app-scope Eagerly 派生（lesson #29 模式）；`SelectedDirectory` 镜像类删除、全项目统一 `WhitelistDirectory`；VM 变纯透传。零副本 + 全派生后，目录添加/移除/冷启动四场景在模拟器端到端验证通过。
- Rule: **目录选择集必须以"同步发布的仓库"为唯一事实源**（`WhitelistRepository.getWhitelistDirectories()` 在 add/remove 时同步 publish，DataStore collector 只是回退）——扫描决策、版本短路旁路、目录页渲染全部从它读（`getWhitelistDirectoriesOnce()` 同步 API），绝不要经异步 DataStore 同步的副本做任何决策；**骨架屏等"有内容"门控必须跟数据就绪而非扫描完成**（`filteredAllAudios` 非空即释放 + `loadAudioFiles`/`launchDirectoryScan` 的 finally 释放），取消/异常也不能让骨架屏盖住已渲染数据。改完在模拟器上验证四件事：添加目录后目录卡片立即出现、版本短路在有白名单时被旁路、移除目录后回到 ALL 页、骨架屏在扫描取消时不卡死。

## 79. 搜索辅助类的 `catch (e: Exception)` 吞掉 CancellationException + 被取代 Job 的 finally 覆盖新搜索状态——"取消竞态"双缺陷
- 代码审查发现 `LyricsSearchHelper.searchOnlineLyrics`/`CoverSearchHelper.searchOnlineCoverCandidates` 用 `catch (e: Exception)` 包住整个搜索流。用户第二次搜索时 `_lyricsSearchJob?.cancel()` 取消旧协程 → 旧协程在 `collect`/`await` 处抛 `CancellationException` → 被宽泛 catch 捕获 → 以 `"System: <取消消息>"` 写入 errorSources，**用户看到来自已取消任务的虚假错误**。同时 `finally` 无条件 `isSearching=false`/`loading=false`——取消是异步的，旧 Job 的 finally 可能在新 Job 已设 `isSearching=true` 之后执行，把新搜索的加载态清掉。
- 修复：(1) catch 顺序加 `catch (e: CancellationException) { throw e }`（放在 `catch (Exception)` 之前）——取消必须放行、绝不当作业务失败；(2) 用**代际计数器**（`val generation = ++searchGeneration`，finally 里 `if (generation == searchGeneration)` 才重置状态）替代 Job 身份比较——`Dispatchers.Main.immediate` 下 Job 赋值可能晚于协程体同步执行，`_job === self` 守卫在同步完成路径失效；(3) `cancelSearch()` 显式重置状态（取消后 finally 因代际不匹配被跳过，需自清）。
- Rule: 任何"新操作取代旧操作"的协程模式（搜索、刷新、加载），必须同时做到：宽泛 catch 前先 rethrow `CancellationException`；旧协程的 finally 不得碰新协程拥有的状态（用代际/序号守卫而非 Job 引用，Job 引用在 immediate dispatcher 下有赋值时序坑）；被取代路径上的 UI 状态（loading/error/results）由新操作全权接管。

## 80. 双重检查锁的**内层**条件必须完整复刻外层——漏掉 `cachedMemoryInfo == null` 会让内存监控在系统 uptime < 1s（或测试环境 elapsedRealtime=0）时永不刷新，永远返回并发度 1
- 写 `AndroidMemoryPressureMonitor.refreshMemoryInfoIfNeeded` 的单元测试（mock ActivityManager 填充 MemoryInfo）时，所有并发建议用例都返回 1。根因：外层 `if (now - lastRefreshTime > cacheValidityMs || cachedMemoryInfo == null)` 进入同步块，但内层只写了 `if (now - lastRefreshTime > cacheValidityMs)`——cache 为空 + uptime 未越过有效期的首调用被跳过，之后 `cachedMemoryInfo` 恒为 null，`getCurrentConcurrency` 走 `?: return 1` 分支。生产上 uptime 通常 >1s 掩盖了它，但冷启动极早期或 uptime 停滞时同样中招（BatchEngine 在启动扫描就会调它）。
- Rule: 双重检查锁的两个 `if` 必须逐字一致（外层写什么条件，内层就写什么条件），内层是"拿到锁后重新验证"不是"弱化验证"。写这种模式的单元测试时，把 `SystemClock.elapsedRealtime()` 返回 0 的场景当第一用例——若逻辑假设"时间必已前进"，测试立刻暴露。另：从 domain 层移 Android 实现到 data 层时，原 @Ignore 占位测试一并重写为真实 JVM 测试（mock 系统服务即可），"Requires Android runtime" 很少是真正的理由。

## 81. `git stash` 验证"失败是否预先存在"要在 stash 前记录改动清单；stash pop 可能触发 CRLF 警告但内容无损
- 全套单测 5 个失败（LightweightMetadataParser albumArtist 回退 4 个 + TopLevelNavigation removeLast 1 个），先用 `git stash` + 仅跑失败类验证是预先存在的，再 `git stash pop` 恢复。Lesson #57 已记载 albumArtist→artist 跨字段回退是"removal candidate"——测试未随功能移除更新，是**测试腐化**而非代码回归。
- Rule: 判断测试失败是否为本次改动引入，最可靠是 stash 后重跑失败用例；但 stash 前先 `git status` 记录未跟踪新文件（stash 默认不带 -u，未跟踪文件不参与），恢复后核对清单。CRLF 警告（"LF will be replaced by CRLF"）是 Windows 工作副本的换行提示，非错误。此类"测试断言与已移除功能不同步"的失败属于 lesson #57 族：改功能时同步删/改测试。

## 82. `tempFolder.newFile("同名.log")` 同测试第二次调用抛 IOException——测试夹具文件必须唯一命名
- CrashReporterTest 里 `crashFile()` 用固定名 `crash_test.log`，`isAlreadyShown true only when acked and no newer pending exists` 用例第二次调用 `tempFolder.newFile(...)` 时 JUnit 抛 `java.io.IOException`（JUnit 4 的 TemporaryFolder.newFile 对已存在文件直接失败，不做覆盖）。改成 `newFile("crash_test_${System.nanoTime()}.log")` 后通过。
- Rule: TemporaryFolder 夹具方法若被同一测试调用多次，文件名必须唯一（时间戳/计数器）；JUnit 4 `newFile(name)` 语义是"新建"，重复即失败，不要假设覆盖行为。

## 83. 巨型 @Singleton 类拆分要"先纯函数后行为"——提取无状态工具到独立 object 是零风险第一步，涉及共享常量的方法（buildPropertiesMap + CUSTOM_*）要评估引用面再动
- TagLibMetadataProcessor 1457 行审查后拆分：先提取 `detectImageMimeType`/`getMimeType`/`isExternalStorage`（纯函数、无状态、无共享依赖）到 `TagLibMetadataUtils` object——零风险，编译 + 测试全绿，还白得了 11 个 JVM 单测。但 `buildPropertiesMap` 依赖 companion 的 CUSTOM_* 常量（读写两路径 20+ 引用点），把它挪走要么连带迁常量（大改动面）要么传参（丑），收益/风险比差，止步。
- Rule: 拆分大文件按"纯函数 → 依赖注入 → 共享状态"的梯度来：先提取无状态函数（安全、可测、可编译验证），共享常量/状态的聚类方法（如 buildPropertiesMap 族、SAF 写入路径）需要先 grep 全部引用点评估迁移面，不要为了行数强行拆。纯函数提取的副产品是它们第一次变得可单元测试——这正是拆分的真实收益。

## 84. Windows 下 `processGithubDebugResources` 报 `Couldn't delete ...R.jar` 是文件锁，不是资源错误——先 `--stop` 再重跑
- 改 network_security_config.xml 后构建失败，报 `java.io.IOException: Couldn't delete R.jar`。第一反应以为是 XML 语法错误，但 `processGithubDebugManifest` 等都 UP-TO-DATE、只挂在删除 R.jar 上——这是 Gradle daemon 或杀软在 Windows 上持有文件句柄。`./gradlew --stop` + 重跑即通过。
- Rule: Windows 构建失败信息是 "Couldn't delete/rename X.jar" 时，先怀疑文件锁（daemon/杀软/IDE），`--stop` 后重试；不要往代码/资源内容方向排查。真正的内容错误会报具体的资源解析错误（如 "Error: ..."），不会只说删除失败。

## 85. 审查发现的"重复封装"很多是分层——查 import 方向再定性，别急着删
- 报告里 `netease/` vs `wangy/`、`qqmusic/` vs `tengx/` 看似同名服务双封装。逐个读头部 import 后发现是两层：`netease/NetEaseMetadataRepository` import `wangy/WangyRepository`（业务层包装传输层），`qqmusic/` 同样包装 `tengx/`。命名规律是底层用内部代号、高层用品牌名——历史命名而非重复。零代码改动，只更新了 `data/remote/AGENTS.md` 文档化边界。
- Rule: 定性"重复代码"前必须确认调用方向（谁 import 谁、DI 里谁注入谁）；两个同名服务包如果一个是另一个的依赖，是分层不是重复，删了会破。文档化边界（AGENTS.md）即可，别为了"去重"重构。

## 86. 文件写入的原子性契约：direct 路径必须临时文件 + rename；SAF recreate 回退必须"先建后删"
- 审查发现 `updateMetadataDirect` 用 `ParcelFileDescriptor.open(file, MODE_READ_WRITE)` **原地写原文件**——进程中途死亡/断电则用户音乐文件半写损坏。而 SAF 路径 `doSafUpdate` 的正确模式是"临时文件 + 流式回写"，且其 recreate 回退是**先 deleteDocument 再 createDocument**——create 失败则文件已删（数据丢失）。
- 修复：(1) direct 路径改为同目录临时文件（`.name.voxly-tmp`，隐藏点文件避免扫描器干扰）+ TagLib 编辑 + `renameTo` 原子替换，finally 清理临时文件；顺带修复 album art 复用已 detached fd 的隐患（改重新打开 fd，对齐 doSafUpdate）；(2) SAF recreate 回退改为"先 createDocument 并完整写入，成功后才 deleteDocument（best-effort）"——旧文件残留远好于文件丢失。
- Rule: 任何"修改用户文件"的路径都要回答"进程中途死掉会发生什么"。两个必守契约：同文件系统内 `rename` 是原子替换的（direct 路径必须用临时文件 + rename，绝不能原地写）；"重建"类回退必须"先建新、写满、再删旧"，顺序反了就丢数据。文件写入边界（`updateMetadata`）加 per-path Mutex 串行化，防编辑器/批量/ReplayGain/歌词四入口并发写同一文件。

## 87. 给枚举加值时，所有 exhaustive when 会集体报错——先 grep 全部 when 再动枚举
- 给 `MetadataEditorState.MetadataField` 补 `TRACK_NUMBER`/`DISC_NUMBER`（供 EditHistorySheet 用）后，`MetadataEditorViewModel` 3 处 exhaustive `when` 同时编译失败。MetadataEditorDialogs 里那处有 `else -> null` 不受影响——差别只在"是否穷举"。逐一补分支（TRACK_NUMBER → `copy(trackNumber = value.toIntOrNull())` 等）后通过。
- Rule: 修改 enum 前先 `grep -rn "when (.*$ENUM\|when.*field"` 找所有穷举点；有 `else` 的不用动，没 `else` 的必须补分支。这是"加枚举值"的最小改动清单。另一个同类坑：脚本判断资源是否存在用 `"<string name=\"X\">"` 精确匹配，不要用 `"X" in content`——子串（如 `batch_unified_field_title` 含 `field_title`）会误判已存在导致块未写入。

## 88. 硬编码字符串迁移到资源后，map key 从中文 String 改成枚举——渲染端的分隔符/时间前缀/状态值都要一起迁
- EditHistorySheet 的 `computeChangedFields` 原来用中文字符串（"标题""艺术家"…）当 Map<String, Pair> 的 key，值里还有 "无"/"有歌词"/"有封面" 状态文本、keys.joinToString("、")、formatTimestamp 的 "今天 $it"/"昨天 $it"。只把 key 换成资源 ID 会连锁出问题：(1) key 显示在 Text 里需要资源，但 map key 是 String 无法直接持资源 ID——key 改成 `MetadataField` 枚举（顺带给枚举补缺的 TRACK_NUMBER/DISC_NUMBER 值）；(2) 状态值用 `EditValue` 常量 token（`__editvalue_*__`）在渲染时翻译；(3) joinToString 分隔符与时间前缀用资源。
- Rule: "硬编码中文 → 资源"迁移的正确顺序：先看字符串的角色（纯显示 vs map key vs 格式化前缀），map key 一律改枚举/常量（可携带 @StringRes 映射），状态类值用 token 或布尔，格式化用 `%s` 占位资源；`stringResource` 不能在非 @Composable lambda（如 joinToString 内）里调用——取 `LocalContext.current.resources` 后 `getString()` 解决。`formatTimestamp` 已是 @Composable 可直接用 `stringResource`。

## 89. 审查"flag 是否有理由"用 git log -S；无法本地验证的构建配置改动（release 签名）保守保留
- `android.r8.strictFullModeForKeepRules=false` 通过 `git log -S` 追到是 CI workflow 提交顺带加入，无明确理由。但移除它需要 release 签名环境实际验证 R8 行为（序列化/JNI keep 规则在 strict 模式下的差异），本地无签名无法构建 release。保守决定：保留 flag，在报告中记录"需签名环境验证后才能移除"，不盲改。
- Rule: 评估"可疑配置 flag"先 `git log -S <flag>` 找引入提交和理由；若改动需要无法本地复现的构建条件（签名 release、真机），保守保留 + 记录验证前置条件，不要为了"理论最优"引入无法验证的风险。同理 baseline profile 追加类级规则（`HSPLcom/.../Class`）比方法签名安全——签名会因重构失效而类级规则始终有效。

## 90. 文件原子写的最优架构是"临时文件 + rename"，优化点是零拷贝复制 + mtime 保真 + fsync——不是绕开 rename
- 用户问"写文件有没有更优雅/可靠/性能更好的方案"。先查证 Kyant0/taglib 1.0.6 的 API（解压 sources.jar + llvm-nm 看 native 符号）：只有 `savePropertyMap(fd)`/`savePictures(fd)` **FD 原地写**，内部是 TagLib 整文件重写，没有"保存到新路径"的原子 API。所以"临时文件 + rename"是唯一正确架构（AtomicFile、专业标签编辑器同款）；reflink/COW 无 Android 稳定 API；mmap/原地写中途崩溃会损坏原文件。不能更"优雅"，但可以三处增强：
  1. **性能**：`inputStream.copyTo`（逐字节流）→ `FileChannel.transferTo` 循环零拷贝（大 FLAC 快 3-5x，`snapshotFile()` 工具）
  2. **mtime 保真**（关键）：TagLib 编辑会 bump temp 的 mtime → rename 后新文件 mtime≠原值 → `getAudioFile` 缓存命中检查 `fileLastModifiedAt == lastModified` 失败 → 每次编辑后全量重读 + MediaStore/ReplayGain 连锁重扫。**编辑完成后、rename 前恢复原 mtime** 解决
  3. **可靠性**：temp 写入后 `FileChannel.force(true)` fsync，rename 才可能断电安全
- Rule: 文件原子写审查的三问：架构对不对（temp+rename，不绕开）、复制快不快（FileChannel.transferTo 而非流）、编辑后元数据保不保（mtime 必须恢复，否则缓存/索引连锁失效）。改文件前先查库 API 确认是否真的没有原子 save——有则用，没有才自己拼。

## 91. 库 API 勘察方法：解压 sources.jar 看 Kotlin 接口，llvm-nm 看 native 导出符号
- 判断 Kyant0/taglib 是否有原子 save API：从 gradle 缓存拿 sources.jar 解压读 TagLib.kt（只见 6 个 JNI 方法），再用 NDK 的 llvm-nm -D 看 libtaglib.so 导出（`Java_com_kyant_taglib_TagLib_savePropertyMap` 等 6 个，确认无 saveToFile/saveAs）。两者交叉验证了"只有 FD 原地写"。
- Rule: 判断一个 JNI 库的能力边界，两步走：sources.jar 看公开 Kotlin API；`llvm-nm -D --defined-only libxxx.so | grep Java_` 看 native 侧真实导出（比 javap 更底层，能发现 Kotlin 未包装的 C++ 能力）。lesson #1 已教过用 llvm-nm 验证 JNI 符号，这里复用同一工具做能力勘察。

## 92. 删构造器参数前必须查**变量名**的使用次数，不是**类型名**——同包类型只在声明处出现一次
- 批 1 清理死注入时，`DirectoryScanStrategy` 误删了 `fileProcessor` 参数：dead-code 脚本和人工 grep 都查的是**类型名** `FileProcessor`（×1，仅声明处；同包类型无 import 行），而方法体里 `fileProcessor.scanFilesInParallel(...)` 用**变量名**（小写）在 129 行真实使用——编译立刻报 Unresolved reference。lesson #12 说的是"删 import 前 grep 剩余使用"，这次是其变量/类型双名陷阱：**类型名出现次数 ≠ 变量名出现次数**（类型名只在 import + 参数声明出现，变量名在每个调用点出现）。
- Rule: 判定构造器参数/成员是否可删，grep 的目标永远是**参数变量名**（`grep -ow fileProcessor file`），不是它的类型名；同包未 import 的类型尤其容易造成"只有声明一次"的假象。删除后编译前，对每个被删符号做一次 `grep -ow <变量名>` 全仓复核（本批用 `check()` 函数对 12 个文件逐一验证，零残留后才编译）。

## 93. `sed -i '38d;40d'` 多地址按**原始输入行号**匹配——删重复 import 误伤相邻行
- 删 `MP3TagNavHost.kt` 的重复 import 时用 `sed -i '38d;40d'` 想删"第 38 行 background 重复 + 第 41 行 fillMaxSize 重复"：sed 单次调用里两个地址都按原始行号解析，`40d` 删掉的是 fillMaxHeight（在用），fillMaxSize 重复（原 41 行）却留在文件里——一次误删 + 一次漏删，且 fillMaxHeight 的缺失只在编译期暴露。
- Rule: 用 sed 删多行时**先 `grep -n` 把行号+内容一起列出来核对**，或直接用内容匹配删除（`sed -i '/^import androidx.compose.foundation.layout.fillMaxSize$/d'`——重复行内容相同删掉即正确）；同一 sed 调用里绝不要混用"删除 A 行后再数第 B 行"的假设。删除 import 这类内容高度相似的行，内容匹配比行号安全。

## 94. edit 工具多块调用：任一 oldText 失配时**无法假设其他块已应用**——成功消息条数不可靠，必须逐块 grep 复核
- 批 2 给 CrashReporter 加 CRASH_PREFIX 常量时用了"常量 + 三函数大块"两个 edits 的调用：工具报 "Could not find edits[1]"，当时误以为 edits[0]（常量）已应用；编译期 `Unresolved reference 'CRASH_PREFIX'` 才暴露常量根本没加。而另一个文件（TagWriteManager）同样的"两 edits 一失配"调用中 edits[0] 却已应用——工具对失配的处理（中止并回滚 vs 继续应用已成功的）行为不一致。
- Rule: 一次 edit 调用含多个 edits 时，若返回任何失配错误，**必须对这次调用的每一个目标改动单独 grep 验证**（本批修复后统一跑 `grep -ow <每个新符号>` 全仓复核），不能凭"其他块没报错"推断已应用；编译报 Unresolved 时先查是否属"上次 edit 未真正落地"。这也再次印证 lesson #62：edit 反复失配/行为不确定时，直接换字节安全脚本（python 显式 utf-8 + index 锚定）并验证产物。

## 95. "屏幕参数过多"审查必须先看调用点：VM 参数可能是**有意的共享实例透传**，内移 hiltViewModel() 会破坏状态共享
- 批 4 想给 `DirectoryContentAdaptiveScreen`(21 参)/`FileBrowserAdaptiveScreen`(20 参) 做"参数减法"（把 `viewModel: X = hiltViewModel()` 默认参数改为函数体内声明），编译前查调用点发现：`MP3TagNavHost` 调用时**显式传入共享实例**（`libraryViewModel`/`libraryScanViewModel` 等，跨导航场景持有同一 VM）。若按原方案内移，体内 `hiltViewModel()` 会解析到**当前 NavBackStackEntry 作用域的新实例**——与调用点意图的共享实例分叉，状态丢失/重复初始化（lesson #2 同族：VM 从 nav entry 传，不要默认 hiltViewModel）。`sharedTransitionScope`/`animatedVisibilityScope` 同理：47 个调用点显式传参是全项目惯例，收敛为 CompositionLocal 是大行为面改动。
- Rule: 审查"参数太多"时，删/内移任何参数前**先 grep 调用点是否显式传值**——显式传值 = 该参数承载跨调用方的状态共享意图，签名长度是接口设计的一部分（Compose 官方组件如 Scaffold 也是 10+ 参数）。签名瘦身建议在调用点确认前不可信；对共享过渡/VM 注入这类 lesson 高危区（#2/#29/#46/#62），宁可不改也不为"看起来更简洁"引入回归。

## 96. 设置 API 迁移：消费点可能经**字符串分发**绕过字段名 grep——per-source limit 经 `getSourceLimit("iTunes")` 有真实消费者
- D2 迁移 `AggregatedOnlineMetadataRepository.settingsFlow`（15 个旧 flow 的 combine + UNCHECKED_CAST）到新 `sourceConfigurations` API 前，grep `searchLimitMusicBrainz/ITunes/Netease/QQMusic` 只见 OnlineSourceSettings.kt 内部的 when 分发函数，判定为死路径（lesson 初稿），并在 2c 步骤 4 删除旧 flow。**步骤 5 前复查发现 `getSourceLimit("iTunes")`/`getSourceLimit("QQ Music")` 在 AggregatedOnlineMetadataRepository:212/219 的 flow 搜索路径真实调用**——per-source limit 不是死字段，消费点用**显示名**（"iTunes"/"QQ Music"）经 when 字符串分发，字段名 `searchLimitITunes` 从不直接出现在消费点，字段名 grep 必然漏。
- Rule: 判定"字段无消费"前，除了按字段名 grep，还要 grep **包裹它的访问方法**（`getSourceLimit`/`getLimit`/`limitFor` 等分发函数名）以及字符串键（"iTunes"/"musicbrainz"）；字符串分发把字段名从消费点隐藏，单查字段名会得出错误结论。迁移计划要按"方法名 + 字符串键"双维度验证；lesson 里标注"死路径"的结论在删除动作前必须复审（本 lesson 即因 2c 步骤 4 差点误删有消费者字段而修正）。
