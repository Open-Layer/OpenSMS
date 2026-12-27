package app.opensms.core.telephony

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.util.Log
import app.opensms.core.model.IncomingMms
import app.opensms.core.telephony.mms.pdu.RetrieveConf
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import javax.inject.Inject

/** Android starts it when it finishes downloading an MMS, or when it gives up, even if the app was closed. */
@AndroidEntryPoint
class MmsDownloadReceiver : BroadcastReceiver() {
    @Inject
    lateinit var handler: IncomingMmsHandler

    @Inject
    internal lateinit var files: MmsFiles

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val noticeId =
            intent.data
                ?.takeIf { it.scheme == SCHEME }
                ?.schemeSpecificPart
                ?.toLongOrNull() ?: return
        val downloaded = resultCode == Activity.RESULT_OK
        val gone = intent.getIntExtra(SmsManager.EXTRA_MMS_HTTP_STATUS, 0) in GONE
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val file = files.downloaded(noticeId)
                val mms = if (downloaded) file.readMms(System.currentTimeMillis()) else null
                file.delete()
                if (mms != null) handler.onDownloaded(noticeId, mms) else handler.onDownloadFailed(noticeId, !gone)
            } finally {
                pending.finish()
            }
        }
    }

    internal companion object {
        private const val SCHEME = "opensms-mms"

        /** The answers of a carrier that does not have the message anymore. */
        private val GONE = setOf(404, 410)

        /** Each notice has its own intent. Android adds the result to it, so it cannot be immutable. */
        fun result(
            context: Context,
            noticeId: Long,
        ): PendingIntent {
            val address = Uri.fromParts(SCHEME, noticeId.toString(), null)
            val intent = Intent(ACTION, address, context, MmsDownloadReceiver::class.java)
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
        }

        private const val ACTION = "app.opensms.action.MMS_DOWNLOADED"
    }
}

/**
 * @return the message that Android wrote in the file, or `null` if it is not a complete MMS. A message is a few
 *   megabytes at most, so a larger file is not one.
 */
internal fun File.readMms(receivedAt: Long): IncomingMms? =
    try {
        val bytes = takeIf { it.length() in 1..MAX_BYTES }?.readBytes()
        (bytes?.let(MmsFormat::read) as? RetrieveConf)?.toIncomingMms(receivedAt)
    } catch (e: IOException) {
        Log.w("OpenSMS", "A downloaded MMS could not be read: ${e.javaClass.simpleName}")
        null
    }

private const val MAX_BYTES = 32L * 1024 * 1024
