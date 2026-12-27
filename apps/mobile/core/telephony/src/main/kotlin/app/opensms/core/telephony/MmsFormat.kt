package app.opensms.core.telephony

import android.content.Context
import android.util.Log
import app.opensms.core.telephony.mms.pdu.GenericPdu
import app.opensms.core.telephony.mms.pdu.PduComposer
import app.opensms.core.telephony.mms.pdu.PduParser
import app.opensms.core.telephony.mms.pdu.SendReq

/**
 * Reads and writes the MMS that Android downloads and sends for the app. See
 * docs/adr/0011-default-sms-role-and-mms.md.
 *
 * The format is the code of the Android Open Source Project in the package `mms`. The rest of OpenSMS uses it only
 * through here: that code fails with an error on some messages that are not well formed, and anyone can send one.
 */
internal object MmsFormat {
    /**
     * @param bytes what the carrier sent. They can be anything.
     * @return the message, or `null` if they are not an MMS that OpenSMS understands. It never fails.
     */
    @Suppress("TooGenericExceptionCaught") // Whatever the error is, the message is not valid.
    fun read(bytes: ByteArray): GenericPdu? =
        try {
            PduParser(bytes, CONTENT_DISPOSITION).parse()
        } catch (e: RuntimeException) {
            // Without the message of the exception, which could have content of the MMS.
            Log.w(TAG, "An MMS could not be read: ${e.javaClass.simpleName}")
            null
        }

    /**
     * @param context to read the parts that are in a file and not in the memory.
     * @return the bytes for the carrier, or `null` if the message is not complete: nobody to send it to, or a part
     *   without a type or a name.
     */
    @Suppress("TooGenericExceptionCaught")
    fun write(
        context: Context,
        message: GenericPdu,
    ): ByteArray? =
        try {
            // The code of Android writes a message for nobody without complaining.
            if (message is SendReq && message.recipients == 0) null else PduComposer(context, message).make()
        } catch (e: RuntimeException) {
            Log.w(TAG, "An MMS could not be written: ${e.javaClass.simpleName}")
            null
        }

    private val SendReq.recipients: Int get() = listOf(to, cc, bcc).sumOf { it?.size ?: 0 }

    private const val TAG = "OpenSMS"

    /** The parts say whether they are an attachment or go inside the message. */
    private const val CONTENT_DISPOSITION = true
}
