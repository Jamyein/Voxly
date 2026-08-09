# 设计评审：A 确认对话框组件 / B 行组件收敛

> 日期：2026-08-09 · 代码质量审查批 5 前置评审（只评审 → 批准后执行 B1 + A）

## A. 确认对话框共享组件（VoxlyConfirmDialog）

### 现状
- 14 个 `AlertDialog` 调用点（9 文件）
- **纯确认型**（title + message + confirm/cancel）：约 6–8 个（LogViewer 删除/清理、SettingsScreen 删除分隔符、ScanDirectorySettingsScreen、FileBrowserDialogs 部分）
- **表单型**（自定义滚动/输入/选项 content，不宜收敛）：`SearchLimitDialog`、`BatchFixMetadataDialog`、`BatchRenameDialog`、`AlbumArtOptionsSheet`
- 样式差异：`shape` large vs medium；confirm 按钮文案资源已存在（`dialog_ok`）

### 决策：✅ 只收敛纯确认型
```kotlin
@Composable
fun VoxlyConfirmDialog(
    title: String, message: String, confirmLabel: String,
    onConfirm: () -> Unit, onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    confirmEnabled: () -> Boolean = { true }
)
```
- 表单型保留原样（硬套统一组件 = 造巨型组件，更糟）
- 迁移逐个 commit、逐个 `--rerun-tasks` 编译（lesson #40）；删除块从头锚定（lesson #41）
- `destructive` 收敛前先核对现有确认按钮是否统一 error 色（有差异先对齐）

## B. 行组件收敛

### 现状（SegmentedListComponents.kt）
| 组件 | 参数 | 语义 |
|---|---|---|
| `SettingsRow` / `SettingsRow<T>` / `SettingsRowImpl` | 10/12/- | 设置项（已是 lesson #52 标准形态） |
| `AudioFileStandardRow` / `WithMenu` / `Compact` | 9/9/8 | 音频文件行 + 共享过渡 |

### 决策
- ❌ **不合并两族**：数据模型不同（设置项 vs AudioFile 实体 + 共享过渡），合并违反 SRP、参数膨胀、调用面全改
- ✅ **B1 提取共享封面块** `AudioFileRowCover`：Standard/Compact 各 ~40 行逐字节重复的
  morphing shared-element 封面（albumArtKey/outerModifier/AlbumArtImage/roleAccent 占位/CoverTransitionBridge）
  → 单一实现 + 2×8 行调用（-70 行）
- ✅ `AudioFileStandardRowWithMenu` 已是纯委托包装（无重复），不动
- 🔴 不触碰共享过渡参数组（lesson #62/#65 接缝区）

### 执行顺序
B1（纯提取，零风险）→ A（UI 行为面，逐个验证）
