package com.hayv.vpn.domain.usecase

import com.hayv.vpn.domain.model.ServerStatus
import com.hayv.vpn.domain.model.VpnServer
import kotlin.math.max

/**
 * Ranks servers for Smart Connect and automatic failover using:
 * - Health & online status
 * - Remaining capacity (maxSessions - activeSessions)
 * - Current load ratio
 * - Measured latency
 * - Historical reliability score
 */
object SmartConnectSelector {

    fun rankCandidates(
        servers: List<VpnServer>,
        excludeServerIds: Set<String> = emptySet(),
    ): List<VpnServer> {
        return servers
            .asSequence()
            .filter { server ->
                server.id !in excludeServerIds &&
                    server.effectiveStatus != ServerStatus.OFFLINE &&
                    server.effectiveStatus != ServerStatus.FULL &&
                    server.remainingCapacity > 0
            }
            .sortedByDescending { scoreServer(it) }
            .toList()
    }

    fun scoreServer(server: VpnServer): Double {
        val statusWeight = when (server.effectiveStatus) {
            ServerStatus.ONLINE -> 1.0
            ServerStatus.DEGRADED -> 0.55
            ServerStatus.FULL, ServerStatus.OFFLINE -> 0.0
        }
        if (statusWeight == 0.0) return 0.0

        val latency = (server.latencyMs ?: 120).coerceIn(5, 1000)
        // Lower latency yields closer to 1.0
        val latencyScore = 1.0 / (1.0 + (latency / 75.0))

        val maxCap = max(1, server.maxSessions).toDouble()
        val loadRatio = (server.activeSessions / maxCap).coerceIn(0.0, 1.0)
        val capacityScore = 1.0 - loadRatio

        val reliability = server.reliabilityScore.coerceIn(0.0, 1.0)
        val favoriteBoost = if (server.isFavorite) 0.04 else 0.0

        return statusWeight * (
            0.40 * latencyScore +
                0.30 * reliability +
                0.25 * capacityScore +
                0.05 * (server.remainingCapacity.coerceAtMost(5) / 5.0)
            ) + favoriteBoost
    }
}
