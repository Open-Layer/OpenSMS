package app.opensms.core.messaging

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.data.FakeMessageStore
import app.opensms.core.model.FailureReason
import app.opensms.core.model.Message
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageStatus
import app.opensms.core.model.OutgoingAttachment
import app.opensms.core.telephony.Handover
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The carrier is simulated: no test sends a real MMS. */
@RunWith(RobolectricTestRunner::class)
class MmsOutboxTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val provider = FakeMessageStore.register()
    private val messaging = FakeMessaging(application)
    private val photo = OutgoingAttachment("image/jpeg", "photo.jpg", byteArrayOf(1, 2, 3))

    @Test
    fun `a message with a file is stored, handed to Android once, and sent`() =
        runTest {
            assertTrue(messaging.mms.send(listOf(ANA), "Look", listOf(photo), sim = null))

            val handed = messaging.mmsSends.sent.single()
            assertEquals(listOf(listOf(ANA), "Look"), handed.run { listOf(recipients, text) })
            assertArrayEquals(photo.data, handed.attachments.single().data)
            val sending = messages().single()
            assertEquals(
                listOf(handed.id, MessageStatus.SUBMITTED, "Look"),
                sending.run { listOf(id.value, status, text) },
            )

            messaging.mmsHandler.onSent(handed.id, failure = null)

            assertEquals(MessageStatus.SENT, messages().single().status)
            assertEquals(1, messaging.mmsSends.sent.size)
        }

    @Test
    fun `a message that the carrier refuses is failed, and only the user can send it again`() =
        runTest {
            messaging.mms.send(listOf(ANA), "Look", listOf(photo), sim = null)
            val id = messages().single().id

            messaging.mmsHandler.onSent(id.value, FailureReason.NO_SERVICE)

            assertEquals(MessageStatus.FAILED, messages().single().status)
            assertEquals(1, messaging.mmsSends.sent.size)
            assertTrue(messaging.sender.sendAgain(id, sim = null))
            // The same message of the store, with the content of its files.
            val again = messaging.mmsSends.sent.last()
            assertEquals(id.value to "Look", again.id to again.text)
            assertArrayEquals(photo.data, again.attachments.single().data)
            assertEquals(listOf(MessageStatus.SUBMITTED), messages().map { it.status })
        }

    @Test
    fun `if Android does not take the message, it is failed immediately`() =
        runTest {
            messaging.mmsSends.handover = Handover.Rejected(FailureReason.NOT_ALLOWED)

            assertTrue(messaging.mms.send(listOf(ANA), "Look", listOf(photo), sim = null))

            assertEquals(MessageStatus.FAILED, messages().single().status)
        }

    @Test
    fun `nothing is stored or sent without the messaging role, without content, or if the store fails`() =
        runTest {
            assertFalse(messaging.mms.send(listOf(ANA), " ", emptyList(), sim = null))
            messaging.loseRole()
            assertFalse(messaging.mms.send(listOf(ANA), "Look", listOf(photo), sim = null))
            messaging.holdRole()
            provider.failInserts = true
            assertFalse(messaging.mms.send(listOf(ANA), "Look", listOf(photo), sim = null))

            assertEquals(0, messaging.mmsSends.sent.size)
            assertEquals(
                0,
                messaging.repositories.messages
                    .conversations()
                    .first()
                    .size,
            )
        }

    @Test
    fun `a message of only files has no text`() =
        runTest {
            messaging.mms.send(listOf(ANA), "", listOf(photo), sim = null)

            assertEquals(
                null,
                messaging.mmsSends.sent
                    .single()
                    .text,
            )
        }

    private suspend fun messages(): List<Message> {
        val conversation =
            messaging.repositories.messages
                .conversations()
                .first()
                .single()
        return messaging.repositories.messages
            .messages(conversation.id, limit = 10)
            .first()
    }

    private companion object {
        val ANA = MessageAddress("+15555550100")
    }
}
