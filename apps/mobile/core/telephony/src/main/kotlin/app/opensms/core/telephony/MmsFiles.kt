package app.opensms.core.telephony

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject

/**
 * Gives Android access to one file at a time: where it writes a downloaded MMS, or what it sends to the carrier.
 *
 * It is not exported. Android gets the permission for each file when the app asks it to download or to send.
 */
class MmsFileProvider : FileProvider()

/** The files that the app exchanges with Android. They are in the cache, and they last a few minutes. */
internal class MmsFiles
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        /** Where Android writes the message of a notice. Each attempt starts with an empty file. */
        fun forDownload(noticeId: Long): File = fresh("download-$noticeId")

        /** @return what Android downloaded for a notice, which can be empty or missing. */
        fun downloaded(noticeId: Long): File = File(folder(), "download-$noticeId")

        /** The message that Android sends. The same one, if it is asked again before the result. */
        fun forSending(mmsId: Long): File = File(folder(), "send-$mmsId")

        /** What the phone answers to the carrier about a notice. */
        fun forAnswer(noticeId: Long): File = fresh("answer-$noticeId")

        fun uri(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}$AUTHORITY", file)

        private fun fresh(name: String): File {
            deleteOld()
            return File(folder(), name).apply {
                delete()
                createNewFile()
            }
        }

        /** The answers have no result to wait for, so nothing else deletes them. */
        private fun deleteOld() {
            val limit = System.currentTimeMillis() - MAX_AGE
            folder().listFiles()?.filter { it.lastModified() < limit }?.forEach { it.delete() }
        }

        private fun folder(): File = File(context.cacheDir, FOLDER).apply { mkdirs() }

        private companion object {
            /** As in the manifest and in `res/xml/mms_files.xml`. */
            const val AUTHORITY = ".mms"
            const val FOLDER = "mms"
            const val MAX_AGE = 24 * 60 * 60 * 1_000L
        }
    }
