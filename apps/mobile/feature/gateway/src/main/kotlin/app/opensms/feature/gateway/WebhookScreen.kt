package app.opensms.feature.gateway

import android.net.InetAddresses
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.opensms.core.data.WebAddress
import app.opensms.core.data.WebhookRecord
import app.opensms.core.data.chosen
import app.opensms.core.data.toText
import app.opensms.core.model.WebhookEvent

/** @param id the webhook to change, or `null` for a new one. */
@Composable
fun WebhookScreen(
    id: String?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = hiltViewModel<WebhookViewModel, WebhookViewModel.Factory> { it.create(id) }
    val webhook by viewModel.webhook.collectAsStateWithLifecycle()
    val newSecret by viewModel.newSecret.collectAsStateWithLifecycle()
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    LaunchedEffect(saved) { if (saved) onBack() }
    val title = if (id == null) R.string.gateway_webhook_create else R.string.gateway_webhook_edit
    Page(stringResource(title), onBack, modifier) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            if (id == null || webhook != null) Form(webhook, viewModel::save)
        }
    }
    newSecret?.let { NewSecretDialog(it, onDone = viewModel::forgetNewSecret) }
}

/** @param webhook `null` for a new one. */
@Composable
private fun Form(
    webhook: WebhookRecord?,
    onSave: (WebhookDraft) -> Unit,
) {
    val url = rememberTextFieldState(webhook?.url ?: "https://")
    var always by rememberSaveable { mutableStateOf(webhook?.always ?: true) }
    // As text, so that it is still there after a rotation. The messages that arrive are never on at first.
    var events by rememberSaveable { mutableStateOf(webhook?.events ?: OUTGOING.toText()) }
    val draft = WebhookDraft(url.text.toString().trim(), namesToEvents(events), always)
    val problem = problemOf(draft.url)
    Message(stringResource(R.string.gateway_webhook_privacy))
    OutlinedTextField(
        state = url,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        label = { Text(stringResource(R.string.gateway_address)) },
        supportingText = { Text(stringResource(problem ?: R.string.gateway_webhook_url_detail)) },
        // The user is still writing the first part.
        isError = problem != null && draft.url !in SCHEMES,
        inputTransformation = InputTransformation.maxLength(WebAddress.MAX_LENGTH),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        lineLimits = TextFieldLineLimits.SingleLine,
    )
    Group {
        SwitchOption(
            title = stringResource(R.string.gateway_webhook_all),
            detail = stringResource(R.string.gateway_webhook_all_detail),
            checked = always,
            onChange = { always = it },
        )
    }
    Group(stringResource(R.string.gateway_webhook_events)) {
        OUTGOING.forEach { event ->
            SwitchOption(
                title = stringResource(event.title()),
                detail = event.code,
                checked = event in draft.events,
                onChange = { on -> events = (if (on) draft.events + event else draft.events - event).toText() },
            )
        }
    }
    IncomingOption(
        url = draft.url,
        checked = WebhookEvent.RECEIVED in draft.events,
        onChange = { on ->
            events = (if (on) draft.events + WebhookEvent.RECEIVED else draft.events - WebhookEvent.RECEIVED).toText()
        },
    )
    if (draft.events.isEmpty()) Message(stringResource(R.string.gateway_webhook_no_events), error = true)
    Button(
        onClick = { onSave(draft) },
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        enabled = problem == null && draft.events.isNotEmpty(),
    ) { Text(stringResource(R.string.gateway_save)) }
}

/**
 * Apart from the other notices, and it asks first: it is the only one that sends private messages out of the phone.
 * See docs/adr/0033-functions-after-v1.md.
 */
@Composable
private fun IncomingOption(
    url: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    var accepting by rememberSaveable { mutableStateOf(false) }
    Group(stringResource(R.string.gateway_webhook_incoming)) {
        SwitchOption(
            title = stringResource(R.string.gateway_webhook_incoming_send),
            detail = WebhookEvent.RECEIVED.code,
            checked = checked,
            onChange = { on -> if (on) accepting = true else onChange(false) },
        )
    }
    Message(stringResource(R.string.gateway_webhook_incoming_detail))
    if (accepting) {
        ConfirmDialog(
            title = stringResource(R.string.gateway_forward_title),
            text = stringResource(R.string.gateway_forward_detail, WebAddress.parse(url)?.host ?: url),
            action = stringResource(R.string.gateway_forward_allow),
            onConfirm = { onChange(true) },
            onDismiss = { accepting = false },
        )
    }
}

private fun namesToEvents(names: String): Set<WebhookEvent> =
    WebhookRecord(id = "", url = "", secret = "", events = names, always = true, createdAt = 0).chosen

/** @return why the address does not work, or `null` if it can work. The names are checked before each event. */
@StringRes
internal fun problemOf(url: String): Int? {
    val address = WebAddress.parse(url) ?: return R.string.gateway_webhook_url_invalid
    val host = address.host.removeSurrounding("[", "]")
    val outside =
        InetAddresses.isNumericAddress(host) && !InetAddresses.parseNumericAddress(host).isLocal(vpn = true)
    return R.string.gateway_webhook_url_not_local.takeIf { !address.secure && outside }
}

@StringRes
internal fun WebhookEvent.title(): Int =
    when (this) {
        WebhookEvent.SUBMITTED -> R.string.gateway_status_submitted
        WebhookEvent.SENT -> R.string.gateway_status_sent
        WebhookEvent.DELIVERED -> R.string.gateway_status_delivered
        WebhookEvent.UNDELIVERED -> R.string.gateway_status_undelivered
        WebhookEvent.FAILED -> R.string.gateway_event_failed
        WebhookEvent.REJECTED -> R.string.gateway_status_rejected
        WebhookEvent.CANCELED -> R.string.gateway_status_canceled
        WebhookEvent.COMPLETED -> R.string.gateway_event_completed
        WebhookEvent.RECEIVED -> R.string.gateway_event_received
    }

/** The events of the messages that the API sends. */
private val OUTGOING = WebhookEvent.entries.filter { it.outgoing }.toSet()

private val SCHEMES = setOf("", "https://", "http://")
