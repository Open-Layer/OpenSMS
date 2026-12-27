package app.opensms.core.telephony

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.telephony.MmsSamples.ANA
import app.opensms.core.telephony.MmsSamples.IMAGE
import app.opensms.core.telephony.MmsSamples.LOCATION
import app.opensms.core.telephony.MmsSamples.LUIS
import app.opensms.core.telephony.MmsSamples.NEW_YEAR
import app.opensms.core.telephony.MmsSamples.TEXT
import app.opensms.core.telephony.MmsSamples.indexOfPart
import app.opensms.core.telephony.MmsSamples.notification
import app.opensms.core.telephony.MmsSamples.retrieved
import app.opensms.core.telephony.MmsSamples.sendConfirmation
import app.opensms.core.telephony.mms.pdu.AcknowledgeInd
import app.opensms.core.telephony.mms.pdu.CharacterSets
import app.opensms.core.telephony.mms.pdu.EncodedStringValue
import app.opensms.core.telephony.mms.pdu.NotificationInd
import app.opensms.core.telephony.mms.pdu.NotifyRespInd
import app.opensms.core.telephony.mms.pdu.PduBody
import app.opensms.core.telephony.mms.pdu.PduHeaders
import app.opensms.core.telephony.mms.pdu.PduParser
import app.opensms.core.telephony.mms.pdu.PduPart
import app.opensms.core.telephony.mms.pdu.RetrieveConf
import app.opensms.core.telephony.mms.pdu.SendConf
import app.opensms.core.telephony.mms.pdu.SendReq
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random

/**
 * The messages are written here byte by byte, as the carriers send them, with invented numbers and addresses. An
 * emulator cannot receive an MMS, so these tests are the only ones of the format until someone uses a real phone.
 */
@RunWith(RobolectricTestRunner::class)
class MmsFormatTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `it reads the notice of an MMS that waits in the carrier`() {
        val before = System.currentTimeMillis() / 1_000

        val notice = MmsFormat.read(notification()) as NotificationInd

        // The reader takes away the type of the address, which the carrier writes after the number.
        assertEquals(ANA, notice.from.string)
        assertEquals(LOCATION, String(notice.contentLocation))
        assertEquals("T17", String(notice.transactionId))
        assertEquals(3_000, notice.messageSize)
        assertEquals("personal", String(notice.messageClass))
        // The carrier says for how long it keeps the message, and the phone needs until when.
        assertTrue(notice.expiry in before + TWO_DAYS..before + TWO_DAYS + 60)
    }

    @Test
    fun `it reads a downloaded MMS with its text and its image`() {
        val message = MmsFormat.read(retrieved()) as RetrieveConf

        assertEquals(ANA, message.from.string)
        assertEquals(listOf(LUIS), message.to.map { it.string })
        assertEquals("Photo", message.subject.string)
        assertEquals(NEW_YEAR, message.date)
        assertEquals("application/vnd.wap.multipart.mixed", String(message.contentType))
        assertEquals(2, message.body.partsNum)
        val text = message.body.getPart(0)
        assertEquals("text/plain" to "text.txt", String(text.contentType) to String(text.contentLocation))
        assertEquals(CharacterSets.UTF_8, text.charset)
        assertEquals(TEXT, String(text.data))
        val image = message.body.getPart(1)
        assertEquals("image/jpeg" to "photo.jpg", String(image.contentType) to String(image.contentLocation))
        assertArrayEquals(IMAGE, image.data)
    }

    @Test
    fun `it reads the answer of the carrier to a message that was sent`() {
        val answer = MmsFormat.read(sendConfirmation()) as SendConf

        assertEquals(PduHeaders.RESPONSE_STATUS_OK, answer.responseStatus)
        assertEquals("T17", String(answer.transactionId))
        assertEquals("id-1@mmsc.example.com", String(answer.messageId))
    }

    @Test
    fun `a message to several people is the same after writing and reading it`() {
        val request =
            SendReq().apply {
                // The writer adds the type of the address, and the reader takes it away.
                addTo(EncodedStringValue(LUIS))
                addTo(EncodedStringValue(EVA))
                subject = EncodedStringValue("Fotos de hoy")
                date = NEW_YEAR
                body =
                    PduBody().apply {
                        addPart(part("text/plain", "text.txt", TEXT.toByteArray(), CharacterSets.UTF_8))
                        addPart(part("image/jpeg", "photo.jpg", IMAGE))
                    }
            }

        val read = MmsFormat.read(checkNotNull(MmsFormat.write(context, request))) as SendReq

        assertEquals(listOf(LUIS, EVA), read.to.map { it.string })
        // The carrier writes the number of the sender.
        assertEquals(PduHeaders.FROM_INSERT_ADDRESS_TOKEN_STR, read.from.string)
        assertEquals("Fotos de hoy", read.subject.string)
        assertEquals(NEW_YEAR, read.date)
        assertArrayEquals(request.transactionId, read.transactionId)
        assertEquals(TEXT, String(read.body.getPart(0).data))
        assertEquals("image/jpeg", String(read.body.getPart(1).contentType))
        assertArrayEquals(IMAGE, read.body.getPart(1).data)
    }

    @Test
    fun `it writes what the phone answers to the carrier after a download`() {
        val id = "T17".toByteArray()
        val received = NotifyRespInd(PduHeaders.CURRENT_MMS_VERSION, id, PduHeaders.STATUS_RETRIEVED)
        val acknowledged = AcknowledgeInd(PduHeaders.CURRENT_MMS_VERSION, id)

        val first = MmsFormat.read(checkNotNull(MmsFormat.write(context, received))) as NotifyRespInd
        val second = MmsFormat.read(checkNotNull(MmsFormat.write(context, acknowledged))) as AcknowledgeInd

        assertEquals(PduHeaders.STATUS_RETRIEVED to "T17", first.status to String(first.transactionId))
        assertEquals("T17", String(second.transactionId))
    }

    @Test
    fun `a message without what it needs is not written`() {
        val text = part("text/plain", "text.txt", TEXT.toByteArray(), CharacterSets.UTF_8)
        val nobody = SendReq().apply { body = PduBody().apply { addPart(text) } }
        val noName =
            SendReq().apply {
                addTo(EncodedStringValue(LUIS))
                body = PduBody().apply { addPart(PduPart().apply { contentType = "text/plain".toByteArray() }) }
            }
        val noType =
            SendReq().apply {
                addTo(EncodedStringValue(LUIS))
                body = PduBody().apply { addPart(PduPart().apply { contentLocation = "text.txt".toByteArray() }) }
            }

        assertNull(MmsFormat.write(context, nobody))
        assertNull(MmsFormat.write(context, noName))
        assertNull(MmsFormat.write(context, noType))
    }

    @Test
    fun `a message that is not complete is not valid`() {
        assertNull(MmsFormat.read(ByteArray(0)))
        // Only its type.
        assertNull(MmsFormat.read(byteArrayOf(0x8C.toByte(), 0x82.toByte())))
        // The notice does not say where the message is.
        val noLocation = notification().let { it.copyOf(it.size - LOCATION.length - 2) }
        assertNull(MmsFormat.read(noLocation))
        // It is not one of the types of MMS.
        assertNull(MmsFormat.read(notification().also { it[1] = 0x7F }))
        // A part says that it is longer than the whole message.
        val long = retrieved().also { it[it.indexOfPart() + 1] = 0x7F }
        assertNull(MmsFormat.read(long))
    }

    @Test
    fun `a part cannot reserve more memory than the message has`() {
        // 0x87 0xFF 0xFF 0xFF 0x7F is the largest length that the reader accepts: 2 GB.
        val start = retrieved().indexOfPart()
        val huge = retrieved().copyOf(start + 1) + byteArrayOf(0x87.toByte(), -1, -1, -1, 0x7F) + ByteArray(40) { 1 }

        assertNull(MmsFormat.read(huge))
    }

    @Test
    fun `whatever arrives, reading it never fails`() {
        val samples = listOf(notification(), retrieved(), sendConfirmation())
        // Cut at each byte, as when the download stops.
        samples.forEach { sample -> sample.indices.forEach { MmsFormat.read(sample.copyOf(it)) } }
        // With each byte changed, as when the network damages it.
        samples.forEach { sample ->
            sample.indices.forEach { index ->
                listOf(0x00, 0x1F, 0x7F, 0x80, 0xFF).forEach { value ->
                    MmsFormat.read(sample.copyOf().also { it[index] = value.toByte() })
                }
            }
        }
        // And without any sense. The seed is fixed, so that a failure can be repeated.
        val random = Random(SEED)
        repeat(RANDOM_MESSAGES) {
            val noise = random.nextBytes(random.nextInt(1, 300))
            // Most of them start as an MMS, so that the reader goes further.
            if (it % 2 == 0) noise[0] = 0x8C.toByte()
            MmsFormat.read(noise)
        }
    }

    @Test
    fun `the code of Android does not write the content of the messages to the log`() {
        listOf(PduParser::class.java, EncodedStringValue::class.java).forEach { type ->
            val field = type.getDeclaredField("LOCAL_LOGV").apply { isAccessible = true }
            assertFalse("${type.simpleName} would log values of the messages", field.getBoolean(null))
        }
    }

    private fun part(
        type: String,
        name: String,
        data: ByteArray,
        charset: Int? = null,
    ) = PduPart().apply {
        contentType = type.toByteArray()
        contentLocation = name.toByteArray()
        this.data = data
        if (charset != null) this.charset = charset
    }

    private companion object {
        const val EVA = "+15555550102"
        const val TWO_DAYS = 172_800L
        const val SEED = 2026
        const val RANDOM_MESSAGES = 20_000
    }
}
