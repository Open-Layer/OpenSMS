package app.opensms.core.telephony

import android.content.Context
import android.os.Build
import android.telephony.SmsManager
import android.util.Log
import app.opensms.core.telephony.mms.pdu.NotifyRespInd
import app.opensms.core.telephony.mms.pdu.PduHeaders
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Downloads the MMS through Android, which uses the mobile network of the SIM that received the notice.
 *
 * Debug builds also use it: receiving does not send a message to anyone.
 */
internal class CarrierMmsDownloads
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val files: MmsFiles,
    ) : MmsDownloads {
        override suspend fun start(request: MmsRequest): Boolean =
            guarded {
                val file = files.forDownload(request.noticeId)
                val result = MmsDownloadReceiver.result(context, request.noticeId)
                context
                    .smsManager(request.subscriptionId)
                    .downloadMultimediaMessage(context, request.location, files.uri(file), null, result)
            }

        /**
         * It is the answer that the standard asks for after a download. It is not a message for anyone: nobody receives
         * it, and it has no number and no content.
         */
        override suspend fun confirm(request: MmsRequest) {
            if (request.transactionId.isEmpty()) return
            guarded {
                val answer =
                    NotifyRespInd(
                        PduHeaders.CURRENT_MMS_VERSION,
                        request.transactionId.toByteArray(),
                        PduHeaders.STATUS_RETRIEVED,
                    )
                val bytes = checkNotNull(MmsFormat.write(context, answer)) { "The answer could not be written" }
                val file = files.forAnswer(request.noticeId).apply { writeBytes(bytes) }
                val manager = context.smsManager(request.subscriptionId)
                // Some carriers want the answer where the message was, and the others in their usual address.
                val toMessage = manager.carrierConfigValues?.getBoolean(SmsManager.MMS_CONFIG_NOTIFY_WAP_MMSC_ENABLED)
                val location = request.location.takeIf { toMessage == true }
                manager.sendMultimediaMessage(context, files.uri(file), location, null, null)
            }
        }

        /** @return `false` if Android refused, for example because OpenSMS is not the default app anymore. */
        @Suppress("TooGenericExceptionCaught") // Android documents three exceptions, and the carriers add their own.
        private suspend fun guarded(block: () -> Unit): Boolean =
            withContext(Dispatchers.IO) {
                try {
                    block()
                    true
                } catch (e: RuntimeException) {
                    // The message of the exception could have the address of the MMS.
                    Log.w("OpenSMS", "Android refused a request about an MMS: ${e.javaClass.simpleName}")
                    false
                }
            }
    }

/** @param subscriptionId `null` to use the SIM that Android chooses. */
@Suppress("DEPRECATION") // The replacements do not exist before Android 12.
internal fun Context.smsManager(subscriptionId: Int?): SmsManager =
    when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val manager = getSystemService(SmsManager::class.java)
            subscriptionId?.let(manager::createForSubscriptionId) ?: manager
        }

        subscriptionId != null -> {
            SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
        }

        else -> {
            SmsManager.getDefault()
        }
    }

@Module
@InstallIn(SingletonComponent::class)
internal interface MmsModule {
    @Binds
    fun downloads(downloads: CarrierMmsDownloads): MmsDownloads
}
