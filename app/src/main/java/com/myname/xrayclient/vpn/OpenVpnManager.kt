package com.myname.xrayclient.vpn

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.myname.xrayclient.data.ConfigEntity
import de.blinkt.openvpn.VpnProfile
import de.blinkt.openvpn.core.ConfigParser
import de.blinkt.openvpn.core.ConnectionStatus
import de.blinkt.openvpn.core.IOpenVPNServiceInternal
import de.blinkt.openvpn.core.OpenVPNService
import de.blinkt.openvpn.core.ProfileManager
import de.blinkt.openvpn.core.VPNLaunchHelper
import de.blinkt.openvpn.core.VpnStatus
import com.myname.xrayclient.vpn.VpnStatus as AppVpnStatus
import java.io.StringReader
import java.util.UUID

/**
 * OpenVPN engine integration based on ics-openvpn (OpenVPN for Android,
 * GPLv2, https://github.com/schwabe/ics-openvpn), skeleton/OpenVPN 2.x build
 * vendored as app/libs/openvpn.aar. The tunnel itself runs in
 * de.blinkt.openvpn.core.OpenVPNService (process :openvpn); this object
 * converts stored .ovpn configs to VpnProfiles, starts/stops that service,
 * and mirrors its status/log/traffic into the app's VpnState/LogBus.
 */
object OpenVpnManager {

    private var listenersRegistered = false
    private var activeConfigName: String = ""

    /** Parse a stored .ovpn config into an ics-openvpn profile. Throws on parse errors. */
    fun parseProfile(config: ConfigEntity): VpnProfile {
        val parser = ConfigParser()
        parser.parseConfig(StringReader(config.rawLink))
        val profile = parser.convertProfile()
        profile.mName = config.name
        // Stable UUID per stored config so reconnects reuse the same profile file.
        profile.setUUID(UUID.nameUUIDFromBytes("xrayclient-openvpn-${config.id}".toByteArray()))
        if (config.username.isNotEmpty()) profile.mUsername = config.username
        if (config.password.isNotEmpty()) profile.mPassword = config.password
        return profile
    }

    /** True when the config needs a username/password the user has not stored yet. */
    fun needsCredentials(config: ConfigEntity): Boolean {
        return try {
            parseProfile(config).needUserPWInput(null, null) != 0
        } catch (e: Exception) {
            false // parse errors are reported at connect time
        }
    }

    fun connect(context: Context, config: ConfigEntity) {
        // Only one VPN may be active: stop the Xray tunnel first.
        XrayVpnService.disconnect(context)
        registerListeners()
        activeConfigName = config.name
        try {
            VpnState.update {
                it.copy(status = AppVpnStatus.CONNECTING, engine = "openvpn",
                    serverName = config.name, error = null)
            }
            val profile = parseProfile(config)
            val check = profile.checkProfile(context)
            if (check != de.blinkt.openvpn.R.string.no_error_found) {
                throw IllegalStateException(context.getString(check))
            }
            LogBus.log("OpenVPN connecting to ${config.name} (${config.address}:${config.port})")
            val pm = ProfileManager.getInstance(context)
            pm.addProfile(profile)
            ProfileManager.saveProfile(context, profile)
            pm.saveProfileList(context)
            VPNLaunchHelper.startOpenVpn(profile, context, "Xray Client Pro", true)
        } catch (e: Exception) {
            LogBus.log("OpenVPN connect failed: ${e.message}")
            VpnState.update {
                it.copy(status = AppVpnStatus.DISCONNECTED, engine = "", error = e.message)
            }
        }
    }

    fun disconnect(context: Context) {
        LogBus.log("OpenVPN disconnecting")
        val intent = Intent(context, OpenVPNService::class.java)
            .setAction(OpenVPNService.START_SERVICE)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                try {
                    IOpenVPNServiceInternal.Stub.asInterface(service)?.stopVPN(false)
                } catch (e: Exception) {
                    LogBus.log("OpenVPN stop failed: ${e.message}")
                }
                runCatching { context.unbindService(this) }
            }
            override fun onServiceDisconnected(name: ComponentName?) {}
        }
        if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) {
            LogBus.log("OpenVPN service not running")
        }
        VpnState.update { VpnUiState(status = AppVpnStatus.DISCONNECTED) }
    }

    private fun registerListeners() {
        if (listenersRegistered) return
        listenersRegistered = true

        VpnStatus.addStateListener(object : VpnStatus.StateListener {
            override fun updateState(
                state: String?, logmessage: String?, localizedResId: Int,
                level: ConnectionStatus?, intent: Intent?
            ) {
                // Only mirror state while OpenVPN is the active engine.
                if (VpnState.state.value.engine != "openvpn" &&
                    level != ConnectionStatus.LEVEL_CONNECTED) return
                when (level) {
                    ConnectionStatus.LEVEL_CONNECTED -> VpnState.update {
                        it.copy(
                            status = AppVpnStatus.CONNECTED, engine = "openvpn",
                            serverName = activeConfigName,
                            connectedSince = if (it.connectedSince > 0 &&
                                it.status == AppVpnStatus.CONNECTED) it.connectedSince
                                else System.currentTimeMillis(),
                            error = null
                        )
                    }
                    ConnectionStatus.LEVEL_CONNECTING_SERVER_REPLIED,
                    ConnectionStatus.LEVEL_CONNECTING_NO_SERVER_REPLY_YET,
                    ConnectionStatus.LEVEL_START,
                    ConnectionStatus.LEVEL_WAITING_FOR_USER_INPUT -> VpnState.update {
                        it.copy(status = AppVpnStatus.CONNECTING, engine = "openvpn",
                            serverName = activeConfigName)
                    }
                    ConnectionStatus.LEVEL_AUTH_FAILED -> VpnState.update {
                        it.copy(status = AppVpnStatus.DISCONNECTED, engine = "",
                            error = "OpenVPN authentication failed")
                    }
                    ConnectionStatus.LEVEL_NOTCONNECTED -> {
                        if (VpnState.state.value.engine == "openvpn") {
                            VpnState.update { VpnUiState(status = AppVpnStatus.DISCONNECTED) }
                        }
                    }
                    else -> Unit
                }
            }

            override fun setConnectedVPN(uuid: String?) {}
        })

        VpnStatus.addLogListener { item ->
            val message = item?.toString()?.trim()
            if (!message.isNullOrEmpty()) LogBus.log("OpenVPN: $message")
        }

        VpnStatus.addByteCountListener { inBytes, outBytes, diffIn, diffOut ->
            if (VpnState.state.value.engine == "openvpn") {
                VpnState.update {
                    it.copy(
                        downloadSpeedBps = diffIn.coerceAtLeast(0),
                        uploadSpeedBps = diffOut.coerceAtLeast(0),
                        totalDownload = inBytes, totalUpload = outBytes
                    )
                }
            }
        }
    }
}
