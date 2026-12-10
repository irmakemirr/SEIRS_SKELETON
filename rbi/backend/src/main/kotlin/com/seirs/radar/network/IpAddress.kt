package com.seirs.radar.network

import io.netty.util.NetUtil
import java.net.InetAddress

internal fun String.toIpAddressOrNull(): InetAddress? {
    if (startsWith('[') || '%' in this) return null
    return NetUtil.createByteArrayFromIpAddressString(this)?.let(InetAddress::getByAddress)
}
