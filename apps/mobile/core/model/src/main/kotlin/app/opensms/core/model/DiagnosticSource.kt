package app.opensms.core.model

/**
 * Something that knows a part of the state of the app, for the diagnostic file. Each module adds its own. See
 * docs/adr/0033-functions-after-v1.md.
 *
 * The user shares the file with other people. It never has texts of messages, phone numbers, names, keys, secrets
 * or addresses of other systems: only versions, settings, counts and codes.
 */
interface DiagnosticSource {
    /** Where its part goes in the file. The smallest one first. */
    val order: Int

    /** In English, as the names of the facts: the people who read the file may not know the language of the user. */
    val title: String

    /** @return each name with its value. */
    suspend fun facts(): List<Pair<String, String>>
}

/** "yes" or "no", for the values of a [DiagnosticSource]. */
fun Boolean.toAnswer(): String = if (this) "yes" else "no"
