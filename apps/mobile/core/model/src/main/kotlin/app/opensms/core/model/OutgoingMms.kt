package app.opensms.core.model

/**
 * A file that goes in an MMS.
 *
 * @property type its MIME type, such as `image/jpeg`.
 * @property name of the file, only with letters of ASCII, because some carriers refuse the others.
 */
class OutgoingAttachment(
    val type: String,
    val name: String,
    val data: ByteArray,
) {
    override fun toString(): String = "OutgoingAttachment(type=$type, bytes=${data.size})"
}

/**
 * An MMS that is ready to be sent.
 *
 * It is not a data class on purpose: a generated `toString` would expose its content in logs.
 *
 * @property id its identifier in the message store.
 * @property text `null` if it only has files.
 * @property subscriptionId the Android identifier of the SIM to use, or `null` for the default one.
 */
class OutgoingMms(
    val id: Long,
    val recipients: List<MessageAddress>,
    val text: String?,
    val attachments: List<OutgoingAttachment>,
    val subscriptionId: Int? = null,
) {
    override fun toString(): String = "OutgoingMms(id=$id, recipients=${recipients.size})"
}

/**
 * What the carrier of a SIM accepts in an MMS, as Android says.
 *
 * @property maxBytes of the whole message.
 * @property maxImageWidth in pixels. The side that is longer can use the larger of the two limits.
 * @property groups whether a message can have several recipients who see each other.
 * @property maxRecipients of one message.
 */
data class MmsLimits(
    val maxBytes: Int = DEFAULT_BYTES,
    val maxImageWidth: Int = DEFAULT_WIDTH,
    val maxImageHeight: Int = DEFAULT_HEIGHT,
    val groups: Boolean = true,
    val maxRecipients: Int = Int.MAX_VALUE,
) {
    /** What the files can have. The rest is for the text, and for what the format adds to each part. */
    val maxFileBytes: Int get() = maxBytes - RESERVED

    private companion object {
        const val RESERVED = 16 * 1024

        /** What Android uses when the carrier does not say anything. */
        const val DEFAULT_BYTES = 300 * 1024
        const val DEFAULT_WIDTH = 640
        const val DEFAULT_HEIGHT = 480
    }
}
