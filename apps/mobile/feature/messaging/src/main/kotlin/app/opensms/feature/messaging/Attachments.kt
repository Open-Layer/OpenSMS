package app.opensms.feature.messaging

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.opensms.core.model.Attachment
import app.opensms.core.model.Message
import app.opensms.core.model.MmsDownload
import app.opensms.core.model.OutgoingAttachment

/**
 * The photos and the other files of a message, one below the other.
 *
 * @param loadImage reads a picture, or returns `null` if it is not one that the phone can show.
 */
@Composable
internal fun Attachments(
    attachments: List<Attachment>,
    loadImage: suspend (Attachment) -> Bitmap?,
    onOpen: (Attachment) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        attachments.forEach { attachment ->
            val image by produceState<Bitmap?>(null, attachment.partId) {
                if (attachment.isImage) value = loadImage(attachment)
            }
            val picture = image
            if (picture == null) {
                FileChip(attachment, onClick = { onOpen(attachment) })
            } else {
                Image(
                    bitmap = picture.asImageBitmap(),
                    contentDescription = attachment.name ?: stringResource(R.string.attachment_image),
                    modifier =
                        Modifier
                            .widthIn(max = 260.dp)
                            .heightIn(max = 340.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClickLabel = stringResource(R.string.attachment_open)) { onOpen(attachment) },
                    contentScale = ContentScale.Fit,
                )
            }
        }
    }
}

/** A file that is not shown inside the conversation. Also a picture while it loads, or if it cannot be shown. */
@Composable
private fun FileChip(
    attachment: Attachment,
    onClick: () -> Unit,
) {
    Surface(
        modifier =
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = stringResource(R.string.attachment_open), onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(stringResource(attachment.kind()), style = MaterialTheme.typography.labelLarge)
            attachment.name?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** What a message without text is, in a few words. */
@StringRes
internal fun Message?.kind(): Int =
    when {
        this == null -> R.string.message_mms
        download == MmsDownload.DOWNLOADING -> R.string.mms_downloading
        download != null -> R.string.notification_mms_failed
        else -> attachments.firstOrNull()?.kind() ?: R.string.message_mms
    }

/** What an attachment is, in a word. */
@StringRes
internal fun Attachment.kind(): Int = kindOf(type)

@StringRes
internal fun OutgoingAttachment.kind(): Int = kindOf(type)

@StringRes
private fun kindOf(type: String): Int =
    when {
        type.startsWith("image/") -> R.string.attachment_image
        type.startsWith("video/") -> R.string.attachment_video
        type.startsWith("audio/") -> R.string.attachment_audio
        type in CONTACT_TYPES -> R.string.attachment_contact
        else -> R.string.attachment_file
    }

/** Opens a copy of an attachment with the app that the user chooses. Only that app can read it. */
internal fun Context.view(
    copy: Uri,
    type: String,
) = guarded {
    startActivity(
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(copy, type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )
}

private val CONTACT_TYPES = setOf("text/x-vcard", "text/vcard")
