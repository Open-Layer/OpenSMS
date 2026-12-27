package app.opensms.core.telephony

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony.Sms.Intents
import android.util.Log
import app.opensms.core.model.MmsNotice
import app.opensms.core.telephony.mms.pdu.NotificationInd
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Android starts it when the carrier announces an MMS, even if the app is closed. The message itself is not here: the
 * phone has to download it.
 *
 * Android only offers the messaging role to apps that declare this component.
 */
@AndroidEntryPoint
class MmsPushReceiver : BroadcastReceiver() {
    @Inject
    lateinit var handler: IncomingMmsHandler

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intents.WAP_PUSH_DELIVER_ACTION) return
        val notice = intent.toMmsNotice(System.currentTimeMillis())
        if (notice == null) {
            // The carrier also uses this way for reports of messages that were sent, which nobody expects yet.
            Log.w("OpenSMS", "A notice of the carrier that is not about a new MMS")
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                handler.onNotice(notice)
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * @return `null` if the intent does not announce a new MMS. Anyone can make the carrier send one of these, so nothing
 *   of it is trusted.
 */
internal fun Intent.toMmsNotice(receivedAt: Long): MmsNotice? {
    val notice = getByteArrayExtra(DATA)?.let(MmsFormat::read) as? NotificationInd
    return notice?.toNotice(receivedAt, subscriptionId())
}

private const val DATA = "data"
