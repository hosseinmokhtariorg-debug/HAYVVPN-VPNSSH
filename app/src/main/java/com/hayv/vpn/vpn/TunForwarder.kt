package com.hayv.vpn.vpn

/**
 * Pluggable TUN packet forwarder abstraction.
 * Allows switching between the hardened pure-Kotlin Tun2SocksEngine
 * and an externally compiled NDK/JNI engine (e.g. hev-socks5-tunnel)
 * without modifying HayvVpnService.
 */
interface TunForwarder {
    fun start()
    fun stop()
    fun setDropAllTraffic(enabled: Boolean)
    fun updateSocksPort(port: Int)
}
