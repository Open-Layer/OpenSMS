package app.opensms.core.messaging

import android.util.Log
import app.opensms.core.data.MmsStore
import app.opensms.core.data.StoredNotice
import app.opensms.core.model.IncomingMms
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageId
import app.opensms.core.model.MmsDownload
import app.opensms.core.model.MmsNotice
import app.opensms.core.telephony.IncomingMmsHandler
import app.opensms.core.telephony.MmsDownloads
import app.opensms.core.telephony.MmsRequest
import app.opensms.core.telephony.SimCards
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
        private val sims: SimCards,
        private val clock: Clock,
    ) : IncomingMmsHandler {
        override suspend fun onNotice(notice: MmsNotice) {
            guarded { store.saveNotice(notice) }?.let { start(it) }?.let { announce(it) }
            // Something can also have stopped the app since the last start.
            resume()
        }

        /** Asks again for the messages whose download did not have any result. */
        suspend fun resume() {
            guarded { store.abandoned(clock.millis()) }.orEmpty().forEach { id -> start(id)?.let { announce(it) } }
        }

        /**
         * Asks the carrier for the message of a notice that the user sees.
         *
         * @return whether the download started. Its result arrives later.
         */
        suspend fun tryAgain(noticeId: Long): Boolean =
            guarded { store.notice(noticeId) } != null && start(noticeId) == null

        /** @return `null` if the download started. If not, the identifier of the notice that the user sees. */
        private suspend fun start(noticeId: Long): Long? {
            val notice = guarded { store.notice(noticeId) } ?: return null
            val expired = notice.expiresAt in 1..<clock.millis()
            // Before asking, so that the screen never shows a failure that is not one yet.
            if (!expired) guarded { store.setDownloading(noticeId, clock.millis()) }
            val started = !expired && guarded { downloads.start(notice.toRequest()) } == true
            return if (started) null else fail(noticeId, if (expired) MmsDownload.EXPIRED else MmsDownload.FAILED)
        }

        private suspend fun fail(
            noticeId: Long,
            result: MmsDownload,
        ): Long? = guarded { store.setFailed(noticeId, result, clock.millis()) }

        override suspend fun onDownloaded(
            noticeId: Long,
            mms: IncomingMms,
        ) {
            val notice = guarded { store.notice(noticeId) }
            val stored = guarded { Stored(store.saveDownloaded(noticeId, mms, clock.millis(), ownNumbers())) }
            if (stored == null) return onDownloadFailed(noticeId, again = true)
            // Also if the store already had the message: the carrier repeats the notice until the phone answers.
            if (notice != null) guarded { downloads.confirm(notice.toRequest()) }
            stored.id?.let { announce(it) }
        }

        override suspend fun onDownloadFailed(
            noticeId: Long,
            again: Boolean,
        ) {
            fail(noticeId, if (again) MmsDownload.FAILED else MmsDownload.EXPIRED)?.let { announce(it) }
        }

        /** Many carriers do not write the number in the SIM. */
        private fun ownNumbers(): List<MessageAddress> =
            sims.details().mapNotNull { sim -> sim.number?.takeIf { it.isNotBlank() }?.let(::MessageAddress) }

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

/** Asks again for the MMS that the phone could not download. */
class MmsDownloader
    @Inject
    internal constructor(
        private val recorder: IncomingMmsRecorder,
    ) {
        /** @return whether the download started. Its result changes the message in the store. */
        suspend fun tryAgain(id: MessageId): Boolean = id.type == MessageId.Type.MMS && recorder.tryAgain(id.value)

        /** Continues with the downloads that something interrupted, for example a restart of the phone. */
        suspend fun resume() = recorder.resume()
    }
