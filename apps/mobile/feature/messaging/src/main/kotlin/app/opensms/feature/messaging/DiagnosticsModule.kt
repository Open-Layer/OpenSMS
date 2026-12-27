package app.opensms.feature.messaging

import app.opensms.core.model.DiagnosticSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** The parts of the diagnostic file that this module knows. The API adds its own. */
@Module
@InstallIn(SingletonComponent::class)
internal interface DiagnosticsModule {
    @Binds
    @IntoSet
    fun app(source: AppDiagnostics): DiagnosticSource

    @Binds
    @IntoSet
    fun messaging(source: MessagingDiagnostics): DiagnosticSource
}
