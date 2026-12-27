package app.opensms.core.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Telephony.Mms
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.graphics.scale
import app.opensms.core.model.Attachment
import app.opensms.core.model.MmsLimits
import app.opensms.core.model.OutgoingAttachment
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import javax.inject.Inject

/**
 * Gives another app access to one attachment, when the user opens it. It is not exported: the other app gets the
 * permission only for that file.
 */
class AttachmentProvider : FileProvider()

/** What happened with a file that the user chose to send. */
sealed interface PickedFile {
    class Ready(
        val attachment: OutgoingAttachment,
    ) : PickedFile

    /** An MMS cannot have files of that kind. */
    data object NotSupported : PickedFile

    /** It has more bytes than the whole message can have. */
    data object TooLarge : PickedFile

    data object Unreadable : PickedFile
}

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
                val copy = File(folder, "${attachment.partId}.${extensionOf(attachment.type)}")
                val input = checkNotNull(context.contentResolver.openInputStream(attachment.uri())) { "No content" }
                input.use { from -> copy.outputStream().use { to -> from.copyTo(to) } }
                FileProvider.getUriForFile(context, "${context.packageName}$AUTHORITY", copy)
            }

        /**
         * Reads a file that the user chose to send. A picture becomes a JPEG that fits in what the carrier accepts,
         * without the place and the other data that the camera wrote in it.
         *
         * @param supports whether a file of that MIME type can go in an MMS.
         */
        suspend fun read(
            chosen: Uri,
            limits: MmsLimits,
            supports: (String) -> Boolean,
        ): PickedFile =
            guarded {
                val type = context.contentResolver.getType(chosen)?.lowercase()
                when {
                    type == null || !supports(type) -> {
                        PickedFile.NotSupported
                    }

                    type in PICTURES -> {
                        val source = ImageDecoder.createSource(context.contentResolver, chosen)
                        PickedFile.Ready(
                            OutgoingAttachment(JPEG, "${nameOf(chosen, "image")}.jpg", source.toJpeg(limits)),
                        )
                    }

                    else -> {
                        file(chosen, type, limits.maxBytes)
                    }
                }
            } ?: PickedFile.Unreadable

        /** As the other one, for a file that a client of the API sent. */
        suspend fun read(
            file: OutgoingAttachment,
            limits: MmsLimits,
            supports: (String) -> Boolean,
        ): PickedFile =
            guarded {
                val type = file.type.lowercase()
                when {
                    !supports(type) -> {
                        PickedFile.NotSupported
                    }

                    type in PICTURES -> {
                        val source = ImageDecoder.createSource(ByteBuffer.wrap(file.data))
                        val name = file.name.toSafeName() ?: "image"
                        PickedFile.Ready(OutgoingAttachment(JPEG, "$name.jpg", source.toJpeg(limits)))
                    }

                    file.data.size > limits.maxBytes -> {
                        PickedFile.TooLarge
                    }

                    else -> {
                        val name = "${file.name.toSafeName() ?: "file"}.${extensionOf(type)}"
                        PickedFile.Ready(OutgoingAttachment(type, name, file.data))
                    }
                }
            } ?: PickedFile.Unreadable

        /** @return the file, or a smaller picture if it does not fit, or `null` if it cannot fit. */
        suspend fun fit(
            attachment: OutgoingAttachment,
            maxBytes: Int,
        ): OutgoingAttachment? = if (attachment.data.size <= maxBytes) attachment else shrink(attachment, maxBytes)

        /**
         * Makes a picture smaller, so that it uses fewer bytes. Each attempt has fewer points and less quality.
         *
         * @return `null` if it is not a picture that can be made smaller, or if it does not fit even when it is small.
         */
        private suspend fun shrink(
            attachment: OutgoingAttachment,
            maxBytes: Int,
        ): OutgoingAttachment? =
            guarded {
                // Anything else, such as a video, cannot be made smaller here.
                val isPicture = attachment.type == JPEG
                var picture =
                    if (isPicture) {
                        BitmapFactory.decodeByteArray(
                            attachment.data,
                            0,
                            attachment.data.size,
                        )
                    } else {
                        null
                    }
                var result: OutgoingAttachment? = null
                var quality = QUALITY
                while (picture != null && result == null && maxOf(picture.width, picture.height) > SMALLEST) {
                    picture = picture.scale((picture.width * STEP).toInt(), (picture.height * STEP).toInt())
                    quality = (quality - QUALITY_STEP).coerceAtLeast(LOWEST_QUALITY)
                    val bytes = picture.toJpeg(quality)
                    if (bytes.size <= maxBytes) result = OutgoingAttachment(JPEG, attachment.name, bytes)
                }
                result
            }

        private fun ImageDecoder.Source.toJpeg(limits: MmsLimits): ByteArray {
            val long = maxOf(limits.maxImageWidth, limits.maxImageHeight)
            val short = minOf(limits.maxImageWidth, limits.maxImageHeight)
            val picture =
                ImageDecoder.decodeBitmap(this) { decoder, info, _ ->
                    val width = info.size.width
                    val height = info.size.height
                    // The longer side of the picture uses the larger limit, whatever its orientation.
                    val scale = minOf(long.toFloat() / maxOf(width, height), short.toFloat() / minOf(width, height), 1f)
                    decoder.setTargetSize(
                        (width * scale).toInt().coerceAtLeast(1),
                        (height * scale).toInt().coerceAtLeast(1),
                    )
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            return picture.toJpeg(QUALITY)
        }

        /** It stops reading when the file is too large, because a video can have gigabytes. */
        private fun file(
            chosen: Uri,
            type: String,
            maxBytes: Int,
        ): PickedFile {
            val input = checkNotNull(context.contentResolver.openInputStream(chosen)) { "No content" }
            val bytes = input.use { it.readAtMost(maxBytes + 1) }
            return if (bytes.size > maxBytes) {
                PickedFile.TooLarge
            } else {
                PickedFile.Ready(OutgoingAttachment(type, "${nameOf(chosen, "file")}.${extensionOf(type)}", bytes))
            }
        }

        /** The function of Java that does this does not exist before Android 13. */
        private fun InputStream.readAtMost(limit: Int): ByteArray {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER)
            var count = read(buffer)
            while (count >= 0 && output.size() < limit) {
                output.write(buffer, 0, minOf(count, limit - output.size()))
                count = read(buffer)
            }
            return output.toByteArray()
        }

        /** The name that the user knows, only with what every carrier accepts, and without its extension. */
        private fun nameOf(
            chosen: Uri,
            usual: String,
        ): String {
            val columns = arrayOf(OpenableColumns.DISPLAY_NAME)
            val name =
                context.contentResolver.query(chosen, columns, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            return name?.toSafeName() ?: usual
        }

        private fun String.toSafeName(): String? =
            substringBeforeLast('.').filter { it in SAFE }.take(NAME_LENGTH).takeIf { it.isNotEmpty() }

        private fun extensionOf(type: String): String =
            MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "bin"

        private fun Bitmap.toJpeg(quality: Int): ByteArray =
            ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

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

            const val JPEG = "image/jpeg"

            /** The pictures that are written again. The others, such as an animation, go as they are. */
            val PICTURES = setOf(JPEG, "image/png", "image/webp", "image/heic", "image/heif", "image/bmp")
            const val QUALITY = 85
            const val QUALITY_STEP = 10
            const val LOWEST_QUALITY = 45
            const val STEP = 0.8f

            /** A picture with fewer points on its longer side says nothing. */
            const val SMALLEST = 160
            const val NAME_LENGTH = 40
            const val BUFFER = 8 * 1024
            val SAFE = ('a'..'z') + ('A'..'Z') + ('0'..'9') + listOf('-', '_')
        }
    }
