package app.opensms.feature.gateway

import android.util.Log
import app.opensms.core.data.DeliveryRecord
import app.opensms.core.data.Operations
import app.opensms.core.data.PendingDelivery
import app.opensms.core.data.WebhookRecord
import app.opensms.core.data.chosen
import app.opensms.core.messaging.ApiHistory
import app.opensms.core.messaging.ConversationMessage
import app.opensms.core.model.DeliveryProblem
import app.opensms.core.model.MessageId
import app.opensms.core.model.WebhookEvent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject

/**
 * What an event says, or why the phone cannot say it.
 *
 * It is not a data class on purpose: a generated `toString` would expose the text of a message in logs.
 */
internal class EventBody(
    val json: String? = null,
    val problem: DeliveryProblem? = null,
)

/** Writes what a webhook receives. See docs/adr/0023-webhooks-of-the-messages.md. */
internal class EventBodies
    @Inject
    constructor(
        private val operations: Operations,
        private val history: ApiHistory,
    ) {
        suspend fun of(
            webhook: WebhookRecord,
            delivery: PendingDelivery,
        ): EventBody {
            val record = delivery.record
            return when {
                record.event != WebhookEvent.RECEIVED -> {
                    EventBody(delivery.toJson(record.operationId?.let { operations.find(it) }).toString())
                }

                // The user turned off these messages for this webhook after the message arrived.
                WebhookEvent.RECEIVED !in webhook.chosen -> {
                    EventBody(problem = DeliveryProblem.MESSAGE_DELETED)
                }

                else -> {
                    received(record)
                }
            }
        }

        /**
         * The number and the text are read now, because the phone does not keep a copy of them. See
         * docs/adr/0033-functions-after-v1.md.
         */
        private suspend fun received(record: DeliveryRecord): EventBody =
            try {
                record.received?.let { history.received(it) }?.let { EventBody(record.toJson(it).toString()) }
                    ?: EventBody(problem = DeliveryProblem.MESSAGE_DELETED)
            } catch (e: IllegalStateException) {
                Log.w("OpenSMS", "A message that arrived could not be read: ${e.javaClass.simpleName}")
                EventBody(problem = DeliveryProblem.STORE_FAILED)
            }
    }

/** The message that arrived, in the message store. */
private val DeliveryRecord.received: MessageId? get() =
    smsId?.let { MessageId(MessageId.Type.SMS, it) } ?: mmsId?.let { MessageId(MessageId.Type.MMS, it) }

/**
 * What a webhook receives when a message arrives. It is the only event with the text of a message. It never has the
 * files, only their type and their size.
 *
 * @param message as the message store has it now. Its identifiers are the ones of the history of the API.
 */
private fun DeliveryRecord.toJson(message: ConversationMessage) =
    buildJsonObject {
        put("event", event.code)
        put("eventId", eventId)
        put("messageId", message.id)
        put("conversationId", message.conversationId.toString())
        put("from", message.address?.value)
        put("message", message.text)
        put("attachments", message.attachments.toJson())
        put("slot", message.simSlot)
        put("timestamp", createdAt.toText())
    }
