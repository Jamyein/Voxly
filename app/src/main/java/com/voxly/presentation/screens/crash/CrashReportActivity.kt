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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.voxly.R
import com.voxly.core.util.CrashReportType
import com.voxly.core.util.CrashReporter
import com.voxly.presentation.theme.MP3TagTheme
import java.io.File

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

@Composable
private fun CrashReportScreen(
    type: CrashReportType,
    reportText: String?,
    onCopy: () -> Unit,
    onShareText: () -> Unit,
    onExportFile: () -> Unit,
    onRestart: () -> Unit,
    onExit: () -> Unit
) {
    val isAnr = type == CrashReportType.ANR
    val headerIcon: ImageVector = if (isAnr) Icons.Default.WarningAmber else Icons.Default.ErrorOutline

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp)
    ) {
        Spacer(modifier = Modifier.height(24.dp))

        // Title
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = headerIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(44.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = stringResource(
                    if (isAnr) R.string.crash_page_title_anr else R.string.crash_page_title_crash
                ),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(
                if (isAnr) R.string.crash_page_subtitle_anr else R.string.crash_page_subtitle_crash
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Log actions: copy / share text / export file
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onCopy,
                enabled = reportText != null,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.crash_page_copy))
            }
            OutlinedButton(
                onClick = onShareText,
                enabled = reportText != null,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.crash_page_share))
            }
            OutlinedButton(
                onClick = onExportFile,
                enabled = reportText != null,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Archive,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.crash_page_export))
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Report body (selectable, so long-press can copy any part)
        Box(modifier = Modifier.weight(1f)) {
            if (reportText == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.crash_page_no_report),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    SelectionContainer {
                        Text(
                            text = reportText,
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Bottom actions
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(
                onClick = onExit,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.crash_page_exit))
            }
            Button(
                onClick = onRestart,
                modifier = Modifier.weight(1f)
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
        Spacer(modifier = Modifier.height(20.dp))
    }
}
