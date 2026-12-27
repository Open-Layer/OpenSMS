package app.opensms.core.telephony

import android.content.Context
import android.telephony.SmsManager
import android.util.Log
import app.opensms.core.model.FailureReason
import app.opensms.core.model.MmsLimits
import app.opensms.core.model.OutgoingMms
import app.opensms.core.telephony.mms.ContentType
import app.opensms.core.telephony.mms.pdu.CharacterSets
import app.opensms.core.telephony.mms.pdu.EncodedStringValue
import app.opensms.core.telephony.mms.pdu.PduBody
import app.opensms.core.telephony.mms.pdu.PduHeaders
import app.opensms.core.telephony.mms.pdu.PduPart
import app.opensms.core.telephony.mms.pdu.SendReq
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Sends real MMS, through Android and the mobile network of the SIM. */
class CarrierMmsSends
    @Inject
    internal constructor(
        @param:ApplicationContext private val context: Context,
        private val files: MmsFiles,
    ) : MmsSends {
        override val sendsRealMessages = true

        @Suppress("TooGenericExceptionCaught") // Without the limits of the carrier, the usual ones of Android apply.
        override fun limits(subscriptionId: Int?): MmsLimits =
            try {
                val values = context.smsManager(subscriptionId).carrierConfigValues
                val usual = MmsLimits()
                MmsLimits(
                    maxBytes = values.positive(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE) ?: usual.maxBytes,
                    maxImageWidth = values.positive(SmsManager.MMS_CONFIG_MAX_IMAGE_WIDTH) ?: usual.maxImageWidth,
                    maxImageHeight = values.positive(SmsManager.MMS_CONFIG_MAX_IMAGE_HEIGHT) ?: usual.maxImageHeight,
                    groups = values?.getBoolean(SmsManager.MMS_CONFIG_GROUP_MMS_ENABLED, usual.groups) ?: usual.groups,
                    maxRecipients = values.positive(SmsManager.MMS_CONFIG_RECIPIENT_LIMIT) ?: usual.maxRecipients,
                )
            } catch (e: RuntimeException) {
                Log.w(TAG, "The limits of the carrier are not available: ${e.javaClass.simpleName}")
                MmsLimits()
            }

        /** The list of Android has some types with capital letters, and the phones write them in any way. */
        override fun supports(type: String): Boolean =
            ContentType.getSupportedTypes().any { it.equals(type, ignoreCase = true) }

        @Suppress("TooGenericExceptionCaught") // Android documents two exceptions, and the carriers add their own.
        override suspend fun send(message: OutgoingMms): Handover =
            withContext(Dispatchers.IO) {
                val bytes = MmsFormat.write(context, message.toRequest())
                if (bytes == null) {
                    Handover.Rejected(FailureReason.INVALID_MESSAGE)
                } else {
                    try {
                        val file = files.forSending(message.id).apply { writeBytes(bytes) }
                        val result = MmsSentReceiver.result(context, message.id)
                        context
                            .smsManager(message.subscriptionId)
                            .sendMultimediaMessage(context, files.uri(file), null, null, result)
                        Handover.Accepted
                    } catch (e: SecurityException) {
                        Log.w(TAG, "Android did not allow sending an MMS: ${e.javaClass.simpleName}")
                        Handover.Rejected(FailureReason.NOT_ALLOWED)
                    } catch (e: RuntimeException) {
                        // The message of the exception could have data of the MMS.
                        Log.w(TAG, "Android refused an MMS: ${e.javaClass.simpleName}")
                        Handover.Rejected(FailureReason.INVALID_MESSAGE)
                    }
                }
            }

        private fun android.os.Bundle?.positive(name: String): Int? = this?.getInt(name)?.takeIf { it > 0 }

        private companion object {
            const val TAG = "OpenSMS"
        }
    }

/**
 * Writes the message as the standard says. It has no presentation: the phone of the other person shows the parts one
 * after the other, the text first.
 */
internal fun OutgoingMms.toRequest(): SendReq =
    SendReq().apply {
        // The carrier writes the number of the sender, which the app does not always know.
        recipients.forEach { addTo(EncodedStringValue(it.value)) }
        contentType = ContentType.MULTIPART_MIXED.toByteArray()
        date = System.currentTimeMillis() / SECOND
        messageClass = PduHeaders.MESSAGE_CLASS_PERSONAL_STR.toByteArray()
        expiry = WEEK
        priority = PduHeaders.PRIORITY_NORMAL
        deliveryReport = PduHeaders.VALUE_NO
        readReport = PduHeaders.VALUE_NO
        body =
            PduBody().apply {
                text?.takeIf { it.isNotEmpty() }?.let { text ->
                    addPart(
                        PduPart().apply {
                            contentType = ContentType.TEXT_PLAIN.toByteArray()
                            charset = CharacterSets.UTF_8
                            contentLocation = TEXT_NAME.toByteArray()
                            contentId = TEXT_NAME.toByteArray()
                            data = text.toByteArray()
                        },
                    )
                }
                attachments.forEachIndexed { index, attachment ->
                    addPart(
                        PduPart().apply {
                            contentType = attachment.type.toByteArray()
                            contentLocation = attachment.name.toByteArray()
                            // Each part needs its own identifier, and two files can have the same name.
                            contentId = "file$index".toByteArray()
                            data = attachment.data
                        },
                    )
                }
            }
    }

private const val TEXT_NAME = "text.txt"
private const val SECOND = 1_000L

/** For how long the carrier tries to deliver the message, in seconds. */
private const val WEEK = 7 * 24 * 60 * 60L
