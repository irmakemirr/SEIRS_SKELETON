package com.seirs.radar.parser

import com.seirs.radar.records.application.Direction
import java.nio.ByteBuffer

/** Creates a test message in the reference simulator's header format. */
fun rdMessage(
    radarId: String = "R-1",
    radarType: String = "SEARCH",
    messageName: String = "Plot",
    messageType: String = "PLOT",
    messageCode: Int = 100,
    subCode: Int? = null,
    direction: Direction = Direction.RECEIVED,
    body: ByteArray = byteArrayOf(0x0A, 0x0B),
): ByteArray {
    val strings = listOf(radarId, radarType, messageName, messageType).map { it.toByteArray() }
    val buf = ByteBuffer.allocate(13 + strings.sumOf { 2 + it.size } + body.size)
        .put('R'.code.toByte()).put('D'.code.toByte()).put(1)
        .put(if (direction == Direction.SENT) 1 else 0)
        .putInt(messageCode)
        .put(if (subCode != null) 1 else 0)
        .putInt(subCode ?: 0)
    strings.forEach { buf.putShort(it.size.toShort()).put(it) }
    return buf.put(body).array()
}

