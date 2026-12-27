package app.opensms.core.telephony

import app.opensms.core.model.IncomingMms
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MmsNotice
import app.opensms.core.model.MmsPart
import app.opensms.core.telephony.mms.ContentType
import app.opensms.core.telephony.mms.pdu.EncodedStringValue
import app.opensms.core.telephony.mms.pdu.NotificationInd
import app.opensms.core.telephony.mms.pdu.PduHeaders
import app.opensms.core.telephony.mms.pdu.PduPart
import app.opensms.core.telephony.mms.pdu.RetrieveConf

/** @return the notice for the rest of the app, or `null` if it does not say where the message is. */
internal fun NotificationInd.toNotice(
    receivedAt: Long,
    subscriptionId: Int?,
): MmsNotice? {
    val location = contentLocation?.let(::String)?.takeIf { it.isNotBlank() } ?: return null
    return MmsNotice(
        sender = from.toAddress(),
        location = location,
        transactionId = transactionId?.let(::String).orEmpty(),
        expiresAt = expiry * SECOND,
        receivedAt = receivedAt,
        subscriptionId = subscriptionId,
    )
}

/** @param receivedAt the date of the message if the carrier did not write one. */
internal fun RetrieveConf.toIncomingMms(receivedAt: Long): IncomingMms =
    IncomingMms(
        sender = from.toAddress(),
        recipients = (to.orEmpty().toList() + cc.orEmpty()).mapNotNull { it.toAddress() }.distinct(),
        subject = subject?.string?.takeIf { it.isNotBlank() },
        sentAt = date.takeIf { it > 0 }?.times(SECOND) ?: receivedAt,
        messageId = messageId?.let(::String)?.takeIf { it.isNotBlank() },
        parts = (0 until (body?.partsNum ?: 0)).mapNotNull { body.getPart(it).toPart() },
    )

/** The carrier writes a mark instead of the number when the sender hides it. */
private fun EncodedStringValue?.toAddress(): MessageAddress? =
    this?.string?.takeIf { it.isNotBlank() && it != PduHeaders.FROM_INSERT_ADDRESS_TOKEN_STR }?.let(::MessageAddress)

/**
 * @return `null` if the part is empty. Only what the user wrote is a text, and the presentation, which says where
 *   each part goes. The other kinds of text, such as a contact, are files.
 */
private fun PduPart.toPart(): MmsPart? {
    val content = data?.takeIf { it.isNotEmpty() }
    val type = contentType?.let(::String)?.lowercase()
    val name = (name ?: filename ?: contentLocation)?.let(::String)?.takeIf { it.isNotBlank() }
    return when {
        content == null || type == null -> {
            null
        }

        type == ContentType.TEXT_PLAIN || type == ContentType.APP_SMIL -> {
            MmsPart(type, name, text = EncodedStringValue(charset, content).string)
        }

        else -> {
            MmsPart(type, name, data = content)
        }
    }
}

private const val SECOND = 1_000L
