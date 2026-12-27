package app.opensms.feature.messaging

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.data.AttachmentFiles
import app.opensms.core.data.FakeMessageStore
import app.opensms.core.data.PickedFile
import app.opensms.core.messaging.FakeMessaging
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MmsLimits
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File

/** The files are invented, and the carrier is simulated. The pictures need a real phone or an emulator. */
@RunWith(RobolectricTestRunner::class)
class MmsDraftTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val messaging = FakeMessaging(application)
    private val viewModel = AttachmentsViewModel(AttachmentFiles(application), messaging.downloader, messaging.mms)
    private val files = Robolectric.buildContentProvider(Files::class.java).create(AUTHORITY).get()

    @Before
    fun prepare() {
        FakeMessageStore.register()
        files.add("Ana Morales (work).vcf", "text/x-vcard", "BEGIN:VCARD".toByteArray())
        files.add("song.mp3", "audio/mpeg", ByteArray(10_000) { 1 })
        files.add("contract.pdf", "application/pdf", ByteArray(10) { 2 })
    }

    @Test
    fun `the user attaches files, sees them and can take them away`() =
        runTest {
            assertNull(viewModel.add(listOf(uri("Ana Morales (work).vcf"), uri("song.mp3")), sim = null))

            val (contact, song) = viewModel.draft.value
            // Only what every carrier accepts in the name of a file.
            assertEquals(listOf("text/x-vcard", "AnaMoraleswork.vcf"), listOf(contact.type, contact.name))
            assertEquals(listOf("audio/mpeg", "song.mp3", 10_000), listOf(song.type, song.name, song.data.size))

            viewModel.remove(0)

            assertEquals(listOf("song.mp3"), viewModel.draft.value.map { it.name })
        }

    @Test
    fun `the user finds out why a file cannot go, and the others are added`() =
        runTest {
            assertEquals(
                PickedFile.NotSupported,
                viewModel.add(listOf(uri("contract.pdf"), uri("song.mp3")), sim = null),
            )
            // A file that is not there anymore has no kind, so it is not one that an MMS can have.
            assertEquals(PickedFile.NotSupported, viewModel.add(listOf(uri("deleted.mp3")), sim = null))
            assertEquals(listOf("song.mp3"), viewModel.draft.value.map { it.name })

            // The carrier of this SIM accepts less than the file has.
            messaging.mmsLimits = MmsLimits(maxBytes = 20_000)
            assertEquals(PickedFile.TooLarge, viewModel.add(listOf(uri("song.mp3")), sim = null))
            assertEquals(1, viewModel.draft.value.size)
        }

    @Test
    fun `the message goes with its files, and then there is nothing attached`() =
        runTest {
            viewModel.add(listOf(uri("song.mp3")), sim = null)

            // Without someone to write to, the user keeps what they attached.
            assertFalse(viewModel.send(recipients = emptyList(), "Listen", sim = null))
            assertEquals(1, viewModel.draft.value.size)
            assertTrue(viewModel.send(listOf(ANA), "Listen", sim = null))

            val sent = messaging.sentMms.single()
            assertEquals(listOf(listOf(ANA), "Listen"), sent.run { listOf(recipients, text) })
            assertArrayEquals(ByteArray(10_000) { 1 }, sent.attachments.single().data)
            assertEquals(0, viewModel.draft.value.size)
        }

    @Test
    fun `a message that does not fit with its text is not sent`() =
        runTest {
            viewModel.add(listOf(uri("song.mp3")), sim = null)
            messaging.mmsLimits = MmsLimits(maxBytes = 10_010)

            assertFalse(viewModel.send(listOf(ANA), "A text that is too long for what is left", sim = null))

            assertEquals(0, messaging.sentMms.size)
            assertEquals(1, viewModel.draft.value.size)
        }

    private fun uri(name: String): Uri = Uri.parse("content://$AUTHORITY/${Uri.encode(name)}")

    /** As the files that the user chooses in the system screen. */
    class Files : ContentProvider() {
        private val types = mutableMapOf<String, String>()

        fun add(
            name: String,
            type: String,
            content: ByteArray,
        ) {
            types[name] = type
            file(name).writeBytes(content)
        }

        override fun onCreate() = true

        override fun getType(uri: Uri): String? = types[uri.lastPathSegment]

        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?,
        ): Cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(uri.lastPathSegment)) }

        override fun openFile(
            uri: Uri,
            mode: String,
        ): ParcelFileDescriptor =
            ParcelFileDescriptor.open(file(requireNotNull(uri.lastPathSegment)), ParcelFileDescriptor.MODE_READ_ONLY)

        private fun file(name: String) = File(requireNotNull(context).cacheDir, "picked-${name.hashCode()}")

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<String>?,
        ) = 0

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<String>?,
        ) = 0
    }

    private companion object {
        const val AUTHORITY = "test.files"
        val ANA = MessageAddress("+15555550100")
    }
}
