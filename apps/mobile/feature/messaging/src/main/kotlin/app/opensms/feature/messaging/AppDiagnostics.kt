package app.opensms.feature.messaging

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.PowerManager
import app.opensms.core.data.ContactNames
import app.opensms.core.messaging.MessageSender
import app.opensms.core.messaging.MessagingAccess
import app.opensms.core.model.DiagnosticSource
import app.opensms.core.model.toAnswer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject

/** The version of the app and the phone where it runs. */
internal class AppDiagnostics
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : DiagnosticSource {
        override val order = 0
        override val title = "App and phone"

        override suspend fun facts(): List<Pair<String, String>> {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
            val power = context.getSystemService(PowerManager::class.java)
            val activity = context.getSystemService(ActivityManager::class.java)
            return listOf(
                "Version" to "${info.versionName} (${info.longVersionCode})",
                "Build" to if (debug) "debug" else "release",
                "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                "Phone" to "${Build.MANUFACTURER} ${Build.MODEL}",
                "Language" to Locale.getDefault().toLanguageTag(),
                // With the optimization, Android stops the API and delays the scheduled messages.
                "Without battery optimization" to power.isIgnoringBatteryOptimizations(context.packageName).toAnswer(),
                "Restricted in the background" to activity.isBackgroundRestricted.toAnswer(),
            )
        }
    }

/** What the messaging part of the app is allowed to do. Without counts of the messages of the user. */
internal class MessagingDiagnostics
    @Inject
    constructor(
        private val access: MessagingAccess,
        private val notifications: MessageNotifications,
        private val contacts: ContactNames,
        private val sender: MessageSender,
    ) : DiagnosticSource {
        override val order = 1
        override val title = "Messages"

        override suspend fun facts(): List<Pair<String, String>> =
            listOf(
                "Default messaging app" to access.allowed.toAnswer(),
                "Notifications" to notifications.enabled.toAnswer(),
                "Reads the contacts" to contacts.allowed.toAnswer(),
                "SIMs that can send" to sender.sims().size.toString(),
                "Sends real messages" to (!sender.simulated).toAnswer(),
            )
    }
