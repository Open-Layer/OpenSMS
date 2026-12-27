package app.opensms.core.data

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.BlockedNumberContract
import android.provider.BlockedNumberContract.BlockedNumbers
import org.robolectric.Robolectric

/**
 * The list of blocked numbers of Android, for the tests. It only knows the numbers exactly as they were written.
 *
 * The names of the methods and of their answers are the ones that [BlockedNumberContract] uses inside.
 */
class FakeBlockedList : ContentProvider() {
    private val numbers = mutableListOf<String>()

    /** `false` to answer as Android does to an app that is not the default one. */
    var allowed = true

    /** `false` to answer as Android does to a secondary user of the phone. */
    var supported = true

    val blocked: List<String> get() = numbers.toList()

    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor {
        check()
        val columns = projection ?: arrayOf(BlockedNumbers.COLUMN_ID, BlockedNumbers.COLUMN_ORIGINAL_NUMBER)
        val rows = numbers.withIndex().toList().let { if (sortOrder?.endsWith("DESC") == true) it.reversed() else it }
        return MatrixCursor(columns).apply {
            rows.forEach { (index, number) ->
                addRow(columns.map { if (it == BlockedNumbers.COLUMN_ID) index.toLong() else number })
            }
        }
    }

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri {
        check()
        val number = requireNotNull(values?.getAsString(BlockedNumbers.COLUMN_ORIGINAL_NUMBER))
        numbers.remove(number)
        numbers += number
        changed()
        return ContentUris.withAppendedId(BlockedNumbers.CONTENT_URI, numbers.lastIndex.toLong())
    }

    override fun call(
        method: String,
        arg: String?,
        extras: Bundle?,
    ): Bundle =
        Bundle().apply {
            when (method) {
                "can_current_user_block_numbers" -> {
                    putBoolean("can_block", supported)
                }

                "is_blocked" -> {
                    check()
                    putBoolean("blocked", arg in numbers)
                }

                // Android does not announce this change. An emulator with Android 17 showed it.
                "unblock" -> {
                    check()
                    putInt("num_deleted", if (numbers.remove(arg)) 1 else 0)
                }

                else -> {
                    error("Unexpected method: $method")
                }
            }
        }

    override fun getType(uri: Uri): String? = null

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

    private fun check() {
        if (!allowed) throw SecurityException("Caller must be system, default dialer or default SMS app")
    }

    private fun changed() = requireNotNull(context).contentResolver.notifyChange(BlockedNumbers.CONTENT_URI, null)

    companion object {
        fun register(): FakeBlockedList =
            Robolectric
                .buildContentProvider(
                    FakeBlockedList::class.java,
                ).create(BlockedNumberContract.AUTHORITY)
                .get()
    }
}
