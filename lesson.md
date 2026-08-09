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
- `x.let { state.update { it } }` 内层 `it` 遮蔽当前值——命名参数；手动 Map 状态转派生流后"key 存在"语义改变（`map[key]?.isNotEmpty() == true` 才是"有数据"）。

## 4. Room / SQL
- 索引列不放表达式 → 写时计算列；前缀匹配用范围查询（`path >= ? AND path < ? || 'zzzz'`）而非 GLOB/LIKE；`withContext(IO)` 只包阻塞 Java I/O。
- PK 必须是自然身份的确定性函数；per-file 缓存身份 = `path`（不加 id）。

## 5. 构建 / 编译 / 工作副本卫生
- AGP 9+ 不 apply `kotlin("android")`；`-Pandroid.injected.build.abi` 是 Studio 内部 flag（100KB stub）——用自定义 `-PbuildAbi`；`applicationVariants.all` 已删 → `androidComponents.onVariants`。Windows "Couldn't delete R.jar" = 文件锁 → `--stop` 重跑。
- UP-TO-DATE 增量 ≠ 代码健康：藏他人断点、过期 ABI 假错、"Expected compiler error but got exitCode=OK" 是 daemon 污染——先 `--rerun-tasks` 排除缓存；报错先 `git diff` 定性归属（机械错直接修，设计重构不替人决定）。
- 验证基线用 `git stash -u`（不带 -u 不含未跟踪文件）。

## 6. 精确文本工具（edit/sed/python）
- edit 是精确替换：oldText 未在 newText 复现的任何字符（尾锚、换行、KDoc）都会消失；删除块从块首到末 `}`；加参数放 @Composable 尾 lambda **之前**（否则尾 lambda 改绑）；oldText 带函数签名行保证唯一。
- 删符号 grep **变量名**（非类型名）；sed 用内容匹配非行号；python 非 f-string 不替换占位符；一次 edit 多块任一失配 → 逐块复核，反复失配 → 换 python；write 重写后核对扩展 import。
- **R8 usage.txt 不可信为死代码信号**：双阶段重复条目 + 内联常量类（NetworkConstants）、trivial getter（getCachedAudioFiles）、存活类（ApiResult/WhitelistRepository）均以"裸条目"出现——正反例皆假阳性。死代码判定只用**源码引用分析**（含通配导入、注解消费者 Hilt/Room/@Serializable、Manifest 字符串、测试引用四类排除项）。

## 7. 扫描/缓存新鲜度 + 状态派生（核心簇）
- 仓库改了它暴露的状态必须**同步 publish**；扫描决策/版本短路/渲染全部从同步 API（`getWhitelistDirectoriesOnce()`）读，绝不用异步 DataStore 副本；响应事件读**新鲜缓存**（freshFilteredLibrary），不读派生流的 `.value`（异步滞后 → 写前旧值）。
- 策略 strongest-wins（FORCE>INCREMENTAL>LAZY），LAZY no-op 不取消在途扫描；resume/冷启动保持 INCREMENTAL；version-equality 短路在有 SAF 目录时旁路。
- mtime 比较必须同源（SAF 枚举后 `File(path).lastModified()` 重 stat，容差 ≤1s）；主存储用 MediaStore RELATIVE_PATH 范围查询替代递归 File walk；purge 只针对可达的树、排除已选目录。
- UI"有内容"门控跟**数据就绪**而非扫描完成，骨架屏 finally 释放；持久化数据绝不拷进 MutableStateFlow 快照——`combine(sourceFlow, interactionState)` 派生；库列表流用 app-scope Eagerly 投影（lazy VM 里 stateIn 重包热流 = 首帧空闪）。

## 8. 共享元素过渡与封面
- clip 形状渐变用 `OverlayClip`（`clipInOverlayDuringTransition`，逐帧零门控）；稳态 `Modifier.clip` 放 sharedElement **外层**；轴对齐方形用 `RoundedPolygon.rectangle()`（`numVertices=4` 是菱形）。
- 接管接缝：编辑器把 `onSuccess` 的 Painter 按 filePath 发布（CoverTransitionBridge），行同步叠画，key 严格同源；文本共享元素一律 `sharedBounds + scaleToBounds`（sharedElement 重排 → 省略号跳变）。
- 封面防闪：占位层铺在 AsyncImage 下门控 imageLoaded，绝不 XOR 换分支；AsyncImage 显示源必须是原始数据，绝不用预降采样 Bitmap（放大发虚）。

## 9. Scaffold / inset
- M3 Scaffold 不自动避让 bottomBar——content 自己 `padding(innerPadding)` + `consumeWindowInsets(innerPadding)`；浮动覆盖层 bar 不预留空间（edge-to-edge 让内容滚过）。
- 滚动内容底部 = 装饰间距 + **动态系统 inset**（手势 24dp vs 三键 48dp），固定 dp 只当装饰间隙。

## 10. 搜索
- `callbackFlow` producer 及子协程跑在 collector 的 dispatcher（VM 里是 Main）——仓库 blocking I/O 必须自己 `withContext(IO)`；每个 `@Body` 类必须 `@Serializable`（编译过但运行时抛）；判定字段无消费要 grep 包裹方法 + 字符串键（"iTunes"）。
- 搜索单一实现、派生自 UI 已渲染数据（filteredAllAudios 子串过滤 + Default + debounce）；FTS4 默认 tokenizer 对 CJK 零 token 静默空，需语言 tokenizer + 全字段列，否则是错误工具；删 FTS 表前先 DROP 4 个 sync trigger。
- 排序用字典序分层（tier → sourceRank → relevance），不线性加权；合并 nullable 字段用 `takeIf { isNotBlank() } ?:`（裸 `?:` 不覆盖空串）。

## 11. Styles + Compose/Kotlin 陷阱
- Styles：DSL 扩展逐个 import；`animate` 永远 `animate(spec = ...)`（接口成员遮蔽同名扩展）；`ComposeFoundationFlags.isInheritedTextStyleEnabled` 是 ExperimentalFoundationApi + 需 proguard `-assumevalues`（R8 编译期求值：debug 好 release 挂）；styleable 视觉（background/shape/border）画在 M3 自绘 Surface 之下不可见——只放自有容器。
- Column/Row 内任意层级调顶层 `AnimatedVisibility` 一律完全限定（scope 扩展遮蔽）；先确认符号是成员（不能 import：ExposedDropdownMenu）还是扩展（逐个 import）。
- 接口方法下移为具体成员默认值丢失——重声明 `= null`；泛型 T 只在默认参数里无法推断——拆重载；`when` 分支值要 lambda 必须 `({ ... })`；`isNullOrEmpty()` 不覆盖原始数组。
- 非组合 lambda（transitionSpec/metadata）不能调 @Composable getter——组合体预构建 val；Enter/Exit 的 `.None` 各用各的。

## 12. 语言切换
- 原地换语言：Manifest `configChanges="locale|layoutDirection"` + 根部 `LocalResources provides localizedResources`（AppCompat 更新同一 Resources 内部 config，引用没变不重组）；删手动 recreate。
- 系统首次应用 per-app locale 强制 relaunch Activity——顶层 Navigation3 back stack 绝不用普通 `remember`，提升到 activity 级 @HiltViewModel。

## 13. 性能 / ANR
- arm64 APK 装 x86_64 模拟器 = 翻译运行，假"冻结"——复现前查 ABI，用 `-PbuildAbi=x86_64` 重建。
- `nSyncAndDrawFrame` + RenderThread 高 CPU = 渲染路径问题；`GraphicsLayer.record` 只按需一次，预览直接 drawContent；draw 阶段不读 snapshot 状态。

## 14. 文件原子写
- 改用户文件：临时文件 + rename 原子替换（绝不原地写）；"重建"回退先建新写满再删旧；编辑后恢复原 mtime（否则缓存连锁失效）+ fsync。

## 15. 杂项
- MediaCodec：输出是 native rate（输入 `KEY_SAMPLE_RATE` 被忽略）；`flush()` 必须 Started；部分 FLAC 提取器对压缩数据报 `audio/raw`——先按扩展名选 decoder，失败时连 extractor+scanner 重建（直方图已污染）。
- 覆盖层拦截：拦"自己之上的下层"→ 根 pointerInput **Main** pass；包住禁用内容 → Initial；关闭带退出动画的聚焦 TextField overlay 立即 `clearFocus()`。
- adaptive-navigation3：pane 角色 metadata 键按策略区分，且宿主 entry 需 mainPane/supportingPane，缺一静默失效。
- Windows 编辑 UTF-8 禁用裸 PowerShell Get/Set-Content（GBK 乱码不可逆）；崩溃页一次性（详见 AGENTS.md）：ack 锚 `max(lastAck, fileMtime, now)` + 结构性守卫。
