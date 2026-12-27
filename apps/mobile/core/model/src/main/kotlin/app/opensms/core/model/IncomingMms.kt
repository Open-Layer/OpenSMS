package app.opensms.core.model

/**
 * The notice of the carrier: it has an MMS for this phone, which has to download it.
 *
 * It is not a data class on purpose: a generated `toString` would expose the address of the message in logs.
 *
 * @property sender `null` if the carrier did not say it.
 * @property location where to download the message from.
 * @property transactionId what the carrier uses to recognize the answer of the phone.
 * @property expiresAt until when the carrier keeps the message, in milliseconds.
 * @property receivedAt when the notice arrived, in milliseconds.
 * @property subscriptionId the Android identifier of the SIM that received it, if known.
 */
class MmsNotice(
    val sender: MessageAddress?,
    val location: String,
    val transactionId: String,
    val expiresAt: Long,
    val receivedAt: Long,
    val subscriptionId: Int?,
) {
    override fun toString(): String = "MmsNotice(sender=$sender)"
}

/**
 * An MMS that the phone downloaded.
 *
 * It is not a data class on purpose: a generated `toString` would expose its content in logs.
 *
 * @property sender `null` if the carrier did not say it.
 * @property recipients everyone that the message was sent to, which can include this phone.
 * @property sentAt when the carrier received it, in milliseconds.
 * @property messageId the one of the carrier, to recognize a message that arrives twice.
 */
class IncomingMms(
    val sender: MessageAddress?,
    val recipients: List<MessageAddress>,
    val subject: String?,
    val sentAt: Long,
    val messageId: String?,
    val parts: List<MmsPart>,
) {
    override fun toString(): String = "IncomingMms(sender=$sender, parts=${parts.size})"
}

/**
 * A part of an MMS: a text, a photo or another file.
 *
 * @property type its MIME type, such as `image/jpeg`.
 * @property name of the file, if the sender said it.
 * @property text what it says, if it is a text. Then [data] is `null`.
 * @property data its bytes, if it is not a text.
 */
class MmsPart(
    val type: String,
    val name: String?,
    val text: String? = null,
    val data: ByteArray? = null,
) {
    override fun toString(): String = "MmsPart(type=$type)"
}

/**
 * A part of a stored MMS that is not its text. Its content stays in the message store until someone opens it.
 *
 * @property partId its identifier in the message store.
 * @property type its MIME type.
 */
data class Attachment(
    val partId: Long,
    val type: String,
    val name: String?,
) {
    val isImage: Boolean get() = type.startsWith("image/")
}

/** What happens with an MMS that is still in the carrier. */
enum class MmsDownload {
    DOWNLOADING,

    /** The user can try again. */
    FAILED,

    /** The carrier does not have it anymore. */
    EXPIRED,
}
