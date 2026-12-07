package com.seirs.radar.external.simulator

import com.seirs.radar.external.simulator.handshake.Handshake
import com.seirs.radar.external.simulator.handshake.HandshakeAction
import com.seirs.radar.external.simulator.handshake.anyOf
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class HandshakeTest {
    private val alternate = "alternate"
    private val custom = "custom"

    @Test
    fun `sequence starts at its first match and skips intervening messages`() {
        val handshake = Handshake(anyOf<String> {
            sequence(within = 3.seconds) {
                expect("OPEN")
                expect("READY", HandshakeAction.Respond(custom))
            }
        })

        assertNull(handshake.receive("READY", now = 0))
        assertNull(handshake.receive("OPEN", now = 20.seconds.inWholeNanoseconds))
        assertNull(handshake.receive("OTHER", now = 21.seconds.inWholeNanoseconds))
        assertEquals(HandshakeAction.Respond(custom), handshake.receive("READY", now = 22.seconds.inWholeNanoseconds))
        assertTrue(handshake.complete)
        assertNull(handshake.receive("OPEN", now = 23.seconds.inWholeNanoseconds))
    }

    @Test
    fun `rules have independent windows and repeated types do not count`() {
        val handshake = Handshake(anyOf<String> {
            sequence(within = 1.seconds) {
                expect("OPEN", HandshakeAction.Echo)
                expect("READY")
            }
            atLeastDistinct(2, within = 3.seconds) {
                expect("OPEN", HandshakeAction.Respond(custom))
                expect("OTHER")
            }
        })

        assertEquals(HandshakeAction.Respond(custom), handshake.receive("OPEN", now = 0))
        assertNull(handshake.receive("OPEN", now = 500.milliseconds.inWholeNanoseconds))
        assertNull(handshake.receive("READY", now = 2.seconds.inWholeNanoseconds))
        assertFalse(handshake.complete)
        assertNull(handshake.receive("OTHER", now = 2.seconds.inWholeNanoseconds))
        assertTrue(handshake.complete)
    }

    @Test
    fun `an expired threshold starts a fresh count on the same connection`() {
        val handshake = Handshake(anyOf<String> {
            atLeastDistinct(2, within = 3.seconds) {
                expect("HELLO")
                expect("READY", HandshakeAction.Echo)
            }
        })
        assertNull(handshake.receive("HELLO", now = 0))
        assertEquals(HandshakeAction.Echo, handshake.receive("READY", now = 3.seconds.inWholeNanoseconds))
        assertFalse(handshake.complete)
        assertNull(handshake.receive("READY", now = 4.seconds.inWholeNanoseconds))
        assertNull(handshake.receive("HELLO", now = 5.seconds.inWholeNanoseconds))
        assertTrue(handshake.complete)
    }

    @Test
    fun `a valid sequence can follow a previous timeout on the same socket`() {
        val handshake = Handshake(anyOf<String> {
            sequence(within = 5.seconds) {
                expect("OPEN", HandshakeAction.Echo)
                expect("IDENTIFY", HandshakeAction.Respond(custom))
                expect("READY")
            }
        })
        assertEquals(HandshakeAction.Echo, handshake.receive("OPEN", now = 0))
        assertNull(handshake.receive("IDENTIFY", now = 6.seconds.inWholeNanoseconds))
        assertEquals(HandshakeAction.Echo, handshake.receive("OPEN", now = 7.seconds.inWholeNanoseconds))
        assertEquals(HandshakeAction.Respond(custom), handshake.receive("IDENTIFY", now = 8.seconds.inWholeNanoseconds))
        assertNull(handshake.receive("READY", now = 9.seconds.inWholeNanoseconds))
        assertTrue(handshake.complete)
    }

    @Test
    fun `invalid duration impossible threshold and conflicting replies are rejected`() {
        assertFailsWith<IllegalArgumentException> {
            anyOf<String> { sequence(Duration.ZERO) { expect("OPEN") } }
        }
        assertFailsWith<IllegalArgumentException> {
            anyOf<String> { atLeastDistinct(2, 3.seconds) { expect("OPEN") } }
        }
        assertFailsWith<IllegalArgumentException> {
            anyOf<String> { atLeastDistinct(1, 3.seconds) { expect("OPEN"); expect("OPEN") } }
        }
        assertFailsWith<IllegalArgumentException> {
            anyOf<String> {
                sequence(3.seconds) { expect("OPEN", HandshakeAction.Respond(alternate)) }
                atLeastDistinct(1, 3.seconds) { expect("OPEN", HandshakeAction.Respond(custom)) }
            }
        }
        assertFailsWith<IllegalArgumentException> {
            SimulatorHandshakeProperties.Expectation("OPEN", reply = custom, echo = true)
        }
    }
}
