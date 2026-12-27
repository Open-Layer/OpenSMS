package app.opensms.feature.gateway

import app.opensms.core.data.Operations
import app.opensms.core.messaging.ApiFile
import app.opensms.core.messaging.ApiFiles
import app.opensms.core.messaging.ConversationMessage
import io.ktor.http.BadContentTypeFormatException
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.route
import javax.inject.Inject

/**
 * To read the files of the MMS. The ones that were sent through the API can always be read, and the others only while
 * the user allows reading the history. The contract is in docs/openapi.yaml.
 */
internal class AttachmentsApi
    @Inject
    constructor(
        private val files: ApiFiles,
        private val operations: Operations,
        private val settings: GatewaySettings,
    ) {
        fun install(route: Route) {
            route.route("/v1/messages/{id}/attachments/{attachmentId}") {
                answer(HttpMethod.Get to { call.respond(find(call)) })
            }
        }

        private suspend fun find(call: ApplicationCall): ApiFile {
            val position = call.parameters["attachmentId"]?.toIntOrNull() ?: 0
            val mmsId = call.id.takeIf { it.startsWith(ConversationMessage.MMS_ID) }
            val file =
                if (mmsId == null) {
                    operations.message(call.id) ?: throw messageNotFound()
                    files.ofApi(call.id, position)
                } else {
                    settings.checkHistory()
                    files.ofPhone(phoneId(mmsId), position)
                }
            return file ?: throw Problem(
                HttpStatusCode.NotFound,
                "attachment_not_found",
                "The message has no file with this identifier, or the phone does not keep it anymore",
            )
        }

        private suspend fun phoneId(mmsId: String): Long =
            mmsId.removePrefix(ConversationMessage.MMS_ID).toLongOrNull()?.takeIf { files.hasMms(it) }
                ?: throw messageNotFound()

        /** Whoever sent the file chose its name and its type, so a browser must never open it by itself. */
        private suspend fun ApplicationCall.respond(file: ApiFile) {
            val name =
                file.name
                    .orEmpty()
                    .filter { it in SAFE }
                    .ifEmpty { "file" }
            val disposition = ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, name)
            response.header(HttpHeaders.ContentDisposition, disposition.toString())
            respondBytes(file.data, file.contentType())
        }

        private fun ApiFile.contentType(): ContentType =
            try {
                ContentType.parse(type).withoutParameters()
            } catch (_: BadContentTypeFormatException) {
                ContentType.Application.OctetStream
            }

        private companion object {
            val SAFE = ('a'..'z') + ('A'..'Z') + ('0'..'9') + listOf('-', '_', '.', ' ')
        }
    }
