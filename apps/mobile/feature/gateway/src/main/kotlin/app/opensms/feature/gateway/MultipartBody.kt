package app.opensms.feature.gateway

import app.opensms.core.model.OutgoingAttachment
import io.ktor.http.BadContentTypeFormatException
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.ApplicationReceivePipeline
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveMultipart
import io.ktor.util.AttributeKey
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.WriterJob
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readRemaining
import io.ktor.utils.io.writeFully
import io.ktor.utils.io.writer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray
import kotlinx.serialization.json.JsonObject

/**
 * What a client wants to send with files: a JSON object, and the files.
 *
 * It is not a data class on purpose: a generated `toString` would expose the text in logs.
 */
internal class MultipartBody(
    val message: JsonObject,
    val files: List<OutgoingAttachment>,
)

/** @return whether the request says that it has files. */
internal fun ApplicationCall.hasFiles(): Boolean =
    try {
        request.contentType().match(ContentType.MultiPart.FormData)
    } catch (_: BadContentTypeFormatException) {
        false
    }

/**
 * Reads one part with the name `message`, which is the same JSON object of a request without files, and one or more
 * files. The other parts can have any name. Fails with a [Problem] if something is not valid.
 */
internal suspend fun ApplicationCall.receiveFiles(): MultipartBody {
    if ((request.contentLength() ?: 0) > MAX_FILES_BYTES) throw tooLarge()
    // The files are in memory, so only a few requests are read at the same time. One that lost its connection must not
    // stop the others.
    return READERS.withPermit { withTimeoutOrNull(MAX_TIME) { readParts() } }
        ?: throw invalidMultipart()
}

/** Without this, no request with files is complete. */
internal fun Application.watchFiles() {
    receivePipeline.intercept(ApplicationReceivePipeline.Before) { body ->
        val ending = call.attributes.getOrNull(ENDING)
        if (ending != null && body is ByteReadChannel) proceedWith(ending.watch(body))
    }
}

@Suppress("TooGenericExceptionCaught") // Ktor has a different exception for each way of being wrong.
private suspend fun ApplicationCall.readParts(): MultipartBody =
    coroutineScope {
        val reader = PartReader()
        val ending = Ending(request.contentType().parameter("boundary").orEmpty(), scope = this)
        attributes[ENDING] = ending
        try {
            val parts = receiveMultipart(formFieldLimit = MAX_FILES_BYTES)
            var part = parts.readPart()
            while (part != null) {
                reader.read(part)
                part = parts.readPart()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Problem) {
            throw e
        } catch (_: Exception) {
            throw invalidMultipart()
        } finally {
            ending.stop()
        }
        reader.finish().also { if (!ending.complete) throw invalidMultipart() }
    }

/** Ktor accepts a body that ends in the middle of a file, and that file must not be sent. */
private class Ending(
    boundary: String,
    private val scope: CoroutineScope,
) {
    private val expected = "--$boundary--"
    private val kept = expected.length + EPILOGUE
    private var last = ""
    private var copy: WriterJob? = null

    val complete: Boolean get() = expected in last

    fun watch(body: ByteReadChannel): ByteReadChannel =
        scope
            .writer {
                val buffer = ByteArray(BUFFER)
                var count = body.readAvailable(buffer)
                while (count >= 0) {
                    val start = maxOf(0, count - kept)
                    last = (last + String(buffer, start, count - start, Charsets.ISO_8859_1)).takeLast(kept)
                    channel.writeFully(buffer, 0, count)
                    count = body.readAvailable(buffer)
                }
            }.also { copy = it }
            .channel

    /** Nobody reads what is after the last part. */
    fun stop() {
        copy?.job?.cancel()
    }

    private companion object {
        const val BUFFER = 8 * 1024
        const val EPILOGUE = 64
    }
}

private class PartReader {
    private var message: ByteArray? = null
    private val files = mutableListOf<OutgoingAttachment>()
    private var free = MAX_FILES_BYTES

    suspend fun read(part: PartData) {
        val bytes = part.bytes()
        // Also the empty parts use memory.
        free -= bytes.size + PART_BYTES
        if (free < 0) throw tooLarge()
        when {
            part.name == MESSAGE && message == null -> message = bytes
            part is PartData.FileItem && part.name != MESSAGE -> files += part.toAttachment(bytes)
            else -> throw invalid("unknown_field", "Send one part \"$MESSAGE\", and the others with the name of a file")
        }
    }

    private suspend fun PartData.bytes(): ByteArray =
        try {
            when (this) {
                is PartData.FormItem -> value.encodeToByteArray()
                is PartData.FileItem -> provider().readRemaining(free + 1).readByteArray()
                else -> throw invalid("unknown_field", "Each part needs a name")
            }
        } finally {
            release()
        }

    private fun PartData.FileItem.toAttachment(bytes: ByteArray): OutgoingAttachment {
        if (bytes.isEmpty()) throw invalid("invalid_attachment", "A file is empty")
        val type = contentType?.withoutParameters()?.toString().orEmpty()
        return OutgoingAttachment(type, originalFileName.orEmpty(), bytes)
    }

    fun finish(): MultipartBody {
        val json = message
        val problem =
            when {
                json == null -> invalid("invalid_message", "The part \"$MESSAGE\" is missing")
                json.size > MAX_BYTES -> tooLarge("The limit of the part \"$MESSAGE\" is $MAX_BYTES bytes")
                files.isEmpty() -> invalid("invalid_attachment", "There are no files. Without them, send JSON")
                else -> null
            }
        if (problem != null) throw problem
        return MultipartBody(parseObject(checkNotNull(json)), files)
    }
}

private fun invalidMultipart() =
    Problem(
        HttpStatusCode.BadRequest,
        "invalid_multipart",
        "The body is not valid multipart/form-data, or a part of it did not arrive",
    )

private fun tooLarge(title: String = "The limit with files is $MAX_FILES_BYTES bytes") =
    Problem(HttpStatusCode.PayloadTooLarge, "request_too_large", title)

/** Enough for several photos of a good camera, which the phone makes smaller. */
internal const val MAX_FILES_BYTES = 20 * 1024 * 1024L
private const val MESSAGE = "message"
private const val PART_BYTES = 1024
private const val MAX_READERS = 2

/** Enough for a slow Wi-Fi. */
private const val MAX_TIME = 180_000L
private val ENDING = AttributeKey<Ending>("ending")
private val READERS = Semaphore(MAX_READERS)
