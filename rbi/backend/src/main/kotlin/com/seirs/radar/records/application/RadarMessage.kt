package com.seirs.radar.records.application

data class RadarMessage(
    val rawMessage: ByteArray,
    val messageName: String,
    val messageType: String,
    val radarType: String,
    val direction: Direction,
    val messageCode: Int,
    val subCode: Int?,
    val radarId: String,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is RadarMessage &&
            rawMessage.contentEquals(other.rawMessage) &&
            messageName == other.messageName &&
            messageType == other.messageType &&
            radarType == other.radarType &&
            direction == other.direction &&
            messageCode == other.messageCode &&
            subCode == other.subCode &&
            radarId == other.radarId)

    override fun hashCode(): Int {
        var result = rawMessage.contentHashCode()
        result = 31 * result + messageName.hashCode()
        result = 31 * result + messageType.hashCode()
        result = 31 * result + radarType.hashCode()
        result = 31 * result + direction.hashCode()
        result = 31 * result + messageCode
        result = 31 * result + (subCode ?: 0)
        result = 31 * result + radarId.hashCode()
        return result
    }
}

enum class Direction { RECEIVED, SENT }
