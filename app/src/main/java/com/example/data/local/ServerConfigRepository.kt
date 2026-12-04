package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.ServerConnectionConfig
import com.example.domain.model.ServerModeChoice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.serverConfigDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "instacomment_server_config_prefs",
)

class ServerConfigRepository(private val context: Context) {

    private object Keys {
        val MODE_CHOICE = stringPreferencesKey("srv_mode_choice")
        val SSH_HOST = stringPreferencesKey("srv_ssh_host")
        val SSH_PORT = intPreferencesKey("srv_ssh_port")
        val SSH_USER = stringPreferencesKey("srv_ssh_user")
        val ENC_SSH_PASSWORD = stringPreferencesKey("srv_enc_ssh_password")
        val REMOTE_DEPLOYED = booleanPreferencesKey("srv_remote_deployed")
        val REMOTE_OS = stringPreferencesKey("srv_remote_os")
        val REMOTE_IP_COUNTRY = stringPreferencesKey("srv_remote_ip_country")
        val LAST_CONFIGURED = longPreferencesKey("srv_last_configured")
    }

    val configFlow: Flow<ServerConnectionConfig> = context.serverConfigDataStore.data.map { prefs ->
        parseConfig(prefs)
    }

    suspend fun getConfigOnce(): ServerConnectionConfig {
        return parseConfig(context.serverConfigDataStore.data.first())
    }

    suspend fun saveConfig(config: ServerConnectionConfig) {
        context.serverConfigDataStore.edit { prefs ->
            prefs[Keys.MODE_CHOICE] = config.modeChoice.name
            prefs[Keys.SSH_HOST] = config.sshHost.trim()
            prefs[Keys.SSH_PORT] = config.sshPort.coerceIn(1, 65535)
            prefs[Keys.SSH_USER] = config.sshUsername.trim().ifBlank { "root" }
            if (config.sshPassword.isNotEmpty()) {
                prefs[Keys.ENC_SSH_PASSWORD] = SessionCrypto.encrypt(config.sshPassword)
            } else {
                prefs.remove(Keys.ENC_SSH_PASSWORD)
            }
            prefs[Keys.REMOTE_DEPLOYED] = config.remoteProxyDeployed
            prefs[Keys.REMOTE_OS] = config.remoteOsSummary
            prefs[Keys.REMOTE_IP_COUNTRY] = config.remoteIpCountry
            prefs[Keys.LAST_CONFIGURED] = config.lastConfiguredMillis
        }
    }

    suspend fun chooseDirectDeviceMode() {
        val current = getConfigOnce()
        saveConfig(
            current.copy(
                modeChoice = ServerModeChoice.DIRECT_DEVICE,
                lastConfiguredMillis = System.currentTimeMillis(),
            ),
        )
    }

    private fun parseConfig(prefs: Preferences): ServerConnectionConfig {
        val choice = runCatching {
            ServerModeChoice.valueOf(prefs[Keys.MODE_CHOICE] ?: ServerModeChoice.UNDECIDED.name)
        }.getOrDefault(ServerModeChoice.UNDECIDED)
        val encPass = prefs[Keys.ENC_SSH_PASSWORD].orEmpty()
        val password = if (encPass.isNotBlank()) SessionCrypto.decrypt(encPass) else ""
        return ServerConnectionConfig(
            modeChoice = choice,
            sshHost = prefs[Keys.SSH_HOST].orEmpty(),
            sshPort = prefs[Keys.SSH_PORT] ?: 22,
            sshUsername = prefs[Keys.SSH_USER].orEmpty().ifBlank { "root" },
            sshPassword = password,
            remoteProxyDeployed = prefs[Keys.REMOTE_DEPLOYED] ?: false,
            remoteOsSummary = prefs[Keys.REMOTE_OS].orEmpty(),
            remoteIpCountry = prefs[Keys.REMOTE_IP_COUNTRY].orEmpty(),
            lastConfiguredMillis = prefs[Keys.LAST_CONFIGURED] ?: 0L,
        )
    }
}
