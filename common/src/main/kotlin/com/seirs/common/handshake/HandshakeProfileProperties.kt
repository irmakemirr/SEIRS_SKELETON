package com.seirs.common.handshake

import java.time.Duration
import kotlin.time.toKotlinDuration

data class HandshakeProfileProperties(val rules: List<Rule> = emptyList()) {
    enum class Kind { SEQUENCE, AT_LEAST_DISTINCT }

    data class Rule(
        val kind: Kind,
        val within: Duration,
        val expect: List<Expectation>,
        val count: Int? = null,
    )

    data class Expectation(
        val ssmMessageId: String,
        val replySsmMessageId: String? = null,
        val echo: Boolean = false,
    ) {
        init {
            require(!echo || replySsmMessageId == null) {
                "$ssmMessageId cannot configure both echo and an SSM response"
            }
        }
    }
}

fun compileHandshakeRules(
    properties: HandshakeProfileProperties,
    requireMessage: (String) -> Unit,
    validateResponse: (String) -> Unit,
): List<HandshakeRule> = anyOf {
    properties.rules.forEach { rule ->
        val within = rule.within.toKotlinDuration()
        val define: Expectations.() -> Unit = {
            rule.expect.forEach { expectation ->
                requireMessage(expectation.ssmMessageId)
                val action = when {
                    expectation.echo -> HandshakeAction.Echo
                    expectation.replySsmMessageId != null -> {
                        validateResponse(expectation.replySsmMessageId)
                        HandshakeAction.Respond(expectation.replySsmMessageId)
                    }
                    else -> null
                }
                expect(expectation.ssmMessageId, action)
            }
        }
        when (rule.kind) {
            HandshakeProfileProperties.Kind.SEQUENCE -> {
                require(rule.count == null) { "Sequence rules do not take a match count" }
                sequence(within, define)
            }
            HandshakeProfileProperties.Kind.AT_LEAST_DISTINCT -> {
                val count = requireNotNull(rule.count) { "Distinct rules require a match count" }
                atLeastDistinct(count, within, define)
            }
        }
    }
}
