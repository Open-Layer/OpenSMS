package app.opensms.feature.gateway

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.data.FakeMessageStore
import app.opensms.core.data.Retention
import app.opensms.core.messaging.ApiClient
import app.opensms.core.messaging.SendOptions
import app.opensms.core.messaging.SendRequest
import app.opensms.core.model.DeliveryProblem
import app.opensms.core.model.FailureReason
import app.opensms.core.model.WebhookEvent
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The user shares the diagnostic file with other people, so it must not have the data of anyone. */
@RunWith(RobolectricTestRunner::class)
class GatewayDiagnosticsTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val test = TestGateway(application)
    private val repositories = test.repositories
    private val messaging = test.messaging
    private val gateway =
        Gateway(application, test.settings, LocalNetworks(application), messaging.access, test.keys, test.api)
    private val firebase = FirebaseLink(test.firebase, test.settings, GoogleRegistry(application))
    private var ids = 0
    private val diagnostics =
        GatewayDiagnostics(
            gateway,
            test.settings,
            firebase,
            ActivityFacts(test.keys, test.webhooks, repositories.outbox, repositories.operations),
            SendingFacts(messaging.pool, messaging.settings, repositories.retention),
        )

    @Before
    fun prepare() {
        FakeMessageStore.register()
    }

    @Test
    fun `a new phone has the settings and no activity`() =
        runTest {
            assertEquals(
                mapOf(
                    "On" to "no",
                    "Status" to "off",
                    "Port" to "8080",
                    "Through a VPN" to "no",
                    "Starts with the phone" to "no",
                    "Reads all the messages" to "no",
                    "Firebase" to "off",
                    "Keys" to "0 active, 0 revoked",
                    "Webhooks" to "0 on, 0 off",
                    "Notices" to "0 waiting, 0 failed",
                    "Problems of the notices" to "none",
                    "Messages" to "none",
                    "Errors of the messages" to "none",
                    "Seconds between messages" to "10",
                    "Attempts for each message" to "5",
                    "Hours that a message waits for a SIM" to "24",
                    "Days that the activity is kept" to Retention.DEFAULT.toString(),
                ),
                diagnostics.facts().toMap(),
            )
        }

    @Test
    fun `it counts what happened, without keys, names, addresses, numbers, texts or references`() =
        runTest {
            val key = test.createKey(KEY_NAME)
            val revoked = test.createKey("Old $KEY_NAME")
            repositories.keys.all
                .first()
                .last()
                .let { test.keys.revoke(it.id) }
            test.settings.update { it.copy(enabled = true, port = 9000, history = true) }
            val secret = test.webhooks.create(WebhookDraft(WEBHOOK, WebhookEvent.entries.toSet(), always = true))
            messaging.rejectWith(FailureReason.INVALID_MESSAGE)
            val options = SendOptions(reference = REFERENCE, callbackUrl = null)
            messaging.api.send(SendRequest(listOf(NUMBER), TEXT, options, ApiClient(CLIENT, keyId = null)))
            messaging.sendDue()
            val collecting = backgroundScope.launch { repositories.outbox.collect { "evt_${ids++}" } }
            val delivery =
                repositories.outbox
                    .deliveries(1)
                    .first { it.isNotEmpty() }
                    .single()
            collecting.cancelAndJoin()
            repositories.outbox.update(delivery.copy(nextAttemptAt = null, problem = DeliveryProblem.TIMEOUT))

            val facts = diagnostics.facts().toMap()

            assertEquals("yes" to "9000", facts["On"] to facts["Port"])
            assertEquals("yes", facts["Reads all the messages"])
            assertEquals("1 active, 1 revoked", facts["Keys"])
            assertEquals("1 on, 0 off", facts["Webhooks"])
            assertEquals("TIMEOUT 1", facts["Problems of the notices"])
            assertEquals("invalid_message 1", facts["Errors of the messages"])
            assertEquals("FAILED 1", facts["Messages"])
            // The one of the message failed, and the one of the request still waits.
            assertEquals("1 waiting, 1 failed", facts["Notices"])
            val file = facts.entries.joinToString("\n") { "${it.key}: ${it.value}" }
            listOf(key, revoked, secret, KEY_NAME, "example.com", "token", NUMBER, "5550101", TEXT, REFERENCE, CLIENT)
                .forEach { assertFalse("The file has $it", it in file) }
        }

    private companion object {
        const val KEY_NAME = "Shop of Ana"
        const val WEBHOOK = "https://hooks.example.com/sms?token=abc"
        const val NUMBER = "+15555550101"
        const val TEXT = "Your code is 4821"
        const val REFERENCE = "order-of-luis"
        const val CLIENT = "192.168.1.9"
    }
}
