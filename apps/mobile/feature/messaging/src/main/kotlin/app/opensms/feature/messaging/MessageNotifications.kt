package app.opensms.feature.messaging

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationCompat.MessagingStyle
import androidx.core.app.Person
import app.opensms.core.data.ContactNames
import app.opensms.core.data.MessageRepository
import app.opensms.core.messaging.IncomingMessageListener
import app.opensms.core.messaging.MessageSender
import app.opensms.core.messaging.MmsSender
import app.opensms.core.model.Message
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MmsDownload
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Notifies the messages that arrive, with one notification for each conversation. */
@Singleton
internal class MessageNotifications
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val messages: MessageRepository,
        private val contacts: ContactNames,
        private val sender: MessageSender,
        private val mms: MmsSender,
    ) : IncomingMessageListener {
        private val manager = context.getSystemService(NotificationManager::class.java)
        private val actions = NotificationActions(context)

        /** Two messages can arrive at the same time, or while the user answers. */
        private val mutex = Mutex()

        @Volatile
        private var visible: Long? = null

        /** Whether Android shows the notifications. The user can turn them all off, or only those of the messages. */
        val enabled: Boolean
            get() =
                manager.areNotificationsEnabled() &&
                    manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

        fun setVisible(
            conversationId: Long,
            isVisible: Boolean,
        ) {
            // When the user changes to another conversation, the new one can appear before this one is hidden.
            if (isVisible) {
                visible = conversationId
            } else if (visible == conversationId) {
                visible = null
            }
        }

        override suspend fun onStored(smsId: Long) =
            guarded {
                val conversationId = messages.conversationOf(smsId)
                if (conversationId != null && conversationId != visible) mutex.withLock { show(conversationId) }
            }

        override suspend fun onMmsStored(mmsId: Long) =
            guarded {
                val conversationId = messages.conversationOfMms(mmsId)
                if (conversationId != null && conversationId != visible) mutex.withLock { show(conversationId) }
            }

        /** Removes the notification of a conversation that was read or deleted. */
        suspend fun clear(conversationId: Long) = mutex.withLock { manager.cancel(tag(conversationId), ID) }

        suspend fun markRead(conversationId: Long) =
            guarded {
                messages.markRead(conversationId)
                clear(conversationId)
            }

        /** The next notification must not repeat the messages that the user has dismissed. */
        suspend fun dismiss(conversationId: Long) = guarded { messages.markSeen(conversationId) }

        /** Sends an answer. The notification stays, as Android recommends, so that the user can write another one. */
        suspend fun reply(
            conversationId: Long,
            text: String,
        ) = guarded {
            mutex.withLock {
                var accepted = false
                guarded { accepted = send(conversationId, text) }
                if (accepted) {
                    showReply(conversationId, text)
                    messages.markRead(conversationId)
                } else {
                    showNotSent(conversationId, text)
                }
            }
        }

        private suspend fun show(conversationId: Long) {
            // An MMS that is still downloading has nothing to say yet.
            val unseen =
                messages
                    .unseen(conversationId, MessagingStyle.MAXIMUM_RETAINED_MESSAGES)
                    .filter { it.download != MmsDownload.DOWNLOADING }
            // The user could have read them in the meantime.
            if (unseen.isEmpty()) return
            val conversation = messages.conversation(conversationId).first()
            // In a group, each message says who wrote it.
            val writers = unseen.map { it.sender ?: conversation?.recipients?.singleOrNull() }
            val people = writers.distinct().associateWith { person(it) }
            val style = MessagingStyle(Person.Builder().setName(context.getString(R.string.notification_you)).build())
            unseen.zip(writers).reversed().forEach { (message, writer) ->
                style.addMessage(message.summary(), message.date, people[writer])
            }
            if (conversation?.isGroup == true) {
                contacts.load(conversation.recipients)
                style.setGroupConversation(true).setConversationTitle(conversation.withNames(contacts).title)
            }
            post(conversationId, style, canReply = conversation?.writable?.isNotEmpty() == true)
        }

        /** What a notification says of a message. Android cannot show the pictures of the message store there. */
        private fun Message.summary(): String = text ?: context.getString(kind())

        private suspend fun send(
            conversationId: Long,
            text: String,
        ): Boolean {
            val recipients =
                messages
                    .conversation(conversationId)
                    .first()
                    ?.writable
                    .orEmpty()
            if (recipients.isEmpty() || text.isBlank()) return false
            val received =
                messages
                    .messages(conversationId, RECENT)
                    .first()
                    .find { it.incoming }
                    ?.subscriptionId
            // The user cannot choose the SIM here, so the answer uses the one that received the message.
            val sim = sender.sims().find { it.subscriptionId == received }
            return if (recipients.size > 1) {
                mms.send(recipients, text, attachments = emptyList(), sim)
            } else {
                sender.send(recipients.single(), text, sim)
            }
        }

        private fun showReply(
            conversationId: Long,
            text: String,
        ) {
            val current = manager.activeNotifications.find { it.tag == tag(conversationId) }?.notification ?: return
            val style = MessagingStyle.extractMessagingStyleFromNotification(current) ?: return
            // Without a person, it is a message of the user.
            style.addMessage(text, System.currentTimeMillis(), null as Person?)
            post(conversationId, style, canReply = true, silent = true)
        }

        /** Keeps the text, so that the user does not lose it. */
        private fun showNotSent(
            conversationId: Long,
            text: String,
        ) = post(
            conversationId,
            builder(conversationId)
                .setContentTitle(context.getString(R.string.notification_not_sent))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text)),
        )

        private fun post(
            conversationId: Long,
            style: MessagingStyle,
            canReply: Boolean,
            silent: Boolean = false,
        ) = post(
            conversationId,
            builder(conversationId)
                .setStyle(style)
                .setWhen(style.messages.last().timestamp)
                .setSilent(silent)
                .apply { if (canReply) addAction(actions.reply(conversationId, sender.simulated)) }
                .addAction(actions.markRead(conversationId)),
        )

        private fun post(
            conversationId: Long,
            builder: NotificationCompat.Builder,
        ) {
            // It is created again each time because the language could have changed. The choices of the user stay.
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    context.getString(R.string.conversations_title),
                    NotificationManager.IMPORTANCE_HIGH,
                ),
            )
            manager.notify(tag(conversationId), ID, builder.build())
        }

        private fun builder(conversationId: Long) =
            common()
                // Android shows the public version if the user hides the content on the lock screen.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(hidden())
                .setContentIntent(actions.open(conversationId))
                .setDeleteIntent(actions.dismiss(conversationId))
                .setAutoCancel(true)

        private fun hidden(): Notification =
            common().setContentTitle(context.getString(R.string.notification_hidden)).build()

        private fun common() =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(context.getColor(R.color.notification))
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setShowWhen(true)

        private suspend fun person(address: MessageAddress?): Person {
            val name = address?.let { contacts.lookUp(it) ?: it.value } ?: context.getString(R.string.unknown_sender)
            return Person
                .Builder()
                .setName(name)
                .setKey(address?.value)
                // With this, Android finds the contact if "Do not disturb" only allows some of them.
                .setUri(address?.takeIf { it.isNumber }?.let { "tel:${it.value}" })
                .build()
        }

        @Suppress("TooGenericExceptionCaught") // The messages are stored: a notification must not close the app.
        private suspend fun guarded(block: suspend () -> Unit) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                // The message of the exception could contain data of the SMS.
                Log.w("OpenSMS", "A notification failed: ${e.javaClass.simpleName}")
            }
        }

        private companion object {
            const val CHANNEL = "messages"
            const val ID = 1

            /** How many messages to read to find the last one that arrived. */
            const val RECENT = 100

            fun tag(conversationId: Long) = "conversation:$conversationId"
        }
    }
