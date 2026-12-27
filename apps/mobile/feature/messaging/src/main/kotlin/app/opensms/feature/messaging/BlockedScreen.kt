package app.opensms.feature.messaging

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.opensms.core.model.MessageAddress
import kotlinx.coroutines.launch

/** The numbers that the user blocked, to unblock them or to add another one. */
@Composable
fun BlockedScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = hiltViewModel<BlockedViewModel>()
    val numbers by viewModel.numbers.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val failed = stringResource(R.string.block_failed)

    fun change(block: suspend () -> Boolean) {
        scope.launch { if (!block()) snackbar.showSnackbar(failed) }
    }
    BlockedLayout(
        numbers = numbers,
        onBack = onBack,
        onBlock = { change { viewModel.block(it) } },
        onUnblock = { change { viewModel.unblock(it) } },
        modifier = modifier,
        snackbar = snackbar,
    )
}

/** @param numbers `null` while they load. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlockedLayout(
    numbers: List<BlockedItem>?,
    onBack: () -> Unit,
    onBlock: (String) -> Unit,
    onUnblock: (MessageAddress) -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.blocked_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { adding = true }) {
                        Icon(painterResource(R.drawable.ic_add), stringResource(R.string.blocked_add))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            numbers == null -> {
                Box(Modifier.fillMaxSize())
            }

            numbers.isEmpty() -> {
                Notice(R.string.blocked_empty_title, R.string.blocked_empty_body, Modifier.padding(padding))
            }

            else -> {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                    item { Explanation() }
                    items(numbers, key = { it.number.value }) { BlockedRow(it, onUnblock = { onUnblock(it.number) }) }
                }
            }
        }
    }
    if (adding) AddDialog(onBlock, onDismiss = { adding = false })
}

/** The list is not only of OpenSMS, so the user has to know what else it does. */
@Composable
private fun Explanation() {
    Text(
        text = stringResource(R.string.blocked_explanation),
        modifier = Modifier.padding(PaddingValues(horizontal = 16.dp, vertical = 8.dp)),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun BlockedRow(
    item: BlockedItem,
    onUnblock: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = item.name ?: item.number.value,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (item.name != null) {
                Text(
                    text = item.number.value,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        TextButton(onClick = onUnblock) { Text(stringResource(R.string.unblock)) }
    }
}

@Composable
private fun AddDialog(
    onBlock: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val number = rememberTextFieldState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.blocked_add)) },
        text = {
            OutlinedTextField(
                state = number,
                label = { Text(stringResource(R.string.blocked_add_number)) },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Phone),
                lineLimits = TextFieldLineLimits.SingleLine,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onBlock(number.text.toString())
                    onDismiss()
                },
                enabled = number.text.toString().toBlockable() != null,
            ) { Text(stringResource(R.string.block)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Preview
@Composable
private fun BlockedScreenPreview() {
    val numbers =
        listOf(
            BlockedItem(MessageAddress("+15555550100"), "Ana"),
            BlockedItem(MessageAddress("+15555550101"), null),
        )
    MaterialTheme { BlockedLayout(numbers, onBack = {}, onBlock = {}, onUnblock = {}) }
}
