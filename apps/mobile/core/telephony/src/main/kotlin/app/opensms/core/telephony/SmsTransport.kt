package app.opensms.core.telephony

import android.app.PendingIntent
import android.content.Context
import android.os.Build
import app.opensms.core.model.FailureReason
import app.opensms.core.model.OutgoingMessage
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Sends real SMS. */
class SmsTransport
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val simCards: SimCards,
    ) : MessageTransport {
        override val sendsRealMessages = true

        override suspend fun send(
            message: OutgoingMessage,
            attempt: Int,
        ): Handover {
            val subscriptionId =
                simCards.subscriptionId(message.simSlot) ?: return Handover.Rejected(FailureReason.SIM_UNAVAILABLE)
            return try {
                val manager = context.smsManager(subscriptionId)
                val texts = manager.divideMessage(message.text)
                val parts = texts.indices.map { ReportKey(message.id, attempt, part = it, parts = texts.size) }
                manager.sendMultipartTextMessage(
                    message.recipient.value,
                    null,
                    texts,
                    parts.mapTo(ArrayList()) { it.sentIntent() },
                    parts.mapTo(ArrayList()) { it.deliveryIntent() },
                )
                Handover.Accepted
            } catch (_: IllegalArgumentException) {
                Handover.Rejected(FailureReason.INVALID_MESSAGE)
            } catch (_: SecurityException) {
                Handover.Rejected(FailureReason.NOT_ALLOWED)
            }
        }

        private fun ReportKey.sentIntent(): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                0,
                SmsReportReceiver.intent(context, SmsReportReceiver.ACTION_SENT, this),
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE,
            )

        /** Android adds the delivery report to this intent, so it cannot be immutable. */
        private fun ReportKey.deliveryIntent(): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                0,
                SmsReportReceiver.intent(context, SmsReportReceiver.ACTION_DELIVERED, this),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
            )
    }
