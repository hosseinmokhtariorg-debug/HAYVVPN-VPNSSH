package com.hayv.vpn.vpn

import kotlinx.coroutines.channels.ReceiveChannel

interface TunnelMuxStream {
    val incoming: ReceiveChannel<ByteArray>
    fun write(data: ByteArray, length: Int): Boolean
    fun close()
}

interface TunnelStreamOpener {
    suspend fun openRemoteStream(atyp: Byte, addressBytes: ByteArray, port: Int): TunnelMuxStream?
}
