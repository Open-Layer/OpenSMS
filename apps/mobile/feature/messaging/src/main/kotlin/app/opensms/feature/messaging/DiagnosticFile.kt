package app.opensms.feature.messaging

import app.opensms.core.model.DiagnosticSource
import kotlinx.coroutines.CancellationException
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/**
 * Writes the diagnostic file, which the user reads and then shares to report a problem. See
 * docs/adr/0033-functions-after-v1.md.
 *
 * The app has no telemetry and no automatic reports, so this is the only technical data that leaves the phone, and
 * only by hand.
 */
internal class DiagnosticFile
    @Inject
    constructor(
        private val sources: Set<@JvmSuppressWildcards DiagnosticSource>,
        private val clock: Clock,
    ) {
        suspend fun create(): String {
            val parts = sources.sortedBy { it.order }.map { it.title to read(it) }
            val text =
                buildString {
                    appendLine(TITLE)
                    appendLine("Created: ${Instant.ofEpochMilli(clock.millis()).truncatedTo(ChronoUnit.SECONDS)}")
                    parts.forEach { (title, facts) ->
                        appendLine()
                        appendLine(title)
                        facts.forEach { (name, value) -> appendLine("  $name: $value") }
                    }
                }
            // No source writes phone numbers. If one did by mistake, they would not leave the phone either.
            return text.replace(LONG_NUMBER, REMOVED)
        }

        /** A part that fails must not hide the others. */
        @Suppress("TooGenericExceptionCaught")
        private suspend fun read(source: DiagnosticSource): List<Pair<String, String>> =
            try {
                source.facts()
            } catch (e: CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                // Without its message, which could have data of the user.
                listOf("Not available" to e.javaClass.simpleName)
            }

        internal companion object {
            const val TITLE = "OpenSMS diagnostic file"
            const val REMOVED = "[number removed]"
            private val LONG_NUMBER = Regex("""\d{7,}""")
        }
    }
