# AGENTS.md

This is a **living knowledge base**, not a static config. Every entry has one purpose: prevent an agent from making a preventable mistake. Entries are added from hard-earned debugging sessions and removed when the codebase evolves past them.

## Knowledge Distillation

**How entries get in**: An agent hits an error, finds the real root cause (not the surface symptom), and — only if it passes the admission filter below — writes a rule general enough to prevent future occurrences. Entries in `lesson.md` and AGENTS.md come from this same process. Trivial or already-covered errors are the norm; entries are the exception.

**How entries leave**: When a dependency version changes, code is refactored, or a framework fix makes a workaround obsolete — the stale entry must be removed or updated. Outdated instructions are worse than none.

**What stays out**: Generic software advice ("write clean code"), obvious language conventions, long tutorials. If an agent wouldn't likely miss it, don't write it.

### lesson.md update protocol (quality-gated, not mandatory-all)
Record **only high-value lessons**. Not every error earns an entry — the file's value is density, and every entry must be likely to prevent a future mistake.

When any error occurs (build break, crash, test failure, wrong behavior):
1. **Diagnose root cause** — dig past the surface symptom. Ask: "What coding pattern or knowledge gap caused this?"
2. **Extract a general rule** — express the fix as a reusable principle, not a one-off patch.
3. **Apply the admission filter** — append to `lesson.md` ONLY if ALL of these hold:
   - **Non-obvious**: the root cause is a knowledge gap or surprising behavior a future agent would likely get wrong — not a typo/syntax slip the compiler already points at directly.
   - **General**: prevents a whole class of errors, not this one instance.
   - **High rediscovery cost**: silent wrong behavior, data loss, ANR/crash, or a long debugging session. A 5-minute fix with an obvious stack trace doesn't qualify.
   - **Not already covered**: verify against existing `lesson.md`/AGENTS.md entries (same class, not just similar symptom). Same class → skip, even if the instance differed.
4. **Merge, don't stack**: if the lesson belongs to an existing theme, merge into it (one line) instead of appending a new numbered entry. Keep the file compressed — periodic full compression is expected.
5. Format: `N. [Root cause / what went wrong]. Rule: [Preventive principle].`

**Skip without entry**: trivial typos caught by the compiler in seconds; one-off environment issues (file locks, daemon caches) when a generic rule already exists; tool quirks whose documented workaround already covers the case.

**Enforcement**: A `.githooks/pre-commit` hook warns when source files change without updating `lesson.md`. The warning is a reminder to run the admission filter, not a demand that every change produce an entry. Run `git config core.hooksPath .githooks` on fresh clones to enable it. If `build_verify.bat` detects a compile failure, it also prints a reminder.

## Read first (mandatory session checklist)
**Before any code changes, do this in order:**
1. **Read `lesson.md`** — must load it into context with the Read tool before any code changes. Skipping this will re-introduce known errors.
2. **Review AGENTS.md versions table** — verify Compose BOM / Kotlin / AGP versions match `build.gradle.kts`
3. **Lint is non-blocking**: `abortOnError=false`. Ignore lint warnings; focus on compile errors only.
4. This file `repomix-output.xml` contains all the files in the repository combined into one. If user want to refactor the code, please review it first.

**During the session, on every error:**
- Diagnose root cause immediately (before fixing). Append to `lesson.md` only if it passes the admission filter above — most errors won't.

**At session end / before commit:**
- Re-scan the session's errors against the admission filter: add or merge what passes, skip what's covered or trivial. The default is NOT to write an entry.

## Project map
- **Single app module**: `app/` (root `foundation/`, `domain/` dirs are stale build artifacts — ignore)
- **Package**: `com.voxly`, entrypoint `MP3TagApplication.kt`
- **Source tree**: `app/src/main/java/com/voxly/`
  - `core/util/` — utilities (CrashHandler, LogManager, etc.)
  - `data/` — `local/` (Room, DataStore, SAF), `remote/` (Retrofit APIs), `lyrics/`, `repository/`
  - `domain/` — `model/`, `repository/`, `usecase/`, `util/`
  - `presentation/` — `navigation/`, `screens/`, `theme/`, `ui/`, `components/`, `viewmodel/`
  - `di/` — Hilt modules

## Key versions (verified from build.gradle.kts)
| Component | Version |
|-----------|---------|
| AGP | 9.2.1 |
| Kotlin | 2.4.0 (via AGP built-in + Compose/Serialization plugins) |
| Gradle | 9.4.1 |
| KSP | 2.3.9 (KSP2 semver — supports current Kotlin) |
| Compose BOM | compose-bom-beta 2026.07.01 |
| Material3 | 1.5.0-alpha25 (overrides BOM) |
| Compose Animation | 1.11.4 (overrides BOM) |
| Foundation-layout | BOM-resolved (separate artifact for FlexBox/Grid APIs) |
| Navigation3 | 1.1.5 |
| adaptive-navigation3 | 1.3.0-rc01 |
| Hilt | 2.60.1 (requires `kotlin-metadata-jvm` override — see lesson #2) |
| Room | 2.8.4 (KSP, not kapt) |
| Coil | 3.5.0 |
| Retrofit | 3.0.0 |
| OkHttp | 5.4.0 |
| taglib (Kyant0) | 1.0.6 |
| NDK | 29.0.14206865 |
| CMake | 4.1.2 |
| minSdk / targetSdk / compileSdk | 30 / 36 / 37 |
| Java | 21 (toolchain + compileOptions) |

## Commands
- Full build: `./gradlew build`
- Fast Kotlin compile check: `./gradlew compileGithubDebugKotlin` (or `build_verify.bat` on Windows)
- Debug build: `./gradlew assembleGithubDebug`
- Release build: `./gradlew assembleGithubRelease` (requires signing)
- Shrink/mapping diagnostics: `./gradlew :app:minifyGithubReleaseWithR8`
- Unit tests: `./gradlew testGithubDebugUnitTest`
- **lint is non-blocking** (`abortOnError=false`, `warningsAsErrors=false`)

## Signing & CI
- Release/dist builds fail at configuration time if unsigned (GradleException in build.gradle.kts:152-161)
- Local signing: set `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_PASSWORD`, optional `RELEASE_KEY_ALIAS` in `local.properties`
- CI signing: env vars `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_PASSWORD`, `SIGNING_KEY_ALIAS` (default: voxly)
- CI keystore: `SIGNING_KEYSTORE_BASE64` secret → decoded to `app/voxly-release.keystore`
- CI workflows: CommitBuild (JDK 21, push to main/dev + PRs to main), NightlyBuild (manual), ReleaseBuild (manual, JDK 25)
- **ABI split**: `build.gradle.kts` includes `arm64-v8a` only by default (no universal APK). minSdk=30 means no 32-bit-only devices exist; NDK 29 deprecates `armeabi-v7a`. The `-PbuildAbi` Gradle property is **comma-separated** (e.g. `-PbuildAbi=arm64-v8a,x86_64`) and a single invocation produces one split APK per ABI. CI defaults to `arm64-v8a` via `-PbuildAbi=arm64-v8a` (ReleaseBuild, NightlyBuild) or both arm64-v8a and x86_64 (CommitBuild for emulator/Chromebook testers) and finds APKs in `app/build/outputs/apk/github/{release,debug}/`.

## Native ReplayGain (NDK)
- NDK/CMake is enabled: `libebur128` (pure C, ~50KB .so)
- **Dual-engine**: Native (default) + Kotlin fallback. `UnsatisfiedLinkError` is `Error` not `Exception` — wrap with `Throwable` handling.
- `@CriticalNative` for primitive-only JNI methods (minSdk=30 OK).
- CMake flags: `-fno-exceptions`, `-fno-rtti`, linker version script, 16KB page size.
- `ENABLE_LINKER_WARNINGS_AS_ERROR` CMake option enabled via `gradle.properties`.

## Crash / ANR catching
- **Flow**: Java crash → `CrashHandler` (uncaught) saves `crash_*.log` + persistent pending marker (SharedPreferences `commit`, must be on disk before SIGKILL) → launches `CrashReportActivity` → `killProcessAfterDelay()`; the main thread is DEAD so the page cannot run in the dying process — system_server recreates it in a fresh process (startActivity binder must land BEFORE the kill, hence the delay). Freeze (≥5s main-thread stall after a 10s startup grace) → `MainThreadWatchdog` saves `anr_*.log` with an all-threads dump + pending marker → page shown on NEXT launch via `MainActivity.onCreate` consuming `CrashReporter.consumePendingReport()`. System ANR/native crashes (`ApplicationExitInfo.REASON_ANR/CRASH_NATIVE`) that nobody recorded → `CrashReporter.checkPreviousExit()` in `Application.onCreate` converts them. Reports are read from the intent extra (path), NOT from the pending slot, and acknowledged on display (`acknowledgeReport` → `last_ack_ts` prevents re-showing old exits).
- **Hard rules** (breaking any kills recovery or boot-loops the device): `CrashReportActivity` must stay **Hilt-free** (fresh process, no singletons safe); keep the launch flags `NEW_TASK|CLEAR_TASK`; keep `killProcessAfterDelay` ordering; keep the persistent `crash_page_attempts` counter (`shouldLaunchCrashPage`, cap 2) — without it a crash-page render bug loops forever across process recreations (the in-process `showingCrashPage` guard does NOT survive process death); report files use `crash_`/`anr_` prefixes and `LogManager.getCrashFiles()` returns BOTH.
- **The crash page is ONE-SHOT** (each event shows it at most once): it acknowledges on display (`acknowledgeReport` anchors `last_ack_ts` past the causing exit — `max(lastAck, fileMtime, now)`), clears the persistent pending marker, and `CrashReportActivity.onCreate` calls `isAlreadyShown` to `finish()` immediately if an already-acked report is ever re-launched (task restore / recreation). Never re-show a seen report; never gate the first show on anything but the pending marker / ack state.
- `ApplicationExitInfo` is a **top-level class** `android.app.ApplicationExitInfo` (NOT `ActivityManager.ApplicationExitInfo`); `REASON_*` constants and `getReason/getTimestamp/getTraceInputStream` live on it (lesson #72).

## Testing
- Unit tests in `app/src/test/`: JUnit 4, MockK, Turbine (`app.cash.turbine`), `kotlinx-coroutines-test`
- Instrumentation tests in `app/src/androidTest/`: Compose UI test + Espresso
- **Not** in root `tests/` dir

## Framework pitfalls
- **Navigation3**: Routes are `@Serializable` data classes/objects implementing `NavKey`. `NavDisplay` + `TopLevelBackStack`. Shared element transitions use `SharedTransitionLayout`.
- **Hilt + WorkManager**: Default `WorkManagerInitializer` is disabled in manifest; `HiltWorkerFactory` is used.
- **Opt-in required**: `@OptIn(ExperimentalMaterial3ExpressiveApi::class)` on all MD3 Expressive composables; Tooltip/`ExperimentalMaterial3Api` APIs need `ExperimentalMaterial3Api` too. Compiler arg: `-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi`.
- **Coil3**: `SingletonImageLoader.Factory` on Application. All `ImageRequest.Builder` must call `.size(px)` — never rely on View layout for size inference.
- **Single flavor** "github" (default). No other build flavors.
- **No version catalog** — deps declared inline in app/build.gradle.kts.
- **KSP** replaces kapt for all annotation processing (Hilt, Room).
- **`OverlayClip`** (`sharedElement`/`sharedBounds` 的 `clipInOverlayDuringTransition`) is a **public interface** with a per-frame hook `getClipPath(state, currentBounds, layoutDirection, density)` — the canonical way to morph a shared element's clip shape during transitions (frame-accurate, transition-scoped, zero gating). Implement it reusing a single `Path` (zero-allocation; `Morph.toPath(progress, path)` rewinds in place) and offset to the overlay coordinate space (`bounds.topLeft`). Keep the settled local `Modifier.clip(...)` **outside** `sharedElement` (before it in the modifier chain) so it isn't recorded into the overlay and doesn't intersect the morph clip. (Prior note saying it's not constructible was stale.)
- **Shared-transition handoff seam**: the moment a shared-element match configures, the source stops rendering (`renderOnlyWhenVisible`) and the overlay takes over rendering the target — if the target's content isn't pixel-identical to the source (placeholder / different URI / smaller decode size upscaled), predictive-back's finger-controlled slow start makes the 1-2 frame seam a visible flash. Fix pattern: **`CoverTransitionBridge`** — the editor publishes its loaded `Painter` (Coil 3 `AsyncImage.onSuccess` param is `AsyncImagePainter.State.Success`, use `.painter` directly) keyed by filePath; rows draw it synchronously on top. Never rely on URI alignment or decode-size constants for handoff continuity.
- **`ExpressiveScaffold`** must disable default insets: `WindowInsets(0, 0, 0, 0)`.
- **`ExpressiveTopAppBar`** uses status bar insets only (top + horizontal).
- **FlexBox** (`foundation-layout` artifact): Requires `@OptIn(ExperimentalFlexBoxApi::class)` + `import androidx.compose.foundation.layout.ExperimentalFlexBoxApi`. Config DSL uses `direction(FlexDirection.Row)`, `wrap(FlexWrap.Wrap)`, `justifyContent(FlexJustifyContent.Start)`, `alignItems(FlexAlignItems.Center)`, `gap(dp)`.
- **SlotTable link buffer**: Set `ComposeRuntimeFlags.isLinkBufferComposerEnabled = true` in `Application.onCreate()` BEFORE `setContent()`. Requires `@OptIn(ExperimentalComposeApi::class)`. Must add `-assumevalues class androidx.compose.runtime.ComposeRuntimeFlags { boolean isLinkBufferComposerEnabled return true; }` in proguard-rules.pro to prevent R8 compile-time evaluation from forcing it false in release builds.
- Theme uses `MotionScheme.expressive()`, dynamic colors (Android 12+), MD3 Expressive color schemes.

## Workflow rules
- Keep project lightweight and the root directory tidy.
- New dependencies require user approval with performance impact noted.
- For refactors/new features, start with single-file changes; only add new files/dirs if necessary.
- For tasks with more than 3 steps, ask clarifying questions during planning phase.
- Large tasks: split into subtasks and run subagents in parallel.
- Use skills, MCP tools, and official docs for library/tool questions.
- Baseline Profile exists at `app/src/main/baseline-prof/baseline-prof.txt` — keep it updated when adding hot paths.
