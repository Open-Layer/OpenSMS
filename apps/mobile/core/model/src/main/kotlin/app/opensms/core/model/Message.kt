package app.opensms.core.model

/**
 * A message of the message store.
 *
 * @property text `null` if it is an MMS without text.
 * @property date when it was sent or received, in milliseconds.
 * @property status `null` if it is an incoming message.
 * @property failure why it was not sent, if OpenSMS knows it.
 * @property subscriptionId the Android identifier of the SIM that received or sent it, if known.
 * @property attachments the photos and the other files of an MMS.
 * @property download `null` if the message is on the phone. If not, it has no text and no attachments yet.
 * @property sender who wrote an incoming message of a group. In the other conversations there is only one person.
 */
data class Message(
    val id: MessageId,
    val text: String?,
    val date: Long,
    val status: MessageStatus? = null,
    val failure: FailureReason? = null,
    val subscriptionId: Int? = null,
    val attachments: List<Attachment> = emptyList(),
    val download: MmsDownload? = null,
    val sender: MessageAddress? = null,
) {
    val incoming: Boolean get() = status == null

    /** Without the text, so that an accidental log does not expose it. */
    override fun toString(): String = "Message(id=$id, status=$status, failure=$failure)"
}

/** SMS and MMS have separate identifiers in the message store. */
data class MessageId(
    val type: Type,
    val value: Long,
) {
    enum class Type { SMS, MMS }
}
