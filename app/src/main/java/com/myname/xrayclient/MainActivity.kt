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
    val vpn by VpnState.state.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var showScanner by remember { mutableStateOf(false) }

    // VPN permission flow: VpnService.prepare() shows the system consent dialog.
    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            XrayVpnService.connect(context, settings.selectedConfigId)
        }
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { }

    fun toggleVpn() {
        if (vpn.status != VpnStatus.DISCONNECTED) {
            XrayVpnService.disconnect(context)
            return
        }
        if (settings.selectedConfigId == -1L) {
            Toast.makeText(context, s.noServer, Toast.LENGTH_SHORT).show()
            tab = 1
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) vpnPermissionLauncher.launch(prepareIntent)
        else XrayVpnService.connect(context, settings.selectedConfigId)
    }

    if (showScanner) {
        QrScannerScreen(
            onResult = { text -> showScanner = false; vm.importText(text) },
            onClose = { showScanner = false })
        return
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
