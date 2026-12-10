package com.myname.xrayclient.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class VpnStatus { DISCONNECTED, CONNECTING, CONNECTED }

data class VpnUiState(
    val status: VpnStatus = VpnStatus.DISCONNECTED,
    val serverName: String = "",
    val connectedSince: Long = 0L,
    val uploadSpeedBps: Long = 0L,
    val downloadSpeedBps: Long = 0L,
    val totalUpload: Long = 0L,
    val totalDownload: Long = 0L,
    val error: String? = null,
    val engine: String = "" // "xray" | "openvpn" | "" when disconnected
)

/** Process-wide VPN state shared by the service and the UI. */
object VpnState {
    private val _state = MutableStateFlow(VpnUiState())
    val state: StateFlow<VpnUiState> = _state
    fun update(transform: (VpnUiState) -> VpnUiState) { _state.value = transform(_state.value) }
}

/** In-memory real-time log shown on the Log screen. */
object LogBus {
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    fun log(message: String) {
        val line = "[${fmt.format(Date())}] $message"
        _lines.value = (_lines.value + line).takeLast(500)
    }
    fun clear() { _lines.value = emptyList() }
}
