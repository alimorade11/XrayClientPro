package com.myname.xrayclient

import android.Manifest
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.myname.xrayclient.ui.MainViewModel
import com.myname.xrayclient.ui.Strings
import com.myname.xrayclient.ui.screens.ConfigListScreen
import com.myname.xrayclient.ui.screens.HomeScreen
import com.myname.xrayclient.ui.screens.LogScreen
import com.myname.xrayclient.ui.screens.QrScannerScreen
import com.myname.xrayclient.ui.screens.SettingsScreen
import com.myname.xrayclient.vpn.VpnState
import com.myname.xrayclient.vpn.VpnStatus
import com.myname.xrayclient.vpn.XrayVpnService
import com.myname.xrayclient.vpn.OpenVpnManager
import com.myname.xrayclient.data.ConfigEntity

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AppRoot() }
    }
}

@Composable
private fun AppRoot(vm: MainViewModel = viewModel()) {
    val settings by vm.settings.collectAsState()
    val strings = Strings(fa = settings.language != "en")
    val dark = when (settings.theme) {
        "dark" -> true; "light" -> false; else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val message by vm.message.collectAsState()
    LaunchedEffect(message) {
        message?.let {
            val text = if (it.isEmpty()) strings.importFailed else "$it ${strings.imported}"
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            vm.message.value = null
        }
    }
    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
        CompositionLocalProvider(
            LocalLayoutDirection provides
                if (strings.fa) LayoutDirection.Rtl else LayoutDirection.Ltr
        ) {
            MainScaffold(vm, strings)
        }
    }
}

@Composable
private fun MainScaffold(vm: MainViewModel, s: Strings) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val configs by vm.configs.collectAsState()
    val vpn by VpnState.state.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var showScanner by remember { mutableStateOf(false) }
    var authDialogFor by remember { mutableStateOf<ConfigEntity?>(null) }

    fun connectConfig(config: ConfigEntity) {
        if (config.protocol == "openvpn") OpenVpnManager.connect(context, config)
        else XrayVpnService.connect(context, config.id)
    }

    // VPN permission flow: VpnService.prepare() shows the system consent dialog.
    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            configs.firstOrNull { it.id == settings.selectedConfigId }
                ?.let { connectConfig(it) }
        }
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { }

    fun startConnect(config: ConfigEntity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) vpnPermissionLauncher.launch(prepareIntent)
        else connectConfig(config)
    }

    // Check for a new release once when the app opens.
    LaunchedEffect(Unit) { vm.checkForUpdate() }
    val updateInfo by vm.updateInfo.collectAsState()
    val updateProgress by vm.updateProgress.collectAsState()
    updateInfo?.let { info ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (updateProgress == null) vm.dismissUpdate() },
            title = { Text(s.updateAvailable) },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text("Xray Client Pro ${info.version}")
                    updateProgress?.let { pct ->
                        Text("${s.downloading} $pct%")
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { pct / 100f })
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = { vm.downloadAndInstallUpdate() },
                    enabled = updateProgress == null) { Text(s.updateDownloadInstall) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { vm.dismissUpdate() },
                    enabled = updateProgress == null) { Text(s.later) }
            }
        )
    }

    fun toggleVpn() {
        if (vpn.status != VpnStatus.DISCONNECTED) {
            if (vpn.engine == "openvpn") OpenVpnManager.disconnect(context)
            else XrayVpnService.disconnect(context)
            return
        }
        val selected = configs.firstOrNull { it.id == settings.selectedConfigId }
        if (selected == null) {
            Toast.makeText(context, s.noServer, Toast.LENGTH_SHORT).show()
            tab = 1
            return
        }
        // OpenVPN configs with auth-user-pass and no stored credentials ask first.
        if (selected.protocol == "openvpn" && OpenVpnManager.needsCredentials(selected)) {
            authDialogFor = selected
            return
        }
        startConnect(selected)
    }

    if (showScanner) {
        QrScannerScreen(
            onResult = { text -> showScanner = false; vm.importText(text) },
            onClose = { showScanner = false })
        return
    }

    authDialogFor?.let { config ->
        var username by remember(config.id) { mutableStateOf(config.username) }
        var password by remember(config.id) { mutableStateOf("") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { authDialogFor = null },
            title = { Text(s.openvpnAuth) },
            text = {
                androidx.compose.foundation.layout.Column {
                    androidx.compose.material3.OutlinedTextField(
                        value = username, onValueChange = { username = it },
                        label = { Text(s.username) }, singleLine = true)
                    androidx.compose.material3.OutlinedTextField(
                        value = password, onValueChange = { password = it },
                        label = { Text(s.password) }, singleLine = true,
                        visualTransformation =
                            androidx.compose.ui.text.input.PasswordVisualTransformation())
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    vm.saveCredentials(config, username, password)
                    authDialogFor = null
                    startConnect(config.copy(username = username, password = password))
                }) { Text(s.connect) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { authDialogFor = null }) {
                    Text(s.cancel)
                }
            }
        )
    }

    Scaffold(bottomBar = {
        NavigationBar {
            NavigationBarItem(selected = tab == 0, onClick = { tab = 0 },
                icon = { Icon(Icons.Filled.Home, null) }, label = { Text(s.home) })
            NavigationBarItem(selected = tab == 1, onClick = { tab = 1 },
                icon = { Icon(Icons.Filled.List, null) }, label = { Text(s.configs) })
            NavigationBarItem(selected = tab == 2, onClick = { tab = 2 },
                icon = { Icon(Icons.Filled.Terminal, null) }, label = { Text(s.logs) })
            NavigationBarItem(selected = tab == 3, onClick = { tab = 3 },
                icon = { Icon(Icons.Filled.Settings, null) }, label = { Text(s.settings) })
        }
    }) { padding ->
        androidx.compose.foundation.layout.Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> HomeScreen(vm, s) { toggleVpn() }
                1 -> ConfigListScreen(vm, s) { showScanner = true }
                2 -> LogScreen(s)
                else -> SettingsScreen(vm, s)
            }
        }
    }
}
