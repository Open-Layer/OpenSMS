package app.opensms.core.telephony

import app.opensms.core.model.IncomingMms
import app.opensms.core.model.MmsNotice

/**
 * Receives every incoming MMS. See docs/adr/0011-default-sms-role-and-mms.md.
 *
 * An MMS arrives in two steps: first a notice, and then the message, which the phone has to ask for. OpenSMS is the
 * only app that receives them, so the message is lost if the handler does not store it.
 */
interface IncomingMmsHandler {
    /** The carrier has a message for this phone. */
    suspend fun onNotice(notice: MmsNotice)

    /** @param noticeId what [MmsDownloads.start] received. */
    suspend fun onDownloaded(
        noticeId: Long,
        mms: IncomingMms,
    )

    /** @param again whether another attempt can work. If not, the carrier does not have the message anymore. */
    suspend fun onDownloadFailed(
        noticeId: Long,
        again: Boolean,
    )
}

/**
 * What the carrier needs to give a message.
 *
 * @property noticeId chosen by the caller, to recognize the result.
 */
class MmsRequest(
    val noticeId: Long,
    val location: String,
    val transactionId: String,
    val subscriptionId: Int?,
) {
    override fun toString(): String = "MmsRequest(noticeId=$noticeId)"
}

/** Asks the carrier for the MMS that it announced. No other module may call the MMS APIs of Android. */
interface MmsDownloads {
    /**
     * Asks Android to download the message. The result arrives later at [IncomingMmsHandler].
     *
     * @return `false` if Android did not accept it, so there will be no result.
     */
    suspend fun start(request: MmsRequest): Boolean

    /** Tells the carrier that the phone has the message, so that it does not announce it again. */
    suspend fun confirm(request: MmsRequest)
}
