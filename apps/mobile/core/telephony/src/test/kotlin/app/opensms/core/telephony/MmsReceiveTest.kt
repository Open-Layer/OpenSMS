package app.opensms.core.telephony

import android.app.Application
import android.content.Intent
import android.provider.Telephony.Sms.Intents
import android.telephony.SmsManager
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.telephony.MmsSamples.ANA
import app.opensms.core.telephony.MmsSamples.IMAGE
import app.opensms.core.telephony.MmsSamples.LOCATION
import app.opensms.core.telephony.MmsSamples.LUIS
import app.opensms.core.telephony.MmsSamples.NEW_YEAR
import app.opensms.core.telephony.MmsSamples.TEXT
import app.opensms.core.telephony.mms.pdu.NotifyRespInd
import app.opensms.core.telephony.mms.pdu.PduHeaders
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
import org.robolectric.Shadows.shadowOf
import java.io.File

/** Robolectric records what the app asks Android to download and to send. Nothing reaches a carrier. */
@RunWith(RobolectricTestRunner::class)
class MmsReceiveTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val files = MmsFiles(application)
    private val downloads = CarrierMmsDownloads(application, files)
    private val android = shadowOf(application.getSystemService(SmsManager::class.java))
    private val request = MmsRequest(noticeId = 7, LOCATION, transactionId = "T17", subscriptionId = null)

    /**
     * The provider of the files remembers the folders of the app, and each test has its own folders. An app has the
     * same ones while it runs.
     */
    @Before
    fun forgetFolders() {
        val cache = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }
        (cache.get(null) as MutableMap<*, *>).clear()
    }

    @Test
    fun `the notice of the carrier says who sent the message and where it is`() {
        val intent = Intent(Intents.WAP_PUSH_DELIVER_ACTION).putExtra("data", MmsSamples.notification())

        val notice = checkNotNull(intent.putExtra("subscription", 2).toMmsNotice(receivedAt = 9))

        assertEquals(ANA, notice.sender?.value)
        assertEquals(
            listOf(LOCATION, "T17", 2, 9L),
            notice.run { listOf(location, transactionId, subscriptionId, receivedAt) },
        )
        assertTrue(notice.expiresAt > System.currentTimeMillis())
    }

    @Test
    fun `what is not a notice of a new MMS is ignored`() {
        val push = Intent(Intents.WAP_PUSH_DELIVER_ACTION)

        assertNull(push.toMmsNotice(9))
        assertNull(Intent(push).putExtra("data", ByteArray(0)).toMmsNotice(9))
        assertNull(Intent(push).putExtra("data", byteArrayOf(1, 2, 3)).toMmsNotice(9))
        // A message is not a notice, and neither is the answer to a message that was sent.
        assertNull(Intent(push).putExtra("data", MmsSamples.retrieved()).toMmsNotice(9))
        assertNull(Intent(push).putExtra("data", MmsSamples.sendConfirmation()).toMmsNotice(9))
        // Without the address of the message, there is nothing to download.
        val noLocation = MmsSamples.notification().let { it.copyOf(it.size - LOCATION.length - 2) }
        assertNull(Intent(push).putExtra("data", noLocation).toMmsNotice(9))
    }

    @Test
    fun `the downloaded file becomes a message with its text and its files`() {
        val file = File(application.cacheDir, "sample").apply { writeBytes(MmsSamples.retrieved()) }

        val mms = checkNotNull(file.readMms(receivedAt = 9))

        assertEquals(ANA, mms.sender?.value)
        assertEquals(listOf(LUIS), mms.recipients.map { it.value })
        assertEquals("Photo" to NEW_YEAR * 1_000, mms.subject to mms.sentAt)
        val (text, image) = mms.parts
        assertEquals(listOf("text/plain", "text.txt", TEXT, null), text.run { listOf(type, name, this.text, data) })
        assertEquals(listOf("image/jpeg", "photo.jpg", null), image.run { listOf(type, name, this.text) })
        assertArrayEquals(IMAGE, image.data)
    }

    @Test
    fun `a file that is not a complete message is not one`() {
        val file = File(application.cacheDir, "sample")

        assertNull(file.readMms(9))
        file.writeBytes(ByteArray(0))
        assertNull(file.readMms(9))
        file.writeBytes(MmsSamples.retrieved().copyOf(40))
        assertNull(file.readMms(9))
        file.writeBytes(MmsSamples.notification())
        assertNull(file.readMms(9))
    }

    @Test
    fun `the phone asks Android for the message, in a file that only Android can write`() =
        runTest {
            assertTrue(downloads.start(request))

            val asked = android.lastDownloadedMultimediaMessageParams
            assertEquals(LOCATION, asked.locationUrl)
            assertEquals("content://${application.packageName}.mms/mms/download-7", asked.contentUri.toString())
            assertEquals(files.uri(files.downloaded(7)), asked.contentUri)
            assertTrue(files.downloaded(7).exists())
        }

    @Test
    fun `after a download, the phone tells the carrier that it has the message`() =
        runTest {
            downloads.confirm(request)

            val sent = android.lastSentMultimediaMessageParams
            val answer = MmsFormat.read(File(application.cacheDir, "mms/answer-7").readBytes()) as NotifyRespInd
            assertEquals("T17" to PduHeaders.STATUS_RETRIEVED, String(answer.transactionId) to answer.status)
            assertEquals("content://${application.packageName}.mms/mms/answer-7", sent.contentUri.toString())
            // To the usual address of the carrier, unless the carrier asks for the one of the message.
            assertNull(sent.locationUrl)
            // Nobody waits for the result.
            assertNull(sent.sentIntent)
        }

    @Test
    fun `without what the carrier uses to recognize the answer, there is no answer`() =
        runTest {
            downloads.confirm(MmsRequest(noticeId = 7, LOCATION, transactionId = "", subscriptionId = null))

            assertNull(android.lastSentMultimediaMessageParams)
            assertFalse(File(application.cacheDir, "mms/answer-7").exists())
        }
}
