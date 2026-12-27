package app.opensms.core.telephony

import app.opensms.core.model.MmsLimits
import app.opensms.core.model.OutgoingMms
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/** Records the MMS instead of sending them, and reports them as sent. */
@Singleton
class FakeMmsSends internal constructor(
    private val handler: Provider<MmsSendHandler>,
    private val real: CarrierMmsSends,
    private val scope: CoroutineScope,
) : MmsSends {
    @Inject
    internal constructor(
        handler: Provider<MmsSendHandler>,
        real: CarrierMmsSends,
    ) : this(handler, real, CoroutineScope(Dispatchers.Default))

    private val recorded = mutableListOf<OutgoingMms>()

    val messages: List<OutgoingMms>
        get() = synchronized(recorded) { recorded.toList() }

    override val sendsRealMessages = false

    /** The real ones, so that the screens behave as in a release build. */
    override fun limits(subscriptionId: Int?): MmsLimits = real.limits(subscriptionId)

    override fun supports(type: String): Boolean = real.supports(type)

    override suspend fun send(message: OutgoingMms): Handover {
        synchronized(recorded) { recorded += message }
        scope.launch {
            delay(REPORT_MILLIS)
            handler.get().onSent(message.id, failure = null)
        }
        return Handover.Accepted
    }

    private companion object {
        const val REPORT_MILLIS = 1_000L
    }
}
