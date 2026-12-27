package app.opensms.core.messaging

import android.app.Application
import android.app.role.RoleManager
import app.opensms.core.data.AttachmentFiles
import app.opensms.core.data.InMemoryRepositories
import app.opensms.core.data.MmsStore
import app.opensms.core.model.FailureReason
import app.opensms.core.model.MmsLimits
import app.opensms.core.model.OutgoingMessage
import app.opensms.core.model.OutgoingMms
import app.opensms.core.telephony.EmergencyNumbers
import app.opensms.core.telephony.Handover
import app.opensms.core.telephony.MmsSendHandler
import app.opensms.core.telephony.SimCards
import app.opensms.core.telephony.SimMonitor
import app.opensms.core.telephony.SmsRole
import org.robolectric.Shadows.shadowOf
import java.time.Clock

/** The queue with simulated messages. The app starts as the default one. */
class FakeMessaging(
    private val application: Application,
    val repositories: InMemoryRepositories = InMemoryRepositories(application),
    private val clock: Clock = Clock.systemUTC(),
) {
    private val roles = shadowOf(application.getSystemService(RoleManager::class.java))
    private val sims = SimCards(application)
    private val timer = QueueTimer(application, clock)

    val pool = SimPool(sims, SimMonitor(application, sims), repositories.sims, SimTurns(RoundRobin(), timer), timer)

    val transport = RecordingTransport()
    val sent: List<OutgoingMessage> get() = transport.sent
    val mmsSends = RecordingMmsSends()
    val settings = SendingSettings(repositories.settings)
    val queue = newQueue()
    val destinations = DestinationSettings(repositories.settings, repositories.audit, clock)
    val access = MessagingAccess(SmsRole(application))
    val mmsStore = MmsStore(application)
    private val mmsOutbox = MmsOutbox(mmsStore, mmsSends, access, queue, clock)
    val sender = MessageSender(queue, repositories.outgoing, repositories.messages, sims, transport, mmsOutbox)
    val mms = MmsSender(mmsOutbox, sender)

    /** The MMS that were handed to Android, for the tests of the modules that do not know the carrier. */
    val sentMms: List<OutgoingMms> get() = mmsSends.sent

    /** What the carrier accepts in an MMS. */
    var mmsLimits: MmsLimits
        get() = mmsSends.limits
        set(value) {
            mmsSends.limits = value
        }
    val downloads = RecordingDownloads()
    val downloader = MmsDownloader(IncomingMmsRecorder(mmsStore, downloads, emptySet(), sims, clock))

    /** Where the results of the MMS arrive, as when Android reports them. */
    val mmsHandler: MmsSendHandler get() = mmsOutbox
    val history = ApiHistory(repositories.history, repositories.mmsHistory, sender)
    val files =
        ApiFiles(
            AttachmentFiles(application),
            mmsSends,
            pool,
            repositories.operations,
            repositories.mmsHistory,
            repositories.files,
        )
    val api = newApi(queue)

    init {
        roles.addAvailableRole(RoleManager.ROLE_SMS)
        holdRole()
    }

    /** As after a restart of the app. */
    fun newQueue() =
        SendQueue(
            repositories.outgoing,
            QueueTransport(transport, mmsSends),
            SmsRole(application),
            pool,
            settings,
            timer,
        )

    fun newApi(queue: SendQueue = newQueue()): ApiMessages {
        val numbers = PhoneNumbers(destinations, Destinations(EmergencyNumbers(application)))
        return ApiMessages(queue, repositories.operations, sender, numbers, pool, files, clock)
    }

    /** Sends what the API has to send now, as while it is on. */
    suspend fun sendDue() {
        queue.apiOpen = true
        queue.step()
    }

    /** @param reason `null` to accept the messages again. */
    fun rejectWith(reason: FailureReason?) {
        transport.handover = reason?.let(Handover::Rejected) ?: Handover.Accepted
    }

    fun holdRole() = roles.addHeldRole(RoleManager.ROLE_SMS)

    fun loseRole() = roles.removeHeldRole(RoleManager.ROLE_SMS)
}
