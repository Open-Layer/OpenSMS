package app.opensms.feature.messaging

import android.app.Application
import android.content.ContentValues
import android.provider.Telephony.Sms
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.data.ContactNames
import app.opensms.core.data.FakeContacts
import app.opensms.core.data.FakeMessageStore
import app.opensms.core.messaging.FakeMessaging
import app.opensms.core.model.DiagnosticSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** The user shares the diagnostic file with other people, so it must not have the data of anyone. */
@RunWith(RobolectricTestRunner::class)
class DiagnosticFileTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05.678Z"), ZoneOffset.UTC)

    @Test
    fun `the parts are in order, and one that fails does not hide the others`() =
        runTest {
            val broken =
                object : DiagnosticSource {
                    override val order = 1
                    override val title = "Broken"

                    override suspend fun facts() = error("It failed with +15555550100")
                }

            val text =
                DiagnosticFile(
                    setOf(source(2, "Last", "b" to "2"), broken, source(0, "First", "a" to "1")),
                    clock,
                ).create()

            assertEquals(
                """
                OpenSMS diagnostic file
                Created: 2026-01-02T03:04:05Z

                First
                  a: 1

                Broken
                  Not available: IllegalStateException

                Last
                  b: 2

                """.trimIndent(),
                text,
            )
        }

    @Test
    fun `a phone number never leaves in the file, also if a part writes it by mistake`() =
        runTest {
            val text =
                DiagnosticFile(
                    setOf(source(0, "Wrong", "Sender" to "+15555550100", "Port" to "8080")),
                    clock,
                ).create()

            assertFalse(text, "5555550100" in text)
            assertTrue(text, "  Sender: +${DiagnosticFile.REMOVED}\n" in text)
            assertTrue(text, "  Port: 8080\n" in text)
        }

    @Test
    fun `the parts of the app do not have the messages, the numbers or the contacts`() =
        runTest {
            FakeMessageStore.register()
            val contacts = FakeContacts.register(application)
            contacts[NUMBER] = NAME
            val values =
                ContentValues().apply {
                    put(Sms.ADDRESS, NUMBER)
                    put(Sms.BODY, TEXT)
                    put(Sms.DATE, 1)
                }
            application.contentResolver.insert(Sms.CONTENT_URI, values)
            val names = ContactNames(application)
            val messaging = FakeMessaging(application)
            val notifications =
                MessageNotifications(
                    application,
                    messaging.repositories.messages,
                    names,
                    messaging.sender,
                    messaging.mms,
                )
            val sources =
                setOf(
                    AppDiagnostics(application),
                    MessagingDiagnostics(messaging.access, notifications, names, messaging.sender),
                )

            val text = DiagnosticFile(sources, clock).create()

            listOf(NUMBER, "5550100", NAME, TEXT).forEach { assertFalse("The file has $it", it in text) }
            assertFalse(text, DiagnosticFile.REMOVED in text)
            listOf(
                "App and phone\n  Version: ",
                "  Build: ",
                "  Android: ",
                "Messages\n  Default messaging app: yes\n",
                "  Reads the contacts: yes\n",
                "  Sends real messages: no\n",
            ).forEach { assertTrue("$it is not in:\n$text", it in text) }
        }

    private fun source(
        order: Int,
        title: String,
        vararg facts: Pair<String, String>,
    ) = object : DiagnosticSource {
        override val order = order
        override val title = title

        override suspend fun facts() = facts.toList()
    }

    private companion object {
        const val NUMBER = "+15555550100"
        const val NAME = "Ana Morales"
        const val TEXT = "Your code is 4821"
    }
}
