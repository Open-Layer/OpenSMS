package app.opensms.feature.gateway

import app.opensms.core.data.HistoryAttachment
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put

/** The files of an MMS, without their content. */
internal fun List<HistoryAttachment>.toJson() =
    buildJsonArray {
        forEach { file ->
            addJsonObject {
                put("attachmentId", file.position.toString())
                put("type", file.type)
                put("name", file.name)
                put("size", file.size)
            }
        }
    }
