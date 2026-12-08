package com.seirs.common.handshake

import kotlin.time.Duration

internal data class ExpectedMessage(
    val messageId: String,
    val action: HandshakeAction?,
)

class Expectations internal constructor() {
    private val messages = mutableListOf<ExpectedMessage>()

    fun expect(messageId: String, action: HandshakeAction? = null) {
        require(messageId.isNotBlank()) { "Expected message ID must be nonblank" }
        require(action !is HandshakeAction.Respond || action.messageId.isNotBlank()) { "Response message ID must be nonblank" }
        messages += ExpectedMessage(messageId, action)
    }

    internal fun snapshot(): List<ExpectedMessage> = messages.toList()
}

class HandshakeRule internal constructor(
    internal val within: Duration,
    internal val messages: List<ExpectedMessage>,
    internal val distinctRequired: Int?,
)

class HandshakeRules internal constructor() {
    private val rules = mutableListOf<HandshakeRule>()

    fun sequence(within: Duration, define: Expectations.() -> Unit) {
        add(within, Expectations().apply(define).snapshot(), distinctRequired = null)
    }

    fun atLeastDistinct(count: Int, within: Duration, define: Expectations.() -> Unit) {
        val messages = Expectations().apply(define).snapshot()
        require(messages.distinctBy { it.messageId }.size == messages.size) {
            "Distinct rule contains duplicate message IDs"
        }
        require(count in 1..messages.size) { "Required count must be between 1 and the number of expected message IDs" }
        add(within, messages, distinctRequired = count)
    }

    private fun add(within: Duration, messages: List<ExpectedMessage>, distinctRequired: Int?) {
        require(within.isFinite() && within > Duration.ZERO) { "Rule duration must be positive and finite" }
        require(messages.isNotEmpty()) { "Rule must contain an expected message" }
        rules += HandshakeRule(within, messages, distinctRequired)
    }

    internal fun snapshot(): List<HandshakeRule> {
        require(rules.isNotEmpty()) { "Handshake must contain a rule" }
        val customReplies = rules.flatMap { it.messages }
            .filter { it.action is HandshakeAction.Respond }
            .groupBy { it.messageId }
        customReplies.forEach { (id, messages) ->
            require(messages.map { it.action }.distinct().size == 1) { "Conflicting replies for message ID $id" }
        }
        return rules.toList()
    }
}

fun anyOf(define: HandshakeRules.() -> Unit): List<HandshakeRule> =
    HandshakeRules().apply(define).snapshot()
