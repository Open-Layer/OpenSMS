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
import app.opensms.core.model.WebhookEvent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject

/**
 * What an event says, or why the phone cannot say it.
 *
 * It is not a data class on purpose: a generated `toString` would expose the text of an SMS in logs.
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

                // The user turned off these messages for this webhook after the SMS arrived.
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
                val sms = record.smsId?.let { history.received(it) }
                sms?.let { EventBody(record.toJson(it).toString()) }
                    ?: EventBody(problem = DeliveryProblem.MESSAGE_DELETED)
            } catch (e: IllegalStateException) {
                Log.w("OpenSMS", "An SMS that arrived could not be read: ${e.javaClass.simpleName}")
                EventBody(problem = DeliveryProblem.STORE_FAILED)
            }
    }

/**
 * What a webhook receives when an SMS arrives. It is the only event with the text of a message.
 *
 * @param sms as the message store has it now. Its identifiers are the ones of the history of the API.
 */
private fun DeliveryRecord.toJson(sms: ConversationMessage) =
    buildJsonObject {
        put("event", event.code)
        put("eventId", eventId)
        put("messageId", sms.id)
        put("conversationId", sms.conversationId.toString())
        put("from", sms.address?.value)
        put("message", sms.text)
        put("slot", sms.simSlot)
        put("timestamp", createdAt.toText())
    }
