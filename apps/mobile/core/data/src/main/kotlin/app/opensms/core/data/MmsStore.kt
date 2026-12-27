package app.opensms.core.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.Telephony.Mms
import android.provider.Telephony.Threads
import android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID
import android.util.Log
import app.opensms.core.model.IncomingMms
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageStatus
import app.opensms.core.model.MmsDownload
import app.opensms.core.model.MmsNotice
import app.opensms.core.model.MmsPart
import app.opensms.core.model.OutgoingAttachment
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

/**
 * A notice of an MMS that is in the message store, with what the carrier needs to give the message.
 *
 * @property expiresAt until when the carrier keeps the message, in milliseconds.
 */
class StoredNotice(
    val id: Long,
    val location: String,
    val transactionId: String,
    val subscriptionId: Int?,
    val expiresAt: Long,
) {
    override fun toString(): String = "StoredNotice(id=$id)"
}

/**
 * An MMS that the user wrote and that is in the message store, with what Android needs to send it.
 *
 * It is not a data class on purpose: a generated `toString` would expose its content in logs.
 */
class StoredOutgoing(
    val recipients: List<MessageAddress>,
    val text: String?,
    val attachments: List<OutgoingAttachment>,
    val subscriptionId: Int?,
) {
    override fun toString(): String = "StoredOutgoing(recipients=${recipients.size})"
}

/**
 * The MMS of the message store of Android. See docs/adr/0010-persistence-and-data-protection.md.
 *
 * The store has a row for each message, with its addresses and its parts in other tables. A notice is a row too, which
 * the message replaces when the phone downloads it. The names and the values are the ones that the other messaging
 * apps use, so that the messages are still there if the user changes the app.
 */
class MmsStore
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private val resolver = context.contentResolver

        /**
         * Stores the notice once. The carrier repeats it until the phone answers.
         *
         * It has no conversation while the phone downloads the message, because only the message says whether it is
         * of a group. In the conversation with the sender, Android would mark it as unread and with a new date, also
         * after the message goes to the one of the group.
         *
         * @return its identifier in the store, or `null` if there is nothing to download: it was not stored, or the
         *   phone is already downloading that message.
         */
        suspend fun saveNotice(notice: MmsNotice): Long? =
            withContext(Dispatchers.IO) {
                val known = find("${Mms.MESSAGE_TYPE} = $NOTICE AND ${Mms.CONTENT_LOCATION} = ?", notice.location)
                when {
                    known == null -> insert(notice, NO_CONVERSATION, MmsDownload.DOWNLOADING)
                    downloadOf(known, notice.receivedAt) == MmsDownload.DOWNLOADING -> null
                    else -> known
                }
            }

        /** @return the notice, or `null` if the user deleted it or the message replaced it. */
        suspend fun notice(id: Long): StoredNotice? =
            withContext(Dispatchers.IO) {
                val columns =
                    arrayOf(Mms.CONTENT_LOCATION, Mms.TRANSACTION_ID, Mms.SUBSCRIPTION_ID, Mms.EXPIRY)
                resolver
                    .read(
                        Mms.CONTENT_URI,
                        columns,
                        "${Mms._ID} = $id AND ${Mms.MESSAGE_TYPE} = $NOTICE",
                        null,
                    ).use {
                        it
                            .rows {
                                StoredNotice(
                                    id = id,
                                    location = string(Mms.CONTENT_LOCATION).orEmpty(),
                                    transactionId = string(Mms.TRANSACTION_ID).orEmpty(),
                                    subscriptionId =
                                        int(Mms.SUBSCRIPTION_ID).takeIf { sim ->
                                            sim != INVALID_SUBSCRIPTION_ID
                                        },
                                    expiresAt = long(Mms.EXPIRY) * SECOND,
                                )
                            }.firstOrNull()
                            ?.takeIf { notice -> notice.location.isNotBlank() }
                    }
            }

        /** @param time when the download started, in milliseconds. The screen has to know how long ago it was. */
        suspend fun setDownloading(
            noticeId: Long,
            time: Long,
        ) = withContext(Dispatchers.IO) { setStatus(noticeId, MmsDownload.DOWNLOADING, time) }

        /**
         * The phone could not download the message. The user has to see it, so the notice goes to the conversation with
         * its sender if it was not there yet.
         *
         * @param result [MmsDownload.FAILED] or [MmsDownload.EXPIRED].
         * @return the identifier that the notice has now, or `null` if it is not in the store.
         */
        suspend fun setFailed(
            noticeId: Long,
            result: MmsDownload,
            time: Long,
        ): Long? =
            withContext(Dispatchers.IO) {
                val hidden = read(noticeId, "${Mms.THREAD_ID} = $NO_CONVERSATION") { toNotice() }
                // Before moving it. If the store fails in the middle, for example because it is full, it is not lost.
                val known = setStatus(noticeId, result, time) > 0
                if (hidden == null) {
                    noticeId.takeIf { known }
                } else {
                    // Android only counts a message in a conversation when it is inserted, and not when it is moved.
                    val notice = hidden.with(resolver.senderOf(noticeId))
                    val visible = insert(notice, threadOf(notice.sender), result)
                    if (visible != null) resolver.delete(uri(noticeId), "${Mms.MESSAGE_TYPE} = $NOTICE", null)
                    visible
                }
            }

        /**
         * The app can stop before Android says how a download ended, for example if the phone restarts. Those notices
         * are not in any conversation, so nobody would know about them.
         *
         * @return the ones that started too long ago, or that failed and could not be shown.
         */
        suspend fun abandoned(now: Long): List<Long> =
            withContext(Dispatchers.IO) {
                val hidden = "${Mms.MESSAGE_TYPE} = $NOTICE AND ${Mms.THREAD_ID} = $NO_CONVERSATION"
                resolver.read(Mms.CONTENT_URI, DOWNLOAD_COLUMNS + Mms._ID, hidden, "${Mms._ID}").use { cursor ->
                    cursor
                        .rows { long(Mms._ID) to download(now) }
                        .filter { (_, download) -> download != MmsDownload.DOWNLOADING }
                        .map { (id) -> id }
                        .toList()
                }
            }

        private fun setStatus(
            noticeId: Long,
            download: MmsDownload,
            time: Long,
        ): Int {
            val values =
                ContentValues().apply {
                    put(Mms.STATUS, download.toStatus())
                    put(Mms.DATE_SENT, time / SECOND)
                }
            return resolver.update(uri(noticeId), values, "${Mms.MESSAGE_TYPE} = $NOTICE", null)
        }

        private fun <T> read(
            noticeId: Long,
            selection: String,
            read: Cursor.() -> T,
        ): T? =
            resolver
                .read(
                    Mms.CONTENT_URI,
                    NOTICE_COLUMNS,
                    "${Mms._ID} = $noticeId AND ${Mms.MESSAGE_TYPE} = $NOTICE AND $selection",
                    null,
                ).use { it.rows(read).firstOrNull() }

        /** Without its sender, which is in another table. */
        private fun Cursor.toNotice() =
            MmsNotice(
                sender = null,
                location = string(Mms.CONTENT_LOCATION).orEmpty(),
                transactionId = string(Mms.TRANSACTION_ID).orEmpty(),
                expiresAt = long(Mms.EXPIRY) * SECOND,
                receivedAt = long(Mms.DATE) * SECOND,
                subscriptionId = int(Mms.SUBSCRIPTION_ID).takeIf { it != INVALID_SUBSCRIPTION_ID },
            )

        private fun MmsNotice.with(sender: MessageAddress?) =
            MmsNotice(sender, location, transactionId, expiresAt, receivedAt, subscriptionId)

        /**
         * Stores the message that the phone downloaded, in the place of its notice.
         *
         * @param receivedAt in milliseconds.
         * @param own the numbers of the SIMs of the phone, if they are known.
         * @return its identifier in the store, or `null` if the store already had it. It fails if the message could not
         *   be stored completely, and then the notice is still there.
         */
        suspend fun saveDownloaded(
            noticeId: Long,
            mms: IncomingMms,
            receivedAt: Long,
            own: List<MessageAddress> = emptyList(),
        ): Long? =
            withContext(Dispatchers.IO) {
                val known = mms.messageId?.let { find("${Mms.MESSAGE_TYPE} = $RECEIVED AND ${Mms.MESSAGE_ID} = ?", it) }
                val id = if (known == null) insert(mms, noticeId, receivedAt, mms.people(own)) else null
                resolver.delete(uri(noticeId), "${Mms.MESSAGE_TYPE} = $NOTICE", null)
                id
            }

        /**
         * Stores a message that the user wrote, as one that is being sent. Its conversation shows it immediately.
         *
         * @param time in milliseconds.
         * @return its identifier in the store. It fails if the message could not be stored completely.
         */
        @Suppress("TooGenericExceptionCaught") // Whatever fails, half a message must not stay in the store.
        suspend fun addOutgoing(
            message: StoredOutgoing,
            time: Long,
        ): Long =
            withContext(Dispatchers.IO) {
                val values =
                    ContentValues().apply {
                        put(Mms.THREAD_ID, threadOf(message.recipients))
                        put(Mms.DATE, time / SECOND)
                        put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_OUTBOX)
                        put(Mms.MESSAGE_TYPE, MMS_SENT)
                        put(Mms.CONTENT_TYPE, MIXED)
                        put(Mms.SUBSCRIPTION_ID, message.subscriptionId ?: INVALID_SUBSCRIPTION_ID)
                        put(Mms.TEXT_ONLY, if (message.attachments.isEmpty()) 1 else 0)
                        put(Mms.READ, 1)
                        put(Mms.SEEN, 1)
                    }
                val inserted =
                    checkNotNull(resolver.insert(Mms.Outbox.CONTENT_URI, values)) { "The message store failed" }
                val id = ContentUris.parseId(inserted)
                try {
                    message.recipients.forEach { addAddress(id, it, TO) }
                    val text = message.text?.let { MmsPart(PLAIN_TEXT, TEXT_NAME, text = it) }
                    val files = message.attachments.map { MmsPart(it.type, it.name, data = it.data) }
                    (listOfNotNull(text) + files).forEachIndexed { index, part -> addPart(id, index, part) }
                } catch (e: Exception) {
                    Log.w("OpenSMS", "An MMS could not be stored: ${e.javaClass.simpleName}")
                    resolver.delete(inserted, null, null)
                    throw e
                }
                id
            }

        /** @return a message that the user wrote, with the content of its files, or `null` if it is not there. */
        suspend fun outgoing(id: Long): StoredOutgoing? =
            withContext(Dispatchers.IO) {
                val sim =
                    resolver
                        .read(Mms.CONTENT_URI, arrayOf(Mms.SUBSCRIPTION_ID), "${Mms._ID} = $id AND $WRITTEN", null)
                        .use { cursor -> cursor.rows { int(Mms.SUBSCRIPTION_ID) }.firstOrNull() }
                        ?: return@withContext null
                val parts = readOutgoingParts(id)
                StoredOutgoing(
                    recipients = addresses(id, TO),
                    text = parts.mapNotNull { it.text }.joinToString("\n").takeIf { it.isNotEmpty() },
                    attachments =
                        parts.mapNotNull { part ->
                            part.data?.let { OutgoingAttachment(part.type, part.name.orEmpty(), it) }
                        },
                    subscriptionId = sim.takeIf { it != INVALID_SUBSCRIPTION_ID },
                )
            }

        /**
         * Changes where a message that the user wrote is: being sent, sent or failed.
         *
         * @param box one of the boxes of the store.
         * @param time when it changed, in milliseconds. A message that is being sent for too long has no result.
         * @return `false` if the message is not in the store.
         */
        suspend fun moveOutgoing(
            id: Long,
            box: Int,
            time: Long,
        ): Boolean =
            withContext(Dispatchers.IO) {
                val values =
                    ContentValues().apply {
                        put(Mms.MESSAGE_BOX, box)
                        put(Mms.DATE_SENT, time / SECOND)
                    }
                resolver.update(uri(id), values, WRITTEN, null) > 0
            }

        /**
         * Writes the status of a message of the queue. The store only has the boxes, so the screens know with its date
         * which ones are still being sent.
         *
         * @return `false` if the message is not in the store.
         */
        internal suspend fun updateStatus(
            id: Long,
            record: MessageRecord,
        ): Boolean =
            when (record.status) {
                // It is not a failure yet: the phone tries again at that time.
                MessageStatus.SCHEDULED, MessageStatus.QUEUED -> {
                    moveOutgoing(id, Mms.MESSAGE_BOX_OUTBOX, record.nextAttemptAt)
                }

                MessageStatus.PROCESSING, MessageStatus.SUBMITTED -> {
                    moveOutgoing(id, Mms.MESSAGE_BOX_OUTBOX, record.updatedAt)
                }

                MessageStatus.UNKNOWN -> {
                    moveOutgoing(id, Mms.MESSAGE_BOX_OUTBOX, record.updatedAt - MMS_RESULT_TIME)
                }

                MessageStatus.SENT, MessageStatus.DELIVERED, MessageStatus.UNDELIVERED -> {
                    moveOutgoing(id, Mms.MESSAGE_BOX_SENT, record.updatedAt)
                }

                MessageStatus.FAILED, MessageStatus.REJECTED, MessageStatus.CANCELED -> {
                    moveOutgoing(id, Mms.MESSAGE_BOX_FAILED, record.updatedAt)
                }
            }

        private fun addresses(
            id: Long,
            type: Int,
        ): List<MessageAddress> {
            val addresses = uri(id).buildUpon().appendPath("addr").build()
            return resolver.read(addresses, arrayOf(Mms.Addr.ADDRESS), "${Mms.Addr.TYPE} = $type", null).use { cursor ->
                cursor
                    .rows { getString(0).orEmpty() }
                    .filter { it.isNotBlank() }
                    .map(::MessageAddress)
                    .toList()
            }
        }

        private fun readOutgoingParts(id: Long): List<MmsPart> {
            val columns = arrayOf(Mms.Part._ID, Mms.Part.CONTENT_TYPE, Mms.Part.TEXT, Mms.Part.NAME)
            val parts = uri(id).buildUpon().appendPath("part").build()
            return resolver.read(parts, columns, null, "${Mms.Part.SEQ}, ${Mms.Part._ID}").use { cursor ->
                cursor
                    .rows {
                        val type = string(Mms.Part.CONTENT_TYPE).orEmpty()
                        val name = string(Mms.Part.NAME)
                        if (type == PLAIN_TEXT) {
                            MmsPart(type, name, text = string(Mms.Part.TEXT).orEmpty())
                        } else {
                            val content = ContentUris.withAppendedId(Mms.Part.CONTENT_URI, long(Mms.Part._ID))
                            MmsPart(type, name, data = resolver.readFile(content))
                        }
                    }.toList()
            }
        }

        private fun insert(
            notice: MmsNotice,
            thread: Long,
            download: MmsDownload,
        ): Long? {
            val values =
                ContentValues().apply {
                    put(Mms.THREAD_ID, thread)
                    put(Mms.DATE, notice.receivedAt / SECOND)
                    put(Mms.DATE_SENT, notice.receivedAt / SECOND)
                    put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_INBOX)
                    put(Mms.MESSAGE_TYPE, NOTICE)
                    put(Mms.CONTENT_LOCATION, notice.location)
                    put(Mms.TRANSACTION_ID, notice.transactionId)
                    put(Mms.EXPIRY, notice.expiresAt / SECOND)
                    put(Mms.SUBSCRIPTION_ID, notice.subscriptionId ?: INVALID_SUBSCRIPTION_ID)
                    put(Mms.STATUS, download.toStatus())
                    put(Mms.READ, 0)
                    put(Mms.SEEN, 0)
                }
            val id = resolver.insert(Mms.Inbox.CONTENT_URI, values)?.let(ContentUris::parseId) ?: return null
            addAddress(id, notice.sender, FROM)
            return id
        }

        @Suppress("TooGenericExceptionCaught") // Whatever fails, half a message must not stay in the store.
        private fun insert(
            mms: IncomingMms,
            noticeId: Long,
            receivedAt: Long,
            people: List<MessageAddress>,
        ): Long {
            val sim = read(noticeId, "1") { int(Mms.SUBSCRIPTION_ID) }
            val thread = if (people.size > 1) threadOf(people) else threadOf(mms.sender)
            val values =
                ContentValues().apply {
                    put(Mms.THREAD_ID, thread)
                    put(Mms.DATE, receivedAt / SECOND)
                    put(Mms.DATE_SENT, mms.sentAt / SECOND)
                    put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_INBOX)
                    put(Mms.MESSAGE_TYPE, RECEIVED)
                    put(Mms.MESSAGE_ID, mms.messageId)
                    mms.subject?.let {
                        put(Mms.SUBJECT, it.toStored())
                        put(Mms.SUBJECT_CHARSET, UTF_8)
                    }
                    put(Mms.CONTENT_TYPE, if (mms.parts.any { it.type == SMIL }) RELATED else MIXED)
                    put(Mms.MESSAGE_SIZE, mms.parts.sumOf { it.data?.size ?: it.text.orEmpty().length })
                    put(Mms.SUBSCRIPTION_ID, sim ?: INVALID_SUBSCRIPTION_ID)
                    put(Mms.TEXT_ONLY, if (mms.parts.all { it.data == null }) 1 else 0)
                    put(Mms.READ, 0)
                    put(Mms.SEEN, 0)
                }
            val inserted = checkNotNull(resolver.insert(Mms.Inbox.CONTENT_URI, values)) { "The message store failed" }
            val id = ContentUris.parseId(inserted)
            try {
                addAddress(id, mms.sender, FROM)
                mms.recipients.forEach { addAddress(id, it, TO) }
                mms.parts.forEachIndexed { index, part -> addPart(id, index, part) }
            } catch (e: Exception) {
                Log.w("OpenSMS", "An MMS could not be stored: ${e.javaClass.simpleName}")
                resolver.delete(inserted, null, null)
                throw e
            }
            return id
        }

        private fun addAddress(
            id: Long,
            address: MessageAddress?,
            type: Int,
        ) {
            val values =
                ContentValues().apply {
                    put(Mms.Addr.ADDRESS, (address?.value ?: UNKNOWN_SENDER).toStored())
                    put(Mms.Addr.CHARSET, UTF_8)
                    put(Mms.Addr.TYPE, type)
                }
            resolver.insert(uri(id).buildUpon().appendPath("addr").build(), values)
        }

        private fun addPart(
            id: Long,
            index: Int,
            part: MmsPart,
        ) {
            val values =
                ContentValues().apply {
                    // The presentation goes before the parts that it places.
                    put(Mms.Part.SEQ, if (part.type == SMIL) -1 else index)
                    put(Mms.Part.CONTENT_TYPE, part.type)
                    put(Mms.Part.NAME, part.name)
                    put(Mms.Part.CONTENT_LOCATION, part.name)
                    part.text?.let {
                        put(Mms.Part.CHARSET, UTF_8)
                        put(Mms.Part.TEXT, it)
                    }
                }
            val inserted = resolver.insert(uri(id).buildUpon().appendPath("part").build(), values)
            val data = part.data ?: return
            try {
                checkNotNull(inserted?.let(resolver::openOutputStream)) { STORE_FAILED }.use { it.write(data) }
            } catch (e: IOException) {
                // For example, because the phone is full. The callers know the errors of the store like this one.
                throw IllegalStateException(STORE_FAILED, e)
            }
        }

        private fun downloadOf(
            id: Long,
            now: Long,
        ): MmsDownload? =
            resolver.read(Mms.CONTENT_URI, DOWNLOAD_COLUMNS, "${Mms._ID} = $id", null).use { cursor ->
                cursor.rows { download(now) }.firstOrNull()
            }

        private fun find(
            selection: String,
            argument: String,
        ): Long? =
            resolver.read(Mms.CONTENT_URI, arrayOf(Mms._ID), selection, null, arrayOf(argument)).use { cursor ->
                cursor.rows { long(Mms._ID) }.firstOrNull()
            }

        private fun threadOf(people: List<MessageAddress>): Long =
            Threads.getOrCreateThreadId(context, people.map { it.value }.toSet())

        private fun threadOf(sender: MessageAddress?): Long =
            Threads.getOrCreateThreadId(context, sender?.value ?: UNKNOWN_SENDER)

        private fun uri(id: Long): Uri = ContentUris.withAppendedId(Mms.CONTENT_URI, id)

        private companion object {
            const val UNKNOWN_SENDER = "Unknown"
            const val STORE_FAILED = "The message store failed"

            /** The store accepts messages out of any conversation, and no screen shows them. */
            const val NO_CONVERSATION = 0L

            val NOTICE_COLUMNS =
                arrayOf(Mms.CONTENT_LOCATION, Mms.TRANSACTION_ID, Mms.EXPIRY, Mms.DATE, Mms.SUBSCRIPTION_ID)

            /** The value of the MMS standard for the address of a recipient. */
            const val TO = 151

            const val RELATED = "application/vnd.wap.multipart.related"
            const val MIXED = "application/vnd.wap.multipart.mixed"
            const val TEXT_NAME = "text.txt"

            /** Only the messages that the user wrote. The ones that arrived never change of box. */
            const val WRITTEN = "${Mms.MESSAGE_TYPE} = $MMS_SENT"
        }
    }
