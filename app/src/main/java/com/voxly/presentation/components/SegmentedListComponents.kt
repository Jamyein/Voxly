package com.voxly.presentation.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.Style
import androidx.compose.foundation.style.styleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonGroupMenuState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.voxly.R
import com.voxly.domain.model.AudioFile
import com.voxly.presentation.components.AlbumArtImage
import com.voxly.presentation.icons.AppIcon
import com.voxly.presentation.icons.appIconPainter
import com.voxly.presentation.theme.MaterialShapes
import com.voxly.presentation.theme.VoxlyStyles
import com.voxly.presentation.theme.emphasizedTitleMedium
import com.voxly.presentation.theme.rememberChevronRotation
import com.voxly.presentation.theme.rememberCoverMorphOverlayClip
import com.voxly.presentation.theme.rememberSharedElementBoundsTransform
import com.voxly.presentation.components.createAlbumArtSharedElementKey
import kotlinx.coroutines.launch

// ============ Constants ============

private val TitleMaxWidth = 100.dp
// Icon sizes
private val IconSizeLarge = 24.dp   // 占位符
private val IconSizeMedium = 18.dp  // 普通按钮
private val IconSizeCompact = 22.dp // 仅图标按钮

// List item padding
private val CompactPadding = 8.dp
private val IconPadding = 8.dp
private val IconTextSpacing = 4.dp
private val ButtonHeight = 40.dp
private val ConnectedButtonMinWidth = 56.dp
private val ConnectedCompactButtonMinWidth = 48.dp
private val ConnectedButtonHorizontalPadding = 12.dp
private const val SelectedButtonWeight = 1.24f
private const val UnselectedButtonWeight = 1.0f
private val MenuDividerPadding = 4.dp

// ============ Helper Functions ============

@Composable
private fun getConnectedButtonShapes(options: List<*>, btnIndex: Int) = when {
    options.size == 1 -> ToggleButtonShapes(
        shape = ToggleButtonDefaults.shape,
        pressedShape = ToggleButtonDefaults.pressedShape,
        checkedShape = ToggleButtonDefaults.checkedShape
    )
    btnIndex == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
    btnIndex == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DefaultButtonGroupOverflowIndicator(menuState: ButtonGroupMenuState) {
    ButtonGroupDefaults.OverflowIndicator(menuState = menuState)
}

private val ConnectedButtonArrangement =
    Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)

@Composable
private fun <T> rememberConnectedButtonWeights(
    options: List<T>,
    selectedValue: T,
    selectedWeight: Float = SelectedButtonWeight,
    unselectedWeight: Float = UnselectedButtonWeight
): List<Float> = options.map { option ->
    val animatedWeight by animateFloatAsState(
        targetValue = if (option == selectedValue) selectedWeight else unselectedWeight,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "connected_button_weight"
    )
    animatedWeight
}

// ============ Extension Functions ============

/**
 * Get display string for artist and album combination.
 * Returns: "artist - album" or "artist" or "album" or ""
 */
private fun AudioFile.getDisplayArtistAlbum(): String = buildString {
    val artist = metadata.artist
    val album = metadata.album
    when {
        artist != null && album != null -> append("$artist - $album")
        artist != null -> append(artist)
        album != null -> append(album)
    }
}

/**
 * Sealed class for audio file actions to simplify callback parameters.
 */
sealed class AudioFileAction {
    data object EditMetadata : AudioFileAction()
    data object FetchOnlineMetadata : AudioFileAction()
    data object FixMetadata : AudioFileAction()
    data object Rename : AudioFileAction()
    data object Delete : AudioFileAction()
}

@Composable
private fun TitleSubtitleContent(
    title: String,
    subtitle: String?,
    titleStyle: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyLarge,
    modifier: Modifier = Modifier
) = Column(modifier = modifier) {
    Text(text = title, style = titleStyle)
    subtitle?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            softWrap = true
        )
    }
}

data class SegmentedOption<T>(val value: T, val icon: ImageVector? = null, val label: String? = null)

/**
 * 统一分段设置行：一个 SegmentedListItem 外壳，尾部控件由参数组决定（互斥，按优先级解析）：
 *  1. [checked] + [onCheckedChange]                → 开关（整行可点击切换）
 *  2. [options] + [selectedValue] + [onSelected]   → 分段按钮组（[iconOnly]=true 仅图标+tooltip；
 *                                                       [asDropdown]=true 渲染为下拉菜单）
 *  3. [infoValue]                                  → 信息行（标题 + 右侧值）
 *  4. [onClick]                                    → 可点击行
 *  5. 其他                                         → 静态行
 *
 * 布局说明：分段按钮组模式的标题在 leading 窄栏（按钮组需占满整行宽度以驱动权重伸展动画，
 * 而 SegmentedListItem 的 trailing 槽先于 content 测量、content 只能拿到剩余宽度），
 * 其余模式标题在 content 区。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationStyleApi::class)
@Composable
fun SettingsRow(
    title: String,
    subtitle: String? = null,
    index: Int = 0,
    count: Int = 1,
    modifier: Modifier = Modifier,
    style: Style = Style,
    onClick: (() -> Unit)? = null,
    // Switch
    checked: Boolean? = null,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    // Info
    infoValue: String? = null
) {
    SettingsRowImpl<Any?>(
        title = title,
        subtitle = subtitle,
        index = index,
        count = count,
        modifier = modifier,
        style = style,
        onClick = onClick,
        checked = checked,
        onCheckedChange = onCheckedChange,
        infoValue = infoValue
    )
}

/**
 * 分段选择行：分段按钮组（[asDropdown]=false，默认）或下拉菜单（[asDropdown]=true）。
 * [options] + [selectedValue] + [onSelected] 为必填；[iconOnly]=true 按钮组仅图标 + tooltip。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationStyleApi::class)
@Composable
fun <T> SettingsRow(
    title: String,
    subtitle: String? = null,
    index: Int = 0,
    count: Int = 1,
    modifier: Modifier = Modifier,
    style: Style = Style,
    options: List<SegmentedOption<T>>,
    selectedValue: T,
    onSelected: (T) -> Unit,
    asDropdown: Boolean = false,
    iconOnly: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    SettingsRowImpl(
        title = title,
        subtitle = subtitle,
        index = index,
        count = count,
        modifier = modifier,
        style = style,
        onClick = onClick,
        options = options,
        selectedValue = selectedValue,
        onSelected = onSelected,
        asDropdown = asDropdown,
        iconOnly = iconOnly
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationStyleApi::class)
@Composable
private fun <T> SettingsRowImpl(
    title: String,
    subtitle: String? = null,
    index: Int = 0,
    count: Int = 1,
    modifier: Modifier = Modifier,
    style: Style = Style,
    onClick: (() -> Unit)? = null,
    checked: Boolean? = null,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    options: List<SegmentedOption<T>> = emptyList(),
    selectedValue: T? = null,
    onSelected: ((T) -> Unit)? = null,
    asDropdown: Boolean = false,
    iconOnly: Boolean = false,
    infoValue: String? = null
) {
    val switchMode = checked != null && onCheckedChange != null
    // Dropdown rows may legitimately have a NULL selected value (e.g. the "follow system"
    // language option carries tag=null) — only button-group rows require a real selection.
    val selectionMode = options.isNotEmpty() && onSelected != null &&
        (asDropdown || selectedValue != null)
    val rowOnClick: () -> Unit = when {
        onClick != null -> onClick
        switchMode -> ({ onCheckedChange(!checked) })
        else -> ({})
    }
    if (selectionMode && !asDropdown && selectedValue != null) {
        SettingsButtonGroupRow(
            title = title,
            subtitle = subtitle,
            options = options,
            selectedValue = selectedValue,
            onSelected = onSelected,
            iconOnly = iconOnly,
            index = index,
            count = count,
            modifier = modifier,
            style = style
        )
    } else {
        SettingsTextRow(
            title = title,
            subtitle = subtitle,
            index = index,
            count = count,
            modifier = modifier,
            style = style,
            onClick = rowOnClick,
            trailing = {
                when {
                    switchMode -> Switch(checked = checked, onCheckedChange = onCheckedChange)
                    selectionMode -> SettingsDropdownTrailing(options, selectedValue, onSelected)
                    infoValue != null -> Text(infoValue, style = MaterialTheme.typography.bodyMedium)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationStyleApi::class)
@Composable
private fun <T> SettingsButtonGroupRow(
    title: String,
    subtitle: String?,
    options: List<SegmentedOption<T>>,
    selectedValue: T,
    onSelected: (T) -> Unit,
    iconOnly: Boolean,
    index: Int,
    count: Int,
    modifier: Modifier,
    style: Style
) {
    SegmentedListItem(
        onClick = {},
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        leadingContent = { TitleSubtitleContent(title, subtitle, MaterialTheme.typography.bodyLarge, Modifier.widthIn(max = TitleMaxWidth)) },
        trailingContent = { SettingsButtonGroupTrailing(options, selectedValue, onSelected, iconOnly) },
        modifier = modifier.fillMaxWidth().styleable(null, VoxlyStyles.settingsRowStyle, style),
        content = {}
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationStyleApi::class)
@Composable
private fun SettingsTextRow(
    title: String,
    subtitle: String?,
    index: Int,
    count: Int,
    modifier: Modifier,
    style: Style,
    onClick: () -> Unit,
    trailing: @Composable (() -> Unit)? = null
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        trailingContent = trailing,
        modifier = modifier.fillMaxWidth().styleable(null, VoxlyStyles.settingsRowStyle, style),
        content = { Text(text = title, style = MaterialTheme.typography.bodyLarge) },
        supportingContent = subtitle?.let {
            { Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> SettingsButtonGroupTrailing(
    options: List<SegmentedOption<T>>,
    selectedValue: T,
    onSelected: (T) -> Unit,
    iconOnly: Boolean
) {
    val animatedWeights = rememberConnectedButtonWeights(
        options = options.map { it.value },
        selectedValue = selectedValue,
        selectedWeight = if (iconOnly) 1.18f else SelectedButtonWeight
    )
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        ButtonGroup(
            overflowIndicator = { menuState ->
                DefaultButtonGroupOverflowIndicator(menuState)
            },
            horizontalArrangement = ConnectedButtonArrangement
        ) {
            options.forEachIndexed { btnIndex, option ->
                val isSelected = option.value == selectedValue
                val buttonModifier = Modifier
                    .weight(animatedWeights[btnIndex])
                    .defaultMinSize(
                        minWidth = if (iconOnly) ConnectedCompactButtonMinWidth else ConnectedButtonMinWidth,
                        minHeight = ButtonHeight
                    )
                customItem(
                    buttonGroupContent = {
                        val shapes = getConnectedButtonShapes(options, btnIndex)
                        if (iconOnly) {
                            val tooltipState = rememberTooltipState()
                            Box {
                                TooltipBox(
                                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                                    tooltip = { PlainTooltip { Text(option.label ?: "") } },
                                    state = tooltipState
                                ) {
                                    ToggleButton(
                                        checked = isSelected,
                                        onCheckedChange = { if (it) onSelected(option.value) },
                                        modifier = buttonModifier,
                                        contentPadding = PaddingValues(CompactPadding),
                                        shapes = shapes
                                    ) {
                                        option.icon?.let { Icon(it, option.label, Modifier.size(IconSizeCompact)) }
                                    }
                                }
                            }
                        } else {
                            ToggleButton(
                                checked = isSelected,
                                onCheckedChange = { if (it) onSelected(option.value) },
                                modifier = buttonModifier,
                                contentPadding = PaddingValues(
                                    horizontal = ConnectedButtonHorizontalPadding,
                                    vertical = CompactPadding
                                ),
                                shapes = shapes
                            ) {
                                option.icon?.let { icon ->
                                    Icon(icon, option.label, Modifier.size(IconSizeMedium))
                                    Spacer(Modifier.width(IconTextSpacing))
                                }
                                Text(option.label ?: "", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    },
                    menuContent = { state ->
                        DropdownMenuItem(
                            text = { Text(option.label ?: "") },
                            leadingIcon = option.icon?.let { icon ->
                                { Icon(icon, option.label) }
                            },
                            onClick = {
                                onSelected(option.value)
                                state.dismiss()
                            }
                        )
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> SettingsDropdownTrailing(
    options: List<SegmentedOption<T>>,
    selectedValue: T?,
    onSelected: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val arrowRotation = rememberChevronRotation(expanded, "settings_dropdown_arrow")
    val selectedLabel = options.firstOrNull { it.value == selectedValue }?.label ?: ""
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it }
    ) {
        TextButton(
            onClick = {},
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(selectedLabel, style = MaterialTheme.typography.labelLarge)
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.graphicsLayer { rotationZ = arrowRotation }
            )
        }
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 220.dp),
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label ?: "", style = MaterialTheme.typography.labelLarge) },
                    leadingIcon = option.icon?.let { icon ->
                        { Icon(icon, option.label) }
                    },
                    trailingIcon = if (option.value == selectedValue) {
                        {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = stringResource(R.string.cd_selected),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else null,
                    colors = MenuDefaults.itemColors(
                        textColor = MaterialTheme.colorScheme.onSurface,
                        leadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        trailingIconColor = MaterialTheme.colorScheme.primary
                    ),
                    onClick = {
                        onSelected(option.value)
                        expanded = false
                    }
                )
            }
        }
    }
}

// ============ Audio File Standard Components ============

/**
 * Standard audio file list item (full mode).
 * Uses M3E Standard ListItem.
 *
 * @param sharedElementKey Optional key for shared element transition (Container Transform).
 *                         When provided, the row will participate in shared element animations.
 */
/**
 * Shared morphing shared-element cover block of the standard & compact audio
 * rows: Cookie shape morph in overlay (OverlayClip), AlbumArtImage, role
 * gradient placeholder and the cover-transition-bridge overlay.
 * Extracted from AudioFileStandardRow / AudioFileStandardRowCompact (identical
 * ~40-line blocks).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun AudioFileRowCover(
    audioFile: AudioFile,
    roleAccent: RoleAccent,
    coverSize: Dp,
    sharedElementKey: String?,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?
) {
    val albumArtKey = sharedElementKey ?: createAlbumArtSharedElementKey(audioFile.path)
    // 形状渐变只发生在 overlay：`clipInOverlayDuringTransition`（OverlayClip）让框架在过渡
    // 期间逐帧裁剪——pop 重入时 transition 初值 = 对端形状（圆角方形），首帧即连续、零门控；
    // tab 切换无 overlay，本地渲染恒为稳态 Cookie。clip 放 sharedElement 外层（不进 overlay
    // 录制），避免与 OverlayClip 的 morph 求交削形。
    val canUseSharedTransition = sharedTransitionScope != null && animatedVisibilityScope != null
    val settledCookieShape = MaterialShapes.Cookie9Sided.toShape()
    val outerModifier = if (canUseSharedTransition) {
        val coverSharedState = with(sharedTransitionScope) { rememberSharedContentState(key = albumArtKey) }
        val morphClip = rememberCoverMorphOverlayClip(animatedVisibilityScope.transition, settled = 0f)
        with(sharedTransitionScope) {
            Modifier
                .size(coverSize)
                .clip(settledCookieShape)
                .sharedElement(
                    coverSharedState,
                    animatedVisibilityScope = animatedVisibilityScope,
                    boundsTransform = rememberSharedElementBoundsTransform(),
                    clipInOverlayDuringTransition = morphClip
                )
        }
    } else {
        Modifier
            .size(coverSize)
            .clip(settledCookieShape)
    }
    Box(
        modifier = outerModifier,
        contentAlignment = Alignment.Center
    ) {
        AlbumArtImage(
            filePath = audioFile.path,
            albumId = audioFile.coverAlbumId,
            contentDescription = null,
            // 与网格/详情/编辑器共用统一解码尺寸和 uri.toString() 缓存 key，
            // 共享过渡首帧直接命中此位图，无需在动画期间重解码。
            size = AlbumCoverDecodeSize,
            modifier = Modifier.fillMaxSize(),
            // pop 时读目标端发布的 Painter 作为首帧，位图就绪即自动撤下，无重复绘制。
            handoffPainter = CoverTransitionBridge.coverByPath[audioFile.path],
            // 源端发布已解码 Painter，供编辑器首帧同步取用（enter 无闪烁）。
            onSuccess = { result ->
                CoverTransitionBridge.publishSource(audioFile.path, result.painter)
            },
            placeholder = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(roleAccentGradient(roleAccent.accent)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(appIconPainter(AppIcon.MusicNote), null, tint = roleAccent.onAccent, modifier = Modifier.size(IconSizeLarge))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class, ExperimentalFoundationStyleApi::class)
@Composable
fun AudioFileStandardRow(
    audioFile: AudioFile,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onAction: ((com.voxly.presentation.components.AudioFileAction) -> Unit)? = null,
    modifier: Modifier = Modifier,
    sharedElementKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val rowModifier = modifier
        .fillMaxWidth()
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)

    // 无封面占位用角色渐变，title hash 保证同一首歌颜色稳定（同紧凑行）
    val title = remember(audioFile) { audioFile.metadata.getDisplayTitle(audioFile.name) }
    val roleAccent = rememberRoleAccent(title)
    val coverSize = 72.dp

    ListItem(
        modifier = rowModifier,
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        content = {
        Text(title, style = emphasizedTitleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    },
    supportingContent = {
        val artistAlbum = remember(audioFile) { audioFile.getDisplayArtistAlbum() }
        val fileInfo = remember(audioFile) {
            "${audioFile.format} • ${audioFile.getFormattedDuration()} • ${audioFile.getFormattedSize()}"
        }
        // bodySmall + onSurfaceVariant live in VoxlyStyles.supportingTextStyle and inherit to
        // the artistAlbum Text (inheritance flag); fileInfo keeps explicit labelSmall/outline
        // (direct args beat inherited styles).
        Column(
            modifier = Modifier.styleable(null, VoxlyStyles.supportingTextStyle)
        ) {
            Text(
                artistAlbum,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(fileInfo, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    },
    leadingContent = {
        AudioFileRowCover(
            audioFile = audioFile,
            roleAccent = roleAccent,
            coverSize = coverSize,
            sharedElementKey = sharedElementKey,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope
        )
    },
    trailingContent = {
        AnimatedAudioFileTrailing(
            state = when {
                isSelected -> AudioFileTrailing.Check
                onAction != null -> AudioFileTrailing.Menu
                else -> AudioFileTrailing.None
            },
            slotSize = 48.dp,
            checkIconModifier = Modifier.padding(IconPadding),
            onAction = onAction
        )
    }
)
}

private enum class AudioFileTrailing { Check, Menu, None }

/**
 * Fixed-size trailing slot so entering/exiting selection never changes row width;
 * only the icon itself cross-fades and scales with the M3 Expressive spring.
 */
@Composable
private fun AnimatedAudioFileTrailing(
    state: AudioFileTrailing,
    slotSize: Dp,
    checkIconModifier: Modifier,
    onAction: ((AudioFileAction) -> Unit)?
) {
    val transform = SelectionModeTransition.contentTransform()
    Box(
        modifier = Modifier.size(slotSize),
        contentAlignment = Alignment.CenterEnd
    ) {
        AnimatedContent(
            targetState = state,
            transitionSpec = { transform },
            label = "audioFileTrailing"
        ) { current ->
            when (current) {
                AudioFileTrailing.Check -> Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = checkIconModifier
                )
                AudioFileTrailing.Menu -> if (onAction != null) AudioFileActionsMenu(onAction)
                AudioFileTrailing.None -> Unit
            }
        }
    }
}

/**
 * Actions menu for audio file items (three dots menu).
 * Uses sealed class for type-safe action handling.
 */
@Composable
private fun AudioFileActionsMenu(
    onAction: (AudioFileAction) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = !expanded }) {
            Icon(
                painter = appIconPainter(AppIcon.MoreVert),
                contentDescription = stringResource(R.string.file_item_actions),
                tint = if (expanded) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 220.dp),
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.edit_metadata),
                        style = MaterialTheme.typography.labelLarge
                    )
                },
                leadingIcon = { Icon(appIconPainter(AppIcon.Edit), stringResource(R.string.cd_edit_file)) },
                colors = MenuDefaults.itemColors(),
                onClick = { expanded = false; onAction(AudioFileAction.EditMetadata) }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.fetch_online_metadata),
                        style = MaterialTheme.typography.labelLarge
                    )
                },
                leadingIcon = {
                    Icon(
                        appIconPainter(AppIcon.CloudDownload),
                        stringResource(R.string.cd_online_metadata)
                    )
                },
                colors = MenuDefaults.itemColors(),
                onClick = { expanded = false; onAction(AudioFileAction.FetchOnlineMetadata) }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.fix_metadata),
                        style = MaterialTheme.typography.labelLarge
                    )
                },
                leadingIcon = { Icon(appIconPainter(AppIcon.AutoFix), stringResource(R.string.cd_batch_fix)) },
                colors = MenuDefaults.itemColors(),
                onClick = { expanded = false; onAction(AudioFileAction.FixMetadata) }
            )
            Surface(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .padding(vertical = MenuDividerPadding)
            ) {}
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.rename_file),
                        style = MaterialTheme.typography.labelLarge
                    )
                },
                leadingIcon = { Icon(appIconPainter(AppIcon.Rename), stringResource(R.string.cd_batch_rename)) },
                colors = MenuDefaults.itemColors(),
                onClick = { expanded = false; onAction(AudioFileAction.Rename) }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.log_viewer_delete),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error
                    )
                },
                leadingIcon = {
                    Icon(
                        appIconPainter(AppIcon.Close),
                        stringResource(R.string.cd_delete_file),
                        tint = MaterialTheme.colorScheme.error
                    )
                },
                colors = MenuDefaults.itemColors(
                    textColor = MaterialTheme.colorScheme.error,
                    leadingIconColor = MaterialTheme.colorScheme.error
                ),
                onClick = { expanded = false; onAction(AudioFileAction.Delete) }
            )
        }
    }
}

/**
 * Standard audio file list item with actions menu (full mode).
 * 与 [AudioFileStandardRow] 共用实现，仅固定展示 ⋮ 菜单。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun AudioFileStandardRowWithMenu(
    audioFile: AudioFile,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onAction: (AudioFileAction) -> Unit,
    modifier: Modifier = Modifier,
    sharedElementKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    AudioFileStandardRow(
        audioFile = audioFile,
        isSelected = isSelected,
        onClick = onClick,
        onLongClick = onLongClick,
        onAction = onAction,
        modifier = modifier,
        sharedElementKey = sharedElementKey,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope
    )
}

/**
 * Standard audio file list item (compact mode).
 * 所有音频页面的紧凑列表项：surfaceContainer 卡片化 + 圆角、时长 pill、
 * 无封面时角色渐变占位（title hash 保证同一首歌颜色稳定）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class, ExperimentalFoundationStyleApi::class)
@Composable
fun AudioFileStandardRowCompact(
    audioFile: AudioFile,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    sharedElementKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val title = remember(audioFile) { audioFile.metadata.getDisplayTitle(audioFile.name) }
    // 无封面占位用角色渐变，title hash 保证同一首歌颜色稳定
    val roleAccent = rememberRoleAccent(title)
    // 封面主导：72dp 封面作为视觉主角，颜色来自封面/占位 + pill
    val coverSize = 72.dp

    ListItem(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        onLongClick = onLongClick,
        // 扁平行：无卡片背景，靠封面/占位 + 时长 pill 提供颜色
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        content = {
        Text(title, style = emphasizedTitleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    },
    supportingContent = {
        val displayText = remember(audioFile) {
            buildString {
                audioFile.metadata.artist?.let { append(it) }
                audioFile.metadata.album?.let {
                    if (isNotEmpty()) append(" - ")
                    append(it)
                }
            }
        }
        val duration = remember(audioFile) { audioFile.getFormattedDuration() }
        // bodySmall + onSurfaceVariant live in VoxlyStyles.supportingTextStyle and inherit to
        // displayText (inheritance flag); the duration pill keeps its own Surface contentColor.
        Column(
            modifier = Modifier.styleable(null, VoxlyStyles.supportingTextStyle)
        ) {
            if (displayText.isNotEmpty()) {
                Text(
                    text = displayText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = colorScheme.tertiaryContainer,
                contentColor = colorScheme.onTertiaryContainer
            ) {
                Text(
                    text = duration,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    },
    leadingContent = {
        AudioFileRowCover(
            audioFile = audioFile,
            roleAccent = roleAccent,
            coverSize = coverSize,
            sharedElementKey = sharedElementKey,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope
        )
    },
    trailingContent = {
        AnimatedAudioFileTrailing(
            state = if (isSelected) AudioFileTrailing.Check else AudioFileTrailing.None,
            slotSize = IconSizeMedium,
            checkIconModifier = Modifier.size(IconSizeMedium),
            onAction = null
        )
    }
)
}
