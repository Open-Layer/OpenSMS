package app.opensms.feature.messaging

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/** Shows the diagnostic file, so that the user reads it before it leaves the phone. */
@Composable
fun DiagnosticsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = hiltViewModel<DiagnosticsViewModel>()
    val text by viewModel.text.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val saved = stringResource(R.string.diagnostics_saved)
    val notSaved = stringResource(R.string.diagnostics_not_saved)
    val subject = stringResource(R.string.diagnostics_title)
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PLAIN_TEXT)) { destination ->
            // It is `null` if the user did not choose a place.
            if (destination != null) {
                scope.launch { snackbar.showSnackbar(if (viewModel.save(destination)) saved else notSaved) }
            }
        }
    DiagnosticsLayout(
        text = text,
        onBack = onBack,
        onShare = { text?.let { context.share(it, subject) } },
        onSave = { context.guarded { save.launch(FILE_NAME) } },
        modifier = modifier,
        snackbar = snackbar,
    )
}

/** @param text `null` while the file is written. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiagnosticsLayout(
    text: String?,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.diagnostics_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                    }
                },
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onSave, modifier = Modifier.weight(1f), enabled = text != null) {
                    Text(stringResource(R.string.diagnostics_save))
                }
                Button(onClick = onShare, modifier = Modifier.weight(1f), enabled = text != null) {
                    Text(stringResource(R.string.diagnostics_share))
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.diagnostics_explanation),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (text != null) FileText(text)
        }
    }
}

/** With the letters of a terminal, so that the values stay in line. The user can copy a part of it. */
@Composable
private fun FileText(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp)) {
        SelectionContainer {
            Text(
                text = text,
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(16.dp),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** The user chooses the app that receives the text, for example the mail. */
private fun Context.share(
    text: String,
    subject: String,
) {
    val send =
        Intent(Intent.ACTION_SEND)
            .setType(PLAIN_TEXT)
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, text)
    guarded { startActivity(Intent.createChooser(send, null)) }
}

private const val PLAIN_TEXT = "text/plain"
private const val FILE_NAME = "opensms-diagnostic.txt"

@Preview
@Composable
private fun DiagnosticsScreenPreview() {
    val text = "OpenSMS diagnostic file\nCreated: 2026-01-01T00:00:00Z\n\nApp and phone\n  Version: 1.0.0 (2)\n"
    MaterialTheme { DiagnosticsLayout(text, onBack = {}, onShare = {}, onSave = {}) }
}
