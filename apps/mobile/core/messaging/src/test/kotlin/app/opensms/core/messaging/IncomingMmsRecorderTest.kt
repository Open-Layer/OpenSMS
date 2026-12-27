package app.opensms.core.messaging

import android.Manifest
import android.app.Application
import android.telephony.SubscriptionManager
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.data.FakeMessageStore
import app.opensms.core.data.InMemoryRepositories
import app.opensms.core.data.MmsStore
import app.opensms.core.model.IncomingMms
import app.opensms.core.model.Message
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageId
import app.opensms.core.model.MmsDownload
import app.opensms.core.model.MmsNotice
import app.opensms.core.model.MmsPart
import app.opensms.core.telephony.SimCards
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSubscriptionManager.SubscriptionInfoBuilder
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** The carrier is simulated, and the messages and the numbers are invented. */
@RunWith(RobolectricTestRunner::class)
class IncomingMmsRecorderTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val provider = FakeMessageStore.register()
    private val repositories = InMemoryRepositories(application)
    private val downloads = RecordingDownloads()
    private val announced = mutableListOf<Long>()
    private val now = System.currentTimeMillis()
    private val listener =
        object : IncomingMessageListener {
            override suspend fun onStored(smsId: Long) = error("It is not an SMS")

            override suspend fun onMmsStored(mmsId: Long) {
                announced += mmsId
            }
        }
    private val broken =
        object : IncomingMessageListener {
            override suspend fun onStored(smsId: Long) = Unit

            override suspend fun onMmsStored(mmsId: Long) = error("no notifications")
        }
    private val recorder =
        IncomingMmsRecorder(
            MmsStore(application),
            downloads,
            linkedSetOf(broken, listener),
            SimCards(application),
            Clock.fixed(Instant.ofEpochMilli(now), ZoneOffset.UTC),
        )

    @Test
    fun `a notice starts the download, and the message replaces it`() =
        runTest {
            recorder.onNotice(notice())

            val request = downloads.started.single()
            assertEquals(listOf(LOCATION, "T17", 2), request.run { listOf(location, transactionId, subscriptionId) })
            // Nobody is told about a message that is not here yet, and no conversation has it.
            assertNull(
                repositories.messages
                    .conversations()
                    .first()
                    .firstOrNull(),
            )
            assertEquals(emptyList<Long>(), announced)

            recorder.onDownloaded(request.noticeId, mms())

            val message = messages().single()
            assertEquals("Hola" to null, message.text to message.download)
            assertEquals(listOf("image/jpeg"), message.attachments.map { it.type })
            // The carrier knows that the phone has it, and the user too, although one of the listeners fails.
            assertEquals(listOf(request.noticeId), downloads.confirmed.map { it.noticeId })
            assertEquals(listOf(message.id.value), announced)
        }

    @Test
    fun `the user finds out when a download fails, and can try again`() =
        runTest {
            recorder.onNotice(notice())
            val noticeId = downloads.started.single().noticeId

            recorder.onDownloadFailed(noticeId, again = true)

            val failed = messages().single()
            assertEquals(MmsDownload.FAILED, failed.download)
            assertEquals(listOf(failed.id.value), announced)
            assertTrue(MmsDownloader(recorder).tryAgain(failed.id))
            assertEquals(2, downloads.started.size)
            assertEquals(MmsDownload.DOWNLOADING, messages().single().download)
            assertEquals(emptyList<Long>(), downloads.confirmed.map { it.noticeId })
        }

    @Test
    fun `a message that the carrier does not have anymore is not asked for again`() =
        runTest {
            recorder.onNotice(notice())
            val noticeId = downloads.started.single().noticeId

            recorder.onDownloadFailed(noticeId, again = false)

            assertEquals(MmsDownload.EXPIRED, messages().single().download)
        }

    @Test
    fun `a notice that is too old is stored, but not downloaded`() =
        runTest {
            recorder.onNotice(notice(expiresAt = now - 1_000))

            assertEquals(emptyList<Long>(), downloads.started.map { it.noticeId })
            assertEquals(MmsDownload.EXPIRED, messages().single().download)
            assertEquals(1, announced.size)
        }

    @Test
    fun `if Android refuses the download, the user can try again later`() =
        runTest {
            downloads.accepts = false

            recorder.onNotice(notice())

            val message = messages().single()
            assertEquals(MmsDownload.FAILED, message.download)
            assertEquals(listOf(message.id.value), announced)
            assertFalse(MmsDownloader(recorder).tryAgain(message.id))
            // An SMS is not something to download.
            assertFalse(MmsDownloader(recorder).tryAgain(MessageId(MessageId.Type.SMS, message.id.value)))
        }

    @Test
    fun `a notice that the carrier repeats does not start a second download`() =
        runTest {
            recorder.onNotice(notice())
            recorder.onNotice(notice())

            assertEquals(1, downloads.started.size)
        }

    @Test
    fun `a download that a restart interrupted starts again`() =
        runTest {
            recorder.onNotice(notice())
            val noticeId = downloads.started.single().noticeId
            MmsDownloader(recorder).resume()
            assertEquals(1, downloads.started.size)

            MmsStore(application).setDownloading(noticeId, now - 3_600_000)
            MmsDownloader(recorder).resume()

            assertEquals(listOf(noticeId, noticeId), downloads.started.map { it.noticeId })
            // If the carrier does not have it anymore, the user finds out.
            recorder.onDownloadFailed(noticeId, again = false)
            assertEquals(MmsDownload.EXPIRED, messages().single().download)
        }

    @Test
    fun `a message that arrives twice is stored once, and the carrier is told both times`() =
        runTest {
            recorder.onNotice(notice())
            recorder.onDownloaded(downloads.started.single().noticeId, mms())
            recorder.onNotice(notice())
            recorder.onDownloaded(downloads.started.last().noticeId, mms())

            assertEquals(1, messages().size)
            assertEquals(2, downloads.confirmed.size)
            assertEquals(1, announced.size)
        }

    @Test
    fun `if the message cannot be stored, the carrier is not told and the phone asks for it again later`() =
        runTest {
            recorder.onNotice(notice())
            val noticeId = downloads.started.single().noticeId
            provider.failInserts = true

            recorder.onDownloaded(noticeId, mms())

            // The store is full, so there is nothing that the user could see either.
            assertEquals(emptyList<Long>(), downloads.confirmed.map { it.noticeId })
            assertEquals(emptyList<Long>(), announced)
            provider.failInserts = false
            MmsDownloader(recorder).resume()
            assertEquals(listOf(noticeId, noticeId), downloads.started.map { it.noticeId })
            recorder.onDownloaded(noticeId, mms())
            assertEquals("Hola", messages().single().text)
            assertEquals(1, downloads.confirmed.size)
        }

    @Test
    fun `nothing fails if the store does not work when a notice arrives`() =
        runTest {
            provider.failInserts = true

            recorder.onNotice(notice())

            assertEquals(emptyList<Long>(), downloads.started.map { it.noticeId })
            assertNull(
                repositories.messages
                    .conversations()
                    .first()
                    .firstOrNull(),
            )
        }

    @Test
    fun `a message for several people is of a group, without the number of the SIM`() =
        runTest {
            shadowOf(application).grantPermissions(Manifest.permission.READ_PHONE_STATE)
            val sim =
                SubscriptionInfoBuilder
                    .newBuilder()
                    .setId(2)
                    .setSimSlotIndex(0)
                    .setNumber("5555550199")
            shadowOf(application.getSystemService(SubscriptionManager::class.java))
                .setActiveSubscriptionInfos(sim.buildSubscriptionInfo())
            recorder.onNotice(notice())
            val luis = MessageAddress("+15555550101")

            recorder.onDownloaded(
                downloads.started.single().noticeId,
                mms(recipients = listOf(MessageAddress("+15555550199"), luis)),
            )

            val conversation =
                repositories.messages
                    .conversations()
                    .first()
                    .single()
            assertEquals(setOf(ANA, luis), conversation.recipients.toSet())
            assertEquals(listOf(ANA), messages().map { it.sender })
        }

    private suspend fun messages(): List<Message> {
        val conversation =
            repositories.messages
                .conversations()
                .first()
                .single()
        return repositories.messages.messages(conversation.id, limit = 10).first()
    }

    private fun notice(expiresAt: Long = now + 172_800_000) =
        MmsNotice(ANA, LOCATION, "T17", expiresAt = expiresAt, receivedAt = now, subscriptionId = 2)

    private fun mms(recipients: List<MessageAddress> = emptyList()) =
        IncomingMms(
            sender = ANA,
            recipients = recipients,
            subject = null,
            sentAt = now,
            messageId = "id-1@mmsc.example.com",
            parts =
                listOf(
                    MmsPart("text/plain", "text.txt", text = "Hola"),
                    MmsPart("image/jpeg", "a.jpg", data = byteArrayOf(1)),
                ),
        )

    private companion object {
        val ANA = MessageAddress("+15555550100")
        const val LOCATION = "http://mmsc.example.com/mms?id=AB12"
    }
}
