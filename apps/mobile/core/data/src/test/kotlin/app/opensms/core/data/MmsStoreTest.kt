package app.opensms.core.data

import android.app.Application
import android.content.ContentUris
import android.provider.Telephony.Mms
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.model.Attachment
import app.opensms.core.model.IncomingMms
import app.opensms.core.model.Message
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageStatus
import app.opensms.core.model.MmsDownload
import app.opensms.core.model.MmsNotice
import app.opensms.core.model.MmsPart
import app.opensms.core.model.OutgoingAttachment
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The messages and the numbers are invented. */
@RunWith(RobolectricTestRunner::class)
class MmsStoreTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val provider = FakeMessageStore.register()
    private val repositories = InMemoryRepositories(application)
    private val store = MmsStore(application)
    private val now = System.currentTimeMillis()

    @Test
    fun `a notice is a message that is being downloaded, in the conversation of its sender`() =
        runTest {
            val id = checkNotNull(store.saveNotice(notice()))

            val notice = checkNotNull(store.notice(id))
            assertEquals(listOf(LOCATION, "T17", 2), notice.run { listOf(location, transactionId, subscriptionId) })
            val conversation =
                repositories.messages
                    .conversations()
                    .first()
                    .single()
            assertEquals(listOf(ANA), conversation.recipients)
            val message = messages(conversation.id).single()
            assertEquals(listOf(MmsDownload.DOWNLOADING, null, true), message.run { listOf(download, text, incoming) })
            assertEquals(conversation.id, repositories.messages.conversationOfMms(id))
        }

    @Test
    fun `a notice that arrives again does not start another download while the first one is going`() =
        runTest {
            val id = checkNotNull(store.saveNotice(notice()))

            assertNull(store.saveNotice(notice()))

            // After a failure, the notice of the carrier is the moment to try again.
            store.setDownload(id, MmsDownload.FAILED, now)
            assertEquals(id, store.saveNotice(notice()))
            assertEquals(1, messages().size)
        }

    @Test
    fun `the user sees what happened with a download`() =
        runTest {
            val id = checkNotNull(store.saveNotice(notice()))

            store.setDownload(id, MmsDownload.FAILED, now)
            assertEquals(MmsDownload.FAILED, messages().single().download)
            store.setDownload(id, MmsDownload.EXPIRED, now)
            assertEquals(MmsDownload.EXPIRED, messages().single().download)
            // A download that started long ago is not going anymore: the app was stopped before the result.
            store.setDownload(id, MmsDownload.DOWNLOADING, now - 3_600_000)
            assertEquals(MmsDownload.FAILED, messages().single().download)
        }

    @Test
    fun `a notice of a message that the carrier does not keep anymore is expired`() =
        runTest {
            checkNotNull(store.saveNotice(notice(expiresAt = now - 1_000)))

            assertEquals(MmsDownload.EXPIRED, messages().single().download)
        }

    @Test
    fun `the downloaded message replaces its notice, with its text and its attachments`() =
        runTest {
            val noticeId = checkNotNull(store.saveNotice(notice()))

            val id = checkNotNull(store.saveDownloaded(noticeId, mms(), receivedAt = now))

            assertNull(store.notice(noticeId))
            val message = messages().single()
            assertEquals(id, message.id.value)
            assertNull(message.download)
            // The subject is a line of the text, and the presentation is not shown.
            assertEquals("Fotos de la feria ñ\n$TEXT", message.text)
            assertEquals(2, message.subscriptionId)
            val (photo, card) = message.attachments
            assertEquals(listOf("image/jpeg", "photo.jpg"), listOf(photo.type, photo.name))
            assertEquals(listOf("text/x-vcard", null), listOf(card.type, card.name))
            assertArrayEquals(IMAGE, read(photo))
            assertEquals(listOf(MessageAddress("+15555550101")), addresses(id, type = 151))
            assertEquals(listOf(ANA), addresses(id, type = 137))
        }

    @Test
    fun `a message that the store already has is not stored twice`() =
        runTest {
            val first = checkNotNull(store.saveNotice(notice()))
            assertNotNull(store.saveDownloaded(first, mms(), now))
            val again = checkNotNull(store.saveNotice(notice()))

            assertNull(store.saveDownloaded(again, mms(), now))

            assertEquals(1, messages().size)
            assertNull(store.notice(again))
        }

    @Test
    fun `if the message cannot be stored, its notice is still there and nothing is half stored`() =
        runTest {
            val noticeId = checkNotNull(store.saveNotice(notice()))
            provider.failInserts = true

            assertThrows(IllegalStateException::class.java) {
                kotlinx.coroutines.runBlocking { store.saveDownloaded(noticeId, mms(), now) }
            }

            provider.failInserts = false
            assertNotNull(store.notice(noticeId))
            assertEquals(listOf(MmsDownload.DOWNLOADING), messages().map { it.download })
        }

    @Test
    fun `the unread MMS are among the messages that a notification shows`() =
        runTest {
            val noticeId = checkNotNull(store.saveNotice(notice()))
            store.saveDownloaded(noticeId, mms(), now)
            val conversation =
                repositories.messages
                    .conversations()
                    .first()
                    .single()

            val unseen = repositories.messages.unseen(conversation.id, limit = 10)

            assertEquals(listOf("Fotos de la feria ñ\n$TEXT"), unseen.map { it.text })
            repositories.messages.markRead(conversation.id)
            assertEquals(emptyList<Message>(), repositories.messages.unseen(conversation.id, limit = 10))
        }

    @Test
    fun `a message that the user writes is in its conversation while it is sent, and then with its result`() =
        runTest {
            val photo = OutgoingAttachment("image/jpeg", "photo.jpg", IMAGE)
            val written = StoredOutgoing(listOf(ANA), TEXT, listOf(photo), subscriptionId = 2)

            val id = store.addOutgoing(written, now)

            val sending = messages().single()
            assertEquals(listOf(MessageStatus.SUBMITTED, TEXT, false), sending.run { listOf(status, text, incoming) })
            assertEquals(listOf("image/jpeg"), sending.attachments.map { it.type })
            val stored = checkNotNull(store.outgoing(id))
            assertEquals(listOf(listOf(ANA), TEXT, 2), stored.run { listOf(recipients, text, subscriptionId) })
            assertArrayEquals(IMAGE, stored.attachments.single().data)
            assertEquals("photo.jpg", stored.attachments.single().name)

            store.moveOutgoing(id, Mms.MESSAGE_BOX_SENT, now)
            assertEquals(MessageStatus.SENT, messages().single().status)
            store.moveOutgoing(id, Mms.MESSAGE_BOX_FAILED, now)
            assertEquals(MessageStatus.FAILED, messages().single().status)
            // Android did not say anything for a long time, so nobody knows what happened.
            store.moveOutgoing(id, Mms.MESSAGE_BOX_OUTBOX, now - 3_600_000)
            assertEquals(MessageStatus.UNKNOWN, messages().single().status)
        }

    @Test
    fun `a message that arrived is not one that can be sent`() =
        runTest {
            val noticeId = checkNotNull(store.saveNotice(notice()))
            val id = checkNotNull(store.saveDownloaded(noticeId, mms(), now))

            assertNull(store.outgoing(id))
            store.moveOutgoing(id, Mms.MESSAGE_BOX_FAILED, now)
            assertNull(messages().single().status)
        }

    @Test
    fun `if a written message cannot be stored, nothing of it stays in the store`() =
        runTest {
            store.addOutgoing(StoredOutgoing(listOf(ANA), "first", emptyList(), null), now)
            provider.failParts = true

            assertThrows(IllegalStateException::class.java) {
                kotlinx.coroutines.runBlocking {
                    store.addOutgoing(
                        StoredOutgoing(listOf(ANA), TEXT, emptyList(), null),
                        now,
                    )
                }
            }

            assertEquals(listOf("first"), messages().map { it.text })
        }

    private suspend fun messages(conversationId: Long? = null): List<Message> {
        val id =
            conversationId ?: repositories.messages
                .conversations()
                .first()
                .single()
                .id
        return repositories.messages.messages(id, limit = 10).first()
    }

    private fun read(attachment: Attachment): ByteArray {
        val uri = ContentUris.withAppendedId(Mms.Part.CONTENT_URI, attachment.partId)
        return checkNotNull(application.contentResolver.openInputStream(uri)).use { it.readBytes() }
    }

    private fun addresses(
        id: Long,
        type: Int,
    ): List<MessageAddress> {
        val uri =
            Mms.CONTENT_URI
                .buildUpon()
                .appendPath(id.toString())
                .appendPath("addr")
                .build()
        val found =
            application.contentResolver.query(
                uri,
                arrayOf(Mms.Addr.ADDRESS),
                "${Mms.Addr.TYPE} = $type",
                null,
                null,
            )
        return checkNotNull(found).use { cursor -> cursor.rows { MessageAddress(getString(0)) }.toList() }
    }

    private fun notice(expiresAt: Long = now + 172_800_000) =
        MmsNotice(ANA, LOCATION, "T17", expiresAt = expiresAt, receivedAt = now, subscriptionId = 2)

    private fun mms() =
        IncomingMms(
            sender = ANA,
            recipients = listOf(MessageAddress("+15555550101")),
            subject = "Fotos de la feria ñ",
            sentAt = now - 5_000,
            messageId = "id-1@mmsc.example.com",
            parts =
                listOf(
                    MmsPart("application/smil", "smil.xml", text = "<smil></smil>"),
                    MmsPart("text/plain", "text.txt", text = TEXT),
                    MmsPart("image/jpeg", "photo.jpg", data = IMAGE),
                    MmsPart("text/x-vcard", null, data = "BEGIN:VCARD".toByteArray()),
                ),
        )

    private companion object {
        val ANA = MessageAddress("+15555550100")
        const val LOCATION = "http://mmsc.example.com/mms?id=AB12"
        const val TEXT = "Hola, ¿cómo estás? 😀"
        val IMAGE = byteArrayOf(-1, -40, -1, -32, 0, 16, 74, 70, 73, 70, 0, 1)
    }
}
