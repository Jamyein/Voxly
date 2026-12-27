# 更新日志

本文件记录 Voxly 的所有重要变更。

格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，
版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)。

## [Unreleased]

## [1.8.0]

> 1.8 系列正式版，包含 1.8.0-beta1、1.8.0-beta3 的全部更新；以下为自 beta3 以来的改动。

### 变更

- **文件页根标签默认** — 未手动选择过视图时，单个白名单目录直接进入歌曲列表，多个目录进入目录总览，无目录时显示全部歌曲；手动切换后始终以手动选择为准。目录与歌曲列表各自保留滚动位置，回顶按钮和底栏显隐跟随当前标签。
- **目录总览改为分组列表** — 目录总览由卡片网格改为 Material 3 Expressive 分组列表：首尾行大圆角、Cookie9Sided 文件夹徽章、文件数胶囊，布局更紧凑。
- **元数据编辑器透明顶栏** — 顶栏统一为透明无底色，形状卡片模式下内容从返回 / 更多按钮后方滚动通过；沉浸式封面不再铺渐变遮罩，仅保留半透明圆形按钮。

### 修复

- **最短时长过滤失效** — 修复未配置白名单目录或白名单为空时最短时长过滤不生效的问题；各扫描策略现在解析元数据前统一过滤，短音频不再进入缓存。
- **沉浸式过渡遮挡按钮** — 修复元数据编辑器与专辑详情页共享封面飞入 / 返回时，顶栏返回 / 更多按钮被飞行封面遮住的问题。

## [1.8.0-beta3]

> 在 1.8.0-beta1 基础上的更新，聚焦个性化封面、扫描进度反馈与首帧流畅度。

### 新增

- **个性化封面设置** — 设置 → 外观新增「个性化」子页面，可分别为歌曲列表、元数据编辑、专辑列表、专辑详情、艺术家列表、艺术家详情六个页面选择封面形状，提供 35 种 MaterialShapes 形状（默认 Square 圆角方形）；选择即时生效并持久化，共享元素过渡会按两端页面所选形状逐帧形变。元数据编辑器的「动态专辑颜色」开关一并移入该页面。
- **沉浸式封面风格** — 元数据编辑页与专辑详情页新增「形状卡片 / 沉浸式封面」两种封面风格。沉浸式封面通栏贴顶、直角不裁切，内容面板以 28dp 圆角叠压封面底部；编辑器顶栏改为透明叠加并加顶部渐变，保证封面上的按钮与文字可读。
- **添加目录后的扫描进度** — 在扫描目录设置页添加白名单目录后，页面内显示扫描进度卡片：按「准备 / 查找文件 / 读取信息 / 保存」阶段展示进度，读取阶段显示已处理 / 总数与当前文件，可随时取消；完成后显示新增、更新、移除、失败统计并弹出 Snackbar。扫描状态由数据层持有，离开页面再返回仍能看到结果。
- **封面首屏预热扩展** — 歌曲列表与专辑 / 艺术家列表的首屏封面在后台预热；文件页目录卡片可见时预取该目录歌曲封面，打开目录首帧即可显示封面。

### 变更

- **悬浮导航条显隐动效** — 随滚动显示 / 隐藏时改为整条上浮进入、下浮退出，并叠加短淡入淡出；位移与透明度沿用当前 MotionScheme 的弹簧参数，保留对系统「减少动画」设置的支持。
- **封面形状与共享过渡统一** — 列表行、专辑网格、艺术家头像、详情页与元数据编辑器的封面形状改由个性化设置驱动，共享元素过渡在两端所选形状之间形变；唱片集（书脊）保持条形，不跟随「专辑列表」的形状设置。
- **设置项重排** — 扫描模式与在线搜索数量上限由图标分段按钮改为下拉菜单；元数据编辑器的动态专辑颜色开关从「外观」移入「个性化」。
- **字母索引条收窄** — 索引条宽度由 32dp 收窄至 20dp，列表尾部留白与索引条合并计算，不再额外挤窄网格列；专辑与艺术家网格的最小列宽相应调整。
- **元数据编辑器顶栏** — 移除顶栏标题文字，更多操作改为与返回按钮一致的圆形 tonal 图标按钮。

### 性能优化

- **封面加载首帧** — `CoverUriProvider` 新增同步 `peekCover` 与「无封面」负缓存，已预热封面首帧直接出图；Coil 请求统一由 `coverImageRequest` 构建并复用内存缓存 key；`AlbumArtImage` 在首帧同步探测内存缓存，消除已预热行的占位闪烁。
- **封面预热调度** — 首屏预热改为首个非空快照立即执行、后续列表更新 600ms 合并，扫描分批更新不再反复触发；预热请求按 URI 去重，避免同专辑多曲重复入队。
- **列表选择模式行复用** — 文件列表进入 / 退出选择模式时不再重建整行，避免封面与共享元素状态丢失导致闪烁。
- **扫描并行处理** — 并行解析支持取消传播与进度回调，为扫描进度卡片提供每文件粒度的进度数据。

### 修复

- **聚合列表不刷新** — 专辑 / 艺术家聚合的相等性比较纳入曲目列表内容，修复仅修改音轨号、碟号、标题或排序后列表不刷新的问题。
- **专辑详情碟号回退** — TagLib 读取的碟号缓存绑定到对应 `AudioFile` 快照，在编辑器中清除碟号后不再被旧标签值复活。
- **扫描取消 / 异常时的骨架屏** — `loadAudioFiles` 在 `finally` 中统一释放初始加载状态，取消或失败后不再卡在骨架屏。
- **无封面占位** — 封面解析完成但没有封面时直接显示稳定的无封面占位，不再停留在闪烁骨架。

## [1.8.0-beta1]

> 自 v1.7.4 起的累计更新，1.8 系列首个测试版。

### 新增

- **字母索引条** — 文件、专辑、艺术家列表在按名称排序时新增右侧 A–Z / 0 / # 索引条。点按字母可平滑跳转到该分组首项，按住拖动可连续定位并显示放大的字母气泡与触感反馈；当前字母随列表滚动高亮，没有内容的分组置灰且不可点击，列表不足一屏时索引条自动隐藏。索引字母与列表排序共用同一套排序键，保证字母与内容位置始终一致。
- **封面取色与缓存** — 从专辑封面提取主色、辅助色与强调色，并一次性生成浅色、深色两套主题配色。列表预取、内存 LRU 与磁盘缓存共享同一结果；元数据编辑器打开第一帧即可使用封面配色，编辑封面后即时刷新，切换深浅色无需重新计算，消除打开编辑器及共享元素过渡期间的主题跳变。
- **卡片式数据源设置** — 数据源配置改为独立子页面，以卡片管理每个在线源：拖动卡片调整「组合 / 歌词 / 封面」共用的全局优先级，卡片内勾选该源用于哪些场景，iTunes 卡片可直接选择商店区域。原先分散的三组入口合并为单一「数据源」入口。
- **独立扫描目录设置页** — 扫描目录设置改为完整子页面，按白名单 / 黑名单 / 维护分区展示，重新设计模式开关、添加按钮、目录卡片、空状态与数据库重建卡片，并适配手势导航栏的底部留白。
- **全新日志查看器** — 支持按日志级别（错误 / 警告 / 信息 / 调试）筛选、关键字搜索与匹配行数统计，区分普通日志文件与崩溃报告；可复制单行、分享、删除、导出日志及清理全部日志。
- **崩溃与 ANR 报告页** — 应用发生 Java 崩溃、原生崩溃、ANR 或异常退出后，下次启动进入统一的报告页面，可复制、分享或导出报告文件，并选择重启应用或退出。新增主线程卡顿冻结哨兵与启动时系统退出原因检查，合并官方 trace；报告页连续启动失败时自动回退到系统崩溃对话框。
- **歌词海报重做** — 提供「沉浸封面」「杂志编辑」「复古胶片」三种全新版式，支持 1:1 / 4:5 / 3:4 画幅、封面模糊 / 封面渐变 / 纯色背景、一键配色方案、自动装饰与水印开关，配置持久化保存；旧版海报配置自动迁移到新配置。
- **悬浮底部导航栏重新设计** — 改为中性色胶囊容器加单一主题强调色选中芯片：选中项图标放大至 1.08 倍、标签加粗，按住拖动时指示器形变为圆角更紧的「卵石」并轻微放大，松手后弹簧回位；随滚动隐藏 / 显示保留，并适配系统的减少动画设置。
- **元数据编辑器输入体验** — 输入框升级为 Material 3 Expressive 填充色调样式，聚焦时高亮并使用封面主题色；单行字段在聚焦且有内容时显示一键清空按钮；窄屏自动单列堆叠，宽屏才将相关字段两列并排。封面底部弹窗改为卡片分组并显示当前封面像素尺寸，「查看封面」改为全屏原图查看器，支持双指缩放、平移与双击 2.5 倍缩放。
- **选择模式过渡动效** — 文件列表进入 / 退出多选模式时，标题栏与行尾图标缩放淡入，工具栏滑入，并带轻触感反馈。

### 变更

- **Material 3 Expressive 视觉体系统一** — 文件、专辑、艺术家、元数据编辑器及在线搜索结果等页面统一采用角色色渐变占位、Cookie9Sided 徽章、28dp 圆角、Tonal 胶囊标签、以封面为主的列表行与弹性按压反馈；动效统一收口到 `MotionScheme.expressive()`，并新增对系统「减少动画」设置的支持（动画缩放为 0 时所有过渡折叠为单帧）。
- **字体与封面加载** — 界面默认字体改为内置 Google Sans Flex 可变字体（中文回退系统字体）；图片加载统一到 Coil 3，新增首屏专辑 / 艺术家封面预热，移除手动 LRU / 软引用 / 字节缓存。
- **列表排序规则统一** — 名称排序统一为一套规则：数字开头归入 `0` 组并按数值大小排序；拉丁字母与汉字按拼音 / 字母排序（忽略重音、空白和标点）；其他文字与符号归入 `#` 组并始终排在最后，未知项固定末尾。降序时字母、数字分组顺序保持稳定，`#` 组仍在最后。
- **下拉刷新改为「先展开再刷新」** — 列表顶部栏处于折叠状态时，先下拉展开顶部栏，继续下拉才触发刷新，减少浏览过程中的误触。
- **搜索体验统一** — 文件、专辑、艺术家页统一使用内联搜索浮层，直接在已加载的曲库数据上做对中文友好的子串匹配，并遵循白名单 / 黑名单 / 最短时长过滤；不再使用底部弹窗式搜索。
- **多艺术家分组与单一过滤源** — 专辑 / 艺术家聚合改为基于名称的键（按艺术家分隔符拆分），白名单、黑名单与最短时长过滤集中到同一过滤数据源，文件、歌曲与搜索页结果保持一致。
- **QQ 音乐数据源升级** — 搜索与歌词改为统一的 `musicu.fcg` POST 接口，移除旧 GET 接口与 `zzcSign` 流程；支持加密歌词（QRCode / verno 包装）解码为 LRC；搜索词自动附带艺术家，减少翻唱与错配。
- **在线搜索结果与排序改进** — 搜索结果在后台完成排序并分批显示（前 5 条立即出现，之后每 200ms 或累计 10 条刷新）；排序依次依据相关度档位、数据源优先级与信息完整度。匹配前统一繁体 / 简体、大小写与空白，并在计算相关度时忽略标点。
- **设置项精简与重排** — 日志功能改为始终开启，移除文件 / 控制台 / 崩溃日志开关；艺术家分隔符弹窗改为可即时增删的输入 Chip 设计；数据源、扫描目录与设置行统一为同一套卡片 / 分段控件样式。
- **系统与依赖升级** — compileSdk / targetSdk 升至 37，升级 Compose BOM、Material 3 1.5.0、Navigation 3、Room、OkHttp、Retrofit、Hilt、Gradle 等依赖；debug 构建使用 `.debug` 包名后缀，可与正式版并存安装。

### 性能优化

- **冷启动与曲库渲染** — 专辑 / 艺术家聚合投影持久化到 Room，并通过内容指纹校验；应用作用域的 Eagerly 投影在 ViewModel 之前就绪，冷启动可直接从缓存渲染曲库，不再先闪过空列表。刷新分为按需 / 增量 / 强制三种策略。
- **扫描与索引更新路径** — 过滤条件在元数据补全前执行，减少无效解析；SAF 目录枚举合并查询、目录变更触发更细粒度更新、冷启动让路、保存去重，并拆分专辑 / 艺术家聚合与索引更新中的重复计算。
- **批量编辑刷新合并** — 批量编辑元数据时，多个文件的更新事件通过合并通道汇总，列表空闲后只刷新一次；单条编辑仍即时更新。
- **编辑器与日志页卡顿修复** — 打开元数据编辑器只执行一次 TagLib 解析；选图 / 拍照后的读取与转码移到 IO 线程；日志筛选改为 ViewModel `StateFlow`、后台调度与搜索防抖，行数统计和列表键不再每次重组重复计算。
- **界面动画与重组优化** — 底部导航常驻组合、进出真正走动画；跳转前从内存缓存同步读取封面，不再等待 IO；书脊页、滚动条、骨架屏减少整屏重组与跳变，骨架屏共享单一时钟；封面请求按 key 复用缓存并默认关闭 crossfade；数据源拖拽去掉 O(n²) 计算。
- **文件写入加速** — 大文件快照改为 `FileChannel` 零拷贝循环并执行 fsync，元数据保存完成后恢复原文件 mtime，避免保存后缓存失效、触发全量重读与 MediaStore / ReplayGain 连锁重扫（大 FLAC 文件提速明显）。
- **在线搜索与歌词预取** — QQ 音乐网络请求与歌词解密全部移到 IO 线程；歌词预取限制并发，结果合并改用 HashMap 去重，避免搜索时界面卡死。

### 修复

- **添加扫描目录后文件页不显示数据** — 修复目录选择经 DataStore 异步同步、在合并窗口内扫描仍读到旧目录集合，继而走版本短路跳过扫描的问题。现在添加白名单目录后文件页立即显示目录卡片与内容，移除目录后对应内容立即更新；骨架屏在扫描取消或异常时也能正确释放，不再卡住。
- **元数据写入的数据安全** — 元数据保存改为「临时文件 + rename」原子替换，并按文件路径加锁串行化编辑器 / 批量编辑 / ReplayGain / 歌词四个入口的写入，避免并发写入冲突及进程中途退出导致音乐文件损坏；SAF 原地更新改为「先建后删」，创建失败时不再丢失原文件。
- **缓存命中导致歌词等详细字段丢失** — 修复缓存命中路径跳过解析后歌词为空，以及作词、作曲、原唱、备注、音轨号 / 碟号、自定义字段未进入缓存与编辑器的问题；这些字段现在会完整保留并显示在编辑器中。
- **封面共享元素过渡闪烁** — 封面形变改用 `OverlayClip` 逐帧裁剪，并通过 `CoverTransitionBridge` 在返回时同步复用详情页已加载的 `Painter`，修复进入编辑器、专辑 / 艺术家详情及预测性返回时封面首帧闪烁或占位突现；艺术家名称过渡改用 `sharedBounds` 缩放，避免省略号与全名之间跳动。
- **列表与搜索竞态** — 修复取消歌词 / 封面搜索后旧请求仍回写结果或弹出错误提示的问题；修复内存压力监听双重检查锁未判空的真实缺陷。
- **返回根页面崩溃** — 修复顶层导航从根路径弹栈时可能抛出 `NoSuchElementException` 的崩溃。
- **在线搜索异常** — 修复网易云 / QQ 音乐结果缺少专辑信息、空专辑名覆盖歌曲名的问题；修复 QQ 音乐网络与歌词解密阻塞主线程导致加载转圈或 ANR。
- **ReplayGain 写入与读取一致** — 统一 ReplayGain 写入路径并对齐读写字段，避免重复写入与读取到不一致的字段。
- **语言切换与本地化** — 修复选择「跟随系统」语言后下拉入口消失、无法再次切换语言的问题；将海报设置、封面形状、编辑历史等硬编码中文迁入字符串资源，确保即时切换语言与海报导出文案正确跟随。
- **NDK 解码与响度计算稳定性** — 解码器与 EBU R128 入口增加声道数、采样率校验，按实际声道数动态分配缓冲区，修复多声道音频越界读写与除零崩溃；FLAC 解码改用 `std::vector`，避免 OOM 时直接终止进程。
- **其他交互修复** — 修复数据源卡片重排后长按拖动抓错数据源、预测性返回过渡中指针拦截区域覆盖不完整及多项设置行状态问题。

### 移除

- **旧版歌词海报模板** — 卡片 / 极简 / 拼贴等旧版模板由三套新版式替代，旧配置自动迁移。
- **旧版 FTS4 搜索表与底部弹窗搜索** — 数据库迁移中移除 FTS4 虚拟表及同步触发器，搜索改用内联浮层直接过滤曲库。
- **日志开关** — 「启用日志」及文件 / 控制台 / 崩溃日志开关全部移除，日志始终记录。
- **悬浮底栏开关** — 底部导航统一为悬浮胶囊栏，移除标准 NavigationBar / 悬浮底栏的切换设置。
- **Paging 3 分页依赖** — 移除 Paging 3 与增量分页加载相关代码，改由完整的曲库投影驱动列表。

## [1.7.4]

### Fixed

- **8 critical + 10 high code-audit findings resolved across the codebase.**
- **CR-1: NDK decoder readSampleData zero-copy bug** — `AMediaExtractor_readSampleData` called with buffer size 0, decoder decoded uninitialized memory. Changed to `bufSize`.
- **CR-2: JNI function name mismatch** — C++ exported `nativeDecodeFileGain` but Kotlin declared `decodeFileGain`, causing `UnsatisfiedLinkError` at runtime. Renamed symbol and updated linker version script.
- **CR-3: Stack buffer overflow in decimation path** — Removed fixed-size `batchBuf[16384]`, feeds PCM directly to ebur128 from codec output buffer.
- **CR-4: MediaExtractor FD leak** — Extractor never released in success paths, leaking ~10k FDs per large scan. Extracted shared `decodeFile()` with `try-finally` lifecycle management.
- **CR-5: Silent album gain 0dB fallback** — When `nativeGetAlbumGain` returned null, album gain silently defaulted to 0 dB. Falls back to energy-average now.
- **CR-6: PCM data loss on >8MB decoder output** — Batch copy replaced with chunked-read loop flushing between iterations.
- **CR-7: Non-reentrant Mutex deadlock** — Removed deprecated `loadAudioFiles()` that wrapped `scan()` in the same `scanMutex`.
- **CR-8: Fragile album-scan freshness check** — Replaced `trackScanners.size == trackGains.size` with `all { scanner != null }` for correct mixed cache/fresh results.
- **HI-1: Decoder loop infinite hang** — Added consecutive-error counter with 100-try abort.
- **HI-2: Missing JNI exception checks** — Added `ExceptionCheck` after `GetShortArrayRegion`, `SetDoubleArrayRegion`, `GetLongArrayElements`.
- **HI-3: Channel count change ignored** — Aborts decode instead of silently using stale channel count.
- **HI-4: God ViewModel refactoring** — Extracted `MetadataSaveCoordinator` from 1072-line `MetadataEditorViewModel`.
- **HI-5: Large composable breaking** — Extracted `MetadataEditorTopAppBar` and `MetadataEditorLaunchers` from 1007-line screen.
- **HI-6: Dead code in navigation** — Removed unused `computeTransition` + `TransitionType` (50 lines).
- **HI-7: Channel leak on source error** — Wrapped 4 source `launch` blocks in `try-finally` to guarantee channel closure.
- **HI-8: Extraneous TagLib I/O on cache hit** — Cache-hit path skips TagLib parsing when `includeAlbumArt=false`.
- **HI-9: Sequential DataStore `.first()` storm** — Combined 15 individual settings flows into a single `StateFlow` via `combine()`.
- **HI-10: Missing navigation tests** — Added `TopLevelNavigationTest` with 6 test cases for backstack, pop, and multi-tab behavior.

## [1.7.3]

### Added

- **Floating bottom navigation bar now hides on scroll-down and reappears on scroll-up.**
  The pill-shaped floating bottom bar (and the standard M3 NavigationBar
  variant) now slides out of view when the user scrolls the active list
  (Files / Albums / Artists) down, and slides back in when they scroll up.
  The bar also re-appears whenever the user lands at the top of a list.
  Implementation follows the official M3 app-bars pattern
  (`kb://android/develop/ui/compose/components/app-bars`) — since M3 does not
  ship a `BottomAppBarScrollBehavior` (only the top-app-bar variant), the
  equivalent is wired by hand: a shared `BottomBarVisibilityController`
  receives scroll deltas from each screen's `NestedScrollConnection` and
  the `Scaffold`'s `bottomBar` slot wraps its content in
  `AnimatedBottomBarContainer`, an `AnimatedVisibility`-based slide-in /
  slide-out container. The collapsing top-app-bar scroll behavior is chained
  with the new hide/show connection via `chainNestedScrollConnections`, so
  both behaviors react to the same scroll gesture.
- **M3E Floating Pill / Capsule bottom navigation bar** as an alternative
  to the standard M3 `NavigationBar`, toggleable from settings. Uses the
  expressive pill / capsule shape from Material 3 Expressive.
- **EBU R128-compliant album gain** in the native libebur128 scanner.
  Computed via `ebur128_loudness_global_multiple` for true multi-track
  loudness integration. Adds a `nativeGetAlbumGain` JNI bridge,
  true-peak support, null-safety hardening, and album-grouping-aware
  cache keys.
- **Track-level / album-level scan events** for ReplayGain. `ScanStatus`
  now exposes `TRACK_COMPLETED` and `ALBUM_COMPLETED` per-track /
  per-album events, with a single terminal `COMPLETED` guaranteeing no
  duplicate completion callbacks and a progress-semantics fix in the
  helper `ALBUMS` mode.
- **`AlbumGroupingProvider` with cache-first album grouping.** Replaces
  disk reads during scan aggregation with a Room-backed projection DAO;
  the helper `ALBUMS` mode reuses the same provider. Includes DI wiring
  and unit tests covering fallback / chunking paths.
- **`skipExisting` ReplayGain scan mode.** A scan started with
  `skipExisting` reuses the cached result for any file already in the
  cache, dramatically shortening re-scans and library touch-ups.
- **Chainable `MediaQueryDispatcher` builder** for MediaStore-backed
  scans. Composes `MediaStore` queries through a fluent Builder,
  enabling incremental `DATE_MODIFIED` filtering and progressive
  emission without re-implementing the cursor lifecycle for each query
  variant.
- **SAF tree watcher with G1 orphan detection** across SAF-backed
  libraries. Reacts within milliseconds to external file additions /
  removals without polling.
- **`FilesBatchUpdated` event stream + cross-screen refresh sync.**
  Scan results stream add / remove / update deltas (`albumDiff`,
  `artistDiff`) to every consumer through a single broadcast channel,
  eliminating the full-list-replacement pattern in `LazyColumn`
  consumers.
- **Albums / Artists pages: search icon + pull-to-refresh** matching
  the existing Files-page UX.
- **FlexBox wrapping layout** via the `foundation-layout` artifact for
  adaptive row / wrap content. Enables the slot-table link-buffer
  composer flag in `Application.onCreate` for faster first-frame
  composition.
- **OkHttp 5.4 `EventListener`** wired to the existing `FileLoggingTree`
  so network errors (cache misses, connect / call / response body
  metrics) appear in logcat alongside scan errors.
- **Paging `totalCount` caching.** `AudioFilePagingSource` now caches
  `totalCount` across pages and refreshes on `LoadType.REFRESH`,
  removing redundant count queries during incremental pagination.

### Changed

- **Files / Albums / Artists pages now show adaptive grids on large screens.**
  On tablets, foldables (unfolded), and desktop-width windows, each page
  renders a single-pane adaptive grid instead of a side-by-side list-detail
  layout. Column count is calculated automatically based on container width
  via `GridCells.Adaptive`. Clicking an item navigates to the respective
  detail screen rather than opening a second pane:
  - **Files** page: audio files and directory overview both use
    `LazyVerticalGrid` + `GridCells.Adaptive(300.dp)` for directories
    and all-audios tabs. Click a file → metadata editor; click a directory →
    directory content.
  - **Albums** page: regular sort stays with `GridCells.Adaptive(160.dp)`;
    year-sort now renders year-group headers spanning the full grid row
    with `AlbumGridItem` cards beneath.
  - **Artists** page: changed from `LazyColumn` to
    `LazyVerticalGrid` + `GridCells.Adaptive(160.dp)` with new square-avatar
    `ArtistGridItem` cards.
  - Downlevel (phones, portrait foldable): the original side-by-side
    `ListDetailPaneScaffold` is preserved.
- **`ScanRepository` infrastructure moved to the domain layer.** The
  scan pipeline and the legacy `LibraryDataHolder` migrated from
  `data/` to `domain/`, mirroring the BoomingMusic layered architecture
  so the data layer can stay focused on Room / SAF / cache concerns.
- **Adaptive top-level navigation now uses the common-ui
  `Scaffold + NavigationBar` recipe**, with `WindowInsets(0)` on the
  outer Scaffold so the top app bar reaches the status bar and
  gesture-nav areas stay immersive.
- **QQ Music search migrated to the POST API with `zzcSign` signature**,
  with a GET fallback path for environments where the signed POST is
  unavailable.
- **`OnlineSearchSorter` rewritten with Levenshtein distance** for
  relevance scoring across MusicBrainz / NetEase / QQ Music results.
- **Compose stability, Room queries, and coroutine-dispatch patterns
  tuned.** Removed 45+ redundant `stateIn()` wrappers, switched hot
  Room queries to `Dispatchers.IO`-bound flows, and tightened
  `@Stable` / `@Immutable` annotations on shared models.
- **ReplayGain scanner performance hardened.** `EBUR128_MODE_HISTOGRAM`
  enabled for faster `loudness_range`; a `Semaphore` limits concurrent
  scans to prevent codec starvation; `scanQuality` downsampling
  delivers faster hi-res analysis (with PCM-level downsampling
  replacing decoder-format modification); a `CodecPool` reuses
  `MediaCodec` instances across same-format files with proper
  `flush` on stopped codecs and `closeAll` cleanup.
- **ReplayGain decoder selection strictly follows the Android docs.**
  Uses `findDecoderForFormat` instead of `createDecoderByType` for
  proper codec selection. MIME is overridden from `audio/raw` to the
  file-extension-suggested compressed format on a clean `MediaFormat`
  that includes sample rate and channel count.

### Fixed

- **Bottom-bar hide direction is now page-down / page-up instead of reversed.**
  The initial sign in `BottomBarVisibilityController.onPreScroll` was
  inverted — `shouldShow = dy < 0f` produced "hide on scroll-up, show on
  scroll-down" on actual devices, the opposite of the standard M3
  bottom-app-bar pattern. Flipped to `shouldShow = dy > 0f` (hide when
  the user drags the list downward to read more, show when they pull it
  back up to navigate). The accompanying KDoc now documents the
  verified `available.y` sign convention for `NestedScrollConnection`.
- **Song list now updates immediately after editing metadata.**
  Saving a metadata change in the editor updates the file's title, artist,
  album, cover, etc. in the Files / Albums / Artists lists without requiring
  a manual refresh or app restart. Previously, the song list could stay stale
  until the user navigated away and back, or pulled to refresh.
- **ReplayGain scan no longer appears to hang.**
  Starting a ReplayGain scan from the metadata editor finishes in seconds for
  a single track and no longer takes many minutes for "scan album" mode.
  The scanning indicator now transitions to the result as soon as the scan
  completes, even if all tracks in an album failed to decode.
- **ReplayGain cache no longer serves garbage results.** Non-finite
  gains are rejected at insert time; `pendingReplayGainInfo` null
  overwrite is guarded; album-grouping falls back to `albumArtist`
  then `artist`.
- **ReplayGain album scan reports accurate progress.** Filters by
  source album; always emits terminal `COMPLETED`; disposes the helper
  scope; updates the "remaining" list after the aggregator fallback;
  only marks the scan complete on the terminal `COMPLETED` event.
- **ReplayGain auto-refreshes the metadata editor UI on scan
  completion** and preserves the scan result across save and
  clear / rescan cycles so users no longer have to re-scan after
  editing metadata.
- **ReplayGain falls back to the original format** when the FLAC
  decoder fails at runtime on emulators, so scans succeed even when
  the system codec is missing.
- **ReplayGain scanner no longer leaks resources** — close-out paths
  release `MediaCodec` / extractor / `FileDescriptor` handles; cached
  tracks are excluded from album-gain aggregation.
- **Audio file cache uses path as the sole identity key**, with
  change events emitted via `SharedFlow` to prevent conflation drops
  during high-frequency scans. Post-save cache sync moved to
  `applicationScope`.
- **Album detail navigation from the artist page** now resolves to the
  correct album rather than the first item.
- **Whitelist directory songs sync after external deletion** — files
  removed from a whitelist path while the app is open are pruned on
  the next scan instead of lingering in the cache.
- **Launcher icon sizing and foreground color** corrected for adaptive
  icon masks on Android 13+.
- **CI: `CommitBuild` APK resolution is now robust** against
  intermediate path changes — uses the final APK path directly,
  handles `-PbuildAbi` correctly, and the workflow YAML is
  consistently indented.

### Removed

- **`LibraryDataHolder`** (legacy in-memory scan cache) — fully
  replaced by `ScanRepository` in the domain layer.
- **CI `-Pandroid.injected.build.abi`** internal property — replaced
  by the documented `-PbuildAbi` Gradle property.

## [1.7.2]

### Added

- **Adaptive layouts** for the file browser and metadata editor, supporting
  phones, foldables, and tablets side-by-side.
- **Albums and Artists views** with dedicated browsing tabs, pull-to-refresh,
  and a search entry point that matches the existing Files page search.
- **Lyrics poster generator** with four visual templates (classic, immersive,
  typography, collage) and a style selector.
- **Online metadata search** across MusicBrainz, NetEase, and QQ Music, with
  automatic artist / album / cover / lyrics merging.
- **Translated lyrics** are merged with original lyrics in dual-line LRC
  format for NetEase and QQ Music results.
- **Native ReplayGain** via libebur128 (JNI) with Kotlin fallback for devices
  where the native scanner cannot load.

### Changed

- **Scan pipeline rewritten.** Incremental scans now use `MediaStore`'s
  `DATE_MODIFIED` filter, the SAF tree watcher, and a periodic ContentObserver,
  reducing full-library scan times substantially for typical libraries.
- **Diff-based album / artist updates.** LazyColumn consumers now receive
  granular add/remove/update events instead of full-list replacements,
  reducing UI recomposition work.
- **Navigation rewritten** on top of Navigation 3 with an adaptive
  `ListDetailPaneScaffold` and a Material 3 Expressive bottom navigation bar.
- **OkHttp 5.4 instrumentation** wired to the existing file logging tree so
  network errors now appear in logcat alongside scan errors.

### Removed

- **WorkManager-based periodic scan.** Replaced by the SAF tree watcher and
  ContentObserver, which react faster and don't require WorkManager initialization.

## [1.7.1]

### Added

- Initial public release.

[Unreleased]: https://github.com/Jamyein/Voxly/compare/v1.8.0...HEAD
[1.8.0]: https://github.com/Jamyein/Voxly/compare/v1.7.4...v1.8.0
[1.8.0-beta3]: https://github.com/Jamyein/Voxly/compare/v1.8.0-beta1...v1.8.0-beta3
[1.8.0-beta1]: https://github.com/Jamyein/Voxly/compare/v1.7.4...v1.8.0-beta1
[1.7.4]: https://github.com/Jamyein/Voxly/releases/tag/v1.7.4
[1.7.3]: https://github.com/Jamyein/Voxly/compare/v1.7.2...v1.7.3
[1.7.2]: https://github.com/Jamyein/Voxly/compare/v1.7.1...v1.7.2
[1.7.1]: https://github.com/Jamyein/Voxly/releases/tag/v1.7.1
