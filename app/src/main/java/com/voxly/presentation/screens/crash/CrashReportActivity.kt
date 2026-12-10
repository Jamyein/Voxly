package com.voxly.presentation.screens.crash

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.voxly.R
import com.voxly.core.util.CrashReportType
import com.voxly.core.util.CrashReporter
import com.voxly.presentation.theme.ExpressiveShapes
import com.voxly.presentation.theme.LocalReducedMotion
import com.voxly.presentation.theme.MP3TagTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Crash / freeze report page. Intentionally Hilt-free: it must render in a fresh
 * process right after a crash, before any app singletons are safe to touch. It only
 * reads the report file from disk and acknowledges it (so it is not re-shown).
 */
class CrashReportActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_REPORT_PATH = "crash_report_path"
        const val EXTRA_REPORT_TYPE = "crash_report_type"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val reportPath = intent.getStringExtra(EXTRA_REPORT_PATH)
        val type = CrashReportType.fromKey(intent.getStringExtra(EXTRA_REPORT_TYPE))
            ?: CrashReportType.JAVA_CRASH
        val reportText = reportPath?.let { path -> runCatching { File(path).readText() }.getOrNull() }
        val reportTimestamp = reportPath?.let { File(it).lastModified() } ?: 0L
        val reportFileName = reportPath?.let { File(it).name }
        val reportSizeBytes = reportPath?.let { File(it).length() } ?: 0L

        // One-time page: once this report has been acknowledged it must never be shown
        // again, even if the activity is recreated or its task is restored. Close
        // immediately instead of displaying a report the user already saw.
        if (CrashReporter.isAlreadyShown(this, reportTimestamp)) {
            finish()
            return
        }
        if (reportTimestamp > 0L) {
            CrashReporter.acknowledgeReport(this, reportTimestamp)
        }

        setContent {
            MP3TagTheme {
                BackHandler { CrashReporter.exitApp(this@CrashReportActivity) }
                CrashReportScreen(
                    type = type,
                    reportText = reportText,
                    reportFileName = reportFileName,
                    reportSizeBytes = reportSizeBytes,
                    reportTimestamp = reportTimestamp,
                    onCopy = {
                        reportText?.let { text ->
                            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Voxly Crash Report", text))
                            Toast.makeText(this@CrashReportActivity, R.string.crash_page_copied, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onShareText = { reportText?.let { shareText(it) } },
                    onExportFile = { reportPath?.let { shareFile(File(it)) } },
                    onRestart = { CrashReporter.restartApp(this@CrashReportActivity) },
                    onExit = { CrashReporter.exitApp(this@CrashReportActivity) }
                )
            }
        }
    }

    private fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.crash_page_share_subject))
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, getString(R.string.crash_page_share)))
    }

    private fun shareFile(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, getString(R.string.crash_page_export)))
        } catch (e: Exception) {
            Toast.makeText(this, R.string.crash_page_export_failed, Toast.LENGTH_SHORT).show()
        }
    }
}

/**
 * Staggered entrance helper: fades + scales the wrapped section in, each [step] delayed
 * ~90ms after the previous one so the page assembles top-to-bottom. Springs come from the
 * active MotionScheme (already instant under reduced motion); the delay is skipped when
 * [LocalReducedMotion] is on. Scope-free by design (plain Animatable, no AnimatedVisibility).
 */
@Composable
private fun StaggerReveal(
    step: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val reduced = LocalReducedMotion.current
    val spec = if (reduced) tween<Float>(durationMillis = 0) else MaterialTheme.motionScheme.slowEffectsSpec()
    val progress = remember { Animatable(0f) }
    LaunchedEffect(reduced) {
        if (!reduced) delay(step * 90L)
        progress.animateTo(1f, animationSpec = spec)
    }
    val p = progress.value
    Box(
        modifier = modifier.graphicsLayer {
            alpha = p
            scaleX = 0.97f + 0.03f * p
            scaleY = 0.97f + 0.03f * p
        }
    ) { content() }
}

@Composable
private fun CrashReportScreen(
    type: CrashReportType,
    reportText: String?,
    reportFileName: String?,
    reportSizeBytes: Long,
    reportTimestamp: Long,
    onCopy: () -> Unit,
    onShareText: () -> Unit,
    onExportFile: () -> Unit,
    onRestart: () -> Unit,
    onExit: () -> Unit
) {
    val isAnr = type == CrashReportType.ANR
    val title = stringResource(if (isAnr) R.string.crash_page_title_anr else R.string.crash_page_title_crash)
    val subtitle = stringResource(if (isAnr) R.string.crash_page_subtitle_anr else R.string.crash_page_subtitle_crash)
    val crashTime = if (reportTimestamp > 0L) {
        stringResource(
            R.string.crash_page_report_time,
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(reportTimestamp))
        )
    } else null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        StaggerReveal(step = 0) {
            CrashHero(
                type = type,
                title = title,
                subtitle = subtitle,
                crashTime = crashTime,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp)
            )
        }

        StaggerReveal(step = 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ActionTile(Icons.Default.ContentCopy, R.string.crash_page_copy, reportText != null, onCopy, Modifier.weight(1f))
                ActionTile(Icons.Default.Share, R.string.crash_page_share, reportText != null, onShareText, Modifier.weight(1f))
                ActionTile(Icons.Default.Archive, R.string.crash_page_export, reportText != null, onExportFile, Modifier.weight(1f))
            }
        }

        StaggerReveal(step = 2, modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp)
            ) {
                if (reportText == null) {
                    EmptyReport()
                } else {
                    ReportCard(
                        text = reportText,
                        fileName = reportFileName,
                        sizeBytes = reportSizeBytes
                    )
                }
            }
        }

        StaggerReveal(step = 3) {
            Column(modifier = Modifier.padding(top = 12.dp)) {
                BottomActionBar(onExit = onExit, onRestart = onRestart)
            }
        }
    }
}

/**
 * Hero header: tertiary gradient banner with a badge icon on a tonal circle, then the
 * display title, type pill, subtitle and crash time below it.
 */
@Composable
private fun CrashHero(
    type: CrashReportType,
    title: String,
    subtitle: String,
    crashTime: String?,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val icon: ImageVector = when (type) {
        CrashReportType.ANR -> Icons.Default.WarningAmber
        CrashReportType.NATIVE_CRASH -> Icons.Default.Memory
        CrashReportType.JAVA_CRASH -> Icons.Default.ErrorOutline
    }
    val pill = stringResource(
        when (type) {
            CrashReportType.ANR -> R.string.crash_page_type_anr
            CrashReportType.NATIVE_CRASH -> R.string.crash_page_type_native
            CrashReportType.JAVA_CRASH -> R.string.crash_page_type_java
        }
    )

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .clip(ExpressiveShapes.ExtraRounded)
                .background(Brush.linearGradient(listOf(scheme.tertiaryContainer, scheme.tertiary))),
            contentAlignment = Alignment.Center
        ) {
            // Decorative accents offset behind the badge (pure tint overlays, no draw).
            Box(
                modifier = Modifier
                    .size(112.dp)
                    .offset(x = 54.dp, y = -38.dp)
                    .clip(CircleShape)
                    .background(scheme.tertiary.copy(alpha = 0.35f))
            )
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .offset(x = -68.dp, y = 42.dp)
                    .clip(ExpressiveShapes.ExtraRounded)
                    .background(scheme.tertiary.copy(alpha = 0.28f))
            )
            Box(
                modifier = Modifier
                    .size(92.dp)
                    .clip(CircleShape)
                    .background(scheme.onTertiary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.tertiary,
                    modifier = Modifier.size(46.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Surface(
                shape = ExpressiveShapes.ExtraLarge,
                color = scheme.tertiaryContainer
            ) {
                Text(
                    text = pill,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = scheme.onSurfaceVariant
        )
        if (crashTime != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = crashTime,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

/** Icon + label magnet tile for the copy / share / export actions. */
@Composable
private fun ActionTile(
    icon: ImageVector,
    labelRes: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(64.dp),
        shape = ExpressiveShapes.ExtraLarge
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.height(4.dp))
            Text(stringResource(labelRes), style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Report body card: file-name + size + line-count header, then the selectable monospace text. */
@Composable
private fun ReportCard(text: String, fileName: String?, sizeBytes: Long) {
    val scheme = MaterialTheme.colorScheme
    val sizeText = stringResource(R.string.crash_page_report_size, (sizeBytes / 1024).coerceAtLeast(1).toInt())
    val linesText = stringResource(R.string.crash_page_report_lines, text.count { it == '\n' } + 1)

    Surface(
        modifier = Modifier.fillMaxSize(),
        shape = ExpressiveShapes.Large,
        color = scheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, scheme.outlineVariant)
    ) {
        Column {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = fileName ?: "",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row {
                    Text(sizeText, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    Text(" · ", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    Text(linesText, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            HorizontalDivider(color = scheme.outlineVariant)
            SelectionContainer {
                Text(
                    text = text,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 17.sp
                    ),
                    color = scheme.onSurface
                )
            }
        }
    }
}

/** Friendly empty state when the report file could not be read. */
@Composable
private fun EmptyReport() {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = scheme.outline,
            modifier = Modifier.size(52.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.crash_page_no_report),
            style = MaterialTheme.typography.bodyLarge,
            color = scheme.onSurfaceVariant
        )
    }
}

/** Fixed bottom bar: secondary Exit + primary Restart. */
@Composable
private fun BottomActionBar(onExit: () -> Unit, onRestart: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FilledTonalButton(
                onClick = onExit,
                modifier = Modifier.weight(1f),
                shape = ExpressiveShapes.ExtraLarge
            ) {
                Text(stringResource(R.string.crash_page_exit))
            }
            Button(
                onClick = onRestart,
                modifier = Modifier.weight(2f),
                shape = ExpressiveShapes.ExtraLarge
            ) {
                Icon(
                    imageVector = Icons.Default.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.crash_page_restart))
            }
        }
    }
}
