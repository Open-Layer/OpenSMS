package app.opensms.core.messaging

import app.opensms.core.model.MmsLimits
import app.opensms.core.model.OutgoingMms
import app.opensms.core.telephony.Handover
import app.opensms.core.telephony.MmsSends

/** Never sends anything. The test decides the result. */
class RecordingMmsSends : MmsSends {
    val sent = mutableListOf<OutgoingMms>()
    var handover: Handover = Handover.Accepted
    var limits = MmsLimits()

    override val sendsRealMessages = false

    override fun limits(subscriptionId: Int?): MmsLimits = limits

    /** As Android: the pictures, the videos, the sounds and the contacts. */
    override fun supports(type: String): Boolean =
        type.startsWith("image/") || type.startsWith("video/") || type.startsWith("audio/") || type == "text/x-vcard"

    override suspend fun send(message: OutgoingMms): Handover {
        sent += message
        return handover
    }
}
