package app.opensms.core.data

import android.app.Application
import android.content.ContentUris
import android.provider.Telephony.Mms
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.model.Attachment
import app.opensms.core.model.Conversation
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
    fun `while a message is downloaded, its notice is in no conversation`() =
        runTest {
            val id = checkNotNull(store.saveNotice(notice()))

            val notice = checkNotNull(store.notice(id))
            assertEquals(listOf(LOCATION, "T17", 2), notice.run { listOf(location, transactionId, subscriptionId) })
            assertEquals(emptyList<Conversation>(), repositories.messages.conversations().first())
        }

    @Test
    fun `a notice that arrives again does not start another download while the first one is going`() =
        runTest {
            store.saveNotice(notice())

            assertNull(store.saveNotice(notice()))

            // After a failure, the notice of the carrier is the moment to try again.
            val failed = checkNotNull(store.setFailed(checkNotNull(onlyNotice()), MmsDownload.FAILED, now))
            assertEquals(failed, store.saveNotice(notice()))
            assertEquals(1, messages().size)
        }

    @Test
    fun `a download that fails is in the conversation with its sender, and the user sees how it goes`() =
        runTest {
            val hidden = checkNotNull(store.saveNotice(notice()))

            val id = checkNotNull(store.setFailed(hidden, MmsDownload.FAILED, now))

            val conversation =
                repositories.messages
                    .conversations()
                    .first()
                    .single()
            assertEquals(listOf(ANA), conversation.recipients)
            assertEquals(conversation.id, repositories.messages.conversationOfMms(id))
            val message = messages().single()
            assertEquals(
                listOf(id, MmsDownload.FAILED, null, true),
                message.run {
                    listOf(this.id.value, download, text, incoming)
                },
            )
            assertNull(store.notice(hidden))
            assertEquals(LOCATION to 2, checkNotNull(store.notice(id)).run { location to subscriptionId })
            // The user tries again. Now the notice stays where it is.
            store.setDownloading(id, now)
            assertEquals(MmsDownload.DOWNLOADING, messages().single().download)
            assertEquals(id, store.setFailed(id, MmsDownload.EXPIRED, now))
            assertEquals(MmsDownload.EXPIRED, messages().single().download)
            // A download that started long ago is not going anymore: the app was stopped before the result.
            store.setDownloading(id, now - 3_600_000)
            assertEquals(MmsDownload.FAILED, messages().single().download)
            assertNull(store.setFailed(999, MmsDownload.FAILED, now))
        }

    @Test
    fun `the downloads that nobody finished can be found`() =
        runTest {
            val going = checkNotNull(store.saveNotice(notice()))
            val lost = checkNotNull(store.saveNotice(notice(location = "lost")))
            store.setDownloading(going, now)
            store.setDownloading(lost, now - 3_600_000)
            // The user already sees this one.
            store.setFailed(checkNotNull(store.saveNotice(notice(location = "seen"))), MmsDownload.FAILED, now)

            assertEquals(listOf(lost), store.abandoned(now))
        }

    @Test
    fun `a message of a group does not touch the conversation with the person who wrote it`() =
        runTest {
            store.saveDownloaded(checkNotNull(store.saveNotice(notice())), mms(), now - 60_000)
            val alone =
                repositories.messages
                    .conversations()
                    .first()
                    .single()
            repositories.messages.markRead(alone.id)
            val before = repositories.messages.conversation(alone.id).first()

            val noticeId = checkNotNull(store.saveNotice(notice(location = "b")))
            assertEquals(before, repositories.messages.conversation(alone.id).first())
            store.saveDownloaded(noticeId, groupMms("2", ANA, "Hi all"), now, own = listOf(ME))

            assertEquals(before, repositories.messages.conversation(alone.id).first())
            assertEquals(
                2,
                repositories.messages
                    .conversations()
                    .first()
                    .size,
            )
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
            assertEquals(emptyList<Conversation>(), repositories.messages.conversations().first())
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
    fun `a message of a group goes to the conversation of the group, and says who wrote it`() =
        runTest {
            val first = checkNotNull(store.saveNotice(notice()))
            store.saveDownloaded(first, groupMms("1", ANA, "Hi all"), now, own = listOf(ME))
            // The notice of the second one was in the conversation with Luis, which is empty again.
            val second = checkNotNull(store.saveNotice(notice(sender = LUIS, location = "b")))
            store.saveDownloaded(second, groupMms("2", LUIS, "Hi Ana"), now + 1_000, own = listOf(ME))

            val group =
                repositories.messages
                    .conversations()
                    .first()
                    .single()
            assertEquals(setOf(ANA, LUIS), group.recipients.toSet())
            assertEquals(setOf(ANA, LUIS), group.writable.toSet())
            assertNull(group.recipient)
            assertEquals(listOf(LUIS to "Hi Ana", ANA to "Hi all"), messages(group.id).map { it.sender to it.text })
            assertEquals(listOf(LUIS, ANA), repositories.messages.unseen(group.id, limit = 9).map { it.sender })
            // What the user writes to the same people is in the same conversation, and has no sender.
            store.addOutgoing(StoredOutgoing(listOf(LUIS, ANA), "Hi!", emptyList(), null), now + 2_000)
            assertEquals(listOf(null, LUIS, ANA), messages(group.id).map { it.sender })
            assertEquals(group.id, repositories.messages.conversationWith(listOf(ANA, LUIS)))
        }

    @Test
    fun `in a conversation with one person, the messages do not repeat who wrote them`() =
        runTest {
            store.saveDownloaded(checkNotNull(store.saveNotice(notice())), mms(), now)

            assertNull(messages().single().sender)
        }

    @Test
    fun `the list of conversations can show the text of the last MMS`() =
        runTest {
            val last = ConversationMms(application)
            store.saveDownloaded(
                checkNotNull(store.saveNotice(notice())),
                groupMms("1", ANA, "Hi all"),
                now,
                listOf(ME),
            )
            val group =
                repositories.messages
                    .conversations()
                    .first()
                    .single()

            assertNull(last[group])
            assertEquals(true, last.load(listOf(group)))
            assertEquals("Hi all", last[group]?.text)
            assertEquals(false, last.load(listOf(group)))

            store.addOutgoing(StoredOutgoing(group.recipients, "Bye", emptyList(), null), now + 5_000)
            val later =
                repositories.messages
                    .conversations()
                    .first()
                    .single()
            last.load(listOf(later))
            assertEquals("Bye", last[later]?.text)
            // With an SMS at the end, Android already gives its text.
            assertNull(last[later.copy(snippet = "an SMS")])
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

    private fun onlyNotice(): Long? =
        application.contentResolver
            .read(Mms.CONTENT_URI, arrayOf(Mms._ID), null, null)
            .use { cursor -> cursor.rows { getLong(0) }.singleOrNull() }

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

    private fun notice(
        expiresAt: Long = now + 172_800_000,
        sender: MessageAddress = ANA,
        location: String = LOCATION,
    ) = MmsNotice(sender, location, "T17", expiresAt = expiresAt, receivedAt = now, subscriptionId = 2)

    /** From one of the two people of the group to the other one and the user. */
    private fun groupMms(
        id: String,
        sender: MessageAddress,
        text: String,
    ) = IncomingMms(
        sender = sender,
        recipients = listOf(ME, if (sender == ANA) LUIS else ANA),
        subject = null,
        sentAt = now,
        messageId = id,
        parts = listOf(MmsPart("text/plain", null, text = text)),
    )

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
        val LUIS = MessageAddress("+15555550101")
        val ME = MessageAddress("+15555550199")
        const val LOCATION = "http://mmsc.example.com/mms?id=AB12"
        const val TEXT = "Hola, ¿cómo estás? 😀"
        val IMAGE = byteArrayOf(-1, -40, -1, -32, 0, 16, 74, 70, 73, 70, 0, 1)
    }
}
