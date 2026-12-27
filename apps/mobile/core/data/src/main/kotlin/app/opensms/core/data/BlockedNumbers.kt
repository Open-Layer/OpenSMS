package app.opensms.core.data

import android.content.ContentValues
import android.content.Context
import android.provider.BlockedNumberContract
import android.util.Log
import app.opensms.core.model.MessageAddress
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import android.provider.BlockedNumberContract.BlockedNumbers as Columns

/**
 * The numbers that the user blocked. See docs/adr/0033-functions-after-v1.md.
 *
 * It is the list of Android, which the phone app also uses. Android discards the messages of these numbers before the
 * app receives them, so nothing else has to check the list.
 */
@Singleton
class BlockedNumbers
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        /** Android does not announce the numbers that are unblocked, so the changes of the app are counted here. */
        private val own = MutableStateFlow(0)

        /** Emits at the start and each time that the list changes. Not when another app unblocks a number. */
        val changes: Flow<Unit>
            get() = combine(context.contentResolver.changes(Columns.CONTENT_URI), own) { _, _ -> }.conflate()

        /** As the user wrote them, the last one first. It is empty if Android does not let the app read the list. */
        val all: Flow<List<MessageAddress>> get() = changes.map { read() }.flowOn(Dispatchers.IO)

        /** Whether the user can block numbers here. Android only allows it to the main user of the phone. */
        suspend fun available(): Boolean =
            withContext(Dispatchers.IO) {
                guarded { BlockedNumberContract.canCurrentUserBlockNumbers(context) } == true
            }

        /** Also if the list has the same number written in another way. */
        suspend fun isBlocked(address: MessageAddress): Boolean =
            withContext(Dispatchers.IO) { guarded { BlockedNumberContract.isBlocked(context, address.value) } == true }

        /** @return whether the number is in the list now. */
        suspend fun block(address: MessageAddress): Boolean =
            change {
                val values = ContentValues().apply { put(Columns.COLUMN_ORIGINAL_NUMBER, address.value) }
                context.contentResolver.insert(Columns.CONTENT_URI, values)
            }

        /** @return whether Android accepted it. */
        suspend fun unblock(address: MessageAddress): Boolean =
            change { BlockedNumberContract.unblock(context, address.value) }

        private suspend fun change(block: () -> Any?): Boolean =
            withContext(Dispatchers.IO) { guarded(block) != null }.also { own.update { it + 1 } }

        private fun read(): List<MessageAddress> =
            guarded {
                context.contentResolver
                    .query(
                        Columns.CONTENT_URI,
                        arrayOf(Columns.COLUMN_ORIGINAL_NUMBER),
                        null,
                        null,
                        "${Columns.COLUMN_ID} DESC",
                    )?.use { cursor ->
                        cursor
                            .rows { getString(0).orEmpty() }
                            .filter(String::isNotBlank)
                            .map(::MessageAddress)
                            .toList()
                    }
            }.orEmpty()

        /** Android refuses if the app is not the default one, and the list does not exist on every phone. */
        @Suppress("TooGenericExceptionCaught")
        private fun <T> guarded(block: () -> T?): T? =
            try {
                block()
            } catch (e: RuntimeException) {
                // The message of the exception could contain the number.
                Log.w("OpenSMS", "The blocked numbers are not available: ${e.javaClass.simpleName}")
                null
            }
    }
