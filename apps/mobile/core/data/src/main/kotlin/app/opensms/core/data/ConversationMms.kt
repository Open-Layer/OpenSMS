package app.opensms.core.data

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import app.opensms.core.model.Conversation
import app.opensms.core.model.Message
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.jvm.optionals.getOrNull

/**
 * The last MMS of the conversations that end with one. The list of conversations of Android does not include its text,
 * and in a group all the messages are MMS.
 */
@Singleton
class ConversationMms
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        /** A new message changes the date of its conversation, so its last MMS is loaded again. */
        private val messages = ConcurrentHashMap<Long, Pair<Long, Optional<Message>>>()

        /**
         * Looks up the messages that are not loaded yet. Each one is a query.
         *
         * @return whether there was something to load.
         */
        suspend fun load(conversations: List<Conversation>): Boolean {
            val missing = conversations.filter { it.snippet == null && messages[it.id]?.first != it.date }
            if (missing.isEmpty()) return false
            withContext(Dispatchers.IO) {
                missing.forEach { messages[it.id] = it.date to Optional.ofNullable(find(it)) }
            }
            return true
        }

        /** @return the message, or `null` if the conversation does not end with an MMS or if it is not loaded. */
        operator fun get(conversation: Conversation): Message? =
            if (conversation.snippet == null) messages[conversation.id]?.second?.getOrNull() else null

        private fun find(conversation: Conversation): Message? {
            val resolver = context.contentResolver
            val last =
                resolver
                    .readMms("${Mms.THREAD_ID} = ${conversation.id}", limit = 1, now = System.currentTimeMillis())
                    .firstOrNull()
            // An SMS without text has no snippet either. The date of the conversation does not help: Android changes it
            // when a message is deleted.
            val sms =
                resolver
                    .read(
                        Sms.CONTENT_URI,
                        arrayOf(Sms.DATE),
                        "${Sms.THREAD_ID} = ${conversation.id} AND ${Sms.TYPE} != ${Sms.MESSAGE_TYPE_DRAFT}",
                        "${Sms.DATE} DESC",
                    ).use { cursor -> cursor.rows { long(Sms.DATE) }.firstOrNull() } ?: 0
            // The dates of the MMS are in seconds.
            return last?.takeIf { it.date > sms - SECOND }
        }
    }
