package com.hayv.vpn.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hayv.vpn.domain.model.ConnectionState
import com.hayv.vpn.domain.model.ServerStatus
import com.hayv.vpn.domain.model.VpnServer
import com.hayv.vpn.ui.MainUiState
import com.hayv.vpn.ui.components.CountryBadge
import com.hayv.vpn.ui.components.LiveTrafficGraph
import com.hayv.vpn.ui.components.PowerOrbButton
import com.hayv.vpn.ui.components.ServerStatusPill
import com.hayv.vpn.ui.components.formatBytes
import com.hayv.vpn.ui.components.formatDuration
import com.hayv.vpn.ui.components.formatSpeedKbps
import com.hayv.vpn.ui.i18n.HayvStrings
import com.hayv.vpn.ui.theme.HayvColors
import com.hayv.vpn.ui.theme.JetBrainsMonoFamily

@Composable
fun HomeScreen(
    uiState: MainUiState,
    strings: HayvStrings,
    onToggleConnection: () -> Unit,
    onSmartConnect: () -> Unit,
    onSelectQuickServer: (VpnServer) -> Unit,
    onOpenServers: () -> Unit,
    onOpenBackendConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val conn = uiState.connectionState
    val isConnected = conn is ConnectionState.Connected
    val selected = uiState.selectedServer
    val stats = uiState.trafficStats

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Real backend config / error notice
            if (uiState.settings.backendBaseUrl.isBlank()) {
                Surface(
                    color = HayvColors.AmberPillBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, HayvColors.AmberPillBorder),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = strings.backendNotConfiguredBanner,
                            color = HayvColors.Amber,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onOpenBackendConfig,
                            modifier = Modifier.testTag("home_configure_backend_button"),
                        ) {
                            Text(
                                text = strings.configureBackendCta,
                                color = HayvColors.CyanAccent,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            } else if (conn is ConnectionState.Error) {
                Surface(
                    color = HayvColors.RedPillBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, HayvColors.RedPillBorder),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = "Connection Error",
                            tint = HayvColors.RedAlert,
                        )
                        Text(
                            text = conn.message,
                            color = HayvColors.RedAlert,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // 1. Hero Connection Card
            Surface(
                color = HayvColors.CardSurface,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, HayvColors.CardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PowerOrbButton(
                        connectionState = conn,
                        onClick = onToggleConnection,
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    val statusHeadline = when (conn) {
                        is ConnectionState.Connected -> strings.stateConnected
                        is ConnectionState.Reserving -> strings.stateReserving
                        is ConnectionState.Connecting -> strings.stateConnecting
                        is ConnectionState.Verifying -> strings.stateVerifying
                        is ConnectionState.Reconnecting -> strings.stateReconnecting
                        is ConnectionState.Disconnecting -> strings.stateDisconnecting
                        is ConnectionState.KillSwitchBlocking -> strings.stateKillSwitchBlocking
                        else -> strings.stateDisconnected
                    }

                    Text(
                        text = statusHeadline,
                        color = when (conn) {
                            is ConnectionState.Connected -> HayvColors.TextPrimary
                            is ConnectionState.KillSwitchBlocking -> HayvColors.Amber
                            else -> HayvColors.TextPrimary
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.testTag("home_connection_status_text"),
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    val subtitleText = when (conn) {
                        is ConnectionState.Connected -> "SSH · ${conn.server.name}"
                        is ConnectionState.Connecting -> "SSH · ${conn.server.name}"
                        is ConnectionState.Verifying -> "SSH · ${conn.server.name}"
                        else -> if (selected != null) {
                            "SSH · ${selected.name}"
                        } else {
                            strings.tapToConnect
                        }
                    }
                    Text(
                        text = subtitleText,
                        color = HayvColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    // 4-Column Real Telemetry Strip
                    Surface(
                        color = HayvColors.CardInnerSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, HayvColors.CardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StatCell(
                                label = "↑ ${strings.statUpload}",
                                value = formatBytes(stats.uploadBytes),
                                modifier = Modifier.weight(1f),
                            )
                            VerticalDivider(color = HayvColors.CardDivider, modifier = Modifier.fillMaxHeight())
                            StatCell(
                                label = "↓ ${strings.statDownload}",
                                value = formatBytes(stats.downloadBytes),
                                modifier = Modifier.weight(1f),
                            )
                            VerticalDivider(color = HayvColors.CardDivider, modifier = Modifier.fillMaxHeight())
                            StatCell(
                                label = strings.statDuration,
                                value = formatDuration(stats.durationSeconds),
                                modifier = Modifier.weight(1f),
                            )
                            VerticalDivider(color = HayvColors.CardDivider, modifier = Modifier.fillMaxHeight())
                            val latencyVal = when {
                                isConnected -> "${stats.latencyMs ?: conn.verifiedLatencyMs} ms"
                                selected?.latencyMs != null -> "${selected.latencyMs} ms"
                                else -> "—"
                            }
                            StatCell(
                                label = strings.statLatency,
                                value = latencyVal,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // 2. Selected Server + Smart Connect Card
            Surface(
                color = HayvColors.CardSurface,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, HayvColors.CardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenServers)
                    .testTag("home_selected_server_card"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        CountryBadge(
                            countryCode = selected?.countryCode ?: "--",
                            isSelected = true,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = selected?.name ?: strings.smartConnect,
                                color = HayvColors.TextPrimary,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = selected?.localizedCountry(uiState.settings.language) ?: "—",
                                color = HayvColors.TextSecondary,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            color = if (uiState.settings.smartConnectEnabled) {
                                Color(0xFF13294D)
                            } else {
                                HayvColors.CardInnerSurface
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(
                                1.dp,
                                if (uiState.settings.smartConnectEnabled) {
                                    HayvColors.ElectricBlue
                                } else {
                                    HayvColors.CardBorder
                                }
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onSmartConnect)
                                .testTag("smart_connect_chip"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = strings.smartConnect,
                                    tint = if (uiState.settings.smartConnectEnabled) {
                                        HayvColors.CyanAccent
                                    } else {
                                        HayvColors.TextSecondary
                                    },
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = if (uiState.settings.smartConnectEnabled) {
                                        strings.smartConnectActive
                                    } else {
                                        strings.smartConnect
                                    },
                                    color = if (uiState.settings.smartConnectEnabled) {
                                        HayvColors.CyanAccent
                                    } else {
                                        HayvColors.TextSecondary
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }

                        ServerStatusPill(
                            status = selected?.effectiveStatus ?: ServerStatus.OFFLINE,
                            strings = strings,
                            readyOverride = selected?.effectiveStatus == ServerStatus.ONLINE,
                        )
                    }
                }
            }

            // 3. Quick Servers Section
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.quickServers,
                    color = HayvColors.TextSecondary,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = strings.seeAll,
                    color = HayvColors.ElectricBlue,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenServers)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("quick_servers_see_all"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                uiState.quickServers.forEach { server ->
                    val isSelected = server.id == selected?.id
                    Surface(
                        color = if (isSelected) Color(0xFF102247) else HayvColors.CardSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) HayvColors.ElectricBlueStrong else HayvColors.CardBorder,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelectQuickServer(server) }
                            .testTag("quick_server_${server.id}"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = server.countryCode,
                                color = HayvColors.CyanBright,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                            )
                            Text(
                                text = server.name,
                                color = HayvColors.TextPrimary,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = server.latencyMs?.let { "$it ms" } ?: "—",
                                color = HayvColors.TextSecondary,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }

            // 4. Live Traffic Graph Card
            Surface(
                color = HayvColors.CardSurface,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, HayvColors.CardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = strings.liveTraffic,
                            color = HayvColors.TextSecondary,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = formatSpeedKbps(stats.totalSpeedKbps),
                                color = HayvColors.TextPrimary,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                            )
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(if (isConnected) HayvColors.Emerald else HayvColors.TextMuted)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    LiveTrafficGraph(
                        historyKbps = stats.throughputHistoryKbps,
                        isActive = isConnected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            color = HayvColors.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            color = HayvColors.TextPrimary,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
