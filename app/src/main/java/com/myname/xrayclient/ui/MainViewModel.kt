package com.myname.xrayclient.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.myname.xrayclient.data.AppDatabase
import com.myname.xrayclient.data.AppSettings
import com.myname.xrayclient.data.ConfigEntity
import com.myname.xrayclient.data.ConfigRepository
import com.myname.xrayclient.data.SettingsStore
import com.myname.xrayclient.data.Updater
import com.myname.xrayclient.vpn.LogBus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** MVVM ViewModel: exposes configs/settings/pings to Compose, delegates work to Repository. */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val db = AppDatabase.create(app)
    private val repository = ConfigRepository(db.configDao())
    private val settingsStore = SettingsStore(app)

    val configs: StateFlow<List<ConfigEntity>> = repository.configs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val settings: StateFlow<AppSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())
    val pings = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val message = MutableStateFlow<String?>(null)

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsStore.update(transform, settings.value) }
    }

    fun selectConfig(id: Long) = updateSettings { it.copy(selectedConfigId = id) }

    fun importText(text: String) {
        viewModelScope.launch {
            val count = runCatching { repository.addFromText(text) }.getOrDefault(0)
            message.value = if (count > 0) "$count" else ""
            LogBus.log("Imported $count config(s)")
            if (count > 0 && settings.value.selectedConfigId == -1L) {
                configs.value.lastOrNull()?.let { selectConfig(it.id) }
            }
        }
    }

    fun saveCredentials(config: ConfigEntity, username: String, password: String) {
        viewModelScope.launch {
            repository.update(config.copy(username = username, password = password))
        }
    }

    fun renameConfig(config: ConfigEntity, newName: String) {
        viewModelScope.launch { repository.update(config.copy(name = newName)) }
    }
    fun deleteConfig(config: ConfigEntity) {
        viewModelScope.launch { repository.delete(config) }
    }
    fun duplicateConfig(config: ConfigEntity) {
        viewModelScope.launch { repository.duplicate(config) }
    }

    fun pingOne(config: ConfigEntity) {
        viewModelScope.launch {
            val ms = repository.ping(config)
            pings.value = pings.value + (config.id to ms)
        }
    }
    fun pingAll() {
        viewModelScope.launch {
            pings.value = repository.pingAll(configs.value)
            LogBus.log("Ping test finished for ${configs.value.size} server(s)")
        }
    }

    val updatingServers = MutableStateFlow(false)

    /** One-tap: fetch fresh US residential OpenVPN servers from VPN Gate. */
    fun updateServers() {
        if (updatingServers.value) return
        updatingServers.value = true
        viewModelScope.launch {
            try {
                val count = repository.updateVpnGateUs()
                message.value = "$count"
                LogBus.log("VPN Gate US servers updated: $count config(s)")
            } catch (e: Exception) {
                message.value = ""
                LogBus.log("VPN Gate update failed: ${e.message}")
            } finally {
                updatingServers.value = false
            }
        }
    }

    val updateInfo = MutableStateFlow<Updater.UpdateInfo?>(null)
    val updateProgress = MutableStateFlow<Int?>(null) // null = not downloading

    /** Checks GitHub for a newer release; called once when the app opens. */
    fun checkForUpdate() {
        viewModelScope.launch {
            runCatching { Updater.check(getApplication()) }
                .onSuccess { updateInfo.value = it }
        }
    }

    fun dismissUpdate() { updateInfo.value = null }

    /** Downloads the new APK inside the app, then opens the installer. */
    fun downloadAndInstallUpdate() {
        val info = updateInfo.value ?: return
        if (updateProgress.value != null) return
        updateProgress.value = 0
        viewModelScope.launch {
            try {
                val apk = Updater.download(getApplication(), info) { pct ->
                    updateProgress.value = pct
                }
                LogBus.log("Update ${info.version} downloaded, opening installer")
                Updater.install(getApplication(), apk)
                updateInfo.value = null
            } catch (e: Exception) {
                LogBus.log("Update download failed: ${e.message}")
                message.value = ""
            } finally {
                updateProgress.value = null
            }
        }
    }

    val githubSubSources get() = repository.githubSubSources
    val importingSub = MutableStateFlow(false)

    /** One-tap import of a public GitHub subscription source. */
    fun importGithubSub(url: String) {
        if (importingSub.value) return
        importingSub.value = true
        viewModelScope.launch {
            try {
                val count = repository.importGithubSubscription(url)
                message.value = "$count"
                LogBus.log("GitHub subscription imported: $count config(s)")
            } catch (e: Exception) {
                message.value = ""
                LogBus.log("GitHub subscription failed: ${e.message}")
            } finally {
                importingSub.value = false
            }
        }
    }

    fun updateSubscription() {
        val url = settings.value.subscriptionUrl
        if (url.isBlank()) return
        viewModelScope.launch {
            try {
                val count = repository.updateSubscription(url)
                message.value = "$count"
                LogBus.log("Subscription updated: $count config(s)")
            } catch (e: Exception) {
                message.value = ""
                LogBus.log("Subscription update failed: ${e.message}")
            }
        }
    }
}
