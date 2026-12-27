package app.opensms.core.model

/** Why a system did not receive an event. */
enum class DeliveryProblem {
    /** The phone could not reach it. */
    NO_CONNECTION,

    /** It did not answer in time. */
    TIMEOUT,

    /** Android does not trust its certificate. */
    BAD_CERTIFICATE,

    /** The address uses HTTP and is not in the local network. */
    NOT_LOCAL,

    /** It answered with an error or with a redirect. */
    REJECTED,

    /** The phone cannot read the secret of the webhook. The user has to create another one. */
    NO_SECRET,

    /** The user deleted the message that arrived before the system received it. There is nothing to send anymore. */
    MESSAGE_DELETED,

    /** The message store did not answer, so the phone could not read the message that arrived. */
    STORE_FAILED,
    ;

    /** Whether it makes sense to try again later. */
    val temporary: Boolean get() = this != MESSAGE_DELETED
}
