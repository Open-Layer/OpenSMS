package app.opensms.core.data

import app.opensms.core.model.IncomingMms
import app.opensms.core.model.MessageAddress
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GroupMembersTest {
    @Test
    fun `a message for one person is only of its sender, although the number of the user is unknown`() {
        assertEquals(listOf(ANA), mms(ANA, listOf(ME)).people(own = emptyList()))
        assertEquals(listOf(ANA), mms(ANA, emptyList()).people(own = listOf(ME)))
    }

    @Test
    fun `a group has everyone except the user`() {
        assertEquals(listOf(ANA, LUIS, EVA), mms(ANA, listOf(ME, LUIS, EVA)).people(own = listOf(ME)))
        // With two SIMs, both numbers are of the user.
        assertEquals(listOf(ANA, LUIS), mms(ANA, listOf(ME, LUIS, EVA)).people(own = listOf(ME, EVA)))
    }

    @Test
    fun `the same person is there once, although the number is written in another way`() {
        val local = MessageAddress("(555) 555-0101")

        assertEquals(
            listOf(ANA, LUIS),
            mms(ANA, listOf(ME, LUIS, local, ANA)).people(own = listOf(MessageAddress("5555550199"))),
        )
    }

    @Test
    fun `a message for two people where the other one is the user is not a group`() {
        // Some carriers write the sender among the recipients.
        assertEquals(listOf(ANA), mms(ANA, listOf(ME, ANA)).people(own = listOf(ME)))
    }

    @Test
    fun `without the number of the user, everyone is in the group`() {
        assertEquals(listOf(ANA, ME, LUIS), mms(ANA, listOf(ME, LUIS)).people(own = emptyList()))
    }

    @Test
    fun `if the sender is hidden, there is nobody to answer to`() {
        assertEquals(emptyList<MessageAddress>(), mms(null, listOf(ME, LUIS)).people(own = listOf(ME)))
    }

    private fun mms(
        sender: MessageAddress?,
        recipients: List<MessageAddress>,
    ) = IncomingMms(sender, recipients, subject = null, sentAt = 0, messageId = null, parts = emptyList())

    private companion object {
        val ME = MessageAddress("+15555550199")
        val ANA = MessageAddress("+15555550100")
        val LUIS = MessageAddress("+15555550101")
        val EVA = MessageAddress("+15555550102")
    }
}
