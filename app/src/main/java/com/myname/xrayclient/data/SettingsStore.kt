package com.myname.xrayclient.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/** All user settings. Stored with DataStore Preferences (app-private storage).
 *  Note: DataStore itself is not encrypted; no encryption is claimed here. */
data class AppSettings(
    val language: String = "fa",            // fa | en
    val theme: String = "system",           // system | dark | light
    val routing: String = "global",         // global | bypass (bypass LAN / private IPs)
    val dnsPrimary: String = "1.1.1.1",
    val dnsSecondary: String = "8.8.8.8",
    val muxEnabled: Boolean = false,
    val fragmentEnabled: Boolean = false,
    val core: String = "xray",              // xray | sing-box (sing-box not bundled yet)
    val allowInsecure: Boolean = false,
    val bypassLan: Boolean = true,
    val killSwitch: Boolean = false,
    val autoReconnect: Boolean = true,
    val subscriptionUrl: String = "",
    val selectedConfigId: Long = -1L,
    val bypassApps: Set<String> = emptySet() // split tunneling: apps that bypass the VPN
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val language = stringPreferencesKey("language")
        val theme = stringPreferencesKey("theme")
        val routing = stringPreferencesKey("routing")
        val dnsPrimary = stringPreferencesKey("dns_primary")
        val dnsSecondary = stringPreferencesKey("dns_secondary")
        val mux = booleanPreferencesKey("mux")
        val fragment = booleanPreferencesKey("fragment")
        val core = stringPreferencesKey("core")
        val allowInsecure = booleanPreferencesKey("allow_insecure")
        val bypassLan = booleanPreferencesKey("bypass_lan")
        val killSwitch = booleanPreferencesKey("kill_switch")
        val autoReconnect = booleanPreferencesKey("auto_reconnect")
        val subscriptionUrl = stringPreferencesKey("subscription_url")
        val selectedId = longPreferencesKey("selected_config_id")
        val bypassApps = stringSetPreferencesKey("bypass_apps")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            language = p[Keys.language] ?: "fa",
            theme = p[Keys.theme] ?: "system",
            routing = p[Keys.routing] ?: "global",
            dnsPrimary = p[Keys.dnsPrimary] ?: "1.1.1.1",
            dnsSecondary = p[Keys.dnsSecondary] ?: "8.8.8.8",
            muxEnabled = p[Keys.mux] ?: false,
            fragmentEnabled = p[Keys.fragment] ?: false,
            core = p[Keys.core] ?: "xray",
            allowInsecure = p[Keys.allowInsecure] ?: false,
            bypassLan = p[Keys.bypassLan] ?: true,
            killSwitch = p[Keys.killSwitch] ?: false,
            autoReconnect = p[Keys.autoReconnect] ?: true,
            subscriptionUrl = p[Keys.subscriptionUrl] ?: "",
            selectedConfigId = p[Keys.selectedId] ?: -1L,
            bypassApps = p[Keys.bypassApps] ?: emptySet()
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings, current: AppSettings) {
        val s = transform(current)
        context.dataStore.edit { p ->
            p[Keys.language] = s.language; p[Keys.theme] = s.theme; p[Keys.routing] = s.routing
            p[Keys.dnsPrimary] = s.dnsPrimary; p[Keys.dnsSecondary] = s.dnsSecondary
            p[Keys.mux] = s.muxEnabled; p[Keys.fragment] = s.fragmentEnabled; p[Keys.core] = s.core
            p[Keys.allowInsecure] = s.allowInsecure; p[Keys.bypassLan] = s.bypassLan
            p[Keys.killSwitch] = s.killSwitch; p[Keys.autoReconnect] = s.autoReconnect
            p[Keys.subscriptionUrl] = s.subscriptionUrl; p[Keys.selectedId] = s.selectedConfigId
            p[Keys.bypassApps] = s.bypassApps
        }
    }
}
