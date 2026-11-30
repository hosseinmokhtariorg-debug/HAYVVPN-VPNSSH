package com.hayv.vpn.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hayv.vpn.domain.model.LogLevel
import com.hayv.vpn.ui.MainUiState
import com.hayv.vpn.ui.i18n.HayvStrings
import com.hayv.vpn.ui.theme.HayvColors
import com.hayv.vpn.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsPrivacySheet(
    uiState: MainUiState,
    strings: HayvStrings,
    onToggleKeepLogs: (Boolean) -> Unit,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val timeFormatter = SimpleDateFormat("HH:mm:ss", Locale.US)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HayvColors.CardSurface,
        contentColor = HayvColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.logsPrivacyTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = HayvColors.TextPrimary,
                )
                TextButton(onClick = onDismiss) {
                    Text(strings.close, color = HayvColors.CyanAccent)
                }
            }

            Surface(
                color = HayvColors.EmeraldPillBg,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, HayvColors.EmeraldPillBorder),
            ) {
                Text(
                    text = strings.zeroLogPolicyText,
                    color = HayvColors.Emerald,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.keepLogsToggle,
                    style = MaterialTheme.typography.titleMedium,
                    color = HayvColors.TextPrimary,
                )
                Switch(
                    checked = uiState.settings.keepDiagnosticLogs,
                    onCheckedChange = onToggleKeepLogs,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = HayvColors.ElectricBlueStrong,
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                OutlinedButton(onClick = onClearLogs) {
                    Text(strings.clearLogs, color = HayvColors.RedAlert)
                }
            }

            Surface(
                color = HayvColors.CardInnerSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, HayvColors.CardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 140.dp, max = 300.dp),
            ) {
                if (uiState.logs.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(strings.noLogsYet, color = HayvColors.TextMuted)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(uiState.logs.reversed(), key = { it.id }) { entry ->
                            val color = when (entry.level) {
                                LogLevel.ERROR -> HayvColors.RedAlert
                                LogLevel.WARN -> HayvColors.Amber
                                LogLevel.INFO -> HayvColors.TextSecondary
                            }
                            Text(
                                text = "[${timeFormatter.format(Date(entry.timestampMs))}] ${entry.tag}: ${entry.message}",
                                color = color,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
