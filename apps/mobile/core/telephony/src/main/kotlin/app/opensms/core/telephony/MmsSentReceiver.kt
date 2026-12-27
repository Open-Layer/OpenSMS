package app.opensms.core.telephony

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import app.opensms.core.model.FailureReason
import app.opensms.core.telephony.mms.pdu.PduHeaders
import app.opensms.core.telephony.mms.pdu.SendConf
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Android starts it with the result of an MMS, even if the app was closed after sending it. */
@AndroidEntryPoint
class MmsSentReceiver : BroadcastReceiver() {
    @Inject
    lateinit var handler: MmsSendHandler

    @Inject
    internal lateinit var files: MmsFiles

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val mmsId =
            intent.data
                ?.takeIf { it.scheme == SCHEME }
                ?.schemeSpecificPart
                ?.toLongOrNull() ?: return
        val failure = mmsFailure(resultCode, intent.getByteArrayExtra(SmsManager.EXTRA_MMS_DATA))
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                files.forSending(mmsId).delete()
                handler.onSent(mmsId, failure)
            } finally {
                pending.finish()
            }
        }
    }

    internal companion object {
        private const val SCHEME = "opensms-mms-sent"
        private const val ACTION = "app.opensms.action.MMS_SENT"

        /** Each message has its own intent. Android adds the answer of the carrier to it, so it cannot be immutable. */
        fun result(
            context: Context,
            mmsId: Long,
        ): PendingIntent {
            val address = Uri.fromParts(SCHEME, mmsId.toString(), null)
            val intent = Intent(ACTION, address, context, MmsSentReceiver::class.java)
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
        }
    }
}

/**
 * @param answer what the carrier answered, if Android has it. Some phones do not give it.
 * @return why the message was not sent, or `null` if the carrier accepted it.
 */
internal fun mmsFailure(
    resultCode: Int,
    answer: ByteArray?,
): FailureReason? =
    when (resultCode) {
        Activity.RESULT_OK -> {
            val status = (answer?.let(MmsFormat::read) as? SendConf)?.responseStatus
            // Without an answer that the app can read, Android already said that it was sent.
            FailureReason.UNSPECIFIED.takeIf { status != null && status != PduHeaders.RESPONSE_STATUS_OK }
        }

        SmsManager.MMS_ERROR_NO_DATA_NETWORK,
        SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS,
        -> {
            FailureReason.NO_SERVICE
        }

        SmsManager.MMS_ERROR_INVALID_SUBSCRIPTION_ID -> {
            FailureReason.SIM_UNAVAILABLE
        }

        SmsManager.MMS_ERROR_CONFIGURATION_ERROR -> {
            FailureReason.INVALID_MESSAGE
        }

        else -> {
            FailureReason.UNSPECIFIED
        }
    }
