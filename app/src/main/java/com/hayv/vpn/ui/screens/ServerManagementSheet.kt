package com.hayv.vpn.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hayv.vpn.data.remote.AdminServerUpsertDto
import com.hayv.vpn.ui.MainUiState
import com.hayv.vpn.ui.i18n.HayvStrings
import com.hayv.vpn.ui.theme.HayvColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerManagementSheet(
    uiState: MainUiState,
    strings: HayvStrings,
    onDismiss: () -> Unit,
    onVerifyPin: suspend (String) -> Boolean,
    onSetPin: (String) -> Unit,
    onClearPin: () -> Unit,
    onSaveBackendConfig: (url: String, adminToken: String, enrollmentKey: String) -> Unit,
    onCreateServer: (AdminServerUpsertDto) -> Unit,
    onDeleteServer: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var unlocked by remember(uiState.settings.hasAdminPin) {
        mutableStateOf(!uiState.settings.hasAdminPin)
    }
    var pinAttempt by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }

    var backendUrl by remember(uiState.settings.backendBaseUrl) {
        mutableStateOf(uiState.settings.backendBaseUrl)
    }
    var adminToken by remember { mutableStateOf("") }
    var enrollmentKey by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }

    var showAddForm by remember { mutableStateOf(false) }
    var srvName by remember { mutableStateOf("") }
    var srvHost by remember { mutableStateOf("") }
    var srvPort by remember { mutableStateOf("22") }
    var srvUser by remember { mutableStateOf("") }
    var srvPass by remember { mutableStateOf("") }
    var srvFingerprint by remember { mutableStateOf("") }
    var srvCountryCode by remember { mutableStateOf("DE") }
    var srvCountryName by remember { mutableStateOf("Germany") }
    var srvMaxSessions by remember { mutableStateOf("5") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HayvColors.CardSurface,
        contentColor = HayvColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.serverManagementTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = HayvColors.TextPrimary,
                )
                TextButton(onClick = onDismiss) {
                    Text(strings.close, color = HayvColors.CyanAccent)
                }
            }

            if (!unlocked) {
                Surface(
                    color = HayvColors.CardInnerSurface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, HayvColors.CardBorder),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = HayvColors.CyanAccent)
                            Text(strings.unlockWithPin, style = MaterialTheme.typography.titleMedium)
                        }
                        OutlinedTextField(
                            value = pinAttempt,
                            onValueChange = {
                                pinAttempt = it
                                pinError = false
                            },
                            label = { Text(strings.adminPinLabel) },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            isError = pinError,
                            singleLine = true,
                            colors = fieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (pinError) {
                            Text(strings.invalidPin, color = HayvColors.RedAlert, style = MaterialTheme.typography.bodyMedium)
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    val ok = onVerifyPin(pinAttempt)
                                    if (ok) {
                                        unlocked = true
                                        pinAttempt = ""
                                    } else {
                                        pinError = true
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = HayvColors.ElectricBlueStrong),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(strings.unlockWithPin)
                        }
                    }
                }
            } else {
                // Backend HTTPS URL + Admin Bearer Token
                OutlinedTextField(
                    value = backendUrl,
                    onValueChange = { backendUrl = it },
                    label = { Text(strings.adminBackendUrlLabel) },
                    placeholder = { Text(strings.adminBackendUrlHint) },
                    singleLine = true,
                    colors = fieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_backend_url_input"),
                )

                OutlinedTextField(
                    value = adminToken,
                    onValueChange = { adminToken = it },
                    label = { Text(strings.adminTokenLabel) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    colors = fieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_token_input"),
                )

                OutlinedTextField(
                    value = enrollmentKey,
                    onValueChange = { enrollmentKey = it },
                    label = { Text(strings.clientEnrollmentKeyLabel) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    colors = fieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("client_enrollment_key_input"),
                )

                Button(
                    onClick = { onSaveBackendConfig(backendUrl, adminToken, enrollmentKey) },
                    enabled = !uiState.isAdminBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = HayvColors.ElectricBlueStrong),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_save_sync_button"),
                ) {
                    Text(strings.saveSettings)
                }

                uiState.adminMessage?.let { msg ->
                    Text(
                        text = msg,
                        color = HayvColors.CyanAccent,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                uiState.adminOverview?.let { ov ->
                    Surface(
                        color = HayvColors.CardInnerSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, HayvColors.CardBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Servers: ${ov.onlineServers}/${ov.totalServers}", style = MaterialTheme.typography.labelLarge)
                            Text("Sessions: ${ov.activeSessions}/${ov.totalCapacity}", style = MaterialTheme.typography.labelLarge, color = HayvColors.Emerald)
                        }
                    }
                }

                HorizontalDivider(color = HayvColors.CardDivider)

                // PIN management
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 8) newPin = it.filter(Char::isDigit) },
                        label = { Text(strings.adminPinLabel) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        colors = fieldColors(),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            onSetPin(newPin)
                            newPin = ""
                        },
                        enabled = newPin.length in 4..8,
                    ) {
                        Text(strings.setPin, color = HayvColors.CyanAccent)
                    }
                    if (uiState.settings.hasAdminPin) {
                        TextButton(onClick = onClearPin) {
                            Text(strings.clearPin, color = HayvColors.RedAlert)
                        }
                    }
                }

                HorizontalDivider(color = HayvColors.CardDivider)

                // Admin Add Server Form
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = strings.addServer,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton(onClick = { showAddForm = !showAddForm }) {
                        Text(if (showAddForm) strings.close else "+ ${strings.addServer}", color = HayvColors.CyanAccent)
                    }
                }

                if (showAddForm) {
                    OutlinedTextField(value = srvName, onValueChange = { srvName = it }, label = { Text(strings.serverNameLabel) }, singleLine = true, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = srvHost, onValueChange = { srvHost = it }, label = { Text(strings.serverHostLabel) }, singleLine = true, colors = fieldColors(), modifier = Modifier.weight(2f))
                        OutlinedTextField(value = srvPort, onValueChange = { srvPort = it.filter(Char::isDigit) }, label = { Text(strings.serverPortLabel) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = fieldColors(), modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = srvUser, onValueChange = { srvUser = it }, label = { Text(strings.serverUserLabel) }, singleLine = true, colors = fieldColors(), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = srvPass, onValueChange = { srvPass = it }, label = { Text(strings.serverPasswordLabel) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, colors = fieldColors(), modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(
                        value = srvFingerprint,
                        onValueChange = { srvFingerprint = it },
                        label = { Text(strings.serverFingerprintLabel) },
                        placeholder = { Text(strings.serverFingerprintHint) },
                        singleLine = true,
                        colors = fieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_server_fingerprint_input"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = srvCountryCode, onValueChange = { srvCountryCode = it.take(2).uppercase() }, label = { Text(strings.serverCountryCodeLabel) }, singleLine = true, colors = fieldColors(), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = srvCountryName, onValueChange = { srvCountryName = it }, label = { Text(strings.serverCountryNameLabel) }, singleLine = true, colors = fieldColors(), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = srvMaxSessions, onValueChange = { srvMaxSessions = it.filter(Char::isDigit) }, label = { Text(strings.serverMaxSessionsLabel) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = fieldColors(), modifier = Modifier.weight(1f))
                    }
                    Button(
                        onClick = {
                            onCreateServer(
                                AdminServerUpsertDto(
                                    name = srvName.trim(),
                                    countryCode = srvCountryCode.trim().uppercase(),
                                    countryNameEn = srvCountryName.trim(),
                                    countryNameFa = srvCountryName.trim(),
                                    region = "Custom",
                                    host = srvHost.trim(),
                                    sshPort = srvPort.toIntOrNull() ?: 22,
                                    sshUsername = srvUser.trim(),
                                    sshPassword = srvPass.ifBlank { null },
                                    sshHostFingerprint = srvFingerprint.trim(),
                                    maxSessions = (srvMaxSessions.toIntOrNull() ?: 5).coerceIn(1, 50),
                                )
                            )
                            srvName = ""
                            srvHost = ""
                            srvPass = ""
                            srvFingerprint = ""
                        },
                        enabled = srvName.isNotBlank() &&
                            srvHost.isNotBlank() &&
                            srvUser.isNotBlank() &&
                            srvFingerprint.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = HayvColors.ElectricBlueStrong),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(strings.addServer)
                    }
                }

                // Live backend-synced servers removable by admin
                val synced = uiState.servers.filter { it.isSyncedFromBackend }
                if (synced.isNotEmpty()) {
                    synced.take(10).forEach { srv ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${srv.countryCode} · ${srv.name} (${srv.activeSessions}/${srv.maxSessions})",
                                style = MaterialTheme.typography.bodyMedium,
                                color = HayvColors.TextSecondary,
                            )
                            IconButton(onClick = { onDeleteServer(srv.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = strings.deleteServer, tint = HayvColors.RedAlert)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = HayvColors.CardInnerSurface,
    unfocusedContainerColor = HayvColors.CardInnerSurface,
    focusedBorderColor = HayvColors.ElectricBlue,
    unfocusedBorderColor = HayvColors.CardBorder,
    focusedTextColor = HayvColors.TextPrimary,
    unfocusedTextColor = HayvColors.TextPrimary,
    focusedLabelColor = HayvColors.CyanAccent,
    unfocusedLabelColor = HayvColors.TextSecondary,
)
