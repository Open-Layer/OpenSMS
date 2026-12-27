package app.opensms.core.messaging

/** Knows when a message arrives. The interface implements it to notify the user, and the API to tell other systems. */
interface IncomingMessageListener {
    /** @param smsId identifier of the message in the message store. It must not fail: the message is already stored. */
    suspend fun onStored(smsId: Long)

    /**
     * An MMS arrived, or the phone could not download it. Who does not need the MMS does nothing.
     *
     * @param mmsId identifier in the message store of the message, or of its notice if it was not downloaded.
     */
    suspend fun onMmsStored(mmsId: Long) = Unit
}
