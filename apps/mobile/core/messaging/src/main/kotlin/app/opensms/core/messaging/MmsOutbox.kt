package app.opensms.core.messaging

import android.provider.Telephony.Mms
import android.util.Log
import app.opensms.core.data.MmsStore
import app.opensms.core.data.StoredOutgoing
import app.opensms.core.model.FailureReason
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MmsLimits
import app.opensms.core.model.OutgoingAttachment
import app.opensms.core.model.OutgoingMms
import app.opensms.core.model.SimCard
import app.opensms.core.telephony.Handover
import app.opensms.core.telephony.MmsSendHandler
import app.opensms.core.telephony.MmsSends
import kotlinx.coroutines.CancellationException
import java.time.Clock
import javax.inject.Inject

/**
 * Sends the MMS that the user writes on the phone. The ones of the API are in the [SendQueue]. See
 * docs/adr/0033-functions-after-v1.md.
 *
 * Each message is in the message store before Android gets it, and its status is there too. Android sends it once.
 * OpenSMS never sends it again by itself, because the first attempt could have arrived: only the user can ask for it.
 */
internal class MmsOutbox
    @Inject
    constructor(
        private val store: MmsStore,
        private val sends: MmsSends,
        private val access: MessagingAccess,
        private val queue: SendQueue,
        private val clock: Clock,
    ) : MmsSendHandler {
        val simulated: Boolean get() = !sends.sendsRealMessages

        fun limits(subscriptionId: Int?): MmsLimits = sends.limits(subscriptionId)

        fun supports(type: String): Boolean = sends.supports(type)

        /**
         * Stores the message and hands it to Android.
         *
         * @return whether it was stored. The result of the send is in the status of the message.
         */
        suspend fun send(message: StoredOutgoing): Boolean {
            val empty = message.text.isNullOrBlank() && message.attachments.isEmpty()
            val valid = access.allowed && message.recipients.isNotEmpty() && !empty
            val id = if (valid) guarded { store.addOutgoing(message, clock.millis()) } else null
            if (id != null) handOver(id, message)
            return id != null
        }

        /**
         * Sends a message of the store again, because the user asked for it. If it was of the API, it is not anymore,
         * so that nobody else sends it again.
         *
         * @param subscriptionId the SIM to use now, or `null` for the one of the first attempt.
         * @return `false` if the message is not there anymore, or if OpenSMS is not the default app.
         */
        suspend fun sendAgain(
            id: Long,
            subscriptionId: Int?,
        ): Boolean {
            val stored = guarded { store.outgoing(id) }
            if (!access.allowed || stored == null) return false
            queue.forgetMms(id)
            guarded { store.moveOutgoing(id, Mms.MESSAGE_BOX_OUTBOX, clock.millis()) }
            handOver(id, stored, subscriptionId ?: stored.subscriptionId)
            return true
        }

        override suspend fun onSent(
            mmsId: Long,
            failure: FailureReason?,
        ) {
            if (queue.onMmsResult(mmsId, failure)) return
            val box = if (failure == null) Mms.MESSAGE_BOX_SENT else Mms.MESSAGE_BOX_FAILED
            guarded { store.moveOutgoing(mmsId, box, clock.millis()) }
        }

        private suspend fun handOver(
            id: Long,
            stored: StoredOutgoing,
            subscriptionId: Int? = stored.subscriptionId,
        ) {
            val message = OutgoingMms(id, stored.recipients, stored.text, stored.attachments, subscriptionId)
            val handover = guarded { sends.send(message) }
            // Android did not take it, so nothing was sent and there will be no result.
            if (handover != Handover.Accepted) onSent(id, FailureReason.UNSPECIFIED)
        }

        /** @return `null` if it failed. */
        @Suppress("TooGenericExceptionCaught") // The store is in another process and can fail in many ways.
        private suspend fun <T> guarded(block: suspend () -> T): T? =
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                // The message of the exception could contain data of the MMS.
                Log.w("OpenSMS", "An outgoing MMS could not be handled: ${e.javaClass.simpleName}")
                null
            }
    }

/** What the screens need to write MMS. */
class MmsSender
    @Inject
    internal constructor(
        private val outbox: MmsOutbox,
        private val sender: MessageSender,
    ) {
        /** @param sim the one that is going to send, or `null` for the default one. */
        fun limits(sim: SimCard?): MmsLimits = outbox.limits((sim ?: sender.defaultSim())?.subscriptionId)

        /** @return whether a file of that MIME type can go in an MMS. */
        fun supports(type: String): Boolean = outbox.supports(type)

        /**
         * Stores the message and sends it.
         *
         * @param recipients with more than one, all of them see each other and their answers go to everyone.
         * @param sim `null` to use the default one.
         * @return whether it was accepted. The result of the send is in the status of the message.
         */
        suspend fun send(
            recipients: List<MessageAddress>,
            text: String,
            attachments: List<OutgoingAttachment>,
            sim: SimCard?,
        ): Boolean {
            val subscriptionId = (sim ?: sender.defaultSim())?.subscriptionId
            val message =
                StoredOutgoing(recipients, text.takeIf { it.isNotBlank() }, attachments, subscriptionId)
            return outbox.send(message)
        }
    }
