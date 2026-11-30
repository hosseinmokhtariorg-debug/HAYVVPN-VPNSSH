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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hayv.vpn.domain.model.ServerStatus
import com.hayv.vpn.domain.model.VpnServer
import com.hayv.vpn.domain.usecase.SmartConnectSelector
import com.hayv.vpn.ui.MainUiState
import com.hayv.vpn.ui.ServerFilter
import com.hayv.vpn.ui.components.CountryBadge
import com.hayv.vpn.ui.components.ServerStatusPill
import com.hayv.vpn.ui.i18n.HayvStrings
import com.hayv.vpn.ui.theme.HayvColors
import com.hayv.vpn.ui.theme.JetBrainsMonoFamily

@Composable
fun ServersScreen(
    uiState: MainUiState,
    strings: HayvStrings,
    onSelectServer: (VpnServer) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var filter by remember { mutableStateOf(ServerFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }

    val filteredServers = remember(uiState.servers, filter, searchQuery) {
        val base = when (filter) {
            ServerFilter.ALL -> uiState.servers
            ServerFilter.FAVORITES -> uiState.servers.filter { it.isFavorite }
            ServerFilter.SMART -> SmartConnectSelector.rankCandidates(uiState.servers)
                .ifEmpty { uiState.servers }
        }
        val q = searchQuery.trim()
        if (q.isEmpty()) base else base.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.countryCode.contains(q, ignoreCase = true) ||
                it.countryNameEn.contains(q, ignoreCase = true) ||
                it.countryNameFa.contains(q, ignoreCase = true)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
        ) {
            // Header: "سرورهای SSH" / "SSH Servers" + "۷ آنلاین"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.sshServersTitle,
                    color = HayvColors.TextPrimary,
                    style = MaterialTheme.typography.headlineSmall,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${uiState.onlineCount} ${strings.onlineCountSuffix}",
                        color = HayvColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("refresh_servers_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = strings.refreshServers,
                            tint = HayvColors.CyanAccent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Compact Search + Filter Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChipPill(
                    label = strings.filterAll,
                    selected = filter == ServerFilter.ALL,
                    onClick = { filter = ServerFilter.ALL },
                    tag = "filter_all",
                )
                FilterChipPill(
                    label = strings.filterFavorites,
                    selected = filter == ServerFilter.FAVORITES,
                    onClick = { filter = ServerFilter.FAVORITES },
                    tag = "filter_favorites",
                )
                FilterChipPill(
                    label = strings.filterSmart,
                    selected = filter == ServerFilter.SMART,
                    onClick = { filter = ServerFilter.SMART },
                    tag = "filter_smart",
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        text = strings.searchServersHint,
                        color = HayvColors.TextMuted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = HayvColors.TextSecondary,
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = HayvColors.CardSurface,
                    unfocusedContainerColor = HayvColors.CardSurface,
                    focusedBorderColor = HayvColors.ElectricBlue,
                    unfocusedBorderColor = HayvColors.CardBorder,
                    focusedTextColor = HayvColors.TextPrimary,
                    unfocusedTextColor = HayvColors.TextPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .testTag("servers_search_input"),
            )

            // Unified Rounded Outer List Card (matching Screenshot 1)
            Surface(
                color = HayvColors.CardSurface,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, HayvColors.CardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = 10.dp),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(
                        items = filteredServers,
                        key = { _, item -> item.id },
                    ) { index, server ->
                        val isSelected = server.id == uiState.selectedServer?.id
                        ServerListRow(
                            server = server,
                            isSelected = isSelected,
                            language = uiState.settings.language,
                            strings = strings,
                            onSelect = { onSelectServer(server) },
                            onToggleFavorite = { onToggleFavorite(server.id) },
                        )
                        if (index < filteredServers.lastIndex) {
                            HorizontalDivider(
                                color = HayvColors.CardDivider,
                                thickness = 1.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    Surface(
        color = if (selected) HayvColors.NavActivePill else HayvColors.CardSurface,
        shape = RoundedCornerShape(50),
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) HayvColors.ElectricBlue else HayvColors.CardBorder,
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .testTag(tag),
    ) {
        Text(
            text = label,
            color = if (selected) HayvColors.CyanAccent else HayvColors.TextSecondary,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun ServerListRow(
    server: VpnServer,
    isSelected: Boolean,
    language: com.hayv.vpn.domain.model.AppLanguage,
    strings: HayvStrings,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val edgeColor = when {
        isSelected -> HayvColors.ElectricBlueStrong
        server.effectiveStatus == ServerStatus.ONLINE -> HayvColors.Emerald
        server.effectiveStatus == ServerStatus.DEGRADED -> HayvColors.Amber
        else -> HayvColors.RedDot
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(if (isSelected) HayvColors.CardSurfaceElevated else Color.Transparent)
            .clickable(onClick = onSelect)
            .testTag("server_row_${server.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Start-edge vertical status/selection stripe (exact match to Screenshot 1)
        Box(
            modifier = Modifier
                .width(3.5.dp)
                .fillMaxHeight()
                .background(edgeColor)
        )

        Row(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Start: Country badge + Name + Country/Latency/Capacity
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                CountryBadge(
                    countryCode = server.countryCode,
                    isSelected = isSelected,
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = server.name,
                        color = HayvColors.TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val latencyLabel = server.latencyMs?.let { "$it ms" } ?: "—"
                    Text(
                        text = "${server.localizedCountry(language)} · $latencyLabel · ${server.activeSessions}/${server.maxSessions}",
                        color = HayvColors.TextSecondary,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // End: Status pill + Favorite star
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ServerStatusPill(
                    status = server.effectiveStatus,
                    strings = strings,
                )
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("favorite_button_${server.id}"),
                ) {
                    Icon(
                        imageVector = if (server.isFavorite) Icons.Rounded.Star else Icons.Outlined.StarOutline,
                        contentDescription = "Favorite ${server.name}",
                        tint = if (server.isFavorite) HayvColors.CyanAccent else HayvColors.TextMuted,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}
