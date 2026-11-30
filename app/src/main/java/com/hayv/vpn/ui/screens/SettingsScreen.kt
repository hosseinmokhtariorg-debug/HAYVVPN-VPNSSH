package com.hayv.vpn.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hayv.vpn.domain.model.AppLanguage
import com.hayv.vpn.ui.MainUiState
import com.hayv.vpn.ui.i18n.HayvStrings
import com.hayv.vpn.ui.theme.HayvColors
import com.hayv.vpn.ui.theme.JetBrainsMonoFamily

@Composable
fun SettingsScreen(
    uiState: MainUiState,
    strings: HayvStrings,
    onToggleKillSwitch: (Boolean) -> Unit,
    onToggleAutoConnect: (Boolean) -> Unit,
    onChangeLanguage: (AppLanguage) -> Unit,
    onOpenServerManagement: () -> Unit,
    onOpenLogsPrivacy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = uiState.settings
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp),
        ) {
            // Header: "تنظیمات" / "Settings" + "v1.4.1"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.settingsTitle,
                    color = HayvColors.TextPrimary,
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = "v1.4.1",
                    color = HayvColors.TextSecondary,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 13.sp,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Unified Settings Card (exact match to Screenshot 2)
            Surface(
                color = HayvColors.CardSurface,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, HayvColors.CardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 1. Protocol
                    SettingsItemRow(
                        title = strings.protocolTitle,
                        subtitle = strings.protocolSubtitle,
                        trailing = {
                            Surface(
                                color = HayvColors.CardInnerSurface,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, HayvColors.CardBorder),
                            ) {
                                Text(
                                    text = "SSH",
                                    color = HayvColors.TextPrimary,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                        },
                    )
                    HorizontalDivider(color = HayvColors.CardDivider)

                    // 2. Kill Switch (tap row for OS Always-on/Lockdown VPN settings; switch toggles in-service barrier)
                    val context = androidx.compose.ui.platform.LocalContext.current
                    SettingsItemRow(
                        title = strings.killSwitchTitle,
                        subtitle = strings.killSwitchSubtitle,
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(android.provider.Settings.ACTION_VPN_SETTINGS).apply {
                                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                        },
                        trailing = {
                            HayvSwitch(
                                checked = settings.killSwitchEnabled,
                                onCheckedChange = onToggleKillSwitch,
                                testTag = "switch_kill_switch",
                            )
                        },
                    )
                    HorizontalDivider(color = HayvColors.CardDivider)

                    // 3. Auto Connect
                    SettingsItemRow(
                        title = strings.autoConnectTitle,
                        subtitle = strings.autoConnectSubtitle,
                        trailing = {
                            HayvSwitch(
                                checked = settings.autoConnectEnabled,
                                onCheckedChange = onToggleAutoConnect,
                                testTag = "switch_auto_connect",
                            )
                        },
                    )
                    HorizontalDivider(color = HayvColors.CardDivider)

                    // 4. Server Management
                    SettingsItemRow(
                        title = strings.serverManagementTitle,
                        subtitle = if (settings.hasAdminPin) {
                            strings.serverManagementPinSet
                        } else {
                            strings.serverManagementPinNotSet
                        },
                        onClick = onOpenServerManagement,
                        testTag = "settings_server_management_row",
                        trailing = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = strings.serverManagementTitle,
                                tint = HayvColors.TextSecondary,
                            )
                        },
                    )
                    HorizontalDivider(color = HayvColors.CardDivider)

                    // 5. Language (FA RTL / EN LTR)
                    SettingsItemRow(
                        title = strings.languageTitle,
                        subtitle = if (settings.language == AppLanguage.FA) {
                            strings.languageSubtitleFa
                        } else {
                            strings.languageSubtitleEn
                        },
                        trailing = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LanguagePillButton(
                                    text = "FA",
                                    selected = settings.language == AppLanguage.FA,
                                    onClick = { onChangeLanguage(AppLanguage.FA) },
                                    tag = "lang_fa_button",
                                )
                                LanguagePillButton(
                                    text = "EN",
                                    selected = settings.language == AppLanguage.EN,
                                    onClick = { onChangeLanguage(AppLanguage.EN) },
                                    tag = "lang_en_button",
                                )
                            }
                        },
                    )
                    HorizontalDivider(color = HayvColors.CardDivider)

                    // 6. Logs & Privacy
                    SettingsItemRow(
                        title = strings.logsPrivacyTitle,
                        subtitle = strings.logsPrivacySubtitle,
                        onClick = onOpenLogsPrivacy,
                        testTag = "settings_logs_privacy_row",
                        trailing = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = strings.logsPrivacyTitle,
                                tint = HayvColors.TextSecondary,
                            )
                        },
                    )
                    HorizontalDivider(color = HayvColors.CardDivider)

                    // 7. HAYV VPN Footer Row
                    SettingsItemRow(
                        title = "HAYV VPN",
                        subtitle = strings.footerSubtitle,
                        trailing = {},
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingsItemRow(
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    testTag: String? = null,
    trailing: @Composable () -> Unit,
) {
    val baseMod = Modifier
        .fillMaxWidth()
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .let { if (testTag != null) it.testTag(testTag) else it }
        .padding(horizontal = 18.dp, vertical = 16.dp)

    Row(
        modifier = baseMod,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                color = HayvColors.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = subtitle,
                color = HayvColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        trailing()
    }
}

@Composable
private fun HayvSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = Modifier.testTag(testTag),
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = HayvColors.ElectricBlueStrong,
            uncheckedThumbColor = Color(0xFFCBD5E1),
            uncheckedTrackColor = Color(0xFF28354E),
            uncheckedBorderColor = Color.Transparent,
        ),
    )
}

@Composable
private fun LanguagePillButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    Surface(
        color = if (selected) HayvColors.ElectricBlueStrong else HayvColors.CardInnerSurface,
        shape = RoundedCornerShape(50),
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) HayvColors.ElectricBlueStrong else HayvColors.CardBorder,
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .testTag(tag),
    ) {
        Text(
            text = text,
            color = if (selected) Color.White else HayvColors.TextSecondary,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
