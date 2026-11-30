package com.hayv.vpn.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hayv.vpn.data.security.DiagnosticLogStore
import com.hayv.vpn.data.security.KeystoreCryptoManager
import com.hayv.vpn.domain.model.AppLanguage
import com.hayv.vpn.domain.model.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.util.UUID

private val Context.hayvDataStore: DataStore<Preferences> by preferencesDataStore(name = "hayv_vpn_prefs")

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val KILL_SWITCH = booleanPreferencesKey("kill_switch_enabled")
        val AUTO_CONNECT = booleanPreferencesKey("auto_connect_enabled")
        val SMART_CONNECT = booleanPreferencesKey("smart_connect_enabled")
        val BACKEND_BASE_URL = stringPreferencesKey("backend_base_url")
        val SELECTED_SERVER_ID = stringPreferencesKey("selected_server_id")
        val FAVORITE_SERVER_IDS = stringSetPreferencesKey("favorite_server_ids")
        val ADMIN_PIN_HASH = stringPreferencesKey("admin_pin_hash")
        val ADMIN_TOKEN_ENC = stringPreferencesKey("admin_token_encrypted")
        val CLIENT_TOKEN_ENC = stringPreferencesKey("client_token_encrypted")
        val CLIENT_TOKEN_EXP_MS = longPreferencesKey("client_token_expires_ms")
        val ENROLLMENT_KEY_ENC = stringPreferencesKey("client_enrollment_key_encrypted")
        val KEEP_LOGS = booleanPreferencesKey("keep_diagnostic_logs")
        val DEVICE_ANON_HASH = stringPreferencesKey("device_anon_hash")
    }

    val settingsFlow: Flow<AppSettings> = context.hayvDataStore.data.map { prefs ->
        val keepLogs = prefs[Keys.KEEP_LOGS] ?: true
        DiagnosticLogStore.loggingEnabled = keepLogs
        AppSettings(
            language = AppLanguage.fromCode(prefs[Keys.LANGUAGE]),
            killSwitchEnabled = prefs[Keys.KILL_SWITCH] ?: true,
            autoConnectEnabled = prefs[Keys.AUTO_CONNECT] ?: false,
            smartConnectEnabled = prefs[Keys.SMART_CONNECT] ?: true,
            backendBaseUrl = prefs[Keys.BACKEND_BASE_URL] ?: "",
            hasAdminPin = !prefs[Keys.ADMIN_PIN_HASH].isNullOrBlank(),
            hasAdminToken = !prefs[Keys.ADMIN_TOKEN_ENC].isNullOrBlank(),
            hasEnrollmentKey = !prefs[Keys.ENROLLMENT_KEY_ENC].isNullOrBlank(),
            keepDiagnosticLogs = keepLogs,
            selectedServerId = prefs[Keys.SELECTED_SERVER_ID],
        )
    }

    val favoriteIdsFlow: Flow<Set<String>> = context.hayvDataStore.data.map { prefs ->
        prefs[Keys.FAVORITE_SERVER_IDS] ?: setOf("de-fra-1", "nl-ams-1")
    }

    suspend fun getOrCreateAnonymousDeviceHash(): String {
        val current = context.hayvDataStore.data.first()[Keys.DEVICE_ANON_HASH]
        if (!current.isNullOrBlank()) return current

        val raw = UUID.randomUUID().toString()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        context.hayvDataStore.edit { prefs ->
            prefs[Keys.DEVICE_ANON_HASH] = digest
        }
        return digest
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.hayvDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setKillSwitch(enabled: Boolean) {
        context.hayvDataStore.edit { it[Keys.KILL_SWITCH] = enabled }
    }

    suspend fun setAutoConnect(enabled: Boolean) {
        context.hayvDataStore.edit { it[Keys.AUTO_CONNECT] = enabled }
    }

    suspend fun setSmartConnect(enabled: Boolean) {
        context.hayvDataStore.edit { it[Keys.SMART_CONNECT] = enabled }
    }

    suspend fun setBackendBaseUrl(url: String) {
        val normalized = url.trim().trimEnd('/')
        context.hayvDataStore.edit { prefs ->
            prefs[Keys.BACKEND_BASE_URL] = normalized
            prefs.remove(Keys.CLIENT_TOKEN_ENC)
            prefs.remove(Keys.CLIENT_TOKEN_EXP_MS)
        }
    }

    suspend fun setSelectedServerId(serverId: String?) {
        context.hayvDataStore.edit { prefs ->
            if (serverId == null) prefs.remove(Keys.SELECTED_SERVER_ID)
            else prefs[Keys.SELECTED_SERVER_ID] = serverId
        }
    }

    suspend fun toggleFavorite(serverId: String) {
        context.hayvDataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_SERVER_IDS] ?: setOf("de-fra-1", "nl-ams-1")
            prefs[Keys.FAVORITE_SERVER_IDS] = if (serverId in current) {
                current - serverId
            } else {
                current + serverId
            }
        }
    }

    suspend fun setKeepLogs(enabled: Boolean) {
        DiagnosticLogStore.loggingEnabled = enabled
        if (!enabled) DiagnosticLogStore.clear()
        context.hayvDataStore.edit { it[Keys.KEEP_LOGS] = enabled }
    }

    suspend fun setAdminPin(pinChars: CharArray) {
        val hash = KeystoreCryptoManager.hashPin(pinChars)
        pinChars.fill('\u0000')
        context.hayvDataStore.edit { it[Keys.ADMIN_PIN_HASH] = hash }
    }

    suspend fun clearAdminPin() {
        context.hayvDataStore.edit { it.remove(Keys.ADMIN_PIN_HASH) }
    }

    suspend fun verifyAdminPin(pinChars: CharArray): Boolean {
        val stored = context.hayvDataStore.data.first()[Keys.ADMIN_PIN_HASH] ?: return true
        return try {
            KeystoreCryptoManager.verifyPin(pinChars, stored)
        } finally {
            pinChars.fill('\u0000')
        }
    }

    suspend fun setAdminToken(token: String) {
        val trimmed = token.trim()
        context.hayvDataStore.edit { prefs ->
            if (trimmed.isEmpty()) {
                prefs.remove(Keys.ADMIN_TOKEN_ENC)
            } else {
                prefs[Keys.ADMIN_TOKEN_ENC] = KeystoreCryptoManager.encrypt(trimmed)
            }
        }
    }

    suspend fun getDecryptedAdminToken(): String? {
        val enc = context.hayvDataStore.data.first()[Keys.ADMIN_TOKEN_ENC] ?: return null
        return KeystoreCryptoManager.decrypt(enc)
    }

    suspend fun saveClientToken(token: String, expiresAtEpochMs: Long) {
        context.hayvDataStore.edit { prefs ->
            prefs[Keys.CLIENT_TOKEN_ENC] = KeystoreCryptoManager.encrypt(token)
            prefs[Keys.CLIENT_TOKEN_EXP_MS] = expiresAtEpochMs
        }
    }

    suspend fun getValidClientToken(): String? {
        val prefs = context.hayvDataStore.data.first()
        val exp = prefs[Keys.CLIENT_TOKEN_EXP_MS] ?: 0L
        if (exp <= System.currentTimeMillis() + 60_000L) return null
        val enc = prefs[Keys.CLIENT_TOKEN_ENC] ?: return null
        return KeystoreCryptoManager.decrypt(enc)
    }

    suspend fun setClientEnrollmentKey(key: String) {
        val trimmed = key.trim()
        context.hayvDataStore.edit { prefs ->
            if (trimmed.isEmpty()) {
                prefs.remove(Keys.ENROLLMENT_KEY_ENC)
            } else {
                prefs[Keys.ENROLLMENT_KEY_ENC] = KeystoreCryptoManager.encrypt(trimmed)
                prefs.remove(Keys.CLIENT_TOKEN_ENC)
                prefs.remove(Keys.CLIENT_TOKEN_EXP_MS)
            }
        }
    }

    suspend fun getDecryptedEnrollmentKey(): String? {
        val enc = context.hayvDataStore.data.first()[Keys.ENROLLMENT_KEY_ENC] ?: return null
        return KeystoreCryptoManager.decrypt(enc)
    }
}
