package app.opensms.feature.messaging

import android.graphics.BitmapFactory
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.opensms.core.model.OutgoingAttachment
import app.opensms.core.model.SimCard

/**
 * @param sim `null` if it is chosen in another place of the screen.
 * @param enabled `false` while the previous message is being accepted, or if there is nobody to send it to.
 * @param recipients how many people receive a separate message.
 * @param mms the files of the message, or `null` where the user cannot attach any.
 * @param options what else the user decides about the message, above the text.
 */
@Composable
internal fun MessageInput(
    draft: TextFieldState,
    sim: SimChoice?,
    simulated: Boolean,
    enabled: Boolean,
    countParts: (String) -> Int,
    onSelectSim: (SimCard) -> Unit,
    onSend: () -> Unit,
    recipients: Int = 1,
    mms: MmsDraft? = null,
    options: @Composable () -> Unit = {},
) {
    val parts by remember { derivedStateOf { countParts(draft.text.toString()) } }
    val empty by remember { derivedStateOf { draft.text.isBlank() } }
    val files = mms?.files.orEmpty()
    InputBar {
        if (simulated) Hint(stringResource(R.string.send_simulated))
        options()
        InputHeader(sim, onSelectSim) {
            // It is one MMS, whatever the length of the text.
            if (mms?.isMms == true) MmsCost(mms) else Cost(parts, recipients)
        }
        if (mms != null && files.isNotEmpty()) DraftFiles(files, mms.onRemove)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (mms != null) {
                IconButton(onClick = mms.onAttach) {
                    Icon(painterResource(R.drawable.ic_add), stringResource(R.string.attach))
                }
            }
            OutlinedTextField(
                state = draft,
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.send_placeholder)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = MAX_LINES),
                shape = RoundedCornerShape(24.dp),
            )
            FilledIconButton(onClick = onSend, enabled = enabled && (!empty || files.isNotEmpty())) {
                Icon(painterResource(R.drawable.ic_send), stringResource(R.string.send))
            }
        }
    }
}

/**
 * Above the text: the SIM, if the user can choose it, and what the message costs.
 *
 * @param cost it shows nothing if there is nothing to say.
 */
@Composable
private fun InputHeader(
    sim: SimChoice?,
    onSelectSim: (SimCard) -> Unit,
    cost: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { if (sim != null && sim.sims.size > 1) SimSelector(sim, onSelectSim) }
        cost()
    }
}

/** The carrier charges an MMS in another way than an SMS, and refuses the ones that are too large. */
@Composable
private fun MmsCost(mms: MmsDraft) {
    Hint(
        if (mms.files.isEmpty()) {
            stringResource(R.string.message_mms)
        } else {
            stringResource(R.string.mms_cost, (mms.bytes + KILOBYTE - 1) / KILOBYTE, mms.maxBytes / KILOBYTE)
        },
    )
}

/** What the user attached, to see it and to take it away before sending. */
@Composable
private fun DraftFiles(
    files: List<OutgoingAttachment>,
    onRemove: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        files.forEachIndexed { index, file ->
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    DraftPicture(file)
                    Column(Modifier.padding(horizontal = 8.dp)) {
                        Text(stringResource(file.kind()), style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = stringResource(R.string.attach_size, (file.data.size + KILOBYTE - 1) / KILOBYTE),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    IconButton(onClick = { onRemove(index) }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.new_message_remove))
                    }
                }
            }
        }
    }
}

/** A small copy of a picture. The other files only have their kind. */
@Composable
private fun DraftPicture(file: OutgoingAttachment) {
    val picture =
        remember(file) {
            if (file.type.startsWith("image/")) {
                val options = BitmapFactory.Options().apply { inSampleSize = PREVIEW_SAMPLE }
                BitmapFactory.decodeByteArray(file.data, 0, file.data.size, options)?.asImageBitmap()
            } else {
                null
            }
        }
    if (picture != null) {
        Image(
            bitmap = picture,
            contentDescription = null,
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)),
            contentScale = ContentScale.Crop,
        )
    }
}

/** The carrier charges each SMS, so the user must know how many they are. */
@Composable
private fun Cost(
    parts: Int,
    recipients: Int,
) {
    if (recipients > 1) {
        val total = parts.coerceAtLeast(1) * recipients
        Hint(stringResource(R.string.send_separately, total), Modifier.fillMaxWidth())
    } else if (parts > 1) {
        Hint(pluralStringResource(R.plurals.send_parts, parts, parts))
    }
}

@Composable
internal fun SimSelector(
    choice: SimChoice,
    onSelect: (SimCard) -> Unit,
    label: @Composable (SimCard) -> Unit = { Text(stringResource(R.string.send_with, it.label())) },
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
            choice.selected?.let { label(it) }
            Icon(painterResource(R.drawable.ic_expand), contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choice.sims.forEach { sim ->
                DropdownMenuItem(
                    text = { Text(sim.label()) },
                    onClick = {
                        open = false
                        onSelect(sim)
                    },
                )
            }
        }
    }
}

/** Explains why the user cannot write in a conversation. */
@Composable
internal fun NoInput(
    @StringRes reason: Int,
) {
    InputBar { Hint(stringResource(reason), Modifier.fillMaxWidth().padding(8.dp)) }
}

@Composable
private fun Hint(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun InputBar(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) { content() }
    }
}

private const val MAX_LINES = 5

/** A picture of an MMS is small, and the preview shows it in a corner. */
private const val PREVIEW_SAMPLE = 4

@Preview
@Composable
internal fun MessageInputPreview() {
    val sims = listOf(SimCard(0, 1, "Personal"), SimCard(1, 2, "Work"))
    MaterialTheme {
        MessageInput(
            draft = TextFieldState("See you at five"),
            sim = SimChoice(sims, sims.first()),
            simulated = true,
            enabled = true,
            countParts = { 2 },
            onSelectSim = {},
            onSend = {},
        )
    }
}
