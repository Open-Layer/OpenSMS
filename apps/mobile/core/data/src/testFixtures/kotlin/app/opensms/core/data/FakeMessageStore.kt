package app.opensms.core.data

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.Telephony.MmsSms
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowContentResolver
import java.io.File

/** Keeps the messages in memory. Robolectric does not include the message store of Android. */
class FakeMessageStore : ContentProvider() {
    private val database = SQLiteDatabase.create(null)

    var failQueries = false

    /** As when the store is full or damaged. */
    var failInserts = false

    /** As when the store fails in the middle of a message, after its row is there. */
    var failParts = false

    /** As for an app that is not the default one. */
    var readOnly = false

    override fun onCreate(): Boolean {
        listOf(
            "CREATE TABLE sms (_id INTEGER PRIMARY KEY, thread_id INTEGER, address TEXT, body TEXT, date INTEGER, " +
                "date_sent INTEGER, sub_id INTEGER, read INTEGER DEFAULT 0, seen INTEGER DEFAULT 0, " +
                "type INTEGER DEFAULT 1, status INTEGER DEFAULT -1, error_code INTEGER DEFAULT 0)",
            "CREATE TABLE pdu (_id INTEGER PRIMARY KEY, thread_id INTEGER, date INTEGER, " +
                "date_sent INTEGER DEFAULT 0, msg_box INTEGER, m_type INTEGER, read INTEGER DEFAULT 0, " +
                "seen INTEGER DEFAULT 0, sub TEXT, " +
                "sub_cs INTEGER, m_id TEXT, tr_id TEXT, ct_l TEXT, ct_t TEXT, exp INTEGER DEFAULT 0, m_size INTEGER, " +
                "sub_id INTEGER DEFAULT -1, st INTEGER, text_only INTEGER DEFAULT 0)",
            "CREATE TABLE part (_id INTEGER PRIMARY KEY, mid INTEGER, seq INTEGER DEFAULT 0, ct TEXT, name TEXT, " +
                "cl TEXT, cid TEXT, chset INTEGER, text TEXT)",
            "CREATE TABLE addr (_id INTEGER PRIMARY KEY, msg_id INTEGER, address TEXT, type INTEGER, charset INTEGER)",
            "CREATE TABLE canonical_addresses (_id INTEGER PRIMARY KEY, address TEXT)",
            // Its messages are only the MMS, and the ones that a test adds without content.
            "CREATE TABLE groups (_id INTEGER, recipient_ids TEXT, date INTEGER, others INTEGER DEFAULT 0)",
            // The dates of the MMS are in seconds.
            "CREATE VIEW threads AS SELECT a._id AS _id, a._id AS recipient_ids, " +
                "(SELECT body FROM sms WHERE thread_id = a._id ORDER BY date DESC LIMIT 1) AS snippet, " +
                "0 AS snippet_cs, MAX(COALESCE((SELECT MAX(date) FROM sms WHERE thread_id = a._id), 0), " +
                "COALESCE((SELECT MAX(date) * 1000 FROM pdu WHERE thread_id = a._id), 0)) AS date, " +
                "NOT EXISTS (SELECT 1 FROM sms WHERE thread_id = a._id AND read = 0) AND " +
                "NOT EXISTS (SELECT 1 FROM pdu WHERE thread_id = a._id AND read = 0) AS read, " +
                "(SELECT COUNT(*) FROM sms WHERE thread_id = a._id) + " +
                "(SELECT COUNT(*) FROM pdu WHERE thread_id = a._id) AS message_count FROM canonical_addresses a " +
                "UNION ALL SELECT g._id, g.recipient_ids, NULL, 0, " +
                "MAX(g.date, COALESCE((SELECT MAX(date) * 1000 FROM pdu WHERE thread_id = g._id), 0)), " +
                "NOT EXISTS (SELECT 1 FROM pdu WHERE thread_id = g._id AND read = 0), " +
                "g.others + (SELECT COUNT(*) FROM pdu WHERE thread_id = g._id) FROM groups g",
        ).forEach(database::execSQL)
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor {
        check(!failQueries) { "Query rejected by the test" }
        // Android asks for the conversation of one or several numbers, and creates it if it does not exist.
        if (uri.lastPathSegment == "threadID") {
            val recipients = uri.getQueryParameters("recipient")
            val id = recipients.singleOrNull()?.let(::threadId) ?: groupId(recipients)
            return MatrixCursor(arrayOf("_id")).apply { addRow(arrayOf(id)) }
        }
        val table = if (uri.getBooleanQueryParameter("simple", false)) "threads" else table(uri)
        return database.query(table, projection, where(uri, selection), selectionArgs, null, null, sortOrder)
    }

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri {
        check(!failInserts) { "Insert rejected by the test" }
        val row = ContentValues(values)
        val table = table(uri)
        check(!(failParts && table == "part")) { "Insert of a part rejected by the test" }
        val owner = uri.pathSegments.firstOrNull()?.toLongOrNull()
        when (table) {
            "sms" -> row.getAsString("address")?.let { row.put("thread_id", threadId(it)) }
            "part" -> row.put("mid", owner)
            "addr" -> row.put("msg_id", owner)
        }
        val id = database.insertOrThrow(table, null, row)
        notifyChange()
        // The parts have their own address, which does not depend on their message.
        return if (table == "part") Uri.parse("content://mms/part/$id") else ContentUris.withAppendedId(uri, id)
    }

    /** The content of a part that is not a text. */
    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor {
        check(table(uri) == "part") { "The test does not support $uri" }
        val file = File(requireNotNull(context).cacheDir, "fake-part-${uri.lastPathSegment}")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int {
        val count = if (readOnly) 0 else database.update(table(uri), values, where(uri, selection), selectionArgs)
        if (count > 0) notifyChange()
        return count
    }

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<String>?,
    ): Int {
        val count =
            if (uri.pathSegments.firstOrNull() == "conversations") {
                listOf("sms", "pdu").sumOf { database.delete(it, "thread_id = ${uri.lastPathSegment}", null) }
            } else {
                database.delete(table(uri), where(uri, selection), selectionArgs)
            }
        // As the store of Android, which deletes the parts and the addresses of a message with it.
        database.delete("part", "mid NOT IN (SELECT _id FROM pdu)", null)
        database.delete("addr", "msg_id NOT IN (SELECT _id FROM pdu)", null)
        notifyChange()
        return count
    }

    override fun getType(uri: Uri): String? = null

    /** Only the conversation, with the identifier [GROUP_ID]. The addresses must have messages. */
    fun addGroup(
        first: String,
        second: String,
        date: Long,
    ) {
        val values =
            ContentValues().apply {
                put("_id", GROUP_ID)
                put("recipient_ids", "${threadId(first)} ${threadId(second)}")
                put("date", date)
                put("others", 1)
            }
        database.insertOrThrow("groups", null, values)
    }

    /** The order of the people does not matter: they are the same group. */
    private fun groupId(recipients: List<String>): Long {
        check(recipients.isNotEmpty()) { "A conversation needs someone" }
        val people = recipients.map(::threadId).sorted().joinToString(" ")
        val existing =
            database.query("groups", arrayOf("_id"), "recipient_ids = ?", arrayOf(people), null, null, null).use {
                if (it.moveToFirst()) it.getLong(0) else null
            }
        if (existing != null) return existing
        val id = GROUP_ID + 1 + database.compileStatement("SELECT COUNT(*) FROM groups").simpleQueryForLong()
        val values =
            ContentValues().apply {
                put("_id", id)
                put("recipient_ids", people)
                put("date", 0)
            }
        database.insertOrThrow("groups", null, values)
        return id
    }

    private fun threadId(address: String): Long {
        val find = "SELECT COALESCE(MAX(_id), 0) FROM canonical_addresses WHERE address = ?"
        val existing = database.compileStatement(find).apply { bindString(1, address) }.simpleQueryForLong()
        val values = ContentValues().apply { put("address", address) }
        return if (existing > 0) existing else database.insertOrThrow("canonical_addresses", null, values)
    }

    private fun table(uri: Uri) =
        when {
            uri.authority == "sms" -> "sms"
            uri.authority == "mms" && "part" in uri.pathSegments -> "part"
            uri.authority == "mms" && uri.lastPathSegment == "addr" -> "addr"
            uri.authority == "mms" -> "pdu"
            uri.lastPathSegment == "canonical-addresses" -> "canonical_addresses"
            else -> error("The test does not support $uri")
        }

    /** The parts and the addresses of one message are under the address of that message. */
    private fun where(
        uri: Uri,
        selection: String?,
    ): String? {
        val segments = uri.pathSegments
        val own =
            when {
                segments.size == 2 && segments[1] == "part" -> "mid = ${segments[0]}"
                segments.size == 2 && segments[1] == "addr" -> "msg_id = ${segments[0]}"
                else -> segments.lastOrNull()?.toLongOrNull()?.let { "_id = $it" }
            }
        return listOfNotNull(own, selection).joinToString(" AND ") { "($it)" }.ifEmpty { null }
    }

    private fun notifyChange() = requireNotNull(context).contentResolver.notifyChange(MmsSms.CONTENT_URI, null)

    companion object {
        const val GROUP_ID = 1_000L

        fun register(): FakeMessageStore {
            // Android checks the authority when it opens the content of a part, so the provider has all of them.
            val authorities = listOf("sms", "mms", "mms-sms")
            val store =
                Robolectric
                    .buildContentProvider(FakeMessageStore::class.java)
                    .create(authorities.joinToString(";"))
                    .get()
            authorities.forEach { ShadowContentResolver.registerProviderInternal(it, store) }
            return store
        }
    }
}
