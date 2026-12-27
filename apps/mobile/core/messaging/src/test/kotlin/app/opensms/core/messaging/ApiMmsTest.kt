package app.opensms.core.messaging

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.data.ApiMessage
import app.opensms.core.data.FakeMessageStore
import app.opensms.core.data.MessageFilter
import app.opensms.core.data.Operation
import app.opensms.core.model.FailureReason
import app.opensms.core.model.MessageId
import app.opensms.core.model.MessageStatus
import app.opensms.core.model.MmsLimits
import app.opensms.core.model.OutgoingAttachment
import app.opensms.core.model.SimStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** The carrier is simulated: no test sends a real MMS. The pictures need a real phone or an emulator. */
@RunWith(RobolectricTestRunner::class)
class ApiMmsTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()

    // The message store compares its dates with the clock of the phone.
    private var now = Instant.now()
    private val clock =
        object : Clock() {
            override fun instant() = now

            override fun getZone(): ZoneId = ZoneOffset.UTC

            override fun withZone(zone: ZoneId) = this
        }
    private val messaging = FakeMessaging(application, clock = clock)
    private val api = messaging.api
    private val song = OutgoingAttachment("audio/mpeg", "My song (1).mp3", ByteArray(10_000) { 1 })
    private val contact = OutgoingAttachment("text/x-vcard", "ana.vcf", "BEGIN:VCARD".toByteArray())

    @Before
    fun prepare() {
        FakeMessageStore.register()
        messaging.queue.apiOpen = true
    }

    @Test
    fun `each person receives their own message with the files, and the phone deletes its copy of them`() =
        runTest {
            val operation = accept(listOf(song, contact), to = listOf(ANA, LUIS))
            assertEquals(1, waitingFiles())
            val (first) = messages(operation)
            assertEquals(1 to null, first.record.segments to first.record.mmsId)
            assertArrayEquals(song.data, messaging.files.ofApi(first.record.id, 1)?.data)

            pass(Duration.ofMinutes(1))

            assertEquals(0, messaging.sent.size)
            assertEquals(
                listOf(listOf(ANA), listOf(LUIS)),
                messaging.sentMms.map {
                    it.recipients.map { to ->
                        to.value
                    }
                },
            )
            messaging.sentMms.forEach { sent ->
                assertEquals("Listen", sent.text)
                assertEquals(listOf("Mysong1.mp3", "ana.vcf"), sent.attachments.map { it.name })
                assertArrayEquals(song.data, sent.attachments.first().data)
            }
            assertEquals(0, waitingFiles())
            // Now they are in the message store.
            assertArrayEquals(contact.data, messaging.files.ofApi(first.record.id, 2)?.data)
            assertNull(messaging.files.ofApi(first.record.id, 3))

            messaging.sentMms.forEach { messaging.mmsHandler.onSent(it.id, failure = null) }

            val sent = messages(operation)
            assertEquals(listOf(MessageStatus.SENT, MessageStatus.SENT), sent.map { it.record.status })
            assertEquals(
                listOf("audio/mpeg" to 10_000L, "text/x-vcard" to 11L),
                sent.first().attachments.map {
                    it.type to
                        it.size
                },
            )
            assertEquals(MessageStatus.SENT, onPhone(sent.first()))
        }

    @Test
    fun `it tries again only if the message did not leave the phone`() =
        runTest {
            val operation = accept(listOf(song))
            pass(Duration.ZERO)

            messaging.mmsHandler.onSent(messaging.sentMms.single().id, FailureReason.NO_SERVICE)

            val waiting = messages(operation).single()
            assertEquals(MessageStatus.QUEUED to FailureReason.NO_SERVICE, waiting.record.run { status to failure })
            // The user does not see a failure that is not one yet.
            assertEquals(MessageStatus.SUBMITTED, onPhone(waiting))
            pass(Duration.ofMinutes(5))
            assertEquals(2, messaging.sentMms.size)
            assertEquals(
                1,
                messaging.sentMms
                    .map { it.id }
                    .toSet()
                    .size,
            )
            assertArrayEquals(
                song.data,
                messaging.sentMms
                    .last()
                    .attachments
                    .single()
                    .data,
            )

            messaging.mmsHandler.onSent(messaging.sentMms.last().id, FailureReason.UNSPECIFIED)
            pass(Duration.ofDays(1))

            assertEquals(2, messaging.sentMms.size)
            assertEquals(MessageStatus.FAILED, onPhone(messages(operation).single()))
            // Only because the client asks for it.
            assertEquals(ChangeResult.DONE, api.retry(waiting.record.id))
            pass(Duration.ZERO)
            assertEquals(3, messaging.sentMms.size)
        }

    @Test
    fun `without a result the status is unknown, later than with an SMS, and it is not sent again`() =
        runTest {
            now -= Duration.ofMinutes(10)
            val operation = accept(listOf(song))
            pass(Duration.ZERO)

            pass(Duration.ofMinutes(9))
            assertEquals(MessageStatus.SUBMITTED, messages(operation).single().record.status)
            pass(Duration.ofMinutes(1))
            assertEquals(MessageStatus.UNKNOWN, messages(operation).single().record.status)
            assertEquals(MessageStatus.UNKNOWN, onPhone(messages(operation).single()))
            assertEquals(ChangeResult.NOT_POSSIBLE, api.retry(messages(operation).single().record.id))

            messaging.mmsHandler.onSent(messaging.sentMms.single().id, failure = null)

            assertEquals(MessageStatus.SENT, messages(operation).single().record.status)
            assertEquals(1, messaging.sentMms.size)
        }

    @Test
    fun `the files survive a restart, and the ones of a canceled request are deleted`() =
        runTest {
            val later = now + Duration.ofHours(1)
            accept(listOf(song), scheduledAt = later)
            val canceled = accept(listOf(contact), scheduledAt = later)
            assertEquals(2, waitingFiles())

            assertEquals(ChangeResult.DONE, api.cancelOperation(canceled.record.id))
            assertEquals(1, waitingFiles())
            val restarted = messaging.newQueue().apply { apiOpen = true }
            now = later
            restarted.step()

            assertArrayEquals(
                song.data,
                messaging.sentMms
                    .single()
                    .attachments
                    .single()
                    .data,
            )
            assertEquals(0, waitingFiles())
        }

    @Test
    fun `a message that the user deletes on the phone is forgotten and not sent again`() =
        runTest {
            val operation = accept(listOf(song))
            pass(Duration.ZERO)
            messaging.mmsHandler.onSent(messaging.sentMms.single().id, FailureReason.NO_SERVICE)

            messaging.repositories.messages.delete(MessageId(MessageId.Type.MMS, messaging.sentMms.single().id))
            pass(Duration.ofDays(1))

            val forgotten = messages(operation).single()
            assertEquals(
                listOf(MessageStatus.CANCELED, null, null),
                forgotten.record.run { listOf(status, number, mmsId) },
            )
            assertEquals(null to 0, forgotten.text to forgotten.attachments.size)
            assertNull(messaging.files.ofApi(forgotten.record.id, 1))
            assertEquals(1, messaging.sentMms.size)
        }

    @Test
    fun `if the user sends it again on the phone, the API does not send it too`() =
        runTest {
            val operation = accept(listOf(song))
            pass(Duration.ZERO)
            val id = messaging.sentMms.single().id
            messaging.mmsHandler.onSent(id, FailureReason.NO_SERVICE)

            assertTrue(messaging.sender.sendAgain(MessageId(MessageId.Type.MMS, id), sim = null))
            pass(Duration.ofDays(1))

            assertEquals(2, messaging.sentMms.size)
            assertEquals(MessageStatus.CANCELED, messages(operation).single().record.status)
            // The result is of the message of the user.
            messaging.mmsHandler.onSent(id, failure = null)
            val stored =
                messaging.repositories.messages
                    .messages(conversationId = 1, limit = 9)
                    .first()
            assertEquals(listOf(MessageStatus.SENT), stored.map { it.status })
        }

    @Test
    fun `the files that cannot go are rejected before anything is stored`() =
        runTest {
            val pdf = OutgoingAttachment("application/pdf", "a.pdf", byteArrayOf(1))
            assertEquals(SendResult.Rejected.FILE_NOT_SUPPORTED, api.send(request(listOf(song, pdf))))
            assertEquals(
                SendResult.Rejected.FILE_NOT_SUPPORTED,
                api.send(request(listOf(OutgoingAttachment("", "a", byteArrayOf(1))))),
            )
            // The carrier accepts it, but not with what the text and the format need.
            messaging.mmsLimits = MmsLimits(maxBytes = 20_000)
            assertEquals(SendResult.Rejected.FILES_TOO_LARGE, api.send(request(listOf(song))))
            messaging.mmsLimits = MmsLimits(maxBytes = 30_000)
            assertEquals(SendResult.Rejected.FILES_TOO_LARGE, api.send(request(listOf(song, song))))
            accept(listOf(song))

            pass(Duration.ZERO)
            assertEquals(1, messaging.sentMms.size)
            assertEquals(0, waitingFiles())
        }

    @Test
    fun `the same key covers the content of the files`() =
        runTest {
            val first = accept(listOf(song), key = "a")

            val repeated = api.send(request(listOf(song), key = "a")) as SendResult.Accepted
            assertEquals(true to first.record.id, repeated.repeated to repeated.operation.record.id)
            val changed = song.data.copyOf().also { it[5_000] = 2 }
            listOf(
                listOf(OutgoingAttachment(song.type, song.name, changed)),
                listOf(OutgoingAttachment("audio/amr", song.name, song.data)),
                listOf(song, contact),
                emptyList(),
            ).forEach { assertEquals(SendResult.Rejected.KEY_REUSED, api.send(request(it, key = "a"))) }
        }

    @Test
    fun `an MMS that never left the queue cannot be retried without its files`() =
        runTest {
            val operation = accept(listOf(song))
            messaging.loseRole()
            messaging.queue.process()
            messaging.holdRole()

            val lost = messages(operation).single().record
            assertEquals(MessageStatus.FAILED to FailureReason.ROLE_LOST, lost.status to lost.failure)
            assertEquals(0, waitingFiles())
            assertEquals(ChangeResult.NOT_POSSIBLE, api.retry(lost.id))
        }

    @Test
    fun `a carrier without MMS does not stop the SIM for the SMS`() =
        runTest {
            repeat(5) {
                accept(listOf(song))
                pass(Duration.ZERO)
                messaging.mmsHandler.onSent(messaging.sentMms.last().id, FailureReason.UNSPECIFIED)
            }

            assertFalse(messaging.pool.all().any { it.status == SimStatus.PAUSED })
        }

    /** Does the same as the service of the API, without waiting. */
    private suspend fun pass(time: Duration) {
        val end = now + time
        while (true) {
            val next = messaging.queue.step()?.let(now::plusMillis)
            if (next == null || next > end) break
            now = next
        }
        now = end
        messaging.queue.step()
    }

    private suspend fun accept(
        files: List<OutgoingAttachment>,
        to: List<String> = listOf(ANA),
        key: String? = null,
        scheduledAt: Instant? = null,
    ): Operation = (api.send(request(files, to, key, scheduledAt)) as SendResult.Accepted).operation

    private fun request(
        files: List<OutgoingAttachment>,
        to: List<String> = listOf(ANA),
        key: String? = null,
        scheduledAt: Instant? = null,
    ) = SendRequest(
        recipients = to,
        text = "Listen",
        options = SendOptions(scheduledAt = scheduledAt?.toEpochMilli()),
        client = ApiClient("192.168.1.20", "key_1"),
        key = key,
        attachments = files,
    )

    private suspend fun messages(operation: Operation): List<ApiMessage> =
        messaging.repositories.operations.messages(
            MessageFilter(operationId = operation.record.id),
            after = null,
            limit = 100,
        )

    /** What the conversation of the user shows. */
    private suspend fun onPhone(message: ApiMessage): MessageStatus? =
        messaging.repositories.mmsHistory
            .find(checkNotNull(message.record.mmsId))
            ?.message
            ?.status

    private fun waitingFiles(): Int = File(application.noBackupFilesDir, "mms").list().orEmpty().size

    private companion object {
        const val ANA = "+15555550101"
        const val LUIS = "+15555550102"
    }
}
