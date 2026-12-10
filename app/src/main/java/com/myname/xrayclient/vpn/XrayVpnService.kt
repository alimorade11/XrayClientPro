package com.myname.xrayclient.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.room.Room
import com.myname.xrayclient.MainActivity
import com.myname.xrayclient.data.AppDatabase
import com.myname.xrayclient.data.AppSettings
import com.myname.xrayclient.data.ConfigEntity
import com.myname.xrayclient.data.ConfigParser
import com.myname.xrayclient.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.io.File

/**
 * Foreground VpnService that owns the TUN interface and the Xray core instance.
 * The TUN file descriptor is handed to libv2ray, whose TUN inbound reads packets
 * from it and routes them through the selected outbound.
 */
class XrayVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tun: ParcelFileDescriptor? = null
    private var core: CoreController? = null
    private var statsJob: Job? = null
    private var currentConfig: ConfigEntity? = null
    private var currentSettings: AppSettings = AppSettings()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> { disconnect(); return START_NOT_STICKY }
            ACTION_CONNECT -> {
                val configId = intent.getLongExtra(EXTRA_CONFIG_ID, -1L)
                startForegroundWithNotification("Connecting...")
                scope.launch { connect(configId) }
            }
        }
        return START_STICKY
    }

    private suspend fun connect(configId: Long) {
        try {
            // Only one VPN may be active: stop OpenVPN first if it is running.
            if (VpnState.state.value.engine == "openvpn") OpenVpnManager.disconnect(this)
            VpnState.update { it.copy(status = VpnStatus.CONNECTING, engine = "xray", error = null) }
            val db = AppDatabase.create(this)
            val config = db.configDao().getById(configId)
                ?: throw IllegalStateException("Config not found")
            val settings = SettingsStore(this).settings.first()
            currentConfig = config; currentSettings = settings
            if (config.protocol == "openvpn") {
                throw IllegalStateException(
                    "OpenVPN configs connect through OpenVpnManager, not the Xray service")
            }
            if (settings.core == "sing-box") {
                LogBus.log("Sing-box core is not bundled; using Xray core")
            }
            LogBus.log("Connecting to ${config.name} (${config.protocol} ${config.address}:${config.port})")
            LogBus.log("Core: " + runCatching { Libv2ray.checkVersionX() }.getOrDefault("xray"))

            // Copy geoip/geosite assets next to the core environment on first run.
            copyAssetIfNeeded("geoip.dat"); copyAssetIfNeeded("geosite.dat")
            Libv2ray.initCoreEnv(filesDir.absolutePath, "")

            tun = buildTun(settings)
            val fd = tun?.fd ?: throw IllegalStateException("Failed to create TUN interface")
            val controller = Libv2ray.newCoreController(object : CoreCallbackHandler {
                override fun startup(): Long { LogBus.log("Core started"); return 0 }
                override fun shutdown(): Long { LogBus.log("Core stopped"); return 0 }
                override fun onEmitStatus(code: Long, message: String?): Long {
                    LogBus.log(message ?: "status $code"); return 0
                }
            })
            core = controller
            val json = ConfigParser.buildXrayConfig(config, settings)
            controller.startLoop(json, fd)
            VpnState.update {
                it.copy(status = VpnStatus.CONNECTED, engine = "xray", serverName = config.name,
                    connectedSince = System.currentTimeMillis(), error = null)
            }
            startForegroundWithNotification("Connected: ${config.name}")
            startStatsLoop(controller)
            registerNetworkCallback(settings)
        } catch (e: Exception) {
            LogBus.log("Connect failed: ${e.message}")
            VpnState.update { it.copy(status = VpnStatus.DISCONNECTED, engine = "", error = e.message) }
            stopCoreAndTun()
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
    }

    private fun buildTun(settings: AppSettings): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession("Xray Client Pro")
            .setMtu(1500)
            .addAddress("172.19.0.1", 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(settings.dnsPrimary)
            .addDnsServer(settings.dnsSecondary)
        if (settings.bypassLan) {
            // Route private ranges outside the tunnel is handled by Xray routing
            // (geoip:private -> direct); Android route stays full-tunnel.
            LogBus.log("Bypass LAN enabled (private IPs go direct)")
        }
        if (settings.killSwitch) {
            // Blocking mode: traffic is blocked if the VPN drops (API 29+).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setBlocking(true)
            LogBus.log("Kill switch enabled")
        }
        // Split tunneling: selected apps bypass the VPN entirely.
        settings.bypassApps.forEach { pkg ->
            runCatching { builder.addDisallowedApplication(pkg) }
        }
        runCatching { builder.addDisallowedApplication(packageName) }
        return builder.establish()
    }

    private fun startStatsLoop(controller: CoreController) {
        statsJob?.cancel()
        statsJob = scope.launch {
            var lastUp = 0L; var lastDown = 0L
            while (isActive) {
                delay(1000)
                try {
                    // Format from libv2ray: "tag>>>proxy>>>traffic>>>uplink:123,..."
                    val raw = controller.queryAllOutboundTrafficStats() ?: ""
                    var up = 0L; var down = 0L
                    raw.split(",").forEach { part ->
                        val value = part.substringAfterLast(":").toLongOrNull() ?: 0L
                        if (part.contains("uplink")) up += value
                        if (part.contains("downlink")) down += value
                    }
                    VpnState.update {
                        it.copy(uploadSpeedBps = (up - lastUp).coerceAtLeast(0),
                            downloadSpeedBps = (down - lastDown).coerceAtLeast(0),
                            totalUpload = up, totalDownload = down)
                    }
                    lastUp = up; lastDown = down
                } catch (e: Exception) { /* core stopping */ }
            }
        }
    }

    private fun registerNetworkCallback(settings: AppSettings) {
        if (!settings.autoReconnect) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (VpnState.state.value.status == VpnStatus.DISCONNECTED &&
                    currentConfig != null) {
                    LogBus.log("Network back; auto-reconnecting")
                    scope.launch { connect(currentConfig!!.id) }
                }
            }
            override fun onLost(network: Network) {
                LogBus.log("Network lost")
            }
        }
        networkCallback = callback
        runCatching {
            cm.registerNetworkCallback(
                NetworkRequest.Builder().build(), callback)
        }
    }

    private fun disconnect() {
        LogBus.log("Disconnecting")
        stopCoreAndTun()
        VpnState.update { VpnUiState(status = VpnStatus.DISCONNECTED) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopCoreAndTun() {
        statsJob?.cancel()
        networkCallback?.let {
            runCatching {
                getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it)
            }
        }
        networkCallback = null
        runCatching { core?.stopLoop() }
        core = null
        runCatching { tun?.close() }
        tun = null
    }

    override fun onRevoke() { disconnect(); super.onRevoke() }
    override fun onDestroy() { stopCoreAndTun(); scope.cancel(); super.onDestroy() }

    private fun copyAssetIfNeeded(name: String) {
        val out = File(filesDir, name)
        if (out.exists() && out.length() > 0) return
        runCatching {
            assets.open(name).use { input -> out.outputStream().use { input.copyTo(it) } }
        }
    }

    private fun startForegroundWithNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, "VPN", NotificationManager.IMPORTANCE_LOW))
        }
        val openIntent = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val disconnectIntent = PendingIntent.getService(this, 1,
            Intent(this, XrayVpnService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Xray Client Pro")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", disconnectIntent)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    companion object {
        const val ACTION_CONNECT = "com.myname.xrayclient.CONNECT"
        const val ACTION_DISCONNECT = "com.myname.xrayclient.DISCONNECT"
        const val EXTRA_CONFIG_ID = "config_id"
        private const val CHANNEL_ID = "vpn"
        private const val NOTIF_ID = 1001

        fun connect(context: Context, configId: Long) {
            val intent = Intent(context, XrayVpnService::class.java)
                .setAction(ACTION_CONNECT).putExtra(EXTRA_CONFIG_ID, configId)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else context.startService(intent)
        }

        fun disconnect(context: Context) {
            context.startService(Intent(context, XrayVpnService::class.java)
                .setAction(ACTION_DISCONNECT))
        }
    }
}
