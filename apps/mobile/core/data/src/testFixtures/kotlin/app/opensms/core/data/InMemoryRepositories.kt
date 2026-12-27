package app.opensms.core.data

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.opensms.core.model.WebhookEvent

/** Repositories without files. The messages are in the [FakeMessageStore] that the test registers. */
class InMemoryRepositories(
    context: Context,
) {
    private val database =
        Room
            .inMemoryDatabaseBuilder<GatewayDatabase>(context)
            .setDriver(AndroidSQLiteDriver())
            .addAutoMigrationSpec(MoveSettings(context))
            .build()

    val webhooks = WebhookStore(database.webhooks())
    val outbox = WebhookOutbox(database.deliveries())
    val operations = Operations(database.operations(), webhooks)
    val files = WaitingFiles(context)
    val outgoing =
        OutgoingRepository(database.messages(), database.operations(), SmsStore(context), MmsStore(context), files)
    val messages = MessageRepository(context, outgoing)
    val mmsHistory = MmsHistory(context, database.messages())
    val history = MessageHistory(context, database.messages(), mmsHistory)
    val settings = SettingsStore(database.settings())
    val sims = SimStore(database.sims())
    val keys = ApiKeyStore(database.keys())
    val audit = AuditLog(database.audit())
    val retention = Retention(settings, database.operations(), database.keys(), database.audit(), database.deliveries())

    /** @return an outbox where [action] happens just before each time that it prepares the events. */
    fun outboxAfter(action: suspend () -> Unit): WebhookOutbox {
        val deliveries = database.deliveries()
        val late =
            object : DeliveryDao by deliveries {
                override suspend fun collect(
                    create: (List<WebhookRecord>, Change, WebhookEvent) -> List<DeliveryRecord>,
                ) {
                    action()
                    deliveries.collect(create)
                }
            }
        return WebhookOutbox(late)
    }
}
