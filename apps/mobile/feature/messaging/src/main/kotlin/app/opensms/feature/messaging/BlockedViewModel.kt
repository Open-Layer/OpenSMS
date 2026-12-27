package app.opensms.feature.messaging

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.opensms.core.data.BlockedNumbers
import app.opensms.core.data.ContactNames
import app.opensms.core.model.MessageAddress
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** @property name the one of the contact, if the number is one and the app can read the contacts. */
internal data class BlockedItem(
    val number: MessageAddress,
    val name: String?,
)

/** The numbers that the user blocked. See docs/adr/0033-functions-after-v1.md. */
@HiltViewModel
internal class BlockedViewModel
    @Inject
    constructor(
        private val blocked: BlockedNumbers,
        private val contacts: ContactNames,
    ) : ViewModel() {
        /** The last one first. It is `null` while they load. */
        val numbers: StateFlow<List<BlockedItem>?> =
            combine(blocked.all, contacts.changes) { all, _ ->
                contacts.load(all)
                all.map { BlockedItem(it, contacts[it]) }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_READY), null)

        /** @return whether Android accepted it. It does not if [number] is not a phone number. */
        suspend fun block(number: String): Boolean {
            val address = number.toBlockable() ?: return false
            return blocked.block(address)
        }

        /** @return whether Android accepted it. */
        suspend fun unblock(number: MessageAddress): Boolean = blocked.unblock(number)
    }

/** @return the number that the user wrote, or `null` if it is not one. */
internal fun String.toBlockable(): MessageAddress? =
    trim().takeIf(String::isNotEmpty)?.let(::MessageAddress)?.takeIf {
        it.isNumber
    }
