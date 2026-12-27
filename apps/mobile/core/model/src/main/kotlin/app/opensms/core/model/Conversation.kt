package app.opensms.core.model

/**
 * A conversation of the message store.
 *
 * @property recipients the other ends. It is empty if the store does not know them.
 * @property snippet text of the last message, or `null` if it is an MMS.
 * @property date when the last message was sent or received, in milliseconds.
 */
data class Conversation(
    val id: Long,
    val recipients: List<MessageAddress>,
    val snippet: String?,
    val date: Long,
    val unread: Boolean,
) {
    val isGroup: Boolean get() = recipients.size > 1

    /** The only other end, or `null` if it is a group or if the user cannot write to it. */
    val recipient: MessageAddress? get() = writable.singleOrNull()

    /** Who receives the messages. It is empty if the user cannot write to some of them, such as a company. */
    val writable: List<MessageAddress> get() = if (recipients.all { it.isNumber }) recipients else emptyList()

    /** Without the text, so that an accidental log does not expose it. */
    override fun toString(): String = "Conversation(id=$id, recipients=$recipients)"
}
