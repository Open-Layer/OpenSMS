package app.opensms.feature.gateway

import app.opensms.core.data.WebhookOutbox
import app.opensms.core.messaging.ApiHistory
import app.opensms.core.messaging.Identifier
import app.opensms.core.messaging.IncomingMessageListener
import app.opensms.core.model.MessageId
import java.time.Clock
import javax.inject.Inject

/**
 * Prepares the event of each message that arrives, for the webhooks that asked for these messages. See
 * docs/adr/0033-functions-after-v1.md.
 *
 * Only while the API is on. The messages that arrive while it is off are never sent, also if the user turns it on
 * later.
 */
internal class IncomingForwarder
    @Inject
    constructor(
        private val settings: GatewaySettings,
        private val outbox: WebhookOutbox,
        private val history: ApiHistory,
        private val clock: Clock,
    ) : IncomingMessageListener {
        override suspend fun onStored(smsId: Long) = forward(MessageId(MessageId.Type.SMS, smsId))

        /** The messages of the groups are not in the API. A notice is not a message until the phone downloads it. */
        override suspend fun onMmsStored(mmsId: Long) {
            val id = MessageId(MessageId.Type.MMS, mmsId)
            if (settings.read().enabled && history.received(id) != null) forward(id)
        }

        private suspend fun forward(id: MessageId) {
            if (settings.read().enabled) outbox.addIncoming(id, clock.millis(), Identifier.EVENT::create)
        }
    }
