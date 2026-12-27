package app.opensms.core.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.model.DeliveryProblem
import app.opensms.core.model.FailureReason
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageId
import app.opensms.core.model.MessageStatus
import app.opensms.core.model.WebhookEvent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WebhookOutboxTest {
    private val repositories = InMemoryRepositories(ApplicationProvider.getApplicationContext<Application>())
    private val outbox = repositories.outbox
    private var ids = 0
    private var time = 10L

    @Test
    fun `each change is one event, and the operation finishes once`() =
        runTest {
            add("whk")
            val (first, second) = operation("op", messages = 2)
            change(first, MessageStatus.PROCESSING)
            change(first, MessageStatus.SUBMITTED, slot = 1)
            collect()
            change(first, MessageStatus.SENT, slot = 1)
            change(second, MessageStatus.UNKNOWN)
            collect()
            // The report arrives after the operation finished.
            change(first, MessageStatus.DELIVERED, slot = 1)
            collect()
            collect()

            val all = deliveries()
            assertEquals(
                listOf(
                    WebhookEvent.SUBMITTED,
                    WebhookEvent.SENT,
                    WebhookEvent.FAILED,
                    WebhookEvent.COMPLETED,
                    WebhookEvent.DELIVERED,
                ),
                all.map { it.event },
            )
            assertEquals("Each event has its identifier", 5, all.map { it.eventId }.toSet().size)
            val next = checkNotNull(outbox.next("whk", time))
            assertEquals(
                listOf(first, MessageStatus.SUBMITTED, 1, "+15555550100", "order"),
                next.run { listOf(messageId, status, slot, number, reference) },
            )
            val completed = all.single { it.event == WebhookEvent.COMPLETED }
            assertNull(completed.changeId)
        }

    @Test
    fun `an operation finishes again if the user retries a message`() =
        runTest {
            add("whk", events = setOf(WebhookEvent.COMPLETED))
            val (message) = operation("op")
            change(message, MessageStatus.FAILED)
            collect()
            change(message, MessageStatus.QUEUED)
            collect()
            assertEquals(1, deliveries().size)

            change(message, MessageStatus.SENT)
            collect()
            assertEquals(2, deliveries().size)
        }

    @Test
    fun `each webhook receives only what it wants`() =
        runTest {
            add("all")
            add("sent", events = setOf(WebhookEvent.SENT))
            add("off", enabled = false)
            add("requested", always = false)
            add("new")
            repositories.webhooks.save(checkNotNull(repositories.webhooks.find("new")).copy(createdAt = 1_000))
            val (message) = operation("op")
            change(message, MessageStatus.SENT)
            collect()

            val received = deliveries().groupBy({ it.webhookId }, { it.event })
            assertEquals(
                mapOf(
                    "all" to listOf(WebhookEvent.SENT, WebhookEvent.COMPLETED),
                    "sent" to listOf(WebhookEvent.SENT),
                ),
                received,
            )
            val events = deliveries().filter { it.event == WebhookEvent.SENT }.map { it.eventId }
            assertEquals("It is the same event for both", 1, events.toSet().size)
        }

    @Test
    fun `a webhook created while the events are being prepared does not lose them`() =
        runTest {
            val (message) = operation("op")
            val busy =
                repositories.outboxAfter {
                    add("whk")
                    change(message, MessageStatus.SENT)
                }
            busy.collectOnce { "evt_${ids++}" }

            assertEquals(listOf(WebhookEvent.SENT, WebhookEvent.COMPLETED), deliveries().map { it.event })
        }

    @Test
    fun `a webhook deleted while the events are being prepared does not stop the others`() =
        runTest {
            add("deleted")
            add("whk", events = setOf(WebhookEvent.SENT))
            val (message) = operation("op")
            change(message, MessageStatus.SENT)
            repositories.outboxAfter { repositories.webhooks.delete("deleted") }.collectOnce { "evt_${ids++}" }

            assertEquals(listOf("whk"), deliveries().map { it.webhookId })
        }

    @Test
    fun `a request can choose the address of its events`() =
        runTest {
            add("site", url = "https://example.com/", always = true)
            add("orders", url = "https://example.com/orders", always = false)
            add("other", url = "https://other.example.com/")
            val callback = "https://example.com/orders/1?key=2"
            val (message) = operation("op", callback = callback)
            change(message, MessageStatus.DELIVERED)
            collect()

            val received =
                deliveries()
                    .filter {
                        it.event == WebhookEvent.DELIVERED
                    }.associate { it.webhookId to it.url }
            assertEquals(mapOf("site" to null, "orders" to callback, "other" to null), received)
        }

    @Test
    fun `only the addresses that the user authorized are allowed`() =
        runTest {
            add("orders", url = "https://example.com/orders")
            add("off", url = "https://off.example.com/", enabled = false)

            assertEquals(true, repositories.operations.allowsCallback("https://example.com/orders/1"))
            listOf(
                "https://example.com/",
                "https://off.example.com/",
                "http://192.168.1.1/",
                "https://example.com/orders/../admin",
                "other",
            ).forEach { assertEquals(it, false, repositories.operations.allowsCallback(it)) }
        }

    @Test
    fun `the messages that the user wrote on the phone are private`() =
        runTest {
            add("whk")
            FakeMessageStore.register()
            val message = MessageRecord(id = "own", segments = 1, createdAt = 10)
            repositories.outgoing.add(message, MessageAddress("+15555550101"), "hello", null)
            change("own", MessageStatus.SENT)
            collect()

            assertEquals(emptyList<DeliveryRecord>(), deliveries())
        }

    @Test
    fun `the log of the webhooks has 7 days at most`() =
        runTest {
            add("whk", events = setOf(WebhookEvent.COMPLETED))
            val (message) = operation("op")
            change(message, MessageStatus.SENT)
            collect()

            val delivery = deliveries().single()
            outbox.update(delivery.copy(nextAttemptAt = null, problem = DeliveryProblem.TIMEOUT))
            assertEquals(
                listOf(WebhookSummary("whk", waiting = 0, failed = 1, lastDelivery = null)),
                outbox.summaries.first(),
            )
            repositories.retention.deleteOld(30 + 7 * DAY)
            assertEquals(emptyList<DeliveryRecord>(), deliveries())
            assertEquals(
                "op",
                repositories.operations
                    .find("op")
                    ?.record
                    ?.id,
            )
        }

    @Test
    fun `a pending event protects its operation from the retention`() =
        runTest {
            add("whk", events = setOf(WebhookEvent.COMPLETED))
            repositories.retention.setDays(1)
            val (message) = operation("op")
            // The message waited for more than one day.
            time = DAY
            change(message, MessageStatus.SENT)
            collect()
            val delivery = deliveries().single()

            repositories.retention.deleteOld(DAY + 20)
            assertEquals(
                "op",
                repositories.operations
                    .find("op")
                    ?.record
                    ?.id,
            )

            outbox.update(delivery.copy(nextAttemptAt = null))
            repositories.retention.deleteOld(DAY + 20)
            assertNull(repositories.operations.find("op"))
        }

    @Test
    fun `an SMS that arrives is only for the webhooks that asked for these messages`() =
        runTest {
            add("all")
            add("in", events = setOf(WebhookEvent.RECEIVED), always = false)
            add("out", events = WebhookEvent.entries.filter { it.outgoing }.toSet())
            add("off", enabled = false)

            assertEquals(2, outbox.addIncoming(MessageId(MessageId.Type.SMS, 7), time = 20) { "evt_in" })

            val created = deliveries()
            assertEquals(listOf("all", "in"), created.map { it.webhookId })
            created.forEach {
                assertEquals(
                    listOf("evt_in", WebhookEvent.RECEIVED, 7L, null, 20L, 20L),
                    it.run { listOf(eventId, event, smsId, operationId, createdAt, nextAttemptAt) },
                )
            }
            // What the next one has to say comes from the message store, not from here.
            val next = checkNotNull(outbox.next("in", now = 20))
            assertEquals(listOf(null, null, null), next.run { listOf(messageId, number, reference) })

            outbox.forgetIncoming("in")
            assertEquals(listOf("all"), deliveries().map { it.webhookId })
        }

    @Test
    fun `an SMS that arrives is not an event if nobody asked for these messages`() =
        runTest {
            add("out", events = WebhookEvent.entries.filter { it.outgoing }.toSet())

            assertEquals(0, outbox.addIncoming(MessageId(MessageId.Type.SMS, 7), time = 20) { "evt_in" })

            assertEquals(emptyList<DeliveryRecord>(), deliveries())
        }

    private suspend fun collect() = outbox.collectOnce { "evt_${ids++}" }

    private suspend fun deliveries() = outbox.deliveries(100).first().reversed()

    private suspend fun add(
        id: String,
        url: String = "https://example.com/$id",
        events: Set<WebhookEvent> = WebhookEvent.entries.toSet(),
        always: Boolean = true,
        enabled: Boolean = true,
    ) = repositories.webhooks.save(WebhookRecord(id, url, "secret", events.toText(), always, enabled, createdAt = 0))

    /** @return the identifiers of its messages. */
    private suspend fun operation(
        id: String,
        messages: Int = 1,
        callback: String? = null,
    ): List<String> {
        val operation =
            OperationRecord(id, "hello", "order", client = "x", callbackUrl = callback, createdAt = 10)
        val list =
            List(messages) {
                MessageRecord("$id-$it", id, "+1555555010$it", segments = 1, createdAt = 10)
            }
        repositories.outgoing.add(operation, list)
        return list.map { it.id }
    }

    private suspend fun change(
        id: String,
        status: MessageStatus,
        slot: Int? = null,
    ) {
        val message = checkNotNull(repositories.outgoing.find(id))
        val failure = FailureReason.UNSPECIFIED.takeIf { status == MessageStatus.FAILED }
        repositories.outgoing.changeStatus(
            message.copy(status = status, failure = failure, simSlot = slot, updatedAt = ++time),
        )
    }

    private companion object {
        const val DAY = Operations.DAY
    }
}
