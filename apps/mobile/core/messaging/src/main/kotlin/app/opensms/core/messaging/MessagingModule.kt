package app.opensms.core.messaging

import app.opensms.core.telephony.IncomingMmsHandler
import app.opensms.core.telephony.IncomingSmsHandler
import app.opensms.core.telephony.MmsSendHandler
import app.opensms.core.telephony.SendReportHandler
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import java.time.Clock

@Module
@InstallIn(SingletonComponent::class)
internal interface MessagingModule {
    @Binds
    fun incomingSmsHandler(recorder: IncomingSmsRecorder): IncomingSmsHandler

    @Binds
    fun incomingMmsHandler(recorder: IncomingMmsRecorder): IncomingMmsHandler

    @Binds
    fun sendReportHandler(queue: SendQueue): SendReportHandler

    @Binds
    fun mmsSendHandler(outbox: MmsOutbox): MmsSendHandler

    @Binds
    fun simBalancer(balancer: RoundRobin): SimBalancer

    /** The other modules add the ones that they need. */
    @Multibinds
    fun incomingMessageListeners(): Set<IncomingMessageListener>

    companion object {
        @Provides
        fun clock(): Clock = Clock.systemUTC()
    }
}
