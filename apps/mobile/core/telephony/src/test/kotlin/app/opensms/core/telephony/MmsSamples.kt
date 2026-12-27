package app.opensms.core.telephony

import java.io.ByteArrayOutputStream

/**
 * Messages written byte by byte, as the carriers send them, with invented numbers and addresses. An emulator cannot
 * receive an MMS, so they are the only messages of the tests.
 */
internal object MmsSamples {
    const val ANA = "+15555550100"
    const val LUIS = "+15555550101"
    const val LOCATION = "http://mmsc.example.com/mms?id=AB12"
    const val TEXT = "Hola, ¿cómo estás? 😀"
    const val NEW_YEAR = 1_704_067_200L
    val IMAGE = byteArrayOf(-1, -40, -1, -32, 0, 16, 74, 70, 73, 70, 0, 1)

    /** What the carriers write after a phone number. */
    private const val PLMN = "/TYPE=PLMN"

    /** M-Notification.ind: the carrier has a message for this phone. */
    fun notification(): ByteArray =
        Bytes()
            .octets(0x8C, 0x82) // X-Mms-Message-Type: m-notification-ind
            .octets(0x98)
            .text("T17") // X-Mms-Transaction-Id
            .octets(0x8D, 0x92) // X-Mms-MMS-Version: 1.2
            .octets(0x89, ANA.length + PLMN.length + 2, 0x80)
            .text(ANA + PLMN) // From: the length, "the address is here", and the address with its type
            .octets(0x8A, 0x80) // X-Mms-Message-Class: personal
            .octets(0x8E, 0x02, 0x0B, 0xB8) // X-Mms-Message-Size: 3000 bytes
            .octets(0x88, 0x05, 0x81, 0x03, 0x02, 0xA3, 0x00) // X-Mms-Expiry: 172800 seconds from now
            .octets(0x83)
            .text(LOCATION) // X-Mms-Content-Location
            .build()

    /** M-Retrieve.conf: the message that the phone downloads. */
    fun retrieved(): ByteArray {
        val text = TEXT.toByteArray()
        return Bytes()
            .octets(0x8C, 0x84) // X-Mms-Message-Type: m-retrieve-conf
            .octets(0x98)
            .text("R42") // X-Mms-Transaction-Id
            .octets(0x8D, 0x92) // X-Mms-MMS-Version: 1.2
            .octets(0x85, 0x04, 0x65, 0x92, 0x00, 0x80) // Date: 2024-01-01T00:00:00Z
            .octets(0x89, ANA.length + PLMN.length + 2, 0x80)
            .text(ANA + PLMN) // From
            .octets(0x97)
            .text(LUIS + PLMN) // To
            .octets(0x96)
            .text("Photo") // Subject
            .octets(0x84, 0xA3) // Content-Type: application/vnd.wap.multipart.mixed. The parts come after it.
            .octets(0x02) // Two parts
            .octets(0x0E, text.size) // The lengths of the headers and of the data of the first one
            .octets(0x03, 0x83, 0x81, 0xEA) // Content-Type: text/plain; charset=utf-8
            .octets(0x8E)
            .text("text.txt") // Content-Location
            .raw(text)
            .octets(0x0C, IMAGE.size) // The second part
            .octets(0x9E) // Content-Type: image/jpeg
            .octets(0x8E)
            .text("photo.jpg") // Content-Location
            .raw(IMAGE)
            .build()
    }

    /** M-Send.conf: the carrier accepted a message. */
    fun sendConfirmation(): ByteArray =
        Bytes()
            .octets(0x8C, 0x81) // X-Mms-Message-Type: m-send-conf
            .octets(0x98)
            .text("T17") // X-Mms-Transaction-Id
            .octets(0x8D, 0x92) // X-Mms-MMS-Version: 1.2
            .octets(0x92, 0x80) // X-Mms-Response-Status: Ok
            .octets(0x8B)
            .text("id-1@mmsc.example.com") // Message-ID
            .build()

    /** @return where the first part of [retrieved] starts, which is the length of its headers. */
    fun ByteArray.indexOfPart(): Int = size - IMAGE.size - "photo.jpg".length - 5 - TEXT.toByteArray().size - 16

    /** Writes a message as the format says: numbers of one byte, and texts that end with a zero. */
    private class Bytes {
        private val output = ByteArrayOutputStream()

        fun octets(vararg values: Int) = apply { values.forEach(output::write) }

        fun text(value: String) =
            apply {
                output.write(value.toByteArray())
                output.write(0)
            }

        fun raw(value: ByteArray) = apply { output.write(value) }

        fun build(): ByteArray = output.toByteArray()
    }
}
