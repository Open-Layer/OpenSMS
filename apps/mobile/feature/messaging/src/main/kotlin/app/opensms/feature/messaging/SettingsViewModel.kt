package app.opensms.feature.messaging

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.opensms.core.data.BlockedNumbers
import app.opensms.core.data.ContactNames
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * @property notifications whether the user finds out about the new messages.
 * @property contacts whether the names of the contacts can be read.
 */
internal data class Access(
    val notifications: Boolean,
    val contacts: Boolean,
)

@HiltViewModel
internal class SettingsViewModel
    @Inject
    constructor(
        private val contacts: ContactNames,
        private val notifications: MessageNotifications,
        blockedNumbers: BlockedNumbers,
    ) : ViewModel() {
        private val _access = MutableStateFlow(read())
        val access: StateFlow<Access> = _access

        /** How many numbers the user blocked, or `null` if this user cannot block numbers or they are not loaded. */
        val blocked: StateFlow<Int?> =
            flow { if (blockedNumbers.available()) emitAll(blockedNumbers.all.map { it.size }) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_READY), null)

        /** Android does not announce the changes of the permissions, so call it when the app is visible again. */
        fun checkAccess() {
            contacts.checkAccess()
            _access.value = read()
        }

        private fun read() = Access(notifications.enabled, contacts.allowed)
    }
