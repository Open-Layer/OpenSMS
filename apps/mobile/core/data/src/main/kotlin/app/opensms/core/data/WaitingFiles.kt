package app.opensms.core.data

import android.content.Context
import app.opensms.core.model.OutgoingAttachment
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject

/**
 * The files that the clients of the API want to send, until their messages are in the message store. They are private,
 * and they are not in the backups. See docs/adr/0010-persistence-and-data-protection.md.
 */
class WaitingFiles
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val folder = File(context.noBackupFilesDir, "mms")

        /** Each operation has a folder, with its files in order. It fails if they do not fit in the phone. */
        internal suspend fun save(
            operationId: String,
            files: List<OutgoingAttachment>,
        ) = withContext(Dispatchers.IO) {
            val own = File(folder, operationId).apply { mkdirs() }
            files.forEachIndexed { index, file -> File(own, "${index + 1}").writeBytes(file.data) }
        }

        /** @return the content of the files, or `null` if some of them is not there. */
        internal suspend fun read(files: List<AttachmentRecord>): List<OutgoingAttachment>? {
            val found = files.mapNotNull { file -> read(file)?.let { OutgoingAttachment(file.type, file.name, it) } }
            return found.takeIf { it.size == files.size }
        }

        /** @return the content of a file, or `null` if it is not there. */
        suspend fun read(file: AttachmentRecord): ByteArray? =
            withContext(Dispatchers.IO) {
                try {
                    File(folder, "${file.operationId}/${file.position}").readBytes()
                } catch (_: IOException) {
                    null
                }
            }

        /** @return the operations that have files. */
        internal suspend fun operations(): List<String> =
            withContext(Dispatchers.IO) { folder.list().orEmpty().toList() }

        internal suspend fun delete(operationId: String) =
            withContext(Dispatchers.IO) { File(folder, operationId).deleteRecursively() }
    }
