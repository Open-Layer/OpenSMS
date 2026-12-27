package app.opensms.feature.messaging

import android.app.Application
import android.content.ContentValues
import android.provider.Telephony.Sms
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.data.BlockedNumbers
import app.opensms.core.data.ContactNames
import app.opensms.core.data.ConversationMms
import app.opensms.core.data.ConversationSims
import app.opensms.core.data.FakeBlockedList
import app.opensms.core.data.FakeContacts
import app.opensms.core.data.FakeMessageStore
import app.opensms.core.data.MessageSearch
import app.opensms.core.messaging.FakeMessaging
import app.opensms.core.model.ContactNumber
import app.opensms.core.model.IncomingMms
import app.opensms.core.model.MessageAddress
import app.opensms.core.model.MessageStatus
import app.opensms.core.model.MmsLimits
import app.opensms.core.model.MmsPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MessagingViewModelsTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val provider = FakeMessageStore.register()
    private val contacts = FakeContacts.register(application)
    private val names = ContactNames(application)
    private val blockedList = FakeBlockedList.register()
    private val blocked = BlockedNumbers(application)
    private val messaging = FakeMessaging(application)
    private val messages = messaging.repositories.messages
    private val notifications =
        MessageNotifications(application, messages, names, messaging.sender, messaging.mms)
    private val viewModels = mutableListOf<ViewModel>()

    @Before
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    /**
     * A test can end before the work of its view models, which comes back to the main dispatcher from other threads.
     * It must finish first, because that dispatcher cannot change while it is in use.
     */
    @After
    fun resetMain() {
        val work = viewModels.map { it.viewModelScope.coroutineContext.job }
        runBlocking { work.forEach { it.cancelAndJoin() } }
        Dispatchers.resetMain()
    }

    @Test
    fun `the list shows the names of the contacts and the other numbers`() =
        runTest {
            contacts[ANA] = "Ana"
            insertSms(ANA, date = 2)
            insertSms(LUIS, date = 1)

            val (ana, luis) = conversations().state.ready { it.isNotEmpty() }

            assertEquals("Ana" to ANA, ana.title to ana.number)
            assertEquals(LUIS to null, luis.title to luis.number)
        }

    @Test
    fun `a long list ends with all its names`() =
        runTest {
            repeat(50) { index ->
                val number = "+155555501${index.toString().padStart(2, '0')}"
                contacts[number] = "Contact $index"
                insertSms(number, date = index.toLong())
            }

            val items = conversations().state.ready { items -> items.all { it.number != null } }

            assertEquals(List(50) { "Contact ${49 - it}" }, items.map { it.title })
        }

    @Test
    fun `an empty store is not an error`() =
        runTest {
            assertEquals(emptyList<ConversationItem>(), conversations().state.ready())
        }

    @Test
    fun `it can read again after an error`() =
        runTest {
            insertSms(ANA, date = 1)
            provider.failQueries = true
            val viewModel = conversations()
            assertEquals(LoadState.Failed, viewModel.state.first { it != LoadState.Loading })

            provider.failQueries = false
            viewModel.state.launchIn(backgroundScope)
            viewModel.retry()

            assertEquals(1, viewModel.state.ready().size)
        }

    @Test
    fun `a long conversation loads older messages little by little`() =
        runTest {
            val total = ConversationViewModel.PAGE + 1
            repeat(total) { insertSms(ANA, date = it.toLong()) }
            val viewModel = conversation()
            viewModel.state.launchIn(backgroundScope)
            assertEquals(
                ConversationViewModel.PAGE,
                viewModel.state
                    .ready()
                    .messages.size,
            )

            viewModel.loadMore()
            // Scrolling can ask again before the messages arrive.
            viewModel.loadMore()

            assertEquals(
                total,
                viewModel.state
                    .ready { it.messages.size > ConversationViewModel.PAGE }
                    .messages.size,
            )
        }

    @Test
    fun `a conversation shows who it is with, and is empty after deleting it`() =
        runTest {
            insertSms(ANA, date = 1)
            val viewModel = conversation()
            viewModel.state.launchIn(backgroundScope)
            assertEquals(ANA, viewModel.state.ready().title)
            assertNull(viewModel.state.ready().number)

            viewModel.deleteConversation()

            viewModel.state.ready { it.messages.isEmpty() }
        }

    @Test
    fun `a message appears in the conversation as soon as it is sent`() =
        runTest {
            insertSms(ANA, date = 1)
            val viewModel = conversation()
            viewModel.state.launchIn(backgroundScope)
            viewModel.state.ready()

            assertTrue(viewModel.send("On my way"))

            val newest =
                viewModel.state
                    .ready { it.messages.size == 2 }
                    .messages
                    .first()
            assertEquals("On my way" to MessageStatus.SUBMITTED, newest.text to newest.status)
        }

    @Test
    fun `it is not possible to answer to a sender with letters`() =
        runTest {
            insertSms("BANK", date = 1)
            val viewModel = conversation()
            viewModel.state.launchIn(backgroundScope)

            assertNull(viewModel.state.ready().recipient)
            assertFalse(viewModel.send("hello"))
            assertEquals(0, messaging.sent.size)
        }

    @Test
    fun `it finds the contacts to write to`() =
        runTest {
            contacts[ANA] = "Ana"
            contacts[LUIS] = "Luis"
            val viewModel = newMessage()
            viewModel.search("an")

            val found = viewModel.suggestions.first { it.isNotEmpty() }

            assertEquals(listOf(ContactNumber("Ana", MessageAddress(ANA))), found)
        }

    @Test
    fun `each person receives a separate message`() =
        runTest {
            val viewModel = newMessage()

            val result = viewModel.send(listOf(MessageAddress(ANA), MessageAddress(LUIS)), "hello")

            assertEquals(emptyList<MessageAddress>(), result.failed)
            // There is not only one conversation to open.
            assertNull(result.conversationId)
            assertEquals(listOf(ANA to "hello", LUIS to "hello"), messaging.sent.map { it.recipient.value to it.text })
            assertEquals(2, conversations().state.ready { it.size == 2 }.size)
        }

    @Test
    fun `the user knows who did not get the message`() =
        runTest {
            messaging.loseRole()
            val viewModel = newMessage()
            val both = listOf(MessageAddress(ANA), MessageAddress(LUIS))

            assertEquals(both, viewModel.send(both, "hello").failed)
            assertEquals(both, viewModel.send(both, "hello", asGroup = true).failed)
            assertEquals(0, messaging.sentMms.size)
            assertEquals(0, messaging.sent.size)
        }

    @Test
    fun `a group receives one message, and its conversation says who is in it`() =
        runTest {
            contacts[ANA] = "Ana"
            val both = listOf(MessageAddress(ANA), MessageAddress(LUIS))

            val result = newMessage().send(both, "hello all", asGroup = true)

            val sent = messaging.sentMms.single()
            assertEquals(both to "hello all", sent.recipients to sent.text)
            assertEquals(0, messaging.sent.size)
            val state = conversation(id = checkNotNull(result.conversationId)).state.ready()
            assertTrue(state.group)
            assertEquals(both.toSet(), state.writable.toSet())
            assertEquals(setOf("Ana", LUIS), state.people.map { it.name }.toSet())
            assertEquals("Ana, $LUIS", state.title)
            assertNull(state.recipient)
            // The list shows its text, which Android does not give with the conversation.
            val item = conversations().state.ready { items -> items.any { it.lastMms != null } }.single()
            assertEquals("hello all", item.lastMms?.text)
        }

    @Test
    fun `each message of a group says who wrote it, with the name of the contact`() =
        runTest {
            contacts[ANA] = "Ana"
            val people = listOf(MessageAddress(ANA), MessageAddress(LUIS))
            val id = messages.conversationWith(people)
            receiveInGroup("1", ANA, "I am Ana", date = 1_000)
            receiveInGroup("2", LUIS, "I am Luis", date = 2_000)

            val state = conversation(id).state.ready()

            assertEquals(
                listOf(LUIS to "I am Luis", "Ana" to "I am Ana"),
                state.messages.map {
                    state.senderOf(it) to
                        it.text
                },
            )
        }

    @Test
    fun `there is no group if the carrier does not allow it, or not for so many people`() =
        runTest {
            val viewModel = newMessage()
            assertFalse(viewModel.canGroup(1))
            assertTrue(viewModel.canGroup(2))
            messaging.mmsLimits = MmsLimits(maxRecipients = 2)
            assertFalse(viewModel.canGroup(3))
            messaging.mmsLimits = MmsLimits(groups = false)
            assertFalse(viewModel.canGroup(2))

            // The user asked for a group with the previous SIM. They receive separate messages, as the screen says.
            viewModel.send(listOf(MessageAddress(ANA), MessageAddress(LUIS)), "hello", asGroup = true)

            assertEquals(2 to 0, messaging.sent.size to messaging.sentMms.size)
        }

    @Test
    fun `it finds messages and conversations`() =
        runTest {
            contacts[ANA] = "Ana"
            insertSms(ANA, date = 1)
            insertSms(LUIS, date = 2, text = "Say hi to Ana")
            val viewModel = closing(SearchViewModel(messages, MessageSearch(application, names), names))
            viewModel.results.launchIn(backgroundScope)
            assertNull(viewModel.results.ready())

            viewModel.search("ana")

            val found = checkNotNull(viewModel.results.ready { it != null })
            assertEquals(listOf("Ana"), found.conversations.map { it.title })
            assertEquals(
                listOf(LUIS to "Say hi to Ana"),
                found.messages.map { (it, item) -> item.title to it.message.text },
            )
        }

    @Test
    fun `an old message that was found is loaded with the ones after it`() =
        runTest {
            val total = ConversationViewModel.PAGE * 2
            repeat(total) { insertSms(ANA, date = it.toLong()) }

            val shown =
                conversation(foundSmsId = 1)
                    .state
                    .ready()
                    .messages

            assertEquals(total, shown.size)
        }

    @Test
    fun `a number is blocked and unblocked from its conversation`() =
        runTest {
            insertSms(ANA, date = 1)
            val viewModel = blocking()
            viewModel.state.launchIn(backgroundScope)
            assertEquals(Blocking(MessageAddress(ANA)), viewModel.state.first { it.number != null })

            assertTrue(viewModel.setBlocked(true))
            viewModel.state.first { it.blocked }
            assertEquals(listOf(ANA), blockedList.blocked)

            assertTrue(viewModel.setBlocked(false))
            viewModel.state.first { !it.blocked }
            assertEquals(emptyList<String>(), blockedList.blocked)
        }

    @Test
    fun `a sender with letters can be blocked too`() =
        runTest {
            insertSms("BANK", date = 1)
            val viewModel = blocking()
            viewModel.state.launchIn(backgroundScope)
            viewModel.state.first { it.number != null }

            assertTrue(viewModel.setBlocked(true))

            assertEquals(listOf("BANK"), blockedList.blocked)
        }

    @Test
    fun `a user who cannot block numbers does not see the option`() =
        runTest {
            blockedList.supported = false
            insertSms(ANA, date = 1)
            conversation().state.ready()
            val viewModel = blocking()
            viewModel.state.launchIn(backgroundScope)

            assertFalse(viewModel.setBlocked(true))
            assertEquals(Blocking(), viewModel.state.value)
            assertNull(closing(SettingsViewModel(names, notifications, blocked)).blocked.first())
        }

    @Test
    fun `the option is still there if the blocked numbers cannot be read`() =
        runTest {
            blockedList.allowed = false
            insertSms(ANA, date = 1)
            val viewModel = blocking()
            viewModel.state.launchIn(backgroundScope)

            assertEquals(Blocking(MessageAddress(ANA)), viewModel.state.first { it.number != null })
            assertFalse(viewModel.setBlocked(true))
        }

    @Test
    fun `the blocked numbers have the names of the contacts`() =
        runTest {
            contacts[ANA] = "Ana"
            val viewModel = closing(BlockedViewModel(blocked, names))
            viewModel.numbers.launchIn(backgroundScope)

            assertTrue(viewModel.block(ANA))
            assertTrue(viewModel.block(" $LUIS "))
            assertFalse(viewModel.block("not a number"))

            val listed = viewModel.numbers.first { it?.size == 2 }
            assertEquals(listOf(LUIS to null, ANA to "Ana"), listed?.map { it.number.value to it.name })

            assertTrue(viewModel.unblock(MessageAddress(ANA)))
            assertEquals(listOf(LUIS), viewModel.numbers.first { it?.size == 1 }?.map { it.number.value })
        }

    @Test
    fun `the settings say how many numbers are blocked`() =
        runTest {
            val viewModel = closing(SettingsViewModel(names, notifications, blocked))
            viewModel.blocked.launchIn(backgroundScope)
            assertEquals(0, viewModel.blocked.first { it != null })

            blocked.block(MessageAddress(ANA))

            assertEquals(1, viewModel.blocked.first { it == 1 })
        }

    private fun conversations() =
        closing(
            ConversationsViewModel(
                messages,
                names,
                ConversationDetails(
                    names,
                    ConversationSims(application),
                    ConversationMms(application),
                    messaging.sender,
                ),
                notifications,
            ),
        )

    /** From someone in the group of Ana and Luis, whose recipients are the other one and the user. */
    private suspend fun receiveInGroup(
        id: String,
        sender: String,
        text: String,
        date: Long,
    ) {
        val recipients = listOf("+15555550199", if (sender == ANA) LUIS else ANA).map(::MessageAddress)
        val parts = listOf(MmsPart("text/plain", null, text = text))
        val mms = IncomingMms(MessageAddress(sender), recipients, subject = null, sentAt = date, messageId = id, parts)
        messaging.mmsStore.saveDownloaded(noticeId = 0, mms, date, own = listOf(MessageAddress("+15555550199")))
    }

    private fun conversation(
        id: Long = 1,
        foundSmsId: Long? = null,
    ) = closing(
        ConversationViewModel(
            id,
            foundSmsId,
            messages,
            names,
            messaging.sender,
            notifications,
        ),
    )

    private fun blocking() = closing(ConversationBlockViewModel(1, messages, blocked))

    private fun newMessage() = closing(NewMessageViewModel(messages, names, messaging.sender, messaging.mms))

    /** Stops the view model at the end of the test. */
    private fun <T : ViewModel> closing(viewModel: T): T = viewModel.also(viewModels::add)

    private suspend fun <T> Flow<LoadState<T>>.ready(condition: (T) -> Boolean = { true }): T =
        (first { it is LoadState.Ready && condition(it.value) } as LoadState.Ready).value

    private fun insertSms(
        address: String,
        date: Long,
        text: String = "hello",
    ) {
        val values =
            ContentValues().apply {
                put(Sms.ADDRESS, address)
                put(Sms.BODY, text)
                put(Sms.DATE, date)
            }
        application.contentResolver.insert(Sms.CONTENT_URI, values)
    }

    private companion object {
        const val ANA = "+15555550100"
        const val LUIS = "+15555550101"
    }
}
