package com.forgelab.ai.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.forgelab.ai.core.KeystoreCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class AppSettings(
    val apiBaseUrl: String = "http://127.0.0.1:8000",
    val apiKey: String = "",
    val model: String = "",
    val temperature: Double = 0.4,
    val maxTokens: Int = 2048,
    val timeoutMs: Int = 120_000,
    val tunnelEnabled: Boolean = false,
    val tunnelLocalPort: Int = 18000,
    val activeServerId: Long? = null,
    val restrictedRoots: List<String> = listOf("/opt", "/var/www", "/home", "/srv", "/var/log"),
    val autoRefreshSeconds: Int = 10,
    val backupDirectory: String = "/opt/forgelab-backups",
    val backupIntervalHours: Int = 24,
    val scheduledBackupEnabled: Boolean = false,
    val revealGraceSeconds: Int = 60
)

private val Context.dataStore by preferencesDataStore(name = "forgelab_settings")

class SettingsStore(private val context: Context, private val cipher: KeystoreCipher) {

    private object Keys {
        val apiBaseUrl = stringPreferencesKey("api_base_url")
        val apiKeyEnc = stringPreferencesKey("api_key_enc")
        val model = stringPreferencesKey("model")
        val temperature = stringPreferencesKey("temperature")
        val maxTokens = intPreferencesKey("max_tokens")
        val timeoutMs = intPreferencesKey("timeout_ms")
        val tunnelEnabled = booleanPreferencesKey("tunnel_enabled")
        val tunnelLocalPort = intPreferencesKey("tunnel_local_port")
        val activeServerId = longPreferencesKey("active_server_id")
        val restrictedRoots = stringSetPreferencesKey("restricted_roots")
        val autoRefreshSeconds = intPreferencesKey("auto_refresh_seconds")
        val backupDirectory = stringPreferencesKey("backup_directory")
        val backupIntervalHours = intPreferencesKey("backup_interval_hours")
        val scheduledBackup = booleanPreferencesKey("scheduled_backup")
        val revealGraceSeconds = intPreferencesKey("reveal_grace_seconds")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            apiBaseUrl = prefs[Keys.apiBaseUrl] ?: "http://127.0.0.1:8000",
            apiKey = runCatching { cipher.decrypt(prefs[Keys.apiKeyEnc] ?: "") }.getOrDefault(""),
            model = prefs[Keys.model] ?: "",
            temperature = prefs[Keys.temperature]?.toDoubleOrNull() ?: 0.4,
            maxTokens = prefs[Keys.maxTokens] ?: 2048,
            timeoutMs = prefs[Keys.timeoutMs] ?: 120_000,
            tunnelEnabled = prefs[Keys.tunnelEnabled] ?: false,
            tunnelLocalPort = prefs[Keys.tunnelLocalPort] ?: 18000,
            activeServerId = prefs[Keys.activeServerId],
            restrictedRoots = prefs[Keys.restrictedRoots]?.toList()?.sorted() ?: listOf("/opt", "/var/www", "/home", "/srv", "/var/log"),
            autoRefreshSeconds = prefs[Keys.autoRefreshSeconds] ?: 10,
            backupDirectory = prefs[Keys.backupDirectory] ?: "/opt/forgelab-backups",
            backupIntervalHours = prefs[Keys.backupIntervalHours] ?: 24,
            scheduledBackupEnabled = prefs[Keys.scheduledBackup] ?: false,
            revealGraceSeconds = prefs[Keys.revealGraceSeconds] ?: 60
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(block: (AppSettings) -> AppSettings) {
        val current = current()
        val next = block(current)
        context.dataStore.edit { prefs ->
            prefs[Keys.apiBaseUrl] = next.apiBaseUrl
            if (next.apiKey != current.apiKey) {
                prefs[Keys.apiKeyEnc] = if (next.apiKey.isBlank()) "" else cipher.encrypt(next.apiKey)
            }
            prefs[Keys.model] = next.model
            prefs[Keys.temperature] = next.temperature.toString()
            prefs[Keys.maxTokens] = next.maxTokens
            prefs[Keys.timeoutMs] = next.timeoutMs
            prefs[Keys.tunnelEnabled] = next.tunnelEnabled
            prefs[Keys.tunnelLocalPort] = next.tunnelLocalPort
            next.activeServerId?.let { prefs[Keys.activeServerId] = it } ?: prefs.remove(Keys.activeServerId)
            prefs[Keys.restrictedRoots] = next.restrictedRoots.toSet()
            prefs[Keys.autoRefreshSeconds] = next.autoRefreshSeconds
            prefs[Keys.backupDirectory] = next.backupDirectory
            prefs[Keys.backupIntervalHours] = next.backupIntervalHours
            prefs[Keys.scheduledBackup] = next.scheduledBackupEnabled
            prefs[Keys.revealGraceSeconds] = next.revealGraceSeconds
        }
    }
}
