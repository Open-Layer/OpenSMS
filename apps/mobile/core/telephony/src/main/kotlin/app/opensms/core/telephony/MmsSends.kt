package app.opensms.core.telephony

import app.opensms.core.model.FailureReason
import app.opensms.core.model.MmsLimits
import app.opensms.core.model.OutgoingMms

/**
 * The only way to send an MMS. No other module may call the MMS APIs of Android.
 *
 * See docs/adr/0004-application-architecture.md.
 */
interface MmsSends {
    /** Whether the messages reach the network. The interface must tell the user when they do not. */
    val sendsRealMessages: Boolean

    /** @param subscriptionId the SIM that is going to send, or `null` for the default one. */
    fun limits(subscriptionId: Int?): MmsLimits

    /** @return whether a file of that MIME type can go in an MMS. */
    fun supports(type: String): Boolean

    /** Hands the message to Android. If it is accepted, the result arrives later at [MmsSendHandler]. */
    suspend fun send(message: OutgoingMms): Handover
}

/** Receives the result of each MMS, even if the app was closed after sending it. */
fun interface MmsSendHandler {
    /**
     * @param mmsId the identifier of the message in the message store.
     * @param failure `null` if the carrier accepted the message.
     */
    suspend fun onSent(
        mmsId: Long,
        failure: FailureReason?,
    )
}
