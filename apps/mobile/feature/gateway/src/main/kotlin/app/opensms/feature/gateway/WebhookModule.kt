package app.opensms.feature.gateway

import app.opensms.core.messaging.IncomingMessageListener
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(SingletonComponent::class)
internal interface WebhookModule {
    @Binds
    fun box(box: KeystoreBox): SecretBox

    @Binds
    fun transport(client: WebhookClient): WebhookTransport

    @Binds
    @IntoSet
    fun incomingMessageListener(forwarder: IncomingForwarder): IncomingMessageListener
}
