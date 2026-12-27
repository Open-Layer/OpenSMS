package app.opensms.core.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.Telephony.Mms
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import app.opensms.core.model.Attachment
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject

/**
 * Gives another app access to one attachment, when the user opens it. It is not exported: the other app gets the
 * permission only for that file.
 */
class AttachmentProvider : FileProvider()

/** The photos and the other files of the MMS. Their content is in the message store, which only this app can read. */
class AttachmentFiles
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        /**
         * @param size the longest side that the screen needs, in pixels. The picture is not read larger than that.
         * @return the picture, or `null` if the attachment is not one that Android can show.
         */
        suspend fun image(
            attachment: Attachment,
            size: Int,
        ): Bitmap? =
            guarded {
                val source = ImageDecoder.createSource(context.contentResolver, attachment.uri())
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val longest = maxOf(info.size.width, info.size.height)
                    decoder.setTargetSampleSize((longest / size).coerceAtLeast(1))
                    // The other kind cannot be drawn by every screen.
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }

        /**
         * Copies the attachment to a place that another app can read, because the message store does not allow it.
         *
         * @return the address of the copy, or `null` if the attachment could not be read.
         */
        suspend fun export(attachment: Attachment): Uri? =
            guarded {
                val folder = File(context.cacheDir, FOLDER).apply { mkdirs() }
                val limit = System.currentTimeMillis() - MAX_AGE
                folder.listFiles()?.filter { it.lastModified() < limit }?.forEach { it.delete() }
                // Never the name that the sender chose, which could point to another folder.
                val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(attachment.type) ?: "bin"
                val copy = File(folder, "${attachment.partId}.$extension")
                val input = checkNotNull(context.contentResolver.openInputStream(attachment.uri())) { "No content" }
                input.use { from -> copy.outputStream().use { to -> from.copyTo(to) } }
                FileProvider.getUriForFile(context, "${context.packageName}$AUTHORITY", copy)
            }

        private fun Attachment.uri(): Uri = ContentUris.withAppendedId(Mms.Part.CONTENT_URI, partId)

        @Suppress("TooGenericExceptionCaught") // The store is in another process, and the file comes from a stranger.
        private suspend fun <T> guarded(block: () -> T): T? =
            withContext(Dispatchers.IO) {
                try {
                    block()
                } catch (e: IOException) {
                    Log.w("OpenSMS", "An attachment could not be read: ${e.javaClass.simpleName}")
                    null
                } catch (e: RuntimeException) {
                    Log.w("OpenSMS", "An attachment could not be read: ${e.javaClass.simpleName}")
                    null
                }
            }

        private companion object {
            /** As in the manifest and in `res/xml/attachment_files.xml`. */
            const val AUTHORITY = ".attachments"
            const val FOLDER = "attachments"
            const val MAX_AGE = 24 * 60 * 60 * 1_000L
        }
    }
