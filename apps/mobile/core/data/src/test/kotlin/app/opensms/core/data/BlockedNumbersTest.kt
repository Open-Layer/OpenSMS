package app.opensms.core.data

import android.app.Application
import android.content.ContentValues
import android.provider.BlockedNumberContract
import androidx.test.core.app.ApplicationProvider
import app.opensms.core.model.MessageAddress
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BlockedNumbersTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val list = FakeBlockedList.register()
    private val blocked = BlockedNumbers(application)

    @Test
    fun `a number is blocked until the user unblocks it`() =
        runTest {
            assertTrue(blocked.available())
            assertFalse(blocked.isBlocked(ANA))

            assertTrue(blocked.block(ANA))
            assertTrue(blocked.isBlocked(ANA))
            assertFalse(blocked.isBlocked(LUIS))

            assertTrue(blocked.unblock(ANA))
            assertFalse(blocked.isBlocked(ANA))
            assertEquals(emptyList<String>(), list.blocked)
        }

    @Test
    fun `the list has the last number first, and each one only once`() =
        runTest {
            blocked.block(ANA)
            blocked.block(LUIS)
            blocked.block(LUIS)

            assertEquals(listOf(LUIS, ANA), blocked.all.first())
        }

    @Test
    fun `the list is read again when another app blocks a number`() =
        runTest {
            val lists = lists()
            assertEquals(emptyList<MessageAddress>(), lists.receive())

            application.contentResolver.insert(
                BlockedNumberContract.BlockedNumbers.CONTENT_URI,
                ContentValues().apply { put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, ANA.value) },
            )

            assertEquals(listOf(ANA), lists.receive())
        }

    @Test
    fun `the list is read again after unblocking, although Android does not announce it`() =
        runTest {
            blocked.block(ANA)
            val lists = lists()
            assertEquals(listOf(ANA), lists.receive())

            blocked.unblock(ANA)

            assertEquals(emptyList<MessageAddress>(), lists.receive())
        }

    @Test
    fun `without the messaging role nothing is blocked and nothing fails`() =
        runTest {
            blocked.block(ANA)
            list.allowed = false

            assertFalse(blocked.isBlocked(ANA))
            assertFalse(blocked.block(LUIS))
            assertFalse(blocked.unblock(ANA))
            assertEquals(emptyList<MessageAddress>(), blocked.all.first())
            assertEquals(listOf(ANA.value), list.blocked)
        }

    @Test
    fun `a user who cannot block numbers knows it`() =
        runTest {
            list.supported = false

            assertFalse(blocked.available())
        }

    /** Each list that a screen would show, in order. */
    private fun TestScope.lists(): ReceiveChannel<List<MessageAddress>> =
        Channel<List<MessageAddress>>(Channel.UNLIMITED).also { channel ->
            backgroundScope.launch { blocked.all.collect(channel::send) }
        }

    private companion object {
        val ANA = MessageAddress("+15555550100")
        val LUIS = MessageAddress("+15555550101")
    }
}
