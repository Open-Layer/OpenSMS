package app.opensms.core.telephony

import android.app.Activity
import android.app.Application
import android.telephony.SmsManager
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.model.FailureReason
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MmsLimits
import app.opensms.core.model.OutgoingAttachment
import app.opensms.core.model.OutgoingMms
import app.opensms.core.telephony.MmsSamples.IMAGE
import app.opensms.core.telephony.MmsSamples.TEXT
import app.opensms.core.telephony.mms.pdu.PduHeaders
import app.opensms.core.telephony.mms.pdu.SendReq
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

/** Robolectric records what the app asks Android to send. Nothing reaches a carrier. */
@RunWith(RobolectricTestRunner::class)
class MmsSendTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val sends = CarrierMmsSends(application, MmsFiles(application))
    private val android = shadowOf(application.getSystemService(SmsManager::class.java))

    /** The provider of the files remembers the folders of the app, and each test has its own folders. */
    @Before
    fun forgetFolders() {
        val cache = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }
        (cache.get(null) as MutableMap<*, *>).clear()
    }

    @Test
    fun `Android gets the message as the standard says, with its text and its files`() =
        runTest {
            val photo = OutgoingAttachment("image/jpeg", "photo.jpg", IMAGE)
            val message = OutgoingMms(7, listOf(MessageAddress(LUIS)), TEXT, listOf(photo, photo))

            assertEquals(Handover.Accepted, sends.send(message))

            val asked = android.lastSentMultimediaMessageParams
            assertEquals("content://${application.packageName}.mms/mms/send-7", asked.contentUri.toString())
            // To the usual address of the carrier, and with an intent for the result.
            assertNull(asked.locationUrl)
            assertTrue(shadowOf(asked.sentIntent).isBroadcastIntent)
            val written = MmsFormat.read(File(application.cacheDir, "mms/send-7").readBytes()) as SendReq
            assertEquals(listOf(LUIS), written.to.map { it.string })
            // The carrier writes the number of the sender.
            assertEquals(PduHeaders.FROM_INSERT_ADDRESS_TOKEN_STR, written.from.string)
            assertEquals("application/vnd.wap.multipart.mixed", String(written.contentType))
            assertEquals(3, written.body.partsNum)
            assertEquals(TEXT, String(written.body.getPart(0).data))
            assertEquals(
                "image/jpeg" to "photo.jpg",
                written.body.getPart(1).run {
                    String(contentType) to
                        String(contentLocation)
                },
            )
            assertArrayEquals(IMAGE, written.body.getPart(2).data)
        }

    @Test
    fun `a message with only a file has no empty text`() =
        runTest {
            val message =
                OutgoingMms(
                    7,
                    listOf(MessageAddress(LUIS)),
                    text = null,
                    listOf(OutgoingAttachment("image/jpeg", "a.jpg", IMAGE)),
                )

            sends.send(message)

            val written = MmsFormat.read(File(application.cacheDir, "mms/send-7").readBytes()) as SendReq
            assertEquals(1, written.body.partsNum)
        }

    @Test
    fun `a message for nobody is not handed to Android`() =
        runTest {
            val handover = sends.send(OutgoingMms(7, emptyList(), TEXT, emptyList()))

            assertEquals(Handover.Rejected(FailureReason.INVALID_MESSAGE), handover)
            assertNull(android.lastSentMultimediaMessageParams)
        }

    @Test
    fun `without the limits of the carrier, the usual ones of Android apply`() {
        assertEquals(MmsLimits(maxBytes = 307_200, maxImageWidth = 640, maxImageHeight = 480), sends.limits(null))
    }

    @Test
    fun `only the kinds of files of an MMS are supported`() {
        listOf("image/jpeg", "IMAGE/PNG", "video/mp4", "audio/mpeg", "text/x-vcard").forEach {
            assertTrue(it, sends.supports(it))
        }
        listOf("application/pdf", "application/zip", "").forEach { assertFalse(it, sends.supports(it)) }
    }

    @Test
    fun `the result says whether the carrier accepted the message`() {
        assertNull(mmsFailure(Activity.RESULT_OK, MmsSamples.sendConfirmation()))
        // Some phones do not give the answer of the carrier.
        assertNull(mmsFailure(Activity.RESULT_OK, null))
        assertNull(mmsFailure(Activity.RESULT_OK, byteArrayOf(1, 2, 3)))
        // 0x81 instead of 0x80 in the answer: the carrier did not accept it.
        val accepted = MmsSamples.sendConfirmation()
        val status = accepted.indices.first { accepted[it] == 0x92.toByte() && accepted[it + 1] == 0x80.toByte() }
        val refused = accepted.copyOf().also { it[status + 1] = 0x81.toByte() }
        assertEquals(FailureReason.UNSPECIFIED, mmsFailure(Activity.RESULT_OK, refused))
        assertEquals(FailureReason.NO_SERVICE, mmsFailure(SmsManager.MMS_ERROR_NO_DATA_NETWORK, null))
        assertEquals(FailureReason.SIM_UNAVAILABLE, mmsFailure(SmsManager.MMS_ERROR_INVALID_SUBSCRIPTION_ID, null))
        assertEquals(FailureReason.UNSPECIFIED, mmsFailure(SmsManager.MMS_ERROR_HTTP_FAILURE, null))
    }

    private companion object {
        const val LUIS = "+15555550101"
    }
}
