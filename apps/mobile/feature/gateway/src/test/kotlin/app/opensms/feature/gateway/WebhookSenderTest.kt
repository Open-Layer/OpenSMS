package app.opensms.feature.gateway

import android.app.AlarmManager
import android.app.Application
import android.provider.Telephony.Sms
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.data.DeliveryRecord
import app.opensms.core.data.FakeMessageStore
import app.opensms.core.data.MmsStore
import app.opensms.core.data.SmsStore
import app.opensms.core.data.WebAddress
import app.opensms.core.messaging.ApiClient
import app.opensms.core.messaging.SendOptions
import app.opensms.core.messaging.SendRequest
import app.opensms.core.messaging.SendResult
import app.opensms.core.model.AuditAction
import app.opensms.core.model.DeliveryProblem
import app.opensms.core.model.FailureReason
import app.opensms.core.model.IncomingMms
import app.opensms.core.model.IncomingSms
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MmsDownload
import app.opensms.core.model.MmsNotice
import app.opensms.core.model.MmsPart
import app.opensms.core.model.WebhookEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** The systems are simulated, and also the messages. */
@RunWith(RobolectricTestRunner::class)
class WebhookSenderTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val clock = TestClock()
    private val gateway = TestGateway(application, clock)
    private val repositories = gateway.repositories
    private val timer = WebhookTimer(application, clock)
    private val transport = RecordingWebhooks()
    private val sender =
        WebhookSender(
            gateway.webhooks,
            repositories.outbox,
            EventBodies(repositories.operations, gateway.messaging.history),
            TestBox,
            transport,
            timer,
        )
    private val forwarder = IncomingForwarder(gateway.settings, repositories.outbox, gateway.messaging.history, clock)
    private val all = WebhookEvent.entries.toSet()
    private val incoming = setOf(WebhookEvent.RECEIVED)

    @Before
    fun prepare() {
        FakeMessageStore.register()
    }

    @Test
    fun `a system receives the signed events that the document describes`() =
        run {
            val secret = gateway.webhooks.create(WebhookDraft("https://example.com/sms", all, always = true))
            gateway.messaging.rejectWith(FailureReason.INVALID_MESSAGE)
            val operation = send("+15555550101")

            val failed = transport.next()
            assertEquals("https://example.com/sms", failed.url)
            val message = failed.json()
            assertEquals(
                listOf("message.failed", operation, "+15555550101", "FAILED", "invalid_message", "order-1"),
                listOf("event", "operationId", "to", "status", "errorCode", "reference").map { message.text(it) },
            )
            assertEquals("2026-01-01T00:00:00.000Z", message.text("timestamp"))
            assertEquals(message.text("eventId"), failed.headers["webhook-id"])
            val time = checkNotNull(failed.headers["webhook-timestamp"]).toLong()
            assertEquals(clock.instant().epochSecond, time)
            val signature = sign(secret, message.text("eventId"), time, failed.body)
            assertEquals(signature, failed.headers["webhook-signature"])
            assertEquals("The text never leaves the phone", false, "private" in failed.body)

            val finished = transport.next()
            assertEquals("operation.completed" to "FAILED", finished.json().run { text("event") to text("status") })
            val contract = Contract()
            contract.checkEvent("message", failed.body)
            contract.checkEvent("operation", finished.body)
            assertEquals(setOf("message", "operation", "received"), contract.webhooks)
        }

    @Test
    fun `a system that asked for it receives the SMS that arrive, with their text`() =
        run {
            turnOnApi()
            gateway.webhooks.create(WebhookDraft("https://example.com/in", incoming, always = false))
            gateway.webhooks.create(WebhookDraft("https://example.com/out", all - incoming, always = true))
            val smsId = receive("+15555550199", "Your code is 1234")

            val event = transport.next()
            assertEquals("https://example.com/in", event.url)
            val message = event.json()
            assertEquals(
                listOf("message.received", "sms-$smsId", "+15555550199", "Your code is 1234"),
                listOf("event", "messageId", "from", "message").map { message.text(it) },
            )
            assertEquals("2026-01-01T00:00:00.000Z", message.text("timestamp"))
            assertEquals(message.text("eventId"), event.headers["webhook-id"])
            Contract().checkEvent("received", event.body)
            // The log does not keep the number or the text.
            val log = delivery { it.attempts == 1 }
            assertEquals(listOf(smsId, null, null), log.run { listOf(this.smsId, operationId, problem) })
            assertNull(transport.sent.tryReceive().getOrNull())
        }

    @Test
    fun `an MMS is announced with its files, but without their content`() =
        run {
            turnOnApi()
            gateway.webhooks.create(WebhookDraft("https://example.com/in", incoming, always = false))
            val mmsId = receiveMms(recipients = 1)

            val event = transport.next()
            val message = event.json()
            assertEquals(
                listOf("message.received", "mms-$mmsId", "+15555550199", "Look"),
                listOf("event", "messageId", "from", "message").map { message.text(it) },
            )
            val file = """{"attachmentId":"1","type":"image/jpeg","name":"photo.jpg","size":3}"""
            assertEquals("[$file]", message.getValue("attachments").toString())
            Contract().checkEvent("received", event.body)
            val log = delivery { it.attempts == 1 }
            assertEquals(listOf(null, mmsId, null), log.run { listOf(smsId, this.mmsId, problem) })
        }

    @Test
    fun `the MMS of a group, and the ones that were not downloaded, are not announced`() =
        run {
            turnOnApi()
            gateway.webhooks.create(WebhookDraft("https://example.com/in", incoming, always = false))

            receiveMms(recipients = 2)
            val store = MmsStore(application)
            val notice = checkNotNull(store.saveNotice(notice()))
            forwarder.onMmsStored(checkNotNull(store.setFailed(notice, MmsDownload.FAILED, clock.millis())))

            assertEquals(emptyList<DeliveryRecord>(), repositories.outbox.deliveries(1).first())
        }

    private fun notice() =
        MmsNotice(SENDER, "http://mmsc/1", "T1", expiresAt = 0, receivedAt = clock.millis(), subscriptionId = null)

    /** @return the identifier of the MMS in the message store, as after the phone downloads it. */
    private suspend fun receiveMms(recipients: Int): Long {
        val store = MmsStore(application)
        val parts = listOf(MmsPart("text/plain", null, text = "Look"), MmsPart("image/jpeg", "photo.jpg", data = PHOTO))
        val people = List(recipients) { MessageAddress("+1555555019$it") }
        val mms = IncomingMms(SENDER, people, subject = null, sentAt = clock.millis(), messageId = "id", parts = parts)
        val id = checkNotNull(store.saveDownloaded(checkNotNull(store.saveNotice(notice())), mms, clock.millis()))
        forwarder.onMmsStored(id)
        return id
    }

    @Test
    fun `an SMS that the user deleted is not sent, and nobody tries again`() =
        run {
            turnOnApi()
            gateway.webhooks.create(WebhookDraft("https://example.com/in", incoming, always = false))
            transport.answer = WebhookAnswer(503, DeliveryProblem.REJECTED)
            val smsId = receive("+15555550199", "Your code is 1234")
            transport.next()
            delivery { it.attempts == 1 }

            application.contentResolver.delete(Sms.CONTENT_URI, "${Sms._ID} = $smsId", null)
            clock.now += Duration.ofSeconds(10)
            timer.ring()

            val gone = delivery { it.attempts == 2 }
            assertEquals(DeliveryProblem.MESSAGE_DELETED to null, gone.problem to gone.nextAttemptAt)
            assertNull(transport.sent.tryReceive().getOrNull())
        }

    @Test
    fun `the SMS that arrive while the API is off are never sent`() =
        run {
            gateway.webhooks.create(WebhookDraft("https://example.com/in", incoming, always = false))

            receive("+15555550199", "Your code is 1234")
            turnOnApi()

            assertEquals(emptyList<DeliveryRecord>(), repositories.outbox.deliveries(1).first())
        }

    @Test
    fun `a system that stops receiving the SMS that arrive does not get the ones that waited`() =
        run {
            turnOnApi()
            val draft = WebhookDraft("https://example.com/in", incoming + WebhookEvent.SENT, always = false)
            gateway.webhooks.create(draft)
            val id =
                repositories.webhooks.all
                    .first()
                    .single()
                    .id
            transport.answer = WebhookAnswer(503, DeliveryProblem.REJECTED)
            receive("+15555550199", "Your code is 1234")
            transport.next()
            delivery { it.attempts == 1 }

            gateway.webhooks.change(id, draft.copy(events = setOf(WebhookEvent.SENT)))

            assertEquals(emptyList<DeliveryRecord>(), repositories.outbox.deliveries(1).first())
            assertEquals(
                listOf(AuditAction.FORWARDING_OFF, AuditAction.WEBHOOK_CHANGED, AuditAction.FORWARDING_ON),
                repositories.audit
                    .events(3)
                    .first()
                    .map { it.action },
            )
        }

    @Test
    fun `an event that did not arrive is sent again later, with the same identifier`() =
        run {
            gateway.webhooks.create(
                WebhookDraft("https://example.com/sms", setOf(WebhookEvent.SUBMITTED), always = true),
            )
            transport.answer = WebhookAnswer(503, DeliveryProblem.REJECTED)
            send("+15555550101")
            val first = transport.next().json()
            val waiting = delivery { it.attempts == 1 }
            assertEquals(listOf(503, DeliveryProblem.REJECTED), waiting.run { listOf(answer, problem) })
            assertEquals(clock.millis() + 10_000, waiting.nextAttemptAt)

            transport.answer = WebhookAnswer(200)
            clock.now += Duration.ofSeconds(10)
            timer.ring()
            assertEquals(first, transport.next().json())
            val received = delivery { it.attempts == 2 }
            assertEquals(listOf(200, null, null), received.run { listOf(answer, problem, nextAttemptAt) })
        }

    @Test
    fun `the phone wakes up for a long wait`() =
        run {
            gateway.webhooks.create(
                WebhookDraft("https://example.com/sms", setOf(WebhookEvent.SUBMITTED), always = true),
            )
            transport.answer = WebhookAnswer(500, DeliveryProblem.REJECTED)
            send("+15555550101")
            listOf(10L, 30L).forEachIndexed { i, wait ->
                delivery { it.attempts == i + 1 }
                clock.now += Duration.ofSeconds(wait)
                timer.ring()
            }
            val expected = checkNotNull(delivery { it.attempts == 3 }.nextAttemptAt)
            assertEquals(clock.millis() + 120_000, expected)
            // The pause of the webhook after a failure.
            clock.now += Duration.ofSeconds(5)
            timer.ring()

            val alarms = shadowOf(application.getSystemService(AlarmManager::class.java))
            // The queue of the messages has its own alarm.
            withTimeout(TIMEOUT) { while (alarms.scheduledAlarms.none { it.triggerAtMs == expected }) delay(10) }
        }

    @Test
    fun `a request can choose where to receive its events`() =
        run {
            gateway.webhooks.create(WebhookDraft("https://example.com/sms", all, always = false))
            send("+15555550101")
            val id = send("+15555550102", callback = "https://example.com/sms/2?a=b")

            val event = transport.next()
            assertEquals("https://example.com/sms/2?a=b" to id, event.url to event.json().text("operationId"))
        }

    @Test
    fun `without its secret, an event does not leave the phone`() =
        run {
            val draft = WebhookDraft("https://example.com/sms", setOf(WebhookEvent.SUBMITTED), always = true)
            gateway.webhooks.create(draft)
            val webhook =
                repositories.webhooks.all
                    .first()
                    .single()
            repositories.webhooks.save(webhook.copy(secret = "lost"))
            send("+15555550101")

            assertEquals(DeliveryProblem.NO_SECRET, delivery { it.attempts == 1 }.problem)
            assertNull(transport.sent.tryReceive().getOrNull())
        }

    @Test
    fun `an event waits longer after each failure, and one day at most`() {
        val rejected = WebhookAnswer(500, DeliveryProblem.REJECTED)
        val lost = WebhookAnswer(problem = DeliveryProblem.NO_CONNECTION)
        assertEquals(listOf(10L, 30, 120, 600, 1_800, 3_600, 10_800, 10_800), waits(rejected).take(8))
        assertEquals(listOf(10L, 30, 120, 300, 300), waits(lost).take(5))
        listOf(rejected, lost).forEach {
            val total = waits(it).sum()
            assertEquals("$total", true, total in 20 * 3_600..24 * 3_600)
        }
        assertEquals(listOf(1L, 2, 4, 256, 300, 300), listOf(1, 2, 3, 9, 10, 1_000).map { pauseAfter(it) / 1_000 })
    }

    /** @return the seconds between the attempts of an event that never arrives. */
    private fun waits(answer: WebhookAnswer): List<Long> {
        val start =
            DeliveryRecord(webhookId = "", eventId = "", event = WebhookEvent.SENT, operationId = "", createdAt = 0)
        val attempts = generateSequence(start) { last -> last.nextAttemptAt?.let { last.after(answer, it) } }
        return attempts.mapNotNull { it.nextAttemptAt }.zipWithNext { a, b -> (b - a) / 1_000 }.toList()
    }

    private fun run(test: suspend CoroutineScope.() -> Unit) =
        runBlocking {
            val service = launch(Dispatchers.Default) { sender.run() }
            test()
            service.cancelAndJoin()
        }

    private suspend fun send(
        to: String,
        callback: String? = null,
    ): String {
        val options = SendOptions(reference = "order-1", callbackUrl = callback)
        val request = SendRequest(listOf(to), "private", options, ApiClient("192.168.1.9", keyId = null))
        val result = gateway.messaging.api.send(request) as SendResult.Accepted
        gateway.messaging.sendDue()
        return result.operation.record.id
    }

    private suspend fun turnOnApi() = gateway.settings.update { it.copy(enabled = true) }

    /** @return the identifier of the SMS in the message store, as after Android delivers it. */
    private suspend fun receive(
        from: String,
        text: String,
    ): Long {
        val sms = IncomingSms(MessageAddress(from), text, clock.millis(), clock.millis(), subscriptionId = null)
        val smsId = checkNotNull(SmsStore(application).saveIncoming(sms))
        forwarder.onStored(smsId)
        return smsId
    }

    private suspend fun delivery(condition: (DeliveryRecord) -> Boolean): DeliveryRecord {
        val deliveries = repositories.outbox.deliveries(1)
        val found = withTimeout(TIMEOUT) { deliveries.first { list -> list.singleOrNull()?.let(condition) == true } }
        return checkNotNull(found.singleOrNull()).also { assertNotNull(it) }
    }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    private class Post(
        val url: String,
        val headers: Map<String, String>,
        val body: String,
    ) {
        fun json() = Json.parseToJsonElement(body).jsonObject
    }

    private class RecordingWebhooks : WebhookTransport {
        @Volatile
        var answer = WebhookAnswer(200)
        val sent = Channel<Post>(Channel.UNLIMITED)

        suspend fun next(): Post = withTimeout(TIMEOUT) { sent.receive() }

        override suspend fun post(
            address: WebAddress,
            headers: Map<String, String>,
            body: String,
        ): WebhookAnswer {
            sent.send(Post(address.toString(), headers, body))
            return answer
        }
    }

    private companion object {
        const val TIMEOUT = 20_000L
        val SENDER = MessageAddress("+15555550199")
        val PHOTO = byteArrayOf(1, 2, 3)
    }
}
