package com.voxly.presentation.screens.metadata

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.voxly.R
import com.voxly.domain.model.AudioFile
import com.voxly.domain.model.AudioMetadata
import com.voxly.presentation.icons.AppIcon
import com.voxly.presentation.viewmodel.MetadataField

/** 歌词输入框正在滚动时为 true，供外层悬浮工具栏忽略本次 nested scroll 事件。 */
val LocalLyricsScrolling = compositionLocalOf { mutableStateOf(false) }

private val FieldSpacing = 12.dp

/** Minimum width that keeps a filled tonal field comfortably readable (M3 text field spec). */
private val MinFieldWidth = 280.dp

/**
 * Metadata fields section containing all editable metadata fields.
 */
@Composable
fun MetadataFieldsSection(
    metadata: AudioMetadata,
    modifiedFields: Set<MetadataField>,
    onTitleChange: (String) -> Unit,
    onArtistChange: (String) -> Unit,
    onAlbumChange: (String) -> Unit,
    onAlbumArtistChange: (String) -> Unit,
    onYearChange: (String) -> Unit,
    onGenreChange: (String) -> Unit,
    onComposerChange: (String) -> Unit,
    onLyricistChange: (String) -> Unit,
    onCommentChange: (String) -> Unit,
    onLyricsChange: (String) -> Unit,
    onTrackNumberChange: (String, String) -> Unit,
    onDiscNumberChange: (String, String) -> Unit,
    audioFile: AudioFile,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        SectionTitle(stringResource(R.string.basic_information), AppIcon.Album)

        BasicMetadataFields(
            metadata = metadata,
            modifiedFields = modifiedFields,
            onTitleChange = onTitleChange,
            onArtistChange = onArtistChange,
            onAlbumChange = onAlbumChange,
            onAlbumArtistChange = onAlbumArtistChange
        )

        Spacer(modifier = Modifier.height(16.dp))

        SectionTitle(stringResource(R.string.track_information), AppIcon.PlaylistAdd)

        TrackInfoFields(
            metadata = metadata,
            onTrackNumberChange = onTrackNumberChange,
            onDiscNumberChange = onDiscNumberChange
        )

        Spacer(modifier = Modifier.height(16.dp))

        SectionTitle(stringResource(R.string.additional_information), AppIcon.AutoFix)

        AdvancedMetadataFields(
            metadata = metadata,
            modifiedFields = modifiedFields,
            onYearChange = onYearChange,
            onGenreChange = onGenreChange,
            onComposerChange = onComposerChange,
            onLyricistChange = onLyricistChange,
            onCommentChange = onCommentChange
        )

        Spacer(modifier = Modifier.height(16.dp))

        SectionTitle(stringResource(R.string.lyrics_section_title), AppIcon.AudioFile)

        LyricsField(
            metadata = metadata,
            modifiedFields = modifiedFields,
            onLyricsChange = onLyricsChange
        )

        Spacer(modifier = Modifier.height(16.dp))

        SectionTitle(stringResource(R.string.file_information), AppIcon.FolderOpen)

        FileInfoSection(audioFile = audioFile)
    }
}

/**
 * Owns the local editing buffer for one metadata value while delegating persistence to the
 * existing debounced callback. External replacements (online metadata, history restore) still
 * reset the buffer because it is keyed by the incoming value.
 */
@Composable
private fun MetadataValueField(
    value: String?,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isModified: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardType: KeyboardType = KeyboardType.Text,
    placeholder: String? = null,
) {
    var text by remember(value) { mutableStateOf(value.orEmpty()) }
    MetadataTextField(
        value = text,
        onValueChange = {
            text = it
            onValueChange(it)
        },
        label = label,
        modifier = modifier,
        isModified = isModified,
        singleLine = singleLine,
        minLines = minLines,
        keyboardType = keyboardType,
        placeholder = placeholder,
    )
}

/**
 * Places two related fields side by side only when both can keep their minimum readable width;
 * otherwise they stack, so narrow panes never crush labels or the focus clear action.
 */
@Composable
private fun AdaptiveFieldPair(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        if (maxWidth >= MinFieldWidth * 2 + FieldSpacing) {
            Row(horizontalArrangement = Arrangement.spacedBy(FieldSpacing)) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(FieldSpacing)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun BasicMetadataFields(
    metadata: AudioMetadata,
    modifiedFields: Set<MetadataField>,
    onTitleChange: (String) -> Unit,
    onArtistChange: (String) -> Unit,
    onAlbumChange: (String) -> Unit,
    onAlbumArtistChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(FieldSpacing)) {
        MetadataValueField(
            value = metadata.title,
            onValueChange = onTitleChange,
            label = stringResource(R.string.metadata_title),
            isModified = MetadataField.TITLE in modifiedFields,
            modifier = Modifier.fillMaxWidth()
        )
        MetadataValueField(
            value = metadata.artist,
            onValueChange = onArtistChange,
            label = stringResource(R.string.metadata_artist),
            isModified = MetadataField.ARTIST in modifiedFields,
            modifier = Modifier.fillMaxWidth()
        )
        MetadataValueField(
            value = metadata.album,
            onValueChange = onAlbumChange,
            label = stringResource(R.string.metadata_album),
            isModified = MetadataField.ALBUM in modifiedFields,
            modifier = Modifier.fillMaxWidth()
        )
        MetadataValueField(
            value = metadata.albumArtist,
            onValueChange = onAlbumArtistChange,
            label = stringResource(R.string.metadata_album_artist),
            isModified = MetadataField.ALBUM_ARTIST in modifiedFields,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun TrackInfoFields(
    metadata: AudioMetadata,
    onTrackNumberChange: (String, String) -> Unit,
    onDiscNumberChange: (String, String) -> Unit
) {
    val totalTracks = metadata.totalTracks?.toString().orEmpty()
    val totalDiscs = metadata.totalDiscs?.toString().orEmpty()
    AdaptiveFieldPair(
        first = { modifier ->
            MetadataValueField(
                value = metadata.trackNumber?.toString(),
                onValueChange = { onTrackNumberChange(it, totalTracks) },
                label = stringResource(R.string.label_track),
                modifier = modifier,
                keyboardType = KeyboardType.Number,
            )
        },
        second = { modifier ->
            MetadataValueField(
                value = metadata.discNumber?.toString(),
                onValueChange = { onDiscNumberChange(it, totalDiscs) },
                label = stringResource(R.string.label_disc),
                modifier = modifier,
                keyboardType = KeyboardType.Number,
            )
        }
    )
}

@Composable
private fun AdvancedMetadataFields(
    metadata: AudioMetadata,
    modifiedFields: Set<MetadataField>,
    onYearChange: (String) -> Unit,
    onGenreChange: (String) -> Unit,
    onComposerChange: (String) -> Unit,
    onLyricistChange: (String) -> Unit,
    onCommentChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(FieldSpacing)) {
        AdaptiveFieldPair(
            first = { modifier ->
                MetadataValueField(
                    value = metadata.year,
                    onValueChange = onYearChange,
                    label = stringResource(R.string.metadata_year),
                    isModified = MetadataField.YEAR in modifiedFields,
                    modifier = modifier,
                    keyboardType = KeyboardType.Number,
                )
            },
            second = { modifier ->
                MetadataValueField(
                    value = metadata.genre,
                    onValueChange = onGenreChange,
                    label = stringResource(R.string.metadata_genre),
                    isModified = MetadataField.GENRE in modifiedFields,
                    modifier = modifier,
                )
            }
        )
        MetadataValueField(
            value = metadata.composer,
            onValueChange = onComposerChange,
            label = stringResource(R.string.metadata_composer),
            isModified = MetadataField.COMPOSER in modifiedFields,
            modifier = Modifier.fillMaxWidth()
        )
        MetadataValueField(
            value = metadata.lyricist,
            onValueChange = onLyricistChange,
            label = stringResource(R.string.metadata_lyricist),
            isModified = MetadataField.LYRICIST in modifiedFields,
            modifier = Modifier.fillMaxWidth()
        )
        MetadataValueField(
            value = metadata.comment,
            onValueChange = onCommentChange,
            label = stringResource(R.string.metadata_comment),
            isModified = MetadataField.COMMENT in modifiedFields,
            modifier = Modifier.fillMaxWidth(),
            singleLine = false,
            minLines = 3,
        )
    }
}

@Composable
private fun LyricsField(
    metadata: AudioMetadata,
    modifiedFields: Set<MetadataField>,
    onLyricsChange: (String) -> Unit
) {
    val lyricsScrolling = LocalLyricsScrolling.current

    // 拖拽(UserInput)到极限后照常把剩余量交给外层页面；fling 每帧的 SideEffect 与尾部惯性则吞掉，避免页面被带跑
    val consumeFling = remember(lyricsScrolling) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                lyricsScrolling.value = true
                return if (source == NestedScrollSource.SideEffect) Offset(0f, available.y) else Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                lyricsScrolling.value = true
                return available
            }
        }
    }

    MetadataValueField(
        value = metadata.lyrics,
        onValueChange = onLyricsChange,
        label = stringResource(R.string.edit_lyrics),
        isModified = MetadataField.LYRICS in modifiedFields,
        modifier = Modifier
            .fillMaxWidth()
            .height(400.dp)
            .nestedScroll(consumeFling),
        singleLine = false,
        placeholder = stringResource(R.string.no_lyrics_added),
    )
}

@Composable
private fun FileInfoSection(audioFile: AudioFile) {
    FileInfoRow(stringResource(R.string.file_info_format), audioFile.format.displayName)
    FileInfoRow(stringResource(R.string.metadata_bitrate), "${audioFile.bitrate} kbps")
    FileInfoRow(stringResource(R.string.metadata_sample_rate), "${audioFile.sampleRate} Hz")
    FileInfoRow(stringResource(R.string.file_info_channels), audioFile.channels.toString())
    FileInfoRow(stringResource(R.string.metadata_duration), audioFile.getFormattedDuration())
    FileInfoRow(stringResource(R.string.file_info_size), audioFile.getFormattedSize())
}
