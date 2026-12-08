package com.seirs.radar.external.mry

internal data class MryEndpoint(val host: String, val port: Int) {
    init {
        require(host.isNotBlank()) { "MRY host must be nonblank" }
        require(port in 1..65535) { "MRY port must be between 1 and 65535" }
    }
}
