package com.hayv.vpn.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hayv.vpn.domain.model.ConnectionState
import com.hayv.vpn.domain.model.ServerStatus
import com.hayv.vpn.ui.i18n.HayvStrings
import com.hayv.vpn.ui.theme.HayvColors
import com.hayv.vpn.ui.theme.JetBrainsMonoFamily
import java.util.Locale

enum class HayvTab { HOME, SERVERS, SETTINGS }

@Composable
fun HayvTopBar(
    connectionState: ConnectionState,
    strings: HayvStrings,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Brand: [Shield H] HAYV VPN
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HayvShieldLogo(size = 28.dp)
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = HayvColors.TextPrimary, fontWeight = FontWeight.Bold)) {
                        append("HAYV ")
                    }
                    withStyle(SpanStyle(color = HayvColors.ElectricBlue, fontWeight = FontWeight.Bold)) {
                        append("VPN")
                    }
                },
                fontSize = 18.sp,
                letterSpacing = 0.5.sp,
            )
        }

        // Protection status pill
        val (pillBg, pillBorder, dotColor, label) = when (connectionState) {
            is ConnectionState.Connected -> Quad(
                HayvColors.EmeraldPillBg,
                HayvColors.EmeraldPillBorder,
                HayvColors.Emerald,
                strings.statusProtected,
            )
            is ConnectionState.KillSwitchBlocking -> Quad(
                HayvColors.AmberPillBg,
                HayvColors.AmberPillBorder,
                HayvColors.Amber,
                strings.statusKillSwitch,
            )
            is ConnectionState.Reserving,
            is ConnectionState.Connecting,
            is ConnectionState.Verifying,
            is ConnectionState.Reconnecting -> Quad(
                HayvColors.AmberPillBg,
                HayvColors.AmberPillBorder,
                HayvColors.Amber,
                strings.statusConnecting,
            )
            else -> Quad(
                HayvColors.RedPillBg,
                HayvColors.RedPillBorder,
                HayvColors.RedAlert,
                strings.statusUnprotected,
            )
        }

        Surface(
            color = pillBg,
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, pillBorder),
            modifier = Modifier.testTag("top_status_pill"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(
                    text = label,
                    color = dotColor,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
        }
    }
}

@Composable
fun HayvShieldLogo(size: Dp = 26.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val shieldPath = Path().apply {
            moveTo(w * 0.5f, h * 0.08f)
            lineTo(w * 0.88f, h * 0.24f)
            lineTo(w * 0.88f, h * 0.54f)
            cubicTo(w * 0.88f, h * 0.76f, w * 0.68f, h * 0.89f, w * 0.5f, h * 0.95f)
            cubicTo(w * 0.32f, h * 0.89f, w * 0.12f, h * 0.76f, w * 0.12f, h * 0.54f)
            lineTo(w * 0.12f, h * 0.24f)
            close()
        }
        drawPath(
            path = shieldPath,
            color = HayvColors.CyanAccent,
            style = Stroke(width = w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        // Draw 'H' inside shield
        val stroke = w * 0.08f
        drawLine(
            color = HayvColors.CyanAccent,
            start = Offset(w * 0.36f, h * 0.36f),
            end = Offset(w * 0.36f, h * 0.66f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = HayvColors.CyanAccent,
            start = Offset(w * 0.64f, h * 0.36f),
            end = Offset(w * 0.64f, h * 0.66f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = HayvColors.CyanAccent,
            start = Offset(w * 0.36f, h * 0.51f),
            end = Offset(w * 0.64f, h * 0.51f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun PowerOrbButton(
    connectionState: ConnectionState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isConnected = connectionState is ConnectionState.Connected
    val isConnecting = connectionState is ConnectionState.Reserving ||
        connectionState is ConnectionState.Connecting ||
        connectionState is ConnectionState.Verifying ||
        connectionState is ConnectionState.Reconnecting
    val isKillSwitch = connectionState is ConnectionState.KillSwitchBlocking

    val infiniteTransition = rememberInfiniteTransition(label = "orb_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isConnecting) 750 else 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_scale",
    )

    val coreColor by animateColorAsState(
        targetValue = when {
            isConnected -> HayvColors.EmeraldBright
            isKillSwitch -> HayvColors.Amber
            isConnecting -> HayvColors.CyanAccent
            else -> Color(0xFF132240)
        },
        label = "orb_core",
    )

    val ringColor by animateColorAsState(
        targetValue = when {
            isConnected -> HayvColors.Emerald
            isKillSwitch -> HayvColors.Amber
            isConnecting -> HayvColors.CyanAccent
            else -> HayvColors.ElectricBlue
        },
        label = "orb_ring",
    )

    val iconTint = when {
        isConnected || isKillSwitch -> Color(0xFF06150E)
        isConnecting -> Color(0xFF04111F)
        else -> HayvColors.CyanAccent
    }

    Box(
        modifier = modifier.size(182.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Soft ambient radial glow
        Canvas(modifier = Modifier.fillMaxSize()) {
            val glowRadius = (size.minDimension / 2f) * (if (isConnected || isConnecting) pulseScale else 1f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ringColor.copy(alpha = if (isConnected) 0.28f else 0.16f),
                        Color.Transparent,
                    ),
                    radius = glowRadius,
                ),
                radius = glowRadius,
            )
        }

        // Outer concentric ring
        Box(
            modifier = Modifier
                .size(154.dp)
                .clip(CircleShape)
                .border(
                    width = 2.dp,
                    color = ringColor.copy(alpha = if (isConnected) 0.35f else 0.25f),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            // Middle ring
            Box(
                modifier = Modifier
                    .size(138.dp)
                    .clip(CircleShape)
                    .border(
                        width = 3.dp,
                        color = ringColor.copy(alpha = if (isConnected) 0.80f else 0.48f),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                // Interactive Orb Core
                Box(
                    modifier = Modifier
                        .size(118.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                colors = if (isConnected) {
                                    listOf(HayvColors.EmeraldBright, HayvColors.Emerald)
                                } else {
                                    listOf(coreColor, coreColor.copy(alpha = 0.82f))
                                }
                            )
                        )
                        .clickable(
                            role = Role.Button,
                            onClick = onClick,
                        )
                        .testTag("power_orb_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = "Connect or Disconnect VPN",
                        tint = iconTint,
                        modifier = Modifier.size(44.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun CountryBadge(
    countryCode: String,
    isSelected: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (isSelected) Color(0xFF17315E) else HayvColors.CountryBadgeBg)
            .border(
                width = 1.dp,
                color = if (isSelected) HayvColors.ElectricBlue else HayvColors.CountryBadgeBorder,
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = countryCode.uppercase(Locale.US),
            color = HayvColors.CyanAccent,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
        )
    }
}

@Composable
fun ServerStatusPill(
    status: ServerStatus,
    strings: HayvStrings,
    readyOverride: Boolean = false,
) {
    val (bg, border, textColor, label) = when {
        readyOverride && status == ServerStatus.ONLINE -> Quad(
            HayvColors.EmeraldPillBg,
            HayvColors.EmeraldPillBorder,
            HayvColors.Emerald,
            strings.serverReady,
        )
        status == ServerStatus.ONLINE -> Quad(
            HayvColors.EmeraldPillBg,
            HayvColors.EmeraldPillBorder,
            HayvColors.Emerald,
            strings.serverOnline,
        )
        status == ServerStatus.DEGRADED -> Quad(
            HayvColors.AmberPillBg,
            HayvColors.AmberPillBorder,
            HayvColors.Amber,
            strings.serverWeak,
        )
        status == ServerStatus.FULL -> Quad(
            HayvColors.AmberPillBg,
            HayvColors.AmberPillBorder,
            HayvColors.Amber,
            strings.serverFull,
        )
        else -> Quad(
            HayvColors.RedPillBg,
            HayvColors.RedPillBorder,
            HayvColors.RedAlert,
            strings.serverOffline,
        )
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = label,
                color = textColor,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
            if (!readyOverride) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(textColor)
                )
            }
        }
    }
}

@Composable
fun LiveTrafficGraph(
    historyKbps: List<Float>,
    isActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val strokeColor = if (isActive) HayvColors.Emerald else HayvColors.TextMuted.copy(alpha = 0.45f)
    Canvas(modifier = modifier) {
        val points = if (historyKbps.size >= 2) historyKbps else listOf(0f, 0f, 0f, 0f)
        val maxVal = (points.maxOrNull() ?: 1f).coerceAtLeast(10f)
        val w = size.width
        val h = size.height
        val topPad = 8.dp.toPx()
        val usableH = (h - topPad).coerceAtLeast(1f)
        val stepX = w / (points.size - 1).coerceAtLeast(1)

        val coords = points.mapIndexed { idx, value ->
            val x = idx * stepX
            val ratio = (value / maxVal).coerceIn(0f, 1f)
            val y = h - (ratio * usableH)
            Offset(x, y)
        }

        val linePath = Path().apply {
            moveTo(coords.first().x, coords.first().y)
            for (i in 1 until coords.size) {
                val prev = coords[i - 1]
                val curr = coords[i]
                val midX = (prev.x + curr.x) / 2f
                cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
            }
        }

        val fillPath = Path().apply {
            addPath(linePath)
            lineTo(coords.last().x, h)
            lineTo(coords.first().x, h)
            close()
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    strokeColor.copy(alpha = 0.34f),
                    strokeColor.copy(alpha = 0.02f),
                )
            ),
        )
        drawPath(
            path = linePath,
            color = strokeColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun HayvBottomNavBar(
    currentTab: HayvTab,
    onSelectTab: (HayvTab) -> Unit,
    strings: HayvStrings,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = HayvColors.NavBarBg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        border = BorderStroke(1.dp, HayvColors.NavBarBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavBarItem(
                selected = currentTab == HayvTab.HOME,
                label = strings.navHome,
                selectedIcon = Icons.Rounded.Home,
                unselectedIcon = Icons.Outlined.Home,
                tag = "nav_home",
                onClick = { onSelectTab(HayvTab.HOME) },
                modifier = Modifier.weight(1f),
            )
            NavBarItem(
                selected = currentTab == HayvTab.SERVERS,
                label = strings.navServers,
                selectedIcon = Icons.Rounded.Dns,
                unselectedIcon = Icons.Outlined.Dns,
                tag = "nav_servers",
                onClick = { onSelectTab(HayvTab.SERVERS) },
                modifier = Modifier.weight(1f),
            )
            NavBarItem(
                selected = currentTab == HayvTab.SETTINGS,
                label = strings.navSettings,
                selectedIcon = Icons.Rounded.Settings,
                unselectedIcon = Icons.Outlined.Settings,
                tag = "nav_settings",
                onClick = { onSelectTab(HayvTab.SETTINGS) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun NavBarItem(
    selected: Boolean,
    label: String,
    selectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    unselectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) HayvColors.NavActivePill else Color.Transparent
    val tint = if (selected) HayvColors.CyanAccent else HayvColors.TextSecondary
    Box(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = if (selected) selectedIcon else unselectedIcon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = label,
                color = tint,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

fun formatSpeedKbps(kbps: Float): String {
    return if (kbps >= 1024f) {
        String.format(Locale.US, "%.1f MB/s", kbps / 1024f)
    } else {
        String.format(Locale.US, "%.1f KB/s", kbps)
    }
}

fun formatDuration(seconds: Long): String {
    val hrs = seconds / 3600
    val mins = (seconds % 3600) / 60
    val secs = seconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
