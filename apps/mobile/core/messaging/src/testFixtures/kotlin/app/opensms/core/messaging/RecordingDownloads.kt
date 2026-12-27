package app.opensms.core.messaging

import app.opensms.core.telephony.MmsDownloads
import app.opensms.core.telephony.MmsRequest

/** Remembers what the app asked the carrier, without asking anything. The test gives the results. */
class RecordingDownloads : MmsDownloads {
    val started = mutableListOf<MmsRequest>()
    val confirmed = mutableListOf<MmsRequest>()

    /** `false` as when Android refuses, for example without mobile data. */
    var accepts = true

    override suspend fun start(request: MmsRequest): Boolean {
        started += request
        return accepts
    }

    override suspend fun confirm(request: MmsRequest) {
        confirmed += request
    }
}
