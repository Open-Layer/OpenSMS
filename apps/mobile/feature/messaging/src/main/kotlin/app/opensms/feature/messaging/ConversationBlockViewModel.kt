package app.opensms.feature.messaging

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.opensms.core.data.BlockedNumbers
import app.opensms.core.data.MessageRepository
import app.opensms.core.model.MessageAddress
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Whether the other end of a conversation is blocked.
 *
 * @property number the only other end, or `null` if the user cannot block it.
 * @property blocked whether Android discards the messages and the calls of [number].
 */
internal data class Blocking(
    val number: MessageAddress? = null,
    val blocked: Boolean = false,
)

/** Blocks the other end of a conversation. See docs/adr/0033-functions-after-v1.md. */
@HiltViewModel(assistedFactory = ConversationBlockViewModel.Factory::class)
internal class ConversationBlockViewModel
    @AssistedInject
    constructor(
        @Assisted conversationId: Long,
        repository: MessageRepository,
        private val blocked: BlockedNumbers,
    ) : ViewModel() {
        val state: StateFlow<Blocking> =
            combine(repository.conversation(conversationId), blocked.changes) { conversation, _ ->
                val number = conversation?.recipients?.singleOrNull()?.takeIf { blocked.available() }
                Blocking(number, number != null && blocked.isBlocked(number))
            }.catch {
                // The conversation already says that the messages could not be read.
                Log.w("OpenSMS", "The conversation could not be read: ${it.javaClass.simpleName}")
                emit(Blocking())
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_READY), Blocking())

        /**
         * Blocks or unblocks the other end. Android also rejects the calls of a blocked number.
         *
         * @return whether Android accepted it.
         */
        suspend fun setBlocked(block: Boolean): Boolean {
            val number = state.value.number ?: return false
            return if (block) blocked.block(number) else blocked.unblock(number)
        }

        @AssistedFactory
        interface Factory {
            fun create(conversationId: Long): ConversationBlockViewModel
        }
    }
