package app.opensms.feature.gateway

import app.opensms.core.data.WebhookOutbox
import app.opensms.core.messaging.Identifier
import app.opensms.core.messaging.IncomingMessageListener
import java.time.Clock
import javax.inject.Inject

/**
 * Prepares the event of each SMS that arrives, for the webhooks that asked for these messages. See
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
        private val clock: Clock,
    ) : IncomingMessageListener {
        override suspend fun onStored(smsId: Long) {
            if (settings.read().enabled) outbox.addIncoming(smsId, clock.millis(), Identifier.EVENT::create)
        }
    }
