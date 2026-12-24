package app.opensms.core.telephony

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Android only offers the messaging role to apps that declare this component, so it exists without a function.
 *
 * Android does not deliver MMS to it, because the app does not request the permission to receive them. See
 * docs/adr/0030-smaller-scope-of-v1.md.
 */
class IgnoredMmsReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) = Unit
}
