package com.seirs.radar.external.simulator.handshake

internal sealed interface HandshakeAction<out Reply> {
    data object Echo : HandshakeAction<Nothing>
    data class Respond<Reply>(val reply: Reply) : HandshakeAction<Reply>
}

internal class Handshake<Reply : Any>(rules: List<HandshakeRule<Reply>>) {
    private val progresses = rules.map { Progress(it) }
    var complete = false
        private set

    fun receive(messageType: String, now: Long = System.nanoTime()): HandshakeAction<Reply>? {
        if (complete) return null
        val matches = progresses.mapNotNull { it.match(messageType, now) }
        complete = progresses.any { it.complete }
        return matches.firstNotNullOfOrNull { it.action?.takeIf { action -> action is HandshakeAction.Respond } }
            ?: matches.firstNotNullOfOrNull { it.action }
    }

    private class Progress<Reply : Any>(private val rule: HandshakeRule<Reply>) {
        private var startedAt: Long? = null
        private var next = 0
        private val seen = mutableSetOf<String>()
        var complete = false
            private set

        fun match(messageType: String, now: Long): ExpectedMessage<Reply>? {
            if (startedAt?.let { now - it >= rule.within.inWholeNanoseconds } == true) {
                startedAt = null
                next = 0
                seen.clear()
            }
            val required = rule.distinctRequired
            val message = if (required == null) {
                rule.messages[next].takeIf { it.messageType == messageType } ?: return null
            } else {
                if (messageType in seen) return null
                rule.messages.firstOrNull { it.messageType == messageType } ?: return null
            }
            if (startedAt == null) startedAt = now
            if (required == null) {
                next++
                complete = next == rule.messages.size
            } else {
                seen += messageType
                complete = seen.size == required
            }
            return message
        }
    }
}
