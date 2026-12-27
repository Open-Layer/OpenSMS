package app.opensms.core.data

import android.content.Context
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import app.opensms.core.model.Conversation
import app.opensms.core.model.Message
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageId
import app.opensms.core.model.MessageStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * An SMS or an MMS of the history.
 *
 * @property address the other end, or `null` if the store does not know it.
 * @property record `null` if OpenSMS did not send it, or if the user wrote an MMS on the phone.
 * @property attachments the files of an MMS.
 */
data class HistoryMessage(
    val message: Message,
    val conversationId: Long,
    val address: MessageAddress?,
    val record: MessageRecord?,
    val attachments: List<HistoryAttachment> = emptyList(),
) {
    /** Where the next page starts, if this is the last message of a page. */
    val position: Position get() =
        message.run {
            Position(date, if (id.type == MessageId.Type.MMS) "$MMS_PREFIX${id.value}" else id.value.toString())
        }
}

/**
 * A file of an MMS of the history, without its content.
 *
 * @property position from 1, in the order of the message.
 * @property name as the sender wrote it, if they did.
 * @property size in bytes, if the store knows it.
 */
data class HistoryAttachment(
    val position: Int,
    val type: String,
    val name: String?,
    val size: Long?,
)

/**
 * Which messages of a conversation to read.
 *
 * @property incoming `null` for both.
 * @property status only the outgoing ones have it.
 * @property since the first date to include.
 * @property before the first date to exclude.
 */
data class HistoryFilter(
    val conversationId: Long,
    val incoming: Boolean? = null,
    val status: MessageStatus? = null,
    val since: Long? = null,
    val before: Long? = null,
)

/** Reads the message store in pages, for the API. */
class MessageHistory
    @Inject
    internal constructor(
        @ApplicationContext context: Context,
        private val outgoing: MessageDao,
        private val mms: MmsHistory,
    ) {
        private val resolver = context.contentResolver

        /**
         * @param after the [HistoryMessage.position] of the last message of the previous page.
         * @return the messages that are older than [after], the most recent first.
         */
        suspend fun messages(
            filter: HistoryFilter,
            after: Position?,
            limit: Int,
        ): List<HistoryMessage> =
            withContext(Dispatchers.IO) {
                // With the same date, the SMS go before the MMS.
                val start =
                    if (after?.mmsId ==
                        null
                    ) {
                        after?.condition(Sms.DATE, Sms._ID)
                    } else {
                        "${Sms.DATE} < ${after.date}"
                    }
                val sms = readSms((filter.conditions() + listOfNotNull(start)).joinToString(" AND ") { "($it)" }, limit)
                // Each kind is already sorted, and the messages with the same date keep their order.
                (sms + mms.messages(filter, after, limit)).sortedByDescending { it.message.date }.take(limit)
            }

        /** @return the SMS that arrived with that identifier of the message store, or `null` if it is not there. */
        suspend fun incoming(smsId: Long): HistoryMessage? =
            withContext(Dispatchers.IO) {
                readSms("${Sms._ID} = $smsId AND ${Sms.TYPE} = ${Sms.MESSAGE_TYPE_INBOX}", limit = 1).firstOrNull()
            }

        suspend fun count(filter: HistoryFilter): Int =
            withContext(Dispatchers.IO) {
                val selection = filter.conditions().joinToString(" AND ") { "($it)" }
                resolver.read(Sms.CONTENT_URI, arrayOf(Sms._ID), selection, null).use { it.count } + mms.count(filter)
            }

        /** @return the conversations with one person that are older than [after], the most recent first. */
        suspend fun conversations(
            after: Position?,
            limit: Int,
        ): List<Conversation> =
            withContext(Dispatchers.IO) {
                resolver.readConversations(after?.condition(Threads.DATE, Threads._ID)) { all ->
                    all
                        .filter { it.messageCount > 0 && !it.conversation.isGroup }
                        .map { it.conversation }
                        .take(limit)
                        .toList()
                }
            }

        /** @return how many conversations with one person there are. */
        suspend fun countConversations(): Int =
            withContext(Dispatchers.IO) {
                resolver.readConversations(selection = null) { all ->
                    all.count { it.messageCount > 0 && !it.conversation.isGroup }
                }
            }

        /** @return whether it exists and is with one person. */
        suspend fun hasConversation(id: Long): Boolean =
            withContext(Dispatchers.IO) {
                resolver.readConversations("${Threads._ID} = $id") { all -> all.any { !it.conversation.isGroup } }
            }

        private fun HistoryFilter.conditions(): List<String> =
            listOfNotNull(
                NOT_DRAFT,
                "${Sms.THREAD_ID} = $conversationId",
                incoming?.let { "${Sms.TYPE} ${if (it) "=" else "!="} ${Sms.MESSAGE_TYPE_INBOX}" },
                status?.let(StoredStatus::selection),
                since?.let { "${Sms.DATE} >= $it" },
                before?.let { "${Sms.DATE} < $it" },
            )

        private suspend fun readSms(
            selection: String,
            limit: Int,
        ): List<HistoryMessage> {
            val found =
                resolver
                    .read(Sms.CONTENT_URI, SMS_COLUMNS, selection, "${Sms.DATE} DESC, ${Sms._ID} DESC")
                    .use { cursor ->
                        cursor
                            .rows { Triple(sms(), long(Sms.THREAD_ID), string(Sms.ADDRESS)) }
                            .take(limit)
                            .toList()
                    }
            val records = outgoing.ofSms(found.map { (message) -> message.id.value }).associateBy { it.smsId }
            return found.map { (message, conversationId, address) ->
                HistoryMessage(
                    message = message,
                    conversationId = conversationId,
                    address = address?.takeIf { it.isNotBlank() }?.let(::MessageAddress),
                    record = records[message.id.value],
                )
            }
        }

        private fun Position.condition(
            dateColumn: String,
            idColumn: String,
        ) = "$dateColumn < $date OR ($dateColumn = $date AND $idColumn < ${id.toLong()})"
    }
