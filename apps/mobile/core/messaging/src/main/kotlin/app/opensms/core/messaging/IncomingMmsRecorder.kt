package app.opensms.core.messaging

import android.util.Log
import app.opensms.core.data.MmsStore
import app.opensms.core.data.StoredNotice
import app.opensms.core.model.IncomingMms
import app.opensms.core.model.MessageId
import app.opensms.core.model.MmsDownload
import app.opensms.core.model.MmsNotice
import app.opensms.core.telephony.IncomingMmsHandler
import app.opensms.core.telephony.MmsDownloads
import app.opensms.core.telephony.MmsRequest
import kotlinx.coroutines.CancellationException
import java.time.Clock
import javax.inject.Inject

/**
 * Stores the MMS that arrive: first the notice of the carrier, and then the message that the phone downloads. See
 * docs/adr/0033-functions-after-v1.md.
 *
 * Nothing here can fail towards Android: the carrier would not repeat the notice, and the message would be lost.
 */
internal class IncomingMmsRecorder
    @Inject
    constructor(
        private val store: MmsStore,
        private val downloads: MmsDownloads,
        private val listeners: Set<@JvmSuppressWildcards IncomingMessageListener>,
        private val clock: Clock,
    ) : IncomingMmsHandler {
        override suspend fun onNotice(notice: MmsNotice) {
            val id = guarded { store.saveNotice(notice) } ?: return
            if (!download(id)) announce(id)
        }

        /**
         * Asks the carrier for the message of a notice. Also when the user wants to try again.
         *
         * @return whether the download started. Its result arrives later.
         */
        suspend fun download(noticeId: Long): Boolean =
            guarded {
                val notice = store.notice(noticeId) ?: return@guarded false
                val expired = notice.expiresAt in 1..<clock.millis()
                // Before asking, so that the screen never shows a failure that is not one yet.
                if (!expired) store.setDownload(noticeId, MmsDownload.DOWNLOADING, clock.millis())
                val started = !expired && downloads.start(notice.toRequest())
                if (!started) {
                    val result = if (expired) MmsDownload.EXPIRED else MmsDownload.FAILED
                    store.setDownload(noticeId, result, clock.millis())
                }
                started
            } ?: false

        override suspend fun onDownloaded(
            noticeId: Long,
            mms: IncomingMms,
        ) {
            val notice = guarded { store.notice(noticeId) }
            val stored = guarded { Stored(store.saveDownloaded(noticeId, mms, clock.millis())) }
            if (stored == null) return onDownloadFailed(noticeId, again = true)
            // Also if the store already had the message: the carrier repeats the notice until the phone answers.
            if (notice != null) guarded { downloads.confirm(notice.toRequest()) }
            stored.id?.let { announce(it) }
        }

        override suspend fun onDownloadFailed(
            noticeId: Long,
            again: Boolean,
        ) {
            val result = if (again) MmsDownload.FAILED else MmsDownload.EXPIRED
            guarded { store.setDownload(noticeId, result, clock.millis()) }
            announce(noticeId)
        }

        /** The user has to know that there is a message, also when it could not be downloaded. */
        private suspend fun announce(mmsId: Long) = listeners.forEach { guarded { it.onMmsStored(mmsId) } }

        private fun StoredNotice.toRequest() = MmsRequest(id, location, transactionId, subscriptionId)

        /** @property id `null` if the store already had the message. */
        private class Stored(
            val id: Long?,
        )

        /** @return `null` if it failed, or if the result is `null`. */
        @Suppress("TooGenericExceptionCaught") // The store is in another process and can fail in many ways.
        private suspend fun <T> guarded(block: suspend () -> T): T? =
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                // The message of the exception could contain data of the MMS.
                Log.w("OpenSMS", "An incoming MMS could not be handled: ${e.javaClass.simpleName}")
                null
            }
    }

/** Lets the user ask again for an MMS that the phone could not download. */
class MmsDownloader
    @Inject
    internal constructor(
        private val recorder: IncomingMmsRecorder,
    ) {
        /** @return whether the download started. Its result changes the message in the store. */
        suspend fun tryAgain(id: MessageId): Boolean = id.type == MessageId.Type.MMS && recorder.download(id.value)
    }
