package app.opensms.feature.messaging

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.opensms.core.data.AttachmentFiles
import app.opensms.core.data.PickedFile
import app.opensms.core.messaging.MmsDownloader
import app.opensms.core.messaging.MmsSender
import app.opensms.core.model.Attachment
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageId
import app.opensms.core.model.MmsLimits
import app.opensms.core.model.OutgoingAttachment
import app.opensms.core.model.SimCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the user can do with the MMS of a message, and how the screen reads its pictures. */
internal class MmsActions(
    val loadImage: suspend (Attachment) -> Bitmap?,
    val onOpen: (Attachment) -> Unit,
    val onDownload: (MessageId) -> Unit,
)

/**
 * The files that the user attached to the message that they are writing.
 *
 * @property maxBytes what the carrier accepts in the whole message.
 * @property group whether the message is for a group, which is always an MMS.
 */
internal class MmsDraft(
    val files: List<OutgoingAttachment>,
    val maxBytes: Int,
    val group: Boolean,
    val onAttach: () -> Unit,
    val onRemove: (Int) -> Unit,
) {
    val bytes: Int get() = files.sumOf { it.data.size }
    val isMms: Boolean get() = group || files.isNotEmpty()
}

/** What the user can do with the MMS of a conversation: read them, and write one. */
@HiltViewModel
internal class AttachmentsViewModel
    @Inject
    constructor(
        private val files: AttachmentFiles,
        private val downloader: MmsDownloader,
        private val mms: MmsSender,
    ) : ViewModel() {
        private val _draft = MutableStateFlow<List<OutgoingAttachment>>(emptyList())

        /** The files of the message that the user is writing. */
        val draft: StateFlow<List<OutgoingAttachment>> = _draft

        /** @return the picture to show in the conversation, or `null` if Android cannot show it. */
        suspend fun image(attachment: Attachment): Bitmap? = files.image(attachment, IMAGE_SIZE)

        /** @return where another app can read the attachment, or `null` if it could not be read. */
        suspend fun export(attachment: Attachment): Uri? = files.export(attachment)

        /** @return whether the download of the MMS started again. */
        suspend fun tryAgain(id: MessageId): Boolean = downloader.tryAgain(id)

        fun limits(sim: SimCard?): MmsLimits = mms.limits(sim)

        /**
         * Adds the files that fit. A picture that does not fit is made smaller first.
         *
         * @return what happened with the last file that could not be added, or `null` if all of them were.
         */
        suspend fun add(
            chosen: List<Uri>,
            sim: SimCard?,
        ): PickedFile? {
            val limits = mms.limits(sim)
            var problem: PickedFile? = null
            chosen.forEach { uri ->
                val picked = files.read(uri, limits, mms::supports)
                val free = limits.maxBytes - RESERVED - _draft.value.sumOf { it.data.size }
                val fitting =
                    (picked as? PickedFile.Ready)?.attachment?.let {
                        if (it.data.size <=
                            free
                        ) {
                            it
                        } else {
                            files.shrink(it, free)
                        }
                    }
                if (fitting != null) {
                    _draft.update { it + fitting }
                } else {
                    problem = if (picked is PickedFile.Ready) PickedFile.TooLarge else picked
                }
            }
            return problem
        }

        fun remove(index: Int) = _draft.update { it.filterIndexed { position, _ -> position != index } }

        /** @return whether the message was accepted. If not, the user keeps the text and the files. */
        suspend fun send(
            recipients: List<MessageAddress>,
            text: String,
            sim: SimCard?,
        ): Boolean {
            val attachments = _draft.value
            val fits = text.toByteArray().size + attachments.sumOf { it.data.size } <= mms.limits(sim).maxBytes
            val accepted = recipients.isNotEmpty() && fits && mms.send(recipients, text, attachments, sim)
            if (accepted) _draft.value = emptyList()
            return accepted
        }

        private companion object {
            /** Enough for the width of a message on a large phone. */
            const val IMAGE_SIZE = 1_024

            /** What the files leave for the text and for what the format adds to each part. */
            const val RESERVED = 16 * 1024
        }
    }

/** @param snackbar where the user finds out that something did not work. */
@Composable
internal fun rememberMmsActions(snackbar: SnackbarHostState): MmsActions {
    val viewModel = hiltViewModel<AttachmentsViewModel>()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notOpened = stringResource(R.string.attachment_not_opened)
    val notStarted = stringResource(R.string.mms_not_started)
    return MmsActions(
        loadImage = viewModel::image,
        onOpen = { attachment ->
            scope.launch {
                val copy = viewModel.export(attachment)
                if (copy == null) snackbar.showSnackbar(notOpened) else context.view(copy, attachment.type)
            }
        },
        onDownload = { id -> scope.launch { if (!viewModel.tryAgain(id)) snackbar.showSnackbar(notStarted) } },
    )
}

/**
 * The files of the message that the user is writing, with the system screen to choose them.
 *
 * @param sim the one that is going to send, which decides the limits.
 * @param group whether the message is for a group.
 */
@Composable
internal fun rememberMmsDraft(
    sim: SimCard?,
    snackbar: SnackbarHostState,
    group: Boolean,
): MmsDraft {
    val viewModel = hiltViewModel<AttachmentsViewModel>()
    val files by viewModel.draft.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val maxBytes = viewModel.limits(sim).maxBytes
    val problems =
        mapOf(
            PickedFile.NotSupported to stringResource(R.string.attach_not_supported),
            PickedFile.TooLarge to stringResource(R.string.attach_too_large, maxBytes / KILOBYTE),
            PickedFile.Unreadable to stringResource(R.string.attach_unreadable),
        )
    // The system screen gives access only to the files that the user chooses, so it needs no permission.
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { chosen ->
            scope.launch {
                viewModel.add(chosen, sim)?.let { problem ->
                    problems[problem]?.let { snackbar.showSnackbar(it) }
                }
            }
        }
    return MmsDraft(files, maxBytes, group, onAttach = {
        context.guarded { picker.launch(FILE_TYPES) }
    }, onRemove = viewModel::remove)
}

internal const val KILOBYTE = 1024

/** What the system screen offers. Android decides later whether each file can go in an MMS. */
private val FILE_TYPES = arrayOf("image/*", "video/*", "audio/*", "text/x-vcard", "text/vcard")
