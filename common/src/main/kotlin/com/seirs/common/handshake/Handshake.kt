package com.seirs.common.handshake

sealed interface HandshakeAction {
    data object Echo : HandshakeAction
    data class Respond(val messageId: String) : HandshakeAction
}

class Handshake(rules: List<HandshakeRule>) {
    private val progresses = rules.map { Progress(it) }
    var complete = false
        private set

    fun receive(messageId: String, now: Long = System.nanoTime()): HandshakeAction? {
        if (complete) return null
        val matches = progresses.mapNotNull { it.match(messageId, now) }
        complete = progresses.any { it.complete }
        return matches.firstNotNullOfOrNull { it.action?.takeIf { action -> action is HandshakeAction.Respond } }
            ?: matches.firstNotNullOfOrNull { it.action }
    }

    private class Progress(private val rule: HandshakeRule) {
        private var startedAt: Long? = null
        private var next = 0
        private val seen = mutableSetOf<String>()
        var complete = false
            private set

        fun match(messageId: String, now: Long): ExpectedMessage? {
            if (startedAt?.let { now - it >= rule.within.inWholeNanoseconds } == true) {
                startedAt = null
                next = 0
                seen.clear()
            }
            val required = rule.distinctRequired
            val message = if (required == null) {
                rule.messages[next].takeIf { it.messageId == messageId } ?: return null
            } else {
                if (messageId in seen) return null
                rule.messages.firstOrNull { it.messageId == messageId } ?: return null
            }
            if (startedAt == null) startedAt = now
            if (required == null) {
                next++
                complete = next == rule.messages.size
            } else {
                seen += messageId
                complete = seen.size == required
            }
            return message
        }
    }
}
