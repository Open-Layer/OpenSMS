package app.opensms.feature.messaging

import app.opensms.core.messaging.IncomingMessageListener
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(SingletonComponent::class)
internal interface NotificationsModule {
    @Binds
    @IntoSet
    fun incomingMessageListener(notifications: MessageNotifications): IncomingMessageListener
}
