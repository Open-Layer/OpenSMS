package app.opensms.core.data

import android.content.ContentUris
import android.content.Context
import android.provider.Telephony.Mms
import app.opensms.core.model.Attachment
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import javax.inject.Inject

/**
 * The MMS of the message store, for the API. The notices are not included until the phone downloads their message, and
 * the groups are never included. See docs/adr/0018-history-of-the-api.md.
 */
class MmsHistory
    @Inject
    internal constructor(
        @ApplicationContext context: Context,
        private val outgoing: MessageDao,
    ) {
        private val resolver = context.contentResolver

        /** @return the MMS that are older than [after], the most recent first. */
        internal suspend fun messages(
            filter: HistoryFilter,
            after: Position?,
            limit: Int,
        ): List<HistoryMessage> {
            val conditions = filter.conditions() + listOfNotNull(after?.condition())
            val found = resolver.readMms(conditions.joinAll(), limit, System.currentTimeMillis())
            if (found.isEmpty()) return emptyList()
            val person =
                resolver.readConversations("${Mms._ID} = ${filter.conversationId}") { all ->
                    all
                        .firstOrNull()
                        ?.conversation
                        ?.recipients
                        ?.singleOrNull()
                }
            val records = outgoing.ofMms(found.map { it.id.value }).associateBy { it.mmsId }
            return found.map {
                HistoryMessage(it, filter.conversationId, person, records[it.id.value], it.attachments.withSizes())
            }
        }

        internal suspend fun count(filter: HistoryFilter): Int =
            resolver
                .read(Mms.CONTENT_URI, arrayOf(Mms._ID), (filter.conditions() + NOT_MMS_DRAFT).joinAll(), null)
                .use { it.count }

        /** @return the message, or `null` if it is not there, if it is still a notice, or if it is of a group. */
        suspend fun find(mmsId: Long): HistoryMessage? =
            withContext(Dispatchers.IO) {
                val message =
                    resolver
                        .readMms("${Mms._ID} = $mmsId AND $MESSAGES", limit = 1, now = System.currentTimeMillis())
                        .firstOrNull() ?: return@withContext null
                val conversation =
                    resolver
                        .read(Mms.CONTENT_URI, arrayOf(Mms.THREAD_ID), "${Mms._ID} = $mmsId", null)
                        .use { cursor -> cursor.rows { long(Mms.THREAD_ID) }.firstOrNull() }
                if (conversation == null || resolver.isGroup(conversation)) return@withContext null
                val address: MessageAddress? = if (message.incoming) resolver.senderOf(mmsId) else null
                val record = outgoing.ofMms(listOf(mmsId)).firstOrNull()
                HistoryMessage(message, conversation, address, record, message.attachments.withSizes())
            }

        /**
         * @param position from 1, as in [HistoryMessage.attachments].
         * @return the file and its content, or `null` if it is not there.
         */
        suspend fun file(
            mmsId: Long,
            position: Int,
        ): Pair<HistoryAttachment, ByteArray>? =
            withContext(Dispatchers.IO) {
                val message =
                    resolver
                        .readMms("${Mms._ID} = $mmsId AND $MESSAGES", limit = 1, now = System.currentTimeMillis())
                        .firstOrNull()
                val file = message?.attachments?.getOrNull(position - 1)
                file?.let {
                    val data = resolver.readFile(it.uri())
                    HistoryAttachment(position, it.type, it.name, data.size.toLong()) to data
                }
            }

        private fun List<Attachment>.withSizes() =
            mapIndexed { index, file -> HistoryAttachment(index + 1, file.type, file.name, sizeOf(file)) }

        /** The store does not have it in its tables. */
        private fun sizeOf(attachment: Attachment): Long? =
            try {
                resolver.openFileDescriptor(attachment.uri(), "r")?.use { it.statSize }?.takeIf { it >= 0 }
            } catch (_: FileNotFoundException) {
                null
            }

        private fun Attachment.uri() = ContentUris.withAppendedId(Mms.Part.CONTENT_URI, partId)

        /** The dates of the MMS are in seconds, so each limit is the first second that is not before it. */
        private suspend fun HistoryFilter.conditions(): List<String> =
            listOfNotNull(
                MESSAGES,
                "${Mms.THREAD_ID} = $conversationId",
                incoming?.let { "${Mms.MESSAGE_BOX} ${if (it) "=" else "!="} ${Mms.MESSAGE_BOX_INBOX}" },
                status?.let { condition(it) },
                since?.let { "${Mms.DATE} >= ${firstSecond(it)}" },
                before?.let { "${Mms.DATE} < ${firstSecond(it)}" },
            )

        private fun firstSecond(time: Long): Long = Math.floorDiv(time + SECOND - 1, SECOND)

        /** The queue knows better the status of its messages. For example, the store does not say that one waits. */
        private suspend fun condition(status: MessageStatus): String {
            val known = outgoing.mmsStatuses()
            val same = known.filter { it.status == status }.joinToString { it.mmsId.toString() }
            val all = known.joinToString { it.mmsId.toString() }
            return "${Mms._ID} IN ($same) OR (${Mms._ID} NOT IN ($all) AND ${storeCondition(status)})"
        }

        /** As the messages of the store are read. */
        private fun storeCondition(status: MessageStatus): String {
            val limit = (System.currentTimeMillis() - MMS_RESULT_TIME) / SECOND
            val since = "CASE WHEN ${Mms.DATE_SENT} > 0 THEN ${Mms.DATE_SENT} ELSE ${Mms.DATE} END"
            return when (status) {
                MessageStatus.SUBMITTED -> {
                    "${Mms.MESSAGE_BOX} = ${Mms.MESSAGE_BOX_OUTBOX} AND $since > $limit"
                }

                MessageStatus.UNKNOWN -> {
                    "${Mms.MESSAGE_BOX} = ${Mms.MESSAGE_BOX_OUTBOX} AND $since <= $limit"
                }

                MessageStatus.SENT -> {
                    "${Mms.MESSAGE_BOX} = ${Mms.MESSAGE_BOX_SENT}"
                }

                MessageStatus.FAILED -> {
                    "${Mms.MESSAGE_BOX} = ${Mms.MESSAGE_BOX_FAILED}"
                }

                else -> {
                    "0"
                }
            }
        }

        /** With the same date, the SMS go before the MMS. */
        private fun Position.condition(): String {
            val seconds = Math.floorDiv(date, SECOND)
            return mmsId?.let { "${Mms.DATE} < $seconds OR (${Mms.DATE} = $seconds AND ${Mms._ID} < $it)" }
                ?: "${Mms.DATE} <= $seconds"
        }

        private fun List<String>.joinAll() = joinToString(" AND ") { "($it)" }

        private companion object {
            /** Without the notices. */
            const val MESSAGES = "${Mms.MESSAGE_TYPE} IN ($MMS_SENT, $RECEIVED)"
        }
    }

/** The identifier of an MMS in the pages of a conversation, or `null` if the position is of an SMS. */
internal val Position.mmsId: Long? get() = id.takeIf { it.startsWith(MMS_PREFIX) }?.removePrefix(MMS_PREFIX)?.toLong()

/** Both kinds of messages have their own identifiers, which can be the same. */
internal const val MMS_PREFIX = "mms-"
