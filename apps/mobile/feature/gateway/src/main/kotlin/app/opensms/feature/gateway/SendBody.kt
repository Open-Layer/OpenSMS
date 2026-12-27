package app.opensms.feature.gateway

import app.opensms.core.data.WebAddress
import app.opensms.core.messaging.ApiClient
import app.opensms.core.messaging.SendOptions
import app.opensms.core.messaging.SendRequest
import app.opensms.core.messaging.SendResult
import app.opensms.core.model.OutgoingAttachment
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Reads what a client wants to send. It fails with a [Problem] if something is not valid. */
internal suspend fun ApplicationCall.receiveRequest(): SendRequest {
    val key = request.headers[IDEMPOTENCY_KEY]?.also(::checkIdempotencyKey)
    val client = ApiClient(request.local.remoteAddress, apiKeyId)
    if (!hasFiles()) return receiveObject().toRequest(client, key)
    return receiveFiles().run { message.toRequest(client, key, files) }
}

internal fun checkIdempotencyKey(key: String) {
    if (!KEY.matches(key)) {
        throw Problem(
            HttpStatusCode.BadRequest,
            "invalid_idempotency_key",
            "Use from 1 to 255 visible ASCII characters",
        )
    }
}

/**
 * It is the same for the requests of the network and for the ones of Firebase.
 *
 * @param files only the ones of the network can have them. Then, the text is optional.
 */
internal fun JsonObject.toRequest(
    client: ApiClient,
    key: String?,
    files: List<OutgoingAttachment> = emptyList(),
): SendRequest {
    if (!FIELDS.containsAll(keys)) throw invalid("unknown_field", "The valid fields are ${FIELDS.joinToString()}")
    return SendRequest(
        recipients = recipients(),
        text = if (files.isEmpty()) message() else optional("message") { message() }.orEmpty(),
        options = SendOptions(slot(), reference(), callbackUrl(), scheduledAt()),
        client = client,
        key = key,
        attachments = files,
    )
}

/** One number or a list. If a number is not valid, only that one is rejected. */
private fun JsonObject.recipients(): List<String> {
    val to = get("to")
    val numbers = if (to is JsonArray) to.map { it.text() } else listOf(to.text())
    val valid = numbers.filterNotNull().filter { it.length <= MAX_NUMBER }
    if (valid.isEmpty() || valid.size < numbers.size) {
        throw invalid("invalid_recipient", "\"to\" must be a number such as +15555550100, or a list of them")
    }
    return valid
}

private fun JsonObject.message(): String =
    get("message").text()?.takeIf { it.isNotBlank() && NULL_CHARACTER !in it }
        ?: throw invalid("invalid_message", "\"message\" must be a string that is not blank")

private fun JsonObject.slot(): Int? =
    optional("slot") {
        (it as? JsonPrimitive)?.takeIf { value -> !value.isString }?.intOrNull
            ?: throw invalid("invalid_slot", "\"slot\" must be 0 for the first SIM, or 1 for the second one")
    }

private fun JsonObject.reference(): String? =
    optional("reference") {
        it.text()?.takeIf { text -> text.isNotBlank() && text.length <= MAX_REFERENCE }
            ?: throw invalid("invalid_reference", "\"reference\" must be a string of $MAX_REFERENCE characters at most")
    }

/** Whether the user authorized it is checked later. */
private fun JsonObject.callbackUrl(): String? =
    optional("callbackUrl") {
        it.text()?.takeIf { text -> WebAddress.parse(text) != null }
            ?: throw invalid("invalid_callback", "\"callbackUrl\" must be a complete address of HTTP or HTTPS")
    }

/** Whether it is a possible date is checked later, because the repeated requests can arrive after it. */
private fun JsonObject.scheduledAt(): Long? =
    optional("scheduledAt") {
        it.text()?.let(::parseDate)
            ?: throw invalid("invalid_date", "\"scheduledAt\" must be a date with its time zone, such as $DATE_EXAMPLE")
    }

/** With `null`, it is as if the client did not write it. */
private fun <T> JsonObject.optional(
    name: String,
    read: (JsonElement) -> T,
): T? = get(name)?.takeIf { it != JsonNull }?.let(read)

private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

@Suppress("CyclomaticComplexMethod") // It is only a list.
internal fun SendResult.Rejected.problem(): Problem =
    when (this) {
        SendResult.Rejected.KEY_REUSED -> {
            invalid("idempotency_key_reused", "This Idempotency-Key was used with another content")
        }

        SendResult.Rejected.SIM_UNAVAILABLE -> {
            invalid("sim_not_available", "There is no SIM ready in this slot")
        }

        SendResult.Rejected.SIM_DISABLED -> {
            invalid("sim_disabled", "The user does not let the API use the SIM of this slot")
        }

        SendResult.Rejected.CALLBACK_NOT_ALLOWED -> {
            invalid("callback_not_allowed", "The user has to add the address of \"callbackUrl\" to the webhooks first")
        }

        SendResult.Rejected.INVALID_DATE -> {
            invalid(
                "invalid_date",
                "\"scheduledAt\" already passed on the clock of the phone, or is more than a year away",
            )
        }

        SendResult.Rejected.TOO_MANY_PARTS -> {
            invalid("message_too_long", "The text does not fit in one message, of 255 parts at most")
        }

        SendResult.Rejected.FILE_NOT_SUPPORTED -> {
            invalid(
                "attachment_not_supported",
                "An MMS can have photos, videos, sounds and contacts. Each part needs its Content-Type",
            )
        }

        SendResult.Rejected.FILES_TOO_LARGE -> {
            invalid("attachments_too_large", "The files and the text do not fit in what the carrier accepts")
        }

        SendResult.Rejected.INVALID_FILE -> {
            invalid("invalid_attachment", "The phone cannot read one of the pictures")
        }

        SendResult.Rejected.INVALID_NUMBER -> {
            invalid("invalid_recipient", "\"to\" is not a valid number. Use the E.164 format, such as +15555550100")
        }

        SendResult.Rejected.EMERGENCY_NUMBER -> {
            invalid("emergency_number", "The API never sends to emergency numbers")
        }

        SendResult.Rejected.SPECIAL_NUMBER -> {
            invalid("destination_not_allowed", "The user has to allow short codes and premium numbers on the phone")
        }

        SendResult.Rejected.NO_VALID_NUMBER -> {
            invalid("no_valid_recipient", "The API cannot send to any number of the list")
        }

        SendResult.Rejected.UNAVAILABLE -> {
            Problem(
                HttpStatusCode.ServiceUnavailable,
                "phone_not_ready",
                "OpenSMS must be the default messaging app. Repeat the request with the same Idempotency-Key",
            )
        }
    }

internal fun invalid(
    code: String,
    title: String,
) = Problem(HttpStatusCode.UnprocessableEntity, code, title)

private const val IDEMPOTENCY_KEY = "Idempotency-Key"
private const val NULL_CHARACTER = '\u0000'
private const val MAX_NUMBER = 64
private const val MAX_REFERENCE = 255
private val FIELDS = setOf("to", "message", "slot", "reference", "callbackUrl", "scheduledAt")
private val KEY = Regex("[!-~]{1,255}")
