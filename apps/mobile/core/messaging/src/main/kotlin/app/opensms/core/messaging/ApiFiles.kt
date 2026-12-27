package app.opensms.core.messaging

import app.opensms.core.data.AttachmentFiles
import app.opensms.core.data.MmsHistory
import app.opensms.core.data.Operations
import app.opensms.core.data.PickedFile
import app.opensms.core.data.WaitingFiles
import app.opensms.core.model.MmsLimits
import app.opensms.core.model.OutgoingAttachment
import app.opensms.core.model.SimStatus
import app.opensms.core.telephony.MmsSends
import javax.inject.Inject

/**
 * A file of an MMS, for a client of the API.
 *
 * It is not a data class on purpose: a generated `toString` would expose its name in logs.
 */
class ApiFile(
    val type: String,
    val name: String?,
    val data: ByteArray,
)

/** The files of the requests of the API, and the ones of the MMS that the clients read. */
class ApiFiles
    @Inject
    internal constructor(
        private val files: AttachmentFiles,
        private val sends: MmsSends,
        private val pool: SimPool,
        private val operations: Operations,
        private val history: MmsHistory,
        private val waiting: WaitingFiles,
    ) {
        /** What happened with the files of a request. */
        internal sealed interface Fit {
            class Ready(
                val files: List<OutgoingAttachment>,
            ) : Fit

            class Rejected(
                val reason: SendResult.Rejected,
            ) : Fit
        }

        /** Makes the files fit in one message, before it is in the queue. The pictures are made smaller if needed. */
        internal suspend fun fit(request: SendRequest): Fit {
            val limits = limits(request.options.simSlot)
            var free = limits.maxFileBytes - request.text.toByteArray().size
            val ready = mutableListOf<OutgoingAttachment>()
            var problem = SendResult.Rejected.FILES_TOO_LARGE.takeIf { free < 0 }
            for (file in request.attachments) {
                if (problem != null) break
                when (val picked = files.read(file, limits, sends::supports)) {
                    PickedFile.NotSupported -> {
                        problem = SendResult.Rejected.FILE_NOT_SUPPORTED
                    }

                    PickedFile.Unreadable -> {
                        problem = SendResult.Rejected.INVALID_FILE
                    }

                    PickedFile.TooLarge -> {
                        problem = SendResult.Rejected.FILES_TOO_LARGE
                    }

                    is PickedFile.Ready -> {
                        val fitting = files.fit(picked.attachment, free)
                        if (fitting == null) problem = SendResult.Rejected.FILES_TOO_LARGE else ready += fitting
                        free -= fitting?.data?.size ?: 0
                    }
                }
            }
            return problem?.let(Fit::Rejected) ?: Fit.Ready(ready)
        }

        /** Without a SIM in the request, the message has to fit in any of the ones that can send it. */
        private suspend fun limits(slot: Int?): MmsLimits {
            val usable = pool.all().filter { it.enabled && it.status != SimStatus.ABSENT }.map { it.slot }
            val sims = if (slot == null) usable else listOf(slot)
            return sims
                .map { sends.limits(pool.subscriptionId(it)) }
                .ifEmpty { listOf(sends.limits(subscriptionId = null)) }
                .reduce { a, b ->
                    MmsLimits(
                        maxBytes = minOf(a.maxBytes, b.maxBytes),
                        maxImageWidth = minOf(a.maxImageWidth, b.maxImageWidth),
                        maxImageHeight = minOf(a.maxImageHeight, b.maxImageHeight),
                    )
                }
        }

        /**
         * @param position from 1, in the order of the message.
         * @return a file of a message that was sent through the API, or `null` if it is not there anymore.
         */
        suspend fun ofApi(
            messageId: String,
            position: Int,
        ): ApiFile? {
            val message = operations.message(messageId)
            val file = message?.attachments?.find { it.position == position } ?: return null
            // The files of the request are deleted when the message store has them.
            return message.record.mmsId?.let { ofPhone(it, position) }
                ?: waiting.read(file)?.let { ApiFile(file.type, file.name, it) }
        }

        /**
         * As [ofApi], for any MMS of the phone. The caller checks that the user allows it.
         *
         * @param mmsId the identifier of the message store.
         */
        suspend fun ofPhone(
            mmsId: Long,
            position: Int,
        ): ApiFile? = history.file(mmsId, position)?.let { (file, data) -> ApiFile(file.type, file.name, data) }

        /** @return whether the phone has that MMS, and it is not of a group. */
        suspend fun hasMms(mmsId: Long): Boolean = history.find(mmsId) != null
    }
