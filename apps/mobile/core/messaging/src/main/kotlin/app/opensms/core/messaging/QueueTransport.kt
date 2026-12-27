package app.opensms.core.messaging

import app.opensms.core.data.Prepared
import app.opensms.core.telephony.Handover
import app.opensms.core.telephony.MessageTransport
import app.opensms.core.telephony.MmsSends
import javax.inject.Inject

/** How the queue hands each kind of message to Android. */
internal class QueueTransport
    @Inject
    constructor(
        private val sms: MessageTransport,
        private val mms: MmsSends,
    ) {
        /** @param attempt an SMS has reports of each attempt. An MMS has only one result. */
        suspend fun send(
            prepared: Prepared,
            attempt: Int,
        ): Handover =
            when (prepared) {
                is Prepared.Sms -> sms.send(prepared.message, attempt)
                is Prepared.Mms -> mms.send(prepared.message)
            }
    }
