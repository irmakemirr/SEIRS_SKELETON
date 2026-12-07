package com.seirs.radar.external.simulator.handshake

import kotlin.time.Duration

internal data class ExpectedMessage<Reply : Any>(
    val messageType: String,
    val action: HandshakeAction<Reply>?,
)

internal class Expectations<Reply : Any> {
    private val messages = mutableListOf<ExpectedMessage<Reply>>()

    fun expect(messageType: String, action: HandshakeAction<Reply>? = null) {
        require(messageType.isNotBlank()) { "Expected message type must be nonblank" }
        messages += ExpectedMessage(messageType, action)
    }

    internal fun snapshot(): List<ExpectedMessage<Reply>> = messages.toList()
}

internal data class HandshakeRule<Reply : Any>(
    val within: Duration,
    val messages: List<ExpectedMessage<Reply>>,
    val distinctRequired: Int?,
)

internal class HandshakeRules<Reply : Any> {
    private val rules = mutableListOf<HandshakeRule<Reply>>()

    fun sequence(within: Duration, define: Expectations<Reply>.() -> Unit) {
        add(within, Expectations<Reply>().apply(define).snapshot(), distinctRequired = null)
    }

    fun atLeastDistinct(count: Int, within: Duration, define: Expectations<Reply>.() -> Unit) {
        val messages = Expectations<Reply>().apply(define).snapshot()
        require(messages.map { it.messageType }.distinct().size == messages.size) {
            "Distinct rule contains duplicate message types"
        }
        require(count in 1..messages.size) { "Required count must be between 1 and the number of expected types" }
        add(within, messages, distinctRequired = count)
    }

    private fun add(within: Duration, messages: List<ExpectedMessage<Reply>>, distinctRequired: Int?) {
        require(within.isFinite() && within > Duration.ZERO) { "Rule duration must be positive and finite" }
        require(messages.isNotEmpty()) { "Rule must contain an expected message" }
        rules += HandshakeRule(within, messages, distinctRequired)
    }

    internal fun snapshot(): List<HandshakeRule<Reply>> {
        require(rules.isNotEmpty()) { "Handshake must contain a rule" }
        val customReplies = rules.flatMap { it.messages }
            .filter { it.action is HandshakeAction.Respond }
            .groupBy { it.messageType }
        customReplies.forEach { (type, messages) ->
            require(messages.map { it.action }.distinct().size == 1) { "Conflicting replies for message type $type" }
        }
        return rules.toList()
    }
}

internal fun <Reply : Any> anyOf(define: HandshakeRules<Reply>.() -> Unit): List<HandshakeRule<Reply>> =
    HandshakeRules<Reply>().apply(define).snapshot()
