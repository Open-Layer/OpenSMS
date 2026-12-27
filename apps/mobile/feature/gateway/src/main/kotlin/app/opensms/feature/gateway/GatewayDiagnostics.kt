package app.opensms.feature.gateway

import app.opensms.core.data.Operations
import app.opensms.core.data.Retention
import app.opensms.core.data.WebhookOutbox
import app.opensms.core.messaging.SendingSettings
import app.opensms.core.messaging.SimPool
import app.opensms.core.model.DiagnosticSource
import app.opensms.core.model.MessageStatus
import app.opensms.core.model.toAnswer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * The part of the diagnostic file about the API. See docs/adr/0033-functions-after-v1.md.
 *
 * Only settings, counts and codes. It never has the keys or their names, the addresses of the webhooks or of the
 * clients, the numbers, the texts or the references of the messages.
 */
internal class GatewayDiagnostics
    @Inject
    constructor(
        private val gateway: Gateway,
        private val settings: GatewaySettings,
        private val firebase: FirebaseLink,
        private val activity: ActivityFacts,
        private val sending: SendingFacts,
    ) : DiagnosticSource {
        override val order = 2
        override val title = "API"

        override suspend fun facts(): List<Pair<String, String>> {
            val options = settings.read()
            val status = firebase.status.value.name
            return listOf(
                "On" to options.enabled.toAnswer(),
                "Status" to gateway.status.value.code(),
                "Port" to options.port.toString(),
                "Through a VPN" to options.vpn.toAnswer(),
                "Starts with the phone" to options.startOnBoot.toAnswer(),
                "Reads all the messages" to options.history.toAnswer(),
                "Firebase" to status.lowercase(),
            ) + activity.read() + sending.read()
        }

        /** Without the addresses where the API is. */
        private fun GatewayStatus.code(): String =
            when (this) {
                GatewayStatus.Off -> "off"
                GatewayStatus.Starting -> "starting"
                GatewayStatus.NoNetwork -> "no_network"
                is GatewayStatus.Running -> "running"
                is GatewayStatus.PortInUse -> "port_in_use"
                GatewayStatus.Failed -> "failed"
            }
    }

/** What the API did, in numbers. */
internal class ActivityFacts
    @Inject
    constructor(
        private val keys: ApiKeys,
        private val webhooks: Webhooks,
        private val outbox: WebhookOutbox,
        private val operations: Operations,
    ) {
        suspend fun read(): List<Pair<String, String>> {
            val allKeys = keys.all.first()
            val allWebhooks = webhooks.all.first()
            val summaries = outbox.summaries.first()
            val stats = operations.stats()
            val statuses = MessageStatus.entries.filter { stats[it] > 0 }.map { "${it.name} ${stats[it]}" }
            val problems = outbox.deliveries(RECENT).first().mapNotNull { it.problem?.name }
            val errors = operations.events(onlyErrors = true, RECENT).first().mapNotNull { it.event.failure?.code() }
            val revoked = allKeys.count { it.revokedAt != null }
            return listOf(
                "Keys" to "${allKeys.size - revoked} active, $revoked revoked",
                "Webhooks" to "${allWebhooks.count { it.enabled }} on, ${allWebhooks.count { !it.enabled }} off",
                "Notices" to "${summaries.sumOf { it.waiting }} waiting, ${summaries.sumOf { it.failed }} failed",
                "Problems of the notices" to problems.counted(),
                "Messages" to statuses.joinToString().ifEmpty { NONE },
                "Errors of the messages" to errors.counted(),
            )
        }

        /** @return each code with how many times it appears, the most frequent first. */
        private fun List<String>.counted(): String =
            groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .joinToString { "${it.key} ${it.value}" }
                .ifEmpty { NONE }

        private companion object {
            const val NONE = "none"

            /** How many of the last notices and errors are counted. */
            const val RECENT = 500
        }
    }

/** How the user chose to send the messages of the API, and with which SIMs. Without their numbers or carriers. */
internal class SendingFacts
    @Inject
    constructor(
        private val sims: SimPool,
        private val sending: SendingSettings,
        private val retention: Retention,
    ) {
        suspend fun read(): List<Pair<String, String>> {
            val options = sending.read()
            val cards =
                sims.summaries.first().map { summary ->
                    val use = if (summary.sim.enabled) "used" else "not used"
                    "SIM ${summary.sim.slot + 1}" to "${summary.sim.status.name.lowercase()}, $use"
                }
            return listOf(
                "Seconds between messages" to options.interval.toString(),
                "Attempts for each message" to options.attempts.toString(),
                "Hours that a message waits for a SIM" to options.simWait.toString(),
                "Days that the activity is kept" to retention.days.first().toString(),
            ) + cards
        }
    }

@Module
@InstallIn(SingletonComponent::class)
internal interface GatewayDiagnosticsModule {
    @Binds
    @IntoSet
    fun gateway(source: GatewayDiagnostics): DiagnosticSource
}
