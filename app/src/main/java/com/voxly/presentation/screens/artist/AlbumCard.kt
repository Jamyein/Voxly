package com.voxly.presentation.screens.artist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.voxly.presentation.components.AlbumArtImage
import com.voxly.presentation.components.DefaultAlbumArtPlaceholder


/**
 * 专辑卡片
 *
 * 使用 ContentScale.Crop 填充 + 底部 scrim 渐变 + 文字叠加
 * 圆角裁剪由 Carousel 的 maskClip 在外部处理
 */
@Composable
fun AlbumCard(
    albumName: String,
    albumArtist: String?,
    trackCount: Int,
    albumYear: Int?,
    albumArtPath: String?,
    albumId: Long? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrim = MaterialTheme.colorScheme.scrim
    // Text sits on the scrim, not on the surface: onSurface is near-black in the light
    // theme, so derive the content color from the scrim itself to stay readable in both.
    val onScrim = remember(scrim) { if (scrim.luminance() > 0.5f) Color.Black else Color.White }
    val scrimBrush = remember(scrim) {
        Brush.verticalGradient(
            colors = listOf(
                scrim.copy(alpha = 0f),
                scrim.copy(alpha = 0.6f)
            )
        )
    }
    Box(
        modifier = modifier
            .clickable(onClick = onClick),
        contentAlignment = Alignment.BottomStart
    ) {
        // 封面图填满
        if (!albumArtPath.isNullOrBlank() || albumId != null) {
            AlbumArtImage(
                filePath = albumArtPath,
                albumId = albumId,
                contentDescription = albumName,
                modifier = Modifier.fillMaxSize(),
                size = 200.dp,
                contentScale = ContentScale.Crop
            )
        } else {
            DefaultAlbumArtPlaceholder(size = 200.dp)
        }

        // 底部 scrim 渐变遮罩
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp)
                .align(Alignment.BottomCenter)
                .background(scrimBrush)
        )

        // 文字叠加层
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
        ) {
            if (albumYear != null) {
                Text(
                    text = albumYear.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = onScrim.copy(alpha = 0.8f)
                )
            }
            Text(
                text = albumName,
                style = MaterialTheme.typography.labelMedium,
                color = onScrim,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
