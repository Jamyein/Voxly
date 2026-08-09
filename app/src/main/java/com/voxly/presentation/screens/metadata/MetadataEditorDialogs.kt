package com.voxly.presentation.screens.metadata

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.voxly.R
import com.voxly.domain.model.AudioMetadata
import com.voxly.domain.model.ReplayGainInfo
import com.voxly.presentation.icons.AppIcon
import com.voxly.presentation.icons.appIconPainter
import com.voxly.presentation.ui.decodeBitmapFromBytes
import com.voxly.presentation.ui.loadAlbumArtOriginalBitmap
import com.voxly.presentation.viewmodel.ConvertibleField
import com.voxly.presentation.viewmodel.MetadataEditorUiState
import com.voxly.presentation.viewmodel.MetadataField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dialog for confirming discard of unsaved changes.
 */
@Composable
fun DiscardChangesDialog(
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        title = { Text(stringResource(R.string.dialog_unsaved_changes)) },
        text = { Text(stringResource(R.string.dialog_discard_changes_message)) },
        confirmButton = {
            TextButton(onClick = onSave) {
                Text(stringResource(R.string.dialog_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDiscard) {
                Text(stringResource(R.string.dialog_discard))
            }
        }
    )
}

/**
 * Dialog for re-authorizing SAF permissions.
 */
@Composable
fun ReauthorizeDialog(
    onDismiss: () -> Unit,
    onSelectDirectory: () -> Unit,
    onSelectFile: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        title = { Text("Write permission required") },
        text = {
            Text("Select the current file or its parent directory to restore SAF write access.")
        },
        confirmButton = {
            TextButton(onClick = onSelectDirectory) {
                Text("Select directory")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onSelectFile) {
                    Text("Select file")
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            }
        }
    )
}

/**
 * Bottom sheet for album art options.
 *
 * 卡片式操作行（与 MoreOptionsSheet 同风格）：surfaceContainerHigh 容器、headlineSmall 标题、
 * 分组小节标签；破坏性操作（移除封面）以 error 色区分。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumArtOptionsSheet(
    hasAlbumArt: Boolean,
    onDismiss: () -> Unit,
    onPickFromGallery: () -> Unit,
    onTakePhoto: () -> Unit,
    onFetchOnline: () -> Unit,
    onViewArt: () -> Unit,
    onRotateArt: () -> Unit,
    onRemoveArt: () -> Unit,
    albumArt: ByteArray? = null
) {
    // 封面像素尺寸：inJustDecodeBounds 只读图像头部，不真正解码位图
    val coverDimensions by produceState<IntSize?>(
        initialValue = null,
        key1 = albumArt
    ) {
        value = withContext(Dispatchers.Default) {
            val bytes = albumArt
            if (bytes == null || bytes.isEmpty()) {
                null
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    IntSize(opts.outWidth, opts.outHeight)
                } else {
                    null
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp)
        ) {
            Text(
                text = stringResource(R.string.album_art_picker_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 16.dp, top = 8.dp)
            )

            // 更换封面
            AlbumArtActionRow(
                icon = Icons.Default.PhotoLibrary,
                label = stringResource(R.string.pick_from_gallery),
                onClick = onPickFromGallery
            )
            Spacer(modifier = Modifier.height(8.dp))

            AlbumArtActionRow(
                icon = Icons.Default.CameraAlt,
                label = stringResource(R.string.take_photo),
                onClick = onTakePhoto
            )
            Spacer(modifier = Modifier.height(8.dp))

            AlbumArtActionRow(
                icon = Icons.Default.CloudDownload,
                label = stringResource(R.string.fetch_online_cover_art),
                onClick = onFetchOnline
            )

            if (hasAlbumArt) {
                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.album_art_current_cover_section),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val dims = coverDimensions
                    if (dims != null) {
                        AlbumArtDimensionChip(width = dims.width, height = dims.height)
                    }
                }

                AlbumArtActionRow(
                    icon = Icons.Default.ZoomIn,
                    label = stringResource(R.string.album_art_view),
                    onClick = onViewArt
                )
                Spacer(modifier = Modifier.height(8.dp))

                AlbumArtActionRow(
                    icon = Icons.AutoMirrored.Filled.RotateRight,
                    label = stringResource(R.string.album_art_rotate),
                    onClick = onRotateArt
                )
                Spacer(modifier = Modifier.height(8.dp))

                AlbumArtActionRow(
                    icon = Icons.Default.Delete,
                    label = stringResource(R.string.remove_album_art),
                    onClick = onRemoveArt,
                    destructive = true
                )
            }
        }
    }
}

/**
 * 封面操作单行：Surface 卡片式行，与 MoreOptionsSheet 的列表项风格一致。
 *
 * @param destructive 破坏性操作（如移除封面）时图标与文字使用 error 色
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlbumArtActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    destructive: Boolean = false
) {
    val iconTint = if (destructive) MaterialTheme.colorScheme.error
    else MaterialTheme.colorScheme.onSurfaceVariant
    val labelColor = if (destructive) MaterialTheme.colorScheme.error
    else MaterialTheme.colorScheme.onSurface

    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = labelColor
            )
        }
    }
}

/**
 * 封面像素尺寸 chip：secondaryContainer 胶囊，显示当前封面 W × H px。
 */
@Composable
private fun AlbumArtDimensionChip(width: Int, height: Int) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.PhotoSizeSelectLarge,
                contentDescription = null,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.album_art_dimensions, width, height),
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

/**
 * 全屏原图查看器（lightbox）：可双指缩放/平移、双击放大/还原，单击或返回关闭。
 * 优先显示编辑后的封面字节（原图全分辨率解码），无内嵌封面时回退到磁盘封面。
 */
@Composable
fun AlbumArtPreviewDialog(
    albumArt: ByteArray?,
    filePath: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    val previewBitmap by produceState<Bitmap?>(
        initialValue = null,
        key1 = albumArt,
        key2 = filePath
    ) {
        value = when {
            albumArt != null -> withContext(Dispatchers.Default) {
                decodeAlbumArtPreview(albumArt, FULL_SCREEN_ART_MAX_SIZE_PX)
            }
            !filePath.isNullOrBlank() -> withContext(Dispatchers.IO) {
                runCatching {
                    loadAlbumArtOriginalBitmap(context, filePath, FULL_SCREEN_ART_MAX_SIZE_PX)
                }.getOrNull()
            }
            else -> null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f))
        ) {
            val bitmap = previewBitmap
            if (bitmap != null) {
                ZoomableAlbumArt(bitmap = bitmap, onDismiss = onDismiss)
            } else {
                // 解码中：查看入口仅在 hasAlbumArt 时可见，此处 null 即加载中
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            // 关闭按钮（避让状态栏）
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.35f), CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.dialog_close),
                    tint = Color.White
                )
            }

            // 操作提示（避让手势导航条）
            Text(
                text = stringResource(R.string.album_art_viewer_hint),
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            )
        }
    }
}

/** 全屏查看封面的解码上限（真实专辑封面远小于此值，仅防御超大图防 OOM） */
private const val FULL_SCREEN_ART_MAX_SIZE_PX = 4096

/** 双击缩放的目标倍率 */
private const val DOUBLE_TAP_ZOOM = 2.5f

/** 手势缩放上限 */
private const val MAX_ZOOM = 5f

/**
 * 可缩放/平移的封面图（lightbox 内层）。
 *
 * - 双指捏合：围绕手势质心缩放（1x–5x），平移限位在图内
 * - 双击：在 1x 与 2.5x（以点击点为焦点）间切换，弹簧动画过渡
 * - 单击：关闭（由外层 onDismiss 处理）
 *
 * 手势驱动的缩放直接写 Animatable（主线程顺序执行，无竞态）；双击动画用独立协程驱动，
 * 捏合开始时取消，避免动画与手势互相覆盖。
 */
@Composable
private fun ZoomableAlbumArt(
    bitmap: Bitmap,
    onDismiss: () -> Unit
) {
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val imageAspect = remember(bitmap) { bitmap.width.toFloat() / bitmap.height.toFloat() }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val scale = remember { Animatable(1f) }
    val offset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    // 双击动画的 Job：捏合开始时取消，避免动画与手势互相覆盖
    var doubleTapAnimJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    val doubleTapScaleSpec = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )
    val doubleTapOffsetSpec = spring<Offset>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, gestureZoom, _ ->
                    doubleTapAnimJob?.cancel()
                    val oldZoom = scale.value
                    val newZoom = (oldZoom * gestureZoom).coerceIn(1f, MAX_ZOOM)
                    val k = newZoom / oldZoom
                    // graphicsLayer 以节点中心为缩放 pivot：先平移，再绕质心缩放
                    val c0 = Offset(
                        containerSize.width / 2f,
                        containerSize.height / 2f
                    )
                    val panned = offset.value + pan
                    val newOffset = Offset(
                        x = k * panned.x + (1 - k) * (centroid.x - c0.x),
                        y = k * panned.y + (1 - k) * (centroid.y - c0.y)
                    ).clampToImage(containerSize, imageAspect, newZoom)
                    scope.launch {
                        scale.snapTo(newZoom)
                        offset.snapTo(newOffset)
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onDismiss() },
                    onDoubleTap = { tapPos ->
                        doubleTapAnimJob?.cancel()
                        doubleTapAnimJob = scope.launch {
                            val targetZoom: Float
                            val targetOffset: Offset
                            if (scale.value > 1.01f) {
                                targetZoom = 1f
                                targetOffset = Offset.Zero
                            } else {
                                targetZoom = DOUBLE_TAP_ZOOM
                                val k = targetZoom / scale.value
                                val c0 = Offset(
                                    containerSize.width / 2f,
                                    containerSize.height / 2f
                                )
                                targetOffset = Offset(
                                    x = k * offset.value.x + (1 - k) * (tapPos.x - c0.x),
                                    y = k * offset.value.y + (1 - k) * (tapPos.y - c0.y)
                                ).clampToImage(containerSize, imageAspect, targetZoom)
                            }
                            coroutineScope {
                                launch { scale.animateTo(targetZoom, doubleTapScaleSpec) }
                                launch { offset.animateTo(targetOffset, doubleTapOffsetSpec) }
                            }
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Image(
            bitmap = imageBitmap,
            contentDescription = stringResource(R.string.cd_album_art),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    translationX = offset.value.x
                    translationY = offset.value.y
                }
        )
    }
}

/**
 * 平移限位：保证缩放后图像边缘不越出视口（zoom=1 时上限为 0，自动归位）。
 */
private fun Offset.clampToImage(
    containerSize: IntSize,
    imageAspect: Float,
    zoom: Float
): Offset {
    if (containerSize == IntSize.Zero || imageAspect.isNaN() || imageAspect <= 0f) return Offset.Zero
    val cw = containerSize.width.toFloat()
    val ch = containerSize.height.toFloat()
    val drawnWidth = minOf(cw, ch * imageAspect)
    val drawnHeight = minOf(ch, cw / imageAspect)
    val maxX = ((drawnWidth * zoom - cw) / 2f).coerceAtLeast(0f)
    val maxY = ((drawnHeight * zoom - ch) / 2f).coerceAtLeast(0f)
    return Offset(x.coerceIn(-maxX, maxX), y.coerceIn(-maxY, maxY))
}

/**
 * Conversion type for Chinese character conversion.
 */
enum class ConversionType {
    TO_SIMPLIFIED,
    TO_TRADITIONAL
}

fun metadataFieldsToConvertible(fields: Set<MetadataField>): Set<ConvertibleField> {
    return fields.mapNotNull { field ->
        when (field) {
            MetadataField.TITLE -> ConvertibleField.TITLE
            MetadataField.ARTIST -> ConvertibleField.ARTIST
            MetadataField.ALBUM -> ConvertibleField.ALBUM
            MetadataField.ALBUM_ARTIST -> ConvertibleField.ALBUM_ARTIST
            MetadataField.GENRE -> ConvertibleField.GENRE
            MetadataField.COMPOSER -> ConvertibleField.COMPOSER
            MetadataField.LYRICIST -> ConvertibleField.LYRICIST
            MetadataField.COMMENT -> ConvertibleField.COMMENT
            MetadataField.LYRICS -> ConvertibleField.LYRICS
            else -> null
        }
    }.toSet()
}

/**
 * Dialog for selecting metadata fields to convert.
 */
@Composable
fun ConversionDialog(
    conversionType: ConversionType,
    onDismiss: () -> Unit,
    onConfirm: (Set<ConvertibleField>) -> Unit
) {
    var selectedFields by remember {
        mutableStateOf(
            setOf(
                ConvertibleField.TITLE,
                ConvertibleField.ARTIST,
                ConvertibleField.ALBUM,
                ConvertibleField.ALBUM_ARTIST,
                ConvertibleField.GENRE,
                ConvertibleField.COMPOSER,
                ConvertibleField.LYRICIST,
                ConvertibleField.COMMENT,
                ConvertibleField.LYRICS
            )
        )
    }

    val title = if (conversionType == ConversionType.TO_SIMPLIFIED) {
        stringResource(R.string.convert_to_simplified)
    } else {
        stringResource(R.string.convert_to_traditional)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.select_fields_to_convert),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = { selectedFields = ConvertibleField.entries.toSet() }
                    ) {
                        Text(stringResource(R.string.select_all))
                    }
                    TextButton(
                        onClick = { selectedFields = emptySet() }
                    ) {
                        Text(stringResource(R.string.deselect_all))
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp)
                ) {
                    items(ConvertibleField.entries.toList(), key = { it.name }) { field ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedFields = if (field in selectedFields) {
                                        selectedFields - field
                                    } else {
                                        selectedFields + field
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = field in selectedFields,
                                onCheckedChange = { checked ->
                                    selectedFields = if (checked) {
                                        selectedFields + field
                                    } else {
                                        selectedFields - field
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(field.displayName)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selectedFields) },
                enabled = selectedFields.isNotEmpty()
            ) {
                Text(stringResource(R.string.dialog_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_cancel))
            }
        }
    )
}

/**
 * Utility function to decode album art bytes to bitmap.
 */
fun decodeAlbumArtPreview(
    bytes: ByteArray,
    targetSizePx: Int = 1024
): android.graphics.Bitmap? {
    return decodeBitmapFromBytes(bytes, targetSizePx)
}

/**
 * Utility function to read bytes from URI.
 */
fun readBytesFromUri(context: Context, uri: Uri): ByteArray? {
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    }.getOrNull()
}
