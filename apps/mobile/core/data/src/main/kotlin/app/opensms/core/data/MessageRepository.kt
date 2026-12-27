package app.opensms.core.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony.Mms
import android.provider.Telephony.MmsSms
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import app.opensms.core.model.Conversation
import app.opensms.core.model.Message
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.jvm.optionals.getOrNull

/**
 * The messages that the user sees, read from the message store of Android.
 *
 * The flows emit again after each change in the store. They fail if the store cannot be read, for example because
 * OpenSMS is not the default app anymore.
 */
@Suppress("TooManyFunctions") // All of them are about the same messages.
class MessageRepository
    @Inject
    internal constructor(
        @param:ApplicationContext private val context: Context,
        private val outgoing: OutgoingRepository,
    ) {
        private val resolver = context.contentResolver

        /** Who sent each MMS of a group, by its identifier and its date. It never changes, and each one is a query. */
        private val senders = ConcurrentHashMap<Pair<Long, Long>, Optional<MessageAddress>>()

        /** All the conversations with messages, the most recent first. */
        fun conversations(): Flow<List<Conversation>> =
            observe {
                resolver.readConversations(selection = null) { all ->
                    all.filter { it.messageCount > 0 }.map { it.conversation }.toList()
                }
            }

        /** The conversation, or `null` if it does not exist. */
        fun conversation(id: Long): Flow<Conversation?> =
            observe { resolver.readConversations("${Threads._ID} = $id") { it.firstOrNull()?.conversation } }

        /**
         * The last messages of a conversation, the most recent first.
         *
         * @param limit how many to read. If the result has fewer, there are no more.
         */
        fun messages(
            conversationId: Long,
            limit: Int,
        ): Flow<List<Message>> =
            observe {
                // Both are already sorted, so the last messages of the conversation are among the last of each kind.
                (readSms("${Sms.THREAD_ID} = $conversationId AND $NOT_DRAFT", limit) + readMms(conversationId, limit))
                    .sortedByDescending { it.date }
                    .take(limit)
            }

        /** @return how many messages of the conversation are after that one, or `null` if it was deleted. */
        suspend fun countAfter(
            conversationId: Long,
            smsId: Long,
        ): Int? =
            withContext(Dispatchers.IO) {
                val date =
                    resolver
                        .read(Sms.CONTENT_URI, arrayOf(Sms.DATE), "${Sms._ID} = $smsId", null)
                        .use { cursor -> cursor.rows { long(Sms.DATE) }.firstOrNull() } ?: return@withContext null
                val later = "${Sms.DATE} > $date OR (${Sms.DATE} = $date AND ${Sms._ID} > $smsId)"
                val sms = "${Sms.THREAD_ID} = $conversationId AND ($later)"
                val mms = "${Mms.THREAD_ID} = $conversationId AND ${Mms.DATE} >= ${date / MILLIS}"
                resolver.read(Sms.CONTENT_URI, arrayOf(Sms._ID), sms, null).use { it.count } +
                    resolver.read(Mms.CONTENT_URI, arrayOf(Mms._ID), mms, null).use { it.count }
            }

        /** @return the conversation with that number, which is created if it does not exist. */
        suspend fun conversationWith(recipient: MessageAddress): Long =
            withContext(Dispatchers.IO) { Threads.getOrCreateThreadId(context, recipient.value) }

        /** @return the conversation of the group with those people, which is created if it does not exist. */
        suspend fun conversationWith(recipients: List<MessageAddress>): Long =
            withContext(Dispatchers.IO) {
                Threads.getOrCreateThreadId(context, recipients.map { it.value }.toSet())
            }

        /** @return the conversation of an SMS, or `null` if the message was deleted. */
        suspend fun conversationOf(smsId: Long): Long? =
            withContext(Dispatchers.IO) {
                resolver.read(Sms.CONTENT_URI, arrayOf(Sms.THREAD_ID), "${Sms._ID} = $smsId", null).use { cursor ->
                    cursor.rows { long(Sms.THREAD_ID) }.firstOrNull()
                }
            }

        /** @return the conversation of an MMS or of its notice, or `null` if it was deleted. */
        suspend fun conversationOfMms(mmsId: Long): Long? =
            withContext(Dispatchers.IO) {
                resolver.read(Mms.CONTENT_URI, arrayOf(Mms.THREAD_ID), "${Mms._ID} = $mmsId", null).use { cursor ->
                    cursor.rows { long(Mms.THREAD_ID) }.firstOrNull()
                }
            }

        /**
         * The incoming messages that the user has not read, except those that they have already seen in a
         * notification.
         *
         * @return the last ones, the most recent first.
         */
        suspend fun unseen(
            conversationId: Long,
            limit: Int,
        ): List<Message> =
            withContext(Dispatchers.IO) {
                // SMS and MMS use the same names for these columns.
                val pending = "${Sms.THREAD_ID} = $conversationId AND ${Sms.READ} = 0 AND ${Sms.SEEN} = 0"
                val sms = readSms("$pending AND ${Sms.TYPE} = ${Sms.MESSAGE_TYPE_INBOX}", limit)
                val mms = "$pending AND ${Mms.MESSAGE_BOX} = ${Mms.MESSAGE_BOX_INBOX}"
                (sms + resolver.readMms(mms, limit, System.currentTimeMillis()).withSenders(conversationId))
                    .sortedByDescending { it.date }
                    .take(limit)
            }

        suspend fun markRead(conversationId: Long) = mark(conversationId, Sms.READ, Sms.SEEN)

        /** The messages are still unread, but they are not notified again. */
        suspend fun markSeen(conversationId: Long) = mark(conversationId, Sms.SEEN)

        /** Deletes the message, also from the queue. If it was waiting to be sent, it is not sent. */
        suspend fun delete(id: MessageId) =
            finishing {
                when (id.type) {
                    MessageId.Type.SMS -> {
                        resolver.delete(ContentUris.withAppendedId(Sms.CONTENT_URI, id.value), null, null)
                        outgoing.forget(listOf(id.value), System.currentTimeMillis())
                    }

                    MessageId.Type.MMS -> {
                        resolver.delete(ContentUris.withAppendedId(Mms.CONTENT_URI, id.value), null, null)
                        outgoing.forgetMms(listOf(id.value), System.currentTimeMillis())
                    }
                }
            }

        /** Deletes all the messages of the conversation, also from the queue. */
        suspend fun deleteConversation(id: Long) =
            finishing {
                // SMS and MMS use the same names for these columns.
                val (smsIds, mmsIds) =
                    listOf(Sms.CONTENT_URI, Mms.CONTENT_URI).map { messages ->
                        resolver.read(messages, arrayOf(Sms._ID), "${Sms.THREAD_ID} = $id", null).use { cursor ->
                            cursor.rows { long(Sms._ID) }.toList()
                        }
                    }
                resolver.delete(ContentUris.withAppendedId(Threads.CONTENT_URI, id), null, null)
                outgoing.forget(smsIds, System.currentTimeMillis())
                outgoing.forgetMms(mmsIds, System.currentTimeMillis())
            }

        private suspend fun mark(
            conversationId: Long,
            vararg columns: String,
        ) = withContext(Dispatchers.IO) {
            val values = ContentValues().apply { columns.forEach { put(it, 1) } }
            val selection = "${Sms.THREAD_ID} = $conversationId AND (${columns.joinToString(" OR ") { "$it = 0" }})"
            // SMS and MMS use the same names for these columns.
            resolver.update(Sms.CONTENT_URI, values, selection, null)
            resolver.update(Mms.CONTENT_URI, values, selection, null)
        }

        private fun <T> observe(read: () -> T): Flow<T> =
            resolver.changes(MmsSms.CONTENT_URI).map { read() }.flowOn(Dispatchers.IO)

        /** Closing the screen must not leave a deletion halfway. */
        private suspend fun finishing(block: suspend () -> Unit) =
            withContext(NonCancellable + Dispatchers.IO) { block() }

        private fun readSms(
            selection: String,
            limit: Int,
        ): List<Message> =
            resolver.read(Sms.CONTENT_URI, SMS_COLUMNS, selection, "${Sms.DATE} DESC, ${Sms._ID} DESC").use { cursor ->
                cursor.rows { sms() }.take(limit).toList()
            }

        private fun readMms(
            conversationId: Long,
            limit: Int,
        ): List<Message> =
            resolver
                .readMms("${Mms.THREAD_ID} = $conversationId", limit, System.currentTimeMillis())
                .withSenders(conversationId)

        /** Only in a group: in the other conversations the user already knows who writes. */
        private fun List<Message>.withSenders(conversationId: Long): List<Message> {
            if (none { it.incoming } || !resolver.isGroup(conversationId)) return this
            return map { message ->
                if (!message.incoming) return@map message
                val key = message.id.value to message.date
                val sender = senders.getOrPut(key) { Optional.ofNullable(resolver.senderOf(message.id.value)) }
                message.copy(sender = sender.getOrNull())
            }
        }

        private companion object {
            const val MILLIS = SECOND
        }
    }
