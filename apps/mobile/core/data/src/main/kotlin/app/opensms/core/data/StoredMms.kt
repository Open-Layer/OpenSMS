package app.opensms.core.data

import android.content.ContentResolver
import android.database.Cursor
import android.provider.Telephony.Mms
import app.opensms.core.model.Attachment
import app.opensms.core.model.Message
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageId
import app.opensms.core.model.MessageStatus
import app.opensms.core.model.MmsDownload

/** Values of the MMS standard for `X-Mms-Message-Type`. The store also has reports, which are not messages. */
internal const val MMS_SENT = 128
internal const val NOTICE = 130
internal const val RECEIVED = 132

/** The presentation of an MMS: it says where each part goes, and OpenSMS does not show it. */
internal const val SMIL = "application/smil"

/** What the user wrote. */
internal const val PLAIN_TEXT = "text/plain"

/** The number of UTF-8 in the list of character sets of IANA, which the store uses. */
internal const val UTF_8 = 106

/** The store has the dates of the MMS in seconds, and the ones of the SMS in milliseconds. */
internal const val SECOND = 1_000L

/** What the screens need of each MMS. */
internal val MMS_COLUMNS =
    arrayOf(
        Mms._ID,
        Mms.DATE,
        Mms.MESSAGE_BOX,
        Mms.MESSAGE_TYPE,
        Mms.SUBJECT,
        Mms.SUBJECT_CHARSET,
        Mms.SUBSCRIPTION_ID,
        Mms.STATUS,
        Mms.EXPIRY,
        Mms.DATE_SENT,
    )

/** What says how the download of a notice is going. */
internal val DOWNLOAD_COLUMNS = arrayOf(Mms.MESSAGE_TYPE, Mms.STATUS, Mms.EXPIRY, Mms.DATE_SENT)

/**
 * Reads MMS with their texts and their attachments, the most recent first.
 *
 * @param now to know which downloads are too old to be still going, in milliseconds.
 */
internal fun ContentResolver.readMms(
    selection: String,
    limit: Int,
    now: Long,
): List<Message> {
    val kinds = "${Mms.MESSAGE_TYPE} IN ($MMS_SENT, $NOTICE, $RECEIVED) AND $NOT_MMS_DRAFT"
    val order = "${Mms.DATE} DESC, ${Mms._ID} DESC"
    val rows =
        read(Mms.CONTENT_URI, MMS_COLUMNS, "($selection) AND $kinds", order).use { cursor ->
            cursor.rows { MmsRow(long(Mms._ID), mms(now), subject()) }.take(limit).toList()
        }
    val parts = readParts(rows.map { it.id })
    return rows.map { row ->
        val own = parts[row.id].orEmpty()
        val texts = listOfNotNull(row.subject) + own.mapNotNull { it.text }
        row.message.copy(
            text = texts.joinToString("\n").takeIf { it.isNotBlank() },
            attachments = own.mapNotNull { it.attachment },
        )
    }
}

/** The value of the MMS standard for the address of who sent a message. */
internal const val FROM = 137

/** @return who sent an MMS, or `null` if the store does not know it. Each message is a query. */
internal fun ContentResolver.senderOf(mmsId: Long): MessageAddress? {
    val addresses =
        Mms.CONTENT_URI
            .buildUpon()
            .appendPath(mmsId.toString())
            .appendPath("addr")
            .build()
    return read(addresses, arrayOf(Mms.Addr.ADDRESS), "${Mms.Addr.TYPE} = $FROM", null).use { cursor ->
        cursor
            .rows { string(Mms.Addr.ADDRESS) }
            .firstOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let(::MessageAddress)
    }
}

private class MmsRow(
    val id: Long,
    val message: Message,
    val subject: String?,
)

/** @property text if the part is a text. If not, it is an [attachment]. */
private class StoredPart(
    val messageId: Long,
    val text: String?,
    val attachment: Attachment?,
)

private fun Cursor.mms(now: Long): Message =
    Message(
        id = MessageId(MessageId.Type.MMS, long(Mms._ID)),
        text = null,
        date = long(Mms.DATE) * SECOND,
        status =
            when (int(Mms.MESSAGE_BOX)) {
                Mms.MESSAGE_BOX_INBOX -> {
                    null
                }

                // Android answers in a few minutes. After that, nobody knows whether the message was sent.
                Mms.MESSAGE_BOX_OUTBOX -> {
                    val isGoing = now - sendingSince() < MMS_RESULT_TIME
                    if (isGoing) MessageStatus.SUBMITTED else MessageStatus.UNKNOWN
                }

                Mms.MESSAGE_BOX_FAILED -> {
                    MessageStatus.FAILED
                }

                else -> {
                    MessageStatus.SENT
                }
            },
        subscriptionId = int(Mms.SUBSCRIPTION_ID).takeIf { it >= 0 },
        download = download(now),
    )

/** When the last attempt to send a message started, or its date if another app wrote it. */
private fun Cursor.sendingSince(): Long = (long(Mms.DATE_SENT).takeIf { it > 0 } ?: long(Mms.DATE)) * SECOND

/** @return how the download is going, or `null` if the row is a message and not a notice. */
internal fun Cursor.download(now: Long): MmsDownload? {
    if (int(Mms.MESSAGE_TYPE) != NOTICE) return null
    val started = long(Mms.DATE_SENT) * SECOND
    return when {
        long(Mms.EXPIRY) in 1..<now / SECOND -> MmsDownload.EXPIRED

        int(Mms.STATUS) == STATUS_GONE -> MmsDownload.EXPIRED

        // Android answers in a few minutes. If the app was stopped before that, the download is not going anymore.
        int(Mms.STATUS) == STATUS_DOWNLOADING && now - started < DOWNLOAD_TIME -> MmsDownload.DOWNLOADING

        else -> MmsDownload.FAILED
    }
}

/** The values that the messaging apps write in the status of a notice. */
internal fun MmsDownload.toStatus(): Int =
    when (this) {
        MmsDownload.DOWNLOADING -> STATUS_DOWNLOADING
        MmsDownload.FAILED -> STATUS_FAILED
        MmsDownload.EXPIRED -> STATUS_GONE
    }

/** The store keeps the texts of the headers as bytes in a string, with their character set in another column. */
internal fun String.toStored(): String = String(toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)

private fun Cursor.subject(): String? {
    val stored = string(Mms.SUBJECT)?.takeIf { it.isNotBlank() } ?: return null
    // Other apps can have written it with another character set, which is almost always this one or ASCII.
    return if (int(Mms.SUBJECT_CHARSET) ==
        UTF_8
    ) {
        String(stored.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
    } else {
        stored
    }
}

/** One query for all the messages of a page, because each message has several parts. */
private fun ContentResolver.readParts(ids: List<Long>): Map<Long, List<StoredPart>> {
    if (ids.isEmpty()) return emptyMap()
    val columns =
        arrayOf(
            Mms.Part._ID,
            Mms.Part.MSG_ID,
            Mms.Part.CONTENT_TYPE,
            Mms.Part.TEXT,
            Mms.Part.NAME,
            Mms.Part.CONTENT_LOCATION,
        )
    val selection = "${Mms.Part.MSG_ID} IN (${ids.joinToString()})"
    return read(Mms.Part.CONTENT_URI, columns, selection, "${Mms.Part.SEQ}, ${Mms.Part._ID}").use { cursor ->
        cursor
            .rows { part() }
            .filterNotNull()
            .toList()
            .groupBy { it.messageId }
    }
}

private fun Cursor.part(): StoredPart? {
    val type = string(Mms.Part.CONTENT_TYPE)?.lowercase().orEmpty()
    val id = long(Mms.Part.MSG_ID)
    return when {
        type == SMIL -> {
            null
        }

        // The other kinds of text, such as a contact, are files.
        type == PLAIN_TEXT -> {
            StoredPart(id, string(Mms.Part.TEXT), attachment = null)
        }

        else -> {
            val name = string(Mms.Part.NAME) ?: string(Mms.Part.CONTENT_LOCATION)
            StoredPart(id, text = null, Attachment(long(Mms.Part._ID), type, name?.takeIf { it.isNotBlank() }))
        }
    }
}

private const val STATUS_DOWNLOADING = 129
private const val STATUS_FAILED = 130
private const val STATUS_GONE = 135
private const val DOWNLOAD_TIME = 10 * 60 * SECOND

/** Until when a message can still have a result, in milliseconds. */
const val MMS_RESULT_TIME = 10 * 60 * SECOND

internal const val NOT_MMS_DRAFT = "${Mms.MESSAGE_BOX} != ${Mms.MESSAGE_BOX_DRAFTS}"
