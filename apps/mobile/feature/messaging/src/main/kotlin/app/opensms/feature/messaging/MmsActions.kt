package app.opensms.feature.messaging

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import app.opensms.core.data.AttachmentFiles
import app.opensms.core.messaging.MmsDownloader
import app.opensms.core.model.Attachment
import app.opensms.core.model.MessageId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the user can do with the MMS of a message, and how the screen reads its pictures. */
internal class MmsActions(
    val loadImage: suspend (Attachment) -> Bitmap?,
    val onOpen: (Attachment) -> Unit,
    val onDownload: (MessageId) -> Unit,
)

/** What the user can do with the MMS of a conversation, apart from reading them. */
@HiltViewModel
internal class AttachmentsViewModel
    @Inject
    constructor(
        private val files: AttachmentFiles,
        private val downloader: MmsDownloader,
    ) : ViewModel() {
        /** @return the picture to show in the conversation, or `null` if Android cannot show it. */
        suspend fun image(attachment: Attachment): Bitmap? = files.image(attachment, IMAGE_SIZE)

        /** @return where another app can read the attachment, or `null` if it could not be read. */
        suspend fun export(attachment: Attachment): Uri? = files.export(attachment)

        /** @return whether the download of the MMS started again. */
        suspend fun tryAgain(id: MessageId): Boolean = downloader.tryAgain(id)

        private companion object {
            /** Enough for the width of a message on a large phone. */
            const val IMAGE_SIZE = 1_024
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
