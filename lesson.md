# Lessons Learned

> 压缩 2026-08-09（第三次）：96 条目 → 15 主题。旧编号在 git history 中。

## 1. JNI / native
- `@CriticalNative` 用于 companion 方法是实例级 → release ART verifier 拒绝；用 `@FastNative` 或静态 native 类。
- version script `local: *` 剥掉 `.dynsym` 的 JNI 符号（`strings` 不可信）——`llvm-nm -D | grep Java_` 验证；JNI 改动必须跑 release R8 + release APK（debug 会漏）。

## 2. Hilt / DI
- `@AssistedInject` VM 不要默认 `= hiltViewModel()`——从 nav entry 传实例；VM 中 `Context` 必须 `@ApplicationContext`；VM 不能注入 VM（helper 用 `@Inject` + 自有 scope，owner 在 `onCleared()` 调 `dispose()`）。
- 每次 Kotlin 大版本升级后强制升 `kotlin-metadata-jvm`（resolutionStrategy），否则 `hiltJavaCompile` 失败。

## 3. 协程与 Flow
- 不要 `viewModelScope.launch(context: Job)`（工作是 Job 子级，取消不到）；保存后副作用跑 application scope。
- 新操作取代旧操作：`catch(Exception)` 前先 rethrow `CancellationException`；旧 Job 的 finally 不得碰新 Job 状态——用代际计数器而非 Job 身份（immediate dispatcher 时序坑）。
- 事件流 `MutableSharedFlow(replay=1, extra=64, DROP_OLDEST)` + `tryEmit`；终态事件每条路径都发；带终态的流不 `.sample()`（会丢）；`debounce` 等要 `@OptIn(ExperimentalCoroutinesApi, FlowPreview)` 两族。
- `withTimeoutOrNull` 只能取消**协作式挂起**：包住阻塞 IO（`HttpURLConnection.inputStream.readBytes()`）不会中断，协程要等阻塞返回才抛取消（超时标志最晚 15–30s 才置位）。规则：可取消的下载用 OkHttp `Call.cancel()`（`suspendCancellableCoroutine` + `invokeOnCancellation`），阻塞客户端不要配 `withTimeout` 当超时。
- 搜索/列表的"代际隔离"：取消旧 Job 不够，旧协程在 `withContext` 之后仍有非挂起点可写 `StateFlow`。规则：每个中间状态写入前校验 `searchId`/`generation`，旧代际一律不写。
- `x.let { state.update { it } }` 内层 `it` 遮蔽当前值——命名参数；手动 Map 状态转派生流后"key 存在"语义改变（`map[key]?.isNotEmpty() == true` 才是"有数据"）。
- 外部结果替换状态前必须先 flush `debounce` 窗口内未提交的输入（把 flow 当前值写回状态），否则 `syncDebouncedTextFields` 这类对齐操作会把 <300ms 的新输入覆盖成旧值——表现为"刚输入就点应用，内容丢失"。

## 4. Room / SQL
- 索引列不放表达式 → 写时计算列；前缀匹配用范围查询（`path >= ? AND path < ? || 'zzzz'`）而非 GLOB/LIKE；`withContext(IO)` 只包阻塞 Java I/O。
- PK 必须是自然身份的确定性函数；per-file 缓存身份 = `path`（不加 id）。
- 缓存迁移改**语义**（旧值是派生的/伪造的）不能直接清值：清值会误伤「真实标签恰好等于派生值」的行，且之后没有重读触发点。用「无效标记」（如 `fileLastModifiedAt = 0`）+ 启动时一次性重读修复（重读写入真实 mtime 自动清标记，天然幂等），才能区分两者。

## 5. 构建 / 编译 / 工作副本卫生
- AGP 9+ 不 apply `kotlin("android")`；`-Pandroid.injected.build.abi` 是 Studio 内部 flag（100KB stub）——用自定义 `-PbuildAbi`；`applicationVariants.all` 已删 → `androidComponents.onVariants`。Windows "Couldn't delete R.jar" = 文件锁 → `--stop` 重跑。
- UP-TO-DATE 增量 ≠ 代码健康：藏他人断点、过期 ABI 假错、"Expected compiler error but got exitCode=OK" 是 daemon 污染——先 `--rerun-tasks` 排除缓存；报错先 `git diff` 定性归属（机械错直接修，设计重构不替人决定）。
- 验证基线用 `git stash -u`（不带 -u 不含未跟踪文件）。
- Windows/MSYS 下 `./gradlew` 可能把驱动符冒号转成 `;`（`Unable to access jarfile E;/...`），且 Gradle 需写 `~/.gradle`（沙箱需放宽）：用 `MSYS_NO_PATHCONV=1 java -Dorg.gradle.appname=gradlew -classpath gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain <args>` 绕过；改动后加 `--rerun-tasks` 防假 UP-TO-DATE。

## 6. 精确文本工具（edit/sed/python）
- edit 是精确替换：oldText 未在 newText 复现的任何字符（尾锚、换行、KDoc）都会消失；删除块从块首到末 `}`；加参数放 @Composable 尾 lambda **之前**（否则尾 lambda 改绑）；oldText 带函数签名行保证唯一。
- 删符号 grep **变量名**（非类型名）；sed 用内容匹配非行号；python 非 f-string 不替换占位符；一次 edit 多块任一失配 → 逐块复核，反复失配 → 换 python；write 重写后核对扩展 import。
- 源码里出现**字面 NUL 字节**（例如把 `joinToString("\u0000")` 写成了真实 0x00）会让 edit/文本工具判定 binary 而拒改；用字节级 `ops_edit_file`（CAS）仍可编辑，但应把字面 NUL 换回 `\u0000` 转义，否则后续所有文本工具都被挡住。
- **R8 usage.txt 不可信为死代码信号**：双阶段重复条目 + 内联常量类（NetworkConstants）、trivial getter（getCachedAudioFiles）、存活类（ApiResult/WhitelistRepository）均以"裸条目"出现——正反例皆假阳性。死代码判定只用**源码引用分析**（含通配导入、注解消费者 Hilt/Room/@Serializable、Manifest 字符串、测试引用四类排除项）。

## 7. 扫描/缓存新鲜度 + 状态派生（核心簇）
- 仓库改了它暴露的状态必须**同步 publish**；扫描决策/版本短路/渲染全部从同步 API（`getWhitelistDirectoriesOnce()`）读，绝不用异步 DataStore 副本；响应事件读**新鲜缓存**（freshFilteredLibrary），不读派生流的 `.value`（异步滞后 → 写前旧值）。
- 策略 strongest-wins（FORCE>INCREMENTAL>LAZY），LAZY no-op 不取消在途扫描；resume/冷启动保持 INCREMENTAL；version-equality 短路在有 SAF 目录时旁路。
- mtime 比较必须同源（SAF 枚举后 `File(path).lastModified()` 重 stat，容差 ≤1s）；主存储用 MediaStore RELATIVE_PATH 范围查询替代递归 File walk；purge 只针对可达的树、排除已选目录。
- UI"有内容"门控跟**数据就绪**而非扫描完成，骨架屏 finally 释放；持久化数据绝不拷进 MutableStateFlow 快照——`combine(sourceFlow, interactionState)` 派生；库列表流用 app-scope Eagerly 投影（lazy VM 里 stateIn 重包热流 = 首帧空闪）。
- **批量事件只携带变更子集，不能当分组全量用**：聚合/派生状态要用「全量缓存 groupBy 后取受影响 key」重建整组；用变更子集整组替换会丢掉未变更成员（`3099f2e9` 回归：增量扫描/Enrichment 批后专辑/艺术家只剩改过的文件；批量删除因被删文件不在 filtered 中而整组移除）。
- **ContentObserver 要解析 `onChange(uri)` 的 item URI 再做单文件同步**：id→path 后只 sync 命中的行（≤20 条且路径已在缓存），删除/改名/大批量才回退全量 diff；不解析 uri 会让每次保存/外部编辑都触发一次全库增量扫描（含 2 次全量 MediaStore 枚举）。
- SAF 目录枚举别用 `DocumentFile` 递归：`listFiles()` + `isDirectory`/`isFile`/`name` 每个子项 3–5 次 binder 往返；用 `DocumentsContract.buildChildDocumentsUriUsingTree` + 子项投影（DOCUMENT_ID/DISPLAY_NAME/MIME_TYPE）做到每目录 1 次查询，mtime 仍用 `File.lastModified()` 与缓存同源（lesson #26），provider 拒绝 projection 才回退 `DocumentFile`。
- **MediaStore 的 ALBUM / ALBUM_ID / 专辑封面都是派生值**：无 ALBUM 标签时扫描器把父文件夹名写进 ALBUM（AOSP `ModernMediaScanner.scanItemAudio` 先 `op.withValue(ALBUM, file.getParentFile().getName())`），专辑封面按 album_id 共享（可能取自同专辑另一首的图）。规则：可编辑/回写/缓存里的标签只取文件本身（TagLib `readAllMetadata(bypassCache = true)`——`readMetadata()` 会在 mtime 命中时直接返回 Room 缓存，不可信）；需要文件夹名时只在展示层推导；封面顺序 = 同目录 cover → 专辑图（仅当专辑是真标签）→ 文件内嵌图。

## 8. 共享元素过渡与封面
- clip 形状渐变用 `OverlayClip`（`clipInOverlayDuringTransition`，逐帧零门控）；稳态 `Modifier.clip` 放 sharedElement **外层**；轴对齐方形用 `RoundedPolygon.rectangle()`（`numVertices=4` 是菱形）。
- 接管接缝：编辑器把 `onSuccess` 的 Painter 按 filePath 发布（CoverTransitionBridge），行同步叠画，key 严格同源；文本共享元素一律 `sharedBounds + scaleToBounds`（sharedElement 重排 → 省略号跳变）。
- 封面防闪：占位层铺在 AsyncImage 下门控 imageLoaded，绝不 XOR 换分支；AsyncImage 显示源必须是原始数据，绝不用预降采样 Bitmap（放大发虚）。
- M3 `MaterialShapes` 的 `normalized()` 只归一化外接框**最大边**，不保证视觉大小一致：菱形（0.76 宽）、心形/六边形墨量只有 49-66%，而胶囊/花瓣 ~60-75%。规则：跨形状统一视觉大小须按**实际填充面积**（cubic 细分 + 鞋带公式，纯 Kotlin）缩放到中位数基准，并夹逼外接框不溢出（全出血/高窄形状卡几何上限，不可强求完全一致）；面积计算不依赖 Android Path API（单元测试环境是 mockable jar），可单测锁死。

## 9. Scaffold / inset
- M3 Scaffold 不自动避让 bottomBar——content 自己 `padding(innerPadding)` + `consumeWindowInsets(innerPadding)`；浮动覆盖层 bar 不预留空间（edge-to-edge 让内容滚过）。
- 滚动内容底部 = 装饰间距 + **动态系统 inset**（手势 24dp vs 三键 48dp），固定 dp 只当装饰间隙。
- 程序化滚动（`LazyList/GridState.animateScrollToItem` / `scrollToItem`）**不派发 nested-scroll 事件**，`exitUntilCollapsedScrollBehavior` 的顶栏不会随它展开（双击/FAB 回顶后列表到顶但大标题栏仍折叠）。规则：程序化回顶时除了滚动列表，还要并行把 `scrollBehavior.state.heightOffset` 动画到 0f，并同步 `contentOffset`（否则容器颜色/overlappedFraction 滞后一拍）；只有用户手势拖动才走 nested-scroll 自动联动。
- 嵌套滚动子级只吞 `onPostFling` 挡不住父级被惯性带跑：fling 每帧由 `doFlingAnimation` 经 `scrollByWithOverscroll` 派发 `onPostScroll(source = NestedScrollSource.SideEffect)`，到极限后剩余量仍逐帧滚动父级。规则：要禁止父级跟随惯性，须同时消费 `onPostScroll` 里 `source == SideEffect` 的剩余量（保留 `UserInput` 让拖拽照常链式传递）和 `onPostFling` 的尾部速度；`onPostFling` 是 suspend 函数。
- M3 `FloatingToolbarDefaults.exitAlwaysScrollBehavior` 的 `onPostScroll` 按 **`consumed.y`**（子级自己的消费量）改 toolbar offset，不是按 `available`；因此任意内层输入框滚动都会带着悬浮工具栏显隐，子级返回 `Offset.Zero` 挡不住（子级无法从 `consumed` 里扣除）。规则：nested-scroll **post** 链是「子级先、父级后」（`NestedScrollNode.onPostScroll` 先 `selfConsumed = connection.onPostScroll(...)` 再 `parentConnection.onPostScroll(consumed + selfConsumed, ...)`），可在子级 connection 里打来源标记、再用包装 connection 挂在 Scaffold 上按标记跳过父级转发；`onPreScroll` 顺序相反（父先子后）。

## 10. 搜索
- `callbackFlow` producer 及子协程跑在 collector 的 dispatcher（VM 里是 Main）——仓库 blocking I/O 必须自己 `withContext(IO)`；每个 `@Body` 类必须 `@Serializable`（编译过但运行时抛）；判定字段无消费要 grep 包裹方法 + 字符串键（"iTunes"）。
- 搜索单一实现、派生自 UI 已渲染数据（filteredAllAudios 子串过滤 + Default + debounce）；FTS4 默认 tokenizer 对 CJK 零 token 静默空，需语言 tokenizer + 全字段列，否则是错误工具；删 FTS 表前先 DROP 4 个 sync trigger。
- 排序用字典序分层（tier → sourceRank → relevance），不线性加权；合并 nullable 字段用 `takeIf { isNotBlank() } ?:`（裸 `?:` 不覆盖空串）。

## 11. Styles + Compose/Kotlin 陷阱
- Styles：DSL 扩展逐个 import；`animate` 永远 `animate(spec = ...)`（接口成员遮蔽同名扩展）；`ComposeFoundationFlags.isInheritedTextStyleEnabled` 是 ExperimentalFoundationApi + 需 proguard `-assumevalues`（R8 编译期求值：debug 好 release 挂）；styleable 视觉（background/shape/border）画在 M3 自绘 Surface 之下不可见——只放自有容器。
- Column/Row 内任意层级调顶层 `AnimatedVisibility` 一律完全限定（scope 扩展遮蔽）；先确认符号是成员还是扩展（Material3 1.5.0-alpha26 的 `ExposedDropdownMenu` 是扩展，必须显式 import）。
- Compose 依赖升级后 `@Experimental*` 标记可能**被删除**（API 转稳定）：foundation-layout 1.13.0-rc01 移除了 `ExperimentalFlexBoxApi`/`ExperimentalGridApi`。`Unresolved reference` 先查 aar 里该类是否存在，存在性为假就删 `@OptIn` 参数与 import，不要回退版本。
- 接口方法下移为具体成员默认值丢失——重声明 `= null`；泛型 T 只在默认参数里无法推断——拆重载；`when` 分支值要 lambda 必须 `({ ... })`；`isNullOrEmpty()` 不覆盖原始数组。
- 非组合 lambda（transitionSpec/metadata）不能调 @Composable getter——组合体预构建 val；Enter/Exit 的 `.None` 各用各的。
- 自适应 `ListDetailPaneScaffold` 的预测返回若只 seek 独立 `SeekableTransitionState`，状态未绑定 scaffold，手势会看起来冻结到提交。Rule: progress 调 `navigator.seekBack(fraction)`，取消调 `seekBack(0f)`，提交再 `navigateBack()`；选择模式/嵌套编辑状态只负责最终动作。

## 12. 语言切换
- 原地换语言：Manifest `configChanges="locale|layoutDirection"` + 根部 `LocalResources provides localizedResources`（AppCompat 更新同一 Resources 内部 config，引用没变不重组）；删手动 recreate。
- 系统首次应用 per-app locale 强制 relaunch Activity——顶层 Navigation3 back stack 绝不用普通 `remember`，提升到 activity 级 @HiltViewModel。

## 13. 性能 / ANR
- arm64 APK 装 x86_64 模拟器 = 翻译运行，假"冻结"——复现前查 ABI，用 `-PbuildAbi=x86_64` 重建。
- `nSyncAndDrawFrame` + RenderThread 高 CPU = 渲染路径问题；`GraphicsLayer.record` 只按需一次，预览直接 drawContent；draw 阶段不读 snapshot 状态。
- 心跳/哨兵类检测器必须**自我重排**：只 `post` 一次的心跳让 lastHeartbeat 永久过期 → 每次启动 ~15s 后必出一条假 ANR 报告，且 reported 锁死后该会话真实冻结全部漏报（旧 `歌词海报卡死log` 即此假阳性：blocked 9.9s 但主线程 nativePollOnce 空闲）。规则：自我重排与检测写在同一代码路径；"blocked 长且主线程空闲"的 ANR 报告先怀疑检测器而非应用。
- 报告读日志尾巴前必须**同步 drain 异步写队列**（FileLoggingTree.flushSynchronously）——否则崩溃/停滞前最后几秒日志（往往最关键）还躺在内存队列里，报告上下文永远缺关键一段。
- 复杂凹多边形（星形/花瓣/心形，含 M3 Expressive RoundedPolygon）配 `Modifier.shadow` 的 **spot 分量**触发 Skia `stitchConcaveRings` O(n²) 细分爆炸：RenderThread 单帧烧 10+s CPU，主线程阻塞在 `syncAndDrawFrame` → 硬卡死（trace 特征：RenderThread 在 SkSpotShadowTessellator/stitchConcaveRings，main 在 postAndWait）。规则：这类形状绝不走 HWUI spot 阴影——首选后台线程按精确尺寸一次性烘焙位图阴影（软件 `BlurMaskFilter` + 逐帧 `drawImage`，主线程零成本、成本确定、保留方向投影），最简兜底 `spotColor = Color.Transparent`（只留 ambient）；凸多边形/圆角走 O(n) 快路径不受影响。**凸凹判定绝不能靠手工白名单**：MaterialShapes 的 Sunny=8尖星、Cookie9Sided=9尖星、Cookie6Sided=波浪形看似凸实为凹（白名单漏了这三个 → 二次 ANR），而 Gem 轮廓是凸八边形（刻面来自非对称圆角）；正确做法是从 `RoundedPolygon.cubics` 锚点（`Cubic.anchor0X/Y`，公开 API、纯 Kotlin）实时算叉积凸性（`features` 是 internal 不可用），并可写 JVM 单测锁死。

## 14. 文件原子写
- 改用户文件：临时文件 + rename 原子替换（绝不原地写）；"重建"回退先建新写满再删旧；编辑后恢复原 mtime（否则缓存连锁失效）+ fsync。
- TagLib `savePropertyMap` 是**整张属性表替换**：写字段白名单必须与读侧对齐，否则读侧支持、写侧未列的字段（`totalTracks/totalDiscs/lyricist/conductor/originalArtist`、RG 的 loudness/range/reference）会在任何一次普通保存后被静默删除。

## 15. 杂项
- MediaCodec：输出是 native rate（输入 `KEY_SAMPLE_RATE` 被忽略）；`flush()` 必须 Started；部分 FLAC 提取器对压缩数据报 `audio/raw`——先按扩展名选 decoder，失败时连 extractor+scanner 重建（直方图已污染）。
- 覆盖层拦截：拦"自己之上的下层"→ 根 pointerInput **Main** pass；包住禁用内容 → Initial；关闭带退出动画的聚焦 TextField overlay 立即 `clearFocus()`。
- adaptive-navigation3：pane 角色 metadata 键按策略区分，且宿主 entry 需 mainPane/supportingPane，缺一静默失效。
- 跨页回填：搜索页结果由返回目标消费时，状态放返回目标 entry 的局部 `remember` 在单/双栏切换会丢；统一写 ActivityRetained holder，点击先入队再 pop，详情/下载失败或超时也不阻塞返回。
- Windows 编辑 UTF-8 禁用裸 PowerShell Get/Set-Content（GBK 乱码不可逆）；崩溃页一次性（详见 AGENTS.md）：ack 锚 `max(lastAck, fileMtime, now)` + 结构性守卫。
- Navigation3 `NavDisplay` 的返回由其内部 `NavigationBackHandler` 控制，`isBackEnabled = currentScene.previousEntries.isNotEmpty()`——栈里只剩根页时它直接禁用，传入的 `onBack` **根本不会被调用**（根页返回手势静默失效）。规则：根页退出要在 `NavDisplay` 之外另挂 `BackHandler(enabled = backStack.size == 1)`；同时在 `onBack` 里处理「栈里有旧 Tab 残留项但当前 Tab 已到根」的情况——`removeLast()` 返回 false 时退出 Activity。
- Navigation3 未装 `ViewModelStoreNavEntryDecorator` 时，entry 内 `hiltViewModel` 全部落在 Activity 级 ViewModelStore；`hiltViewModel(key=...)` 把字符串**原样**作为 store key，不同 VM 类型复用同一个 key 会相互覆盖——返回时类型不符会重建原 VM、重读磁盘，静默丢失所有未保存编辑（而搜索结果仍被应用，极具迷惑性）。规则：key 必须带 VM 类型前缀；编辑器这类"状态只在 VM 内存"的页面尤其致命。

## 16. 网络 / 证书钉扎与厂商契约
- 不 pin 第三方公开 API（iTunes/QQ/网易/MusicBrainz）——CA 轮换时静态 pin 静默全挂（`Pin verification failed` 被仓库吞成 `count: 0`），2026-08 Apple 轮换 iTunes 链即实例。已整体移除（删 CertificatePinnerConfig + XML pin-set），靠系统信任库（Play Services 更新）。
- 若以后 pin 自建后端：只 pin 中间 CA 的 SPKI（叶子轮换最勤）+ 备份 pin + 远程下发 pin 配置带总开关（轮换时先关再换），绝不做成"失配即阻断"。
- 厂商响应字段会静默漂移：网易 /api/search/get 2026-08 起 album 不再返回 picUrl（只剩 picId，拼不出可访问 URL）→ 搜索结果无封面且无报错。规则：搜索阶段无封面时用 /api/song/detail 回源补齐（保持既有单 id 格式 `[id]`，best-effort 失败不影响搜索）；解析层必须防御式双层 fallback（`album`→`al`、`artists`→`ar`）。
- 多源聚合的"当前源"绝不能是单例上的 mutable 字段：`preferredSource` 被"选中结果/取封面"临时写、又被搜索读，任何并发窗口都会让搜索退化成单源（表现为某源"时有时无"）。规则：源作为参数显式传给 `getReleaseDetailsForSource/getCoverArtForSource`；搜索只认用户开关。
- Apple Search API 按 `country` 选店铺：CN 店铺从本网络对**任意**查询（含英文歌）返回 0 结果（HTTP 200），默认 US 对中文歌常返回翻唱/错误版本；同一查询 Apple 本身是确定的（连查 5 次结果一致）。规则：店铺下拉剔除实测空店铺（cn→hk 迁移），0 结果先怀疑店铺而不是查询；单源要 8s 硬超时 + 失败重试 1 次 + 短 TTL 缓存，否则"同一查询两次结果不同"。
- 搜索结果合并键必须含来源（`(source, id)`）：iTunes 的 `collectionId` 同专辑多曲共用一个 id，只按 id 合并会把整张专辑塌成一行、并与其它源的同号 id 互相吞掉。行 id 用曲目 id，专辑 id 另存 `releaseId` 供详情查询。
