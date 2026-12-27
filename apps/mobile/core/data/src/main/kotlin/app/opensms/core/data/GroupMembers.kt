package app.opensms.core.data

import app.opensms.core.model.IncomingMms
import app.opensms.core.model.MessageAddress

/**
 * The people of the conversation where an MMS goes, without the user.
 *
 * A message for several people is of a group, and the answers go to all of them. The carrier also writes the number of
 * the user among the recipients, so it has to be taken away. Without that, the user would write to themself.
 *
 * @param own the numbers of the SIMs of the phone. Many carriers do not write them in the SIM, and then nobody can
 *   know which one of the recipients is the user.
 * @return only the sender if it is not a group, or nobody if the sender is hidden.
 */
internal fun IncomingMms.people(own: List<MessageAddress>): List<MessageAddress> {
    val sender = sender
    // The only recipient is the user, whatever their number is.
    if (sender == null || recipients.size <= 1) return listOfNotNull(sender)
    val others = recipients.filterNot { recipient -> own.any { it.isSameNumber(recipient) } }
    return others.fold(listOf(sender)) { people, other ->
        if (people.any { it == other || it.isSameNumber(other) }) people else people + other
    }
}
