package app.opensms.core.messaging

import app.opensms.core.data.HistoryAttachment
import app.opensms.core.data.HistoryFilter
import app.opensms.core.data.HistoryMessage
import app.opensms.core.data.MessageHistory
import app.opensms.core.data.MmsHistory
import app.opensms.core.data.Position
import app.opensms.core.model.Conversation
import app.opensms.core.model.FailureReason
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageId
import app.opensms.core.model.MessageStatus
import java.time.Instant
import javax.inject.Inject

/**
 * An SMS or an MMS of the phone, for the clients of the API.
 *
 * It is not a data class on purpose: a generated `toString` would expose the text in logs.
 *
 * @property simSlot `null` if the phone could not know it, or if the SIM is not in the phone anymore.
 * @property segments how many SMS it uses, or `null` if it is an incoming message. An MMS is one message.
 */
class ConversationMessage internal constructor(
    private val stored: HistoryMessage,
    val simSlot: Int?,
    val segments: Int?,
) {
    /** The one of the queue, if OpenSMS sent it. The others have the one of the message store. */
    val id: String get() =
        stored.record?.id ?: stored.message.id.run { (if (type == MessageId.Type.MMS) MMS_ID else SMS_ID) + value }
    val conversationId: Long get() = stored.conversationId

    /** The other end, or `null` if the phone does not know it. */
    val address: MessageAddress? get() = stored.address
    val text: String get() = stored.message.text.orEmpty()

    /** Empty if it is an SMS. */
    val attachments: List<HistoryAttachment> get() = stored.attachments

    /** `null` if it is an incoming message. */
    val status: MessageStatus? get() = stored.record?.status ?: stored.message.status

    /** Why the last attempt failed, also while the message waits for another one. */
    val failure: FailureReason? get() = if (stored.record == null) stored.message.failure else stored.record?.failure
    val date: Instant get() = Instant.ofEpochMilli(stored.message.date)
    val position: Position get() = stored.position

    companion object {
        private const val SMS_ID = "sms-"

        /** The identifiers of the MMS that the API did not send start with it. */
        const val MMS_ID = "mms-"
    }
}

/**
 * All the messages of the phone, also the ones that were not sent through the API.
 *
 * The user has to allow it, which the caller checks. See docs/adr/0007-rest-api-contract-v1.md.
 */
class ApiHistory
    @Inject
    internal constructor(
        private val history: MessageHistory,
        private val mms: MmsHistory,
        private val sender: MessageSender,
    ) {
        /** @return the messages of a conversation after that position, from the newest to the oldest. */
        suspend fun messages(
            filter: HistoryFilter,
            after: Position?,
            limit: Int,
        ): List<ConversationMessage> {
            val slots = slots()
            return history.messages(filter, after, limit).map { stored ->
                val message = stored.message
                val segments =
                    when {
                        message.incoming -> null
                        message.id.type == MessageId.Type.MMS -> 1
                        else -> stored.record?.segments ?: sender.countParts(message.text.orEmpty())
                    }
                ConversationMessage(stored, stored.record?.simSlot ?: slots[message.subscriptionId], segments)
            }
        }

        /**
         * For the webhooks, which the user allows one by one. It does not need the permission of the history.
         *
         * @param id the identifier of the message store.
         * @return the message that arrived, or `null` if the user deleted it, or if it is of a group.
         */
        suspend fun received(id: MessageId): ConversationMessage? {
            val found =
                when (id.type) {
                    MessageId.Type.SMS -> history.incoming(id.value)
                    MessageId.Type.MMS -> mms.find(id.value)?.takeIf { it.message.incoming }
                }
            return found?.let { ConversationMessage(it, slots()[it.message.subscriptionId], segments = null) }
        }

        private suspend fun slots(): Map<Int, Int> = sender.sims().associate { it.subscriptionId to it.slot }

        suspend fun count(filter: HistoryFilter): Int = history.count(filter)

        /** @return the conversations after that position, from the newest to the oldest. */
        suspend fun conversations(
            after: Position?,
            limit: Int,
        ): List<Conversation> = history.conversations(after, limit)

        suspend fun countConversations(): Int = history.countConversations()

        suspend fun hasConversation(id: Long): Boolean = history.hasConversation(id)
    }
