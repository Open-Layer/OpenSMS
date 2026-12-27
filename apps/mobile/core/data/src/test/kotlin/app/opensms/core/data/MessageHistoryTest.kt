package app.opensms.core.data

import android.app.Application
import android.content.ContentUris
import android.content.ContentValues
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.model.FailureReason
import app.opensms.core.model.IncomingMms
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageStatus
import app.opensms.core.model.MmsDownload
import app.opensms.core.model.MmsNotice
import app.opensms.core.model.MmsPart
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MessageHistoryTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val provider = FakeMessageStore.register()
    private val repositories = InMemoryRepositories(application)
    private val history = repositories.history

    @Test
    fun `the pages have every message once, although some have the same date`() =
        runTest {
            val ids = List(7) { insert(ANA, "message $it", date = it / 3L) }
            insert(ANA, "draft", date = 9, type = Sms.MESSAGE_TYPE_DRAFT)

            val pages = mutableListOf<List<Long>>()
            var after: Position? = null
            do {
                val page = history.messages(HistoryFilter(conversationId = 1), after, limit = 2)
                pages += page.map { it.message.id.value }
                after = page.lastOrNull()?.message?.let { Position(it.date, it.id.value.toString()) }
            } while (page.isNotEmpty())

            assertEquals(ids.reversed(), pages.flatten())
        }

    @Test
    fun `each status finds only its messages`() =
        runTest {
            val all =
                STORED.associateWith { status ->
                    val failure = FailureReason.NO_SERVICE.takeIf { status == MessageStatus.FAILED }
                    insert(ANA, "text", date = 1, values = StoredStatus.of(status, failure).toContentValues())
                }
            insert(ANA, "text", date = 1)

            all.forEach { (status, id) ->
                val found =
                    history.messages(
                        HistoryFilter(conversationId = 1, status = status),
                        after = null,
                        limit = 10,
                    )
                assertEquals(listOf(id to status), found.map { it.message.id.value to it.message.status })
            }
        }

    @Test
    fun `the conditions work together`() =
        runTest {
            insert(ANA, "old", date = 1)
            insert(ANA, "received", date = 2)
            insert(ANA, "sent", date = 3, type = Sms.MESSAGE_TYPE_SENT)
            insert(LUIS, "other", date = 3)
            insert(ANA, "new", date = 4)

            suspend fun texts(filter: HistoryFilter) =
                history.messages(filter, after = null, limit = 10).map { it.message.text }

            assertEquals(listOf("sent", "received"), texts(HistoryFilter(conversationId = 1, since = 2, before = 4)))
            assertEquals(listOf("sent"), texts(HistoryFilter(conversationId = 1, incoming = false)))
            assertEquals(listOf("new", "received", "old"), texts(HistoryFilter(conversationId = 1, incoming = true)))
            assertEquals(listOf("other"), texts(HistoryFilter(conversationId = 2)))
            assertEquals(4, history.count(HistoryFilter(conversationId = 1)))
        }

    @Test
    fun `it says which messages were sent by OpenSMS`() =
        runTest {
            val other = insert(ANA, "another app", date = 1, type = Sms.MESSAGE_TYPE_SENT)
            val message = MessageRecord("a", segments = 1, createdAt = 2)
            repositories.outgoing.add(message, MessageAddress(ANA), "ours", subscriptionId = null)

            val (ours, theirs) = history.messages(HistoryFilter(conversationId = 1), after = null, limit = 10)

            assertEquals("a", ours.record?.id)
            assertNull(theirs.record)
            assertEquals(other, theirs.message.id.value)
        }

    @Test
    fun `it finds an SMS that arrived, and not one that was sent or deleted`() =
        runTest {
            val arrived = insert(ANA, "for you", date = 1)
            val sent = insert(ANA, "from you", date = 2, type = Sms.MESSAGE_TYPE_SENT)

            val found = checkNotNull(history.incoming(arrived))
            assertEquals(
                listOf(ANA, "for you", 1L),
                found.run { listOf(address?.value, message.text, conversationId) },
            )
            assertNull(history.incoming(sent))

            application.contentResolver.delete(Sms.CONTENT_URI, "${Sms._ID} = $arrived", null)
            assertNull(history.incoming(arrived))
        }

    @Test
    fun `the pages have the SMS and the MMS once, although some have the same date`() =
        runTest {
            // The store has the dates of the MMS in seconds, so several messages share each one.
            val expected =
                List(3) { second ->
                    val date = second * 1_000L
                    val mms = List(3) { "mms-${mms(ANA, date)}" }
                    val sms = List(2) { "sms-${insert(ANA, "message", date)}" }
                    // The most recent first. With the same date, the SMS go before the MMS.
                    sms.reversed() + mms.reversed()
                }.reversed().flatten()

            for (limit in 1..5) {
                val found = mutableListOf<HistoryMessage>()
                var after: Position? = null
                do {
                    val page = history.messages(HistoryFilter(conversationId = 1), after, limit)
                    found += page
                    after = page.lastOrNull()?.position
                } while (page.isNotEmpty())
                val ids = found.map { it.message.id.run { "${type.name.lowercase()}-$value" } }
                assertEquals("Pages of $limit", expected, ids)
            }
            assertEquals(expected.size, history.count(HistoryFilter(conversationId = 1)))
        }

    @Test
    fun `the MMS have the same conditions as the SMS, and the notices are not messages`() =
        runTest {
            val store = MmsStore(application)
            val now = System.currentTimeMillis()
            val received = mms(ANA, now - 9_000)
            val statuses =
                mapOf(
                    MessageStatus.SENT to Mms.MESSAGE_BOX_SENT,
                    MessageStatus.FAILED to Mms.MESSAGE_BOX_FAILED,
                    MessageStatus.SUBMITTED to Mms.MESSAGE_BOX_OUTBOX,
                    MessageStatus.UNKNOWN to Mms.MESSAGE_BOX_OUTBOX,
                )
            val sent =
                statuses.mapValues { (status, box) ->
                    val id =
                        store.addOutgoing(
                            StoredOutgoing(listOf(MessageAddress(ANA)), "text", emptyList(), null),
                            now,
                        )
                    store.moveOutgoing(id, box, if (status == MessageStatus.UNKNOWN) now - MMS_RESULT_TIME else now)
                    id
                }
            store
                .saveNotice(
                    MmsNotice(MessageAddress(ANA), "http://mmsc/1", "T1", now + 60_000, now, subscriptionId = null),
                )?.let { store.setFailed(it, MmsDownload.FAILED, now) }

            suspend fun ids(filter: HistoryFilter) =
                history.messages(filter, after = null, limit = 20).map { it.message.id.value }

            val all = HistoryFilter(conversationId = 1)
            assertEquals((sent.values + received).toSet(), ids(all).toSet())
            sent.forEach { (status, id) -> assertEquals(status.name, listOf(id), ids(all.copy(status = status))) }
            assertEquals(listOf(received), ids(all.copy(incoming = true)))
            assertEquals(listOf(received), ids(all.copy(before = now - 1_000)))
            assertEquals(4, history.count(all.copy(since = now - 1_000)))
        }

    @Test
    fun `an MMS that waits for another attempt is found by its real status`() =
        runTest {
            val store = MmsStore(application)
            val time = System.currentTimeMillis()
            val mmsId = store.addOutgoing(StoredOutgoing(listOf(MessageAddress(ANA)), "text", emptyList(), null), time)
            val operation = OperationRecord("op", "text", client = "x", createdAt = time)
            val message = MessageRecord("msg", "op", ANA, mmsId = mmsId, segments = 1, createdAt = time)
            repositories.outgoing.add(operation, listOf(message))

            suspend fun records(status: MessageStatus) =
                history
                    .messages(HistoryFilter(conversationId = 1, status = status), after = null, limit = 9)
                    .map { it.record?.id }

            assertEquals(listOf("msg"), records(MessageStatus.QUEUED))
            assertEquals(emptyList<String>(), records(MessageStatus.SUBMITTED))
        }

    @Test
    fun `an MMS has its files with their size, and the ones of a group are not found`() =
        runTest {
            val files = repositories.mmsHistory
            val id = mms(ANA, date = 1_000)

            val found = checkNotNull(files.find(id))
            assertEquals(listOf(ANA, "Look", 1L), found.run { listOf(address?.value, message.text, conversationId) })
            assertEquals(listOf(HistoryAttachment(1, "image/jpeg", "photo.jpg", 3)), found.attachments)
            assertArrayEquals(PHOTO, files.file(id, 1)?.second)
            assertNull(files.file(id, 0))
            assertNull(files.file(id, 2))
            assertNull(files.file(99, 1))

            val group = mms(ANA, date = 2_000, recipients = listOf("+15555550190", LUIS))
            assertNull(files.find(group))
            assertNull(files.find(99))
        }

    /** @return the identifier of an MMS that arrived. */
    private suspend fun mms(
        from: String,
        date: Long,
        recipients: List<String> = listOf("+15555550190"),
    ): Long {
        val store = MmsStore(application)
        val sender = MessageAddress(from)
        val notice =
            MmsNotice(sender, "http://mmsc/$from/$date/${++count}", "T$count", 0, date, subscriptionId = null)
        val parts = listOf(MmsPart("text/plain", null, text = "Look"), MmsPart("image/jpeg", "photo.jpg", data = PHOTO))
        val message = IncomingMms(sender, recipients.map(::MessageAddress), null, date, "id-$count", parts)
        return checkNotNull(store.saveDownloaded(checkNotNull(store.saveNotice(notice)), message, date))
    }

    private var count = 0

    @Test
    fun `the conversations have pages and leave out the groups`() =
        runTest {
            insert(ANA, "a", date = 1)
            insert(LUIS, "b", date = 2)
            insert("+15555550102", "c", date = 2)
            provider.addGroup(ANA, LUIS, date = 3)

            val first = history.conversations(after = null, limit = 2)
            val rest = history.conversations(first.last().let { Position(it.date, it.id.toString()) }, limit = 2)

            assertEquals(listOf(3L, 2L), first.map { it.id })
            assertEquals(listOf(1L), rest.map { it.id })
            assertEquals(3, history.countConversations())
            assertTrue(history.hasConversation(1))
            assertFalse(history.hasConversation(GROUP))
            assertFalse(history.hasConversation(99))
        }

    private fun insert(
        address: String,
        text: String,
        date: Long,
        type: Int = Sms.MESSAGE_TYPE_INBOX,
        values: ContentValues = ContentValues().apply { put(Sms.TYPE, type) },
    ): Long {
        values.put(Sms.ADDRESS, address)
        values.put(Sms.BODY, text)
        values.put(Sms.DATE, date)
        return ContentUris.parseId(application.contentResolver.insert(Sms.CONTENT_URI, values)!!)
    }

    private companion object {
        /** The others are only in the queue. */
        val STORED =
            MessageStatus.entries - setOf(MessageStatus.SCHEDULED, MessageStatus.PROCESSING, MessageStatus.REJECTED)
        val PHOTO = byteArrayOf(1, 2, 3)
        const val ANA = "+15555550100"
        const val LUIS = "+15555550101"
        const val GROUP = FakeMessageStore.GROUP_ID
    }
}
