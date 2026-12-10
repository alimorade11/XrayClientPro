package com.myname.xrayclient.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myname.xrayclient.data.AppSettings
import com.myname.xrayclient.data.ConfigEntity
import com.myname.xrayclient.ui.MainViewModel
import com.myname.xrayclient.ui.Strings
import com.myname.xrayclient.vpn.LogBus
import com.myname.xrayclient.vpn.VpnState
import com.myname.xrayclient.vpn.VpnStatus
import kotlinx.coroutines.delay

fun formatSpeed(bps: Long): String = when {
    bps >= 1_000_000 -> String.format("%.2f MB/s", bps / 1_000_000.0)
    bps >= 1_000 -> String.format("%.1f KB/s", bps / 1_000.0)
    else -> "$bps B/s"
}

// ---------------- Home ----------------
@Composable
fun HomeScreen(vm: MainViewModel, s: Strings, onToggleVpn: () -> Unit) {
    val vpn by VpnState.state.collectAsState()
    val configs by vm.configs.collectAsState()
    val settings by vm.settings.collectAsState()
    val pings by vm.pings.collectAsState()
    val selected = configs.firstOrNull { it.id == settings.selectedConfigId }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(vpn.status) {
        while (vpn.status == VpnStatus.CONNECTED) { now = System.currentTimeMillis(); delay(1000) }
    }
    val elapsed = if (vpn.connectedSince > 0) (now - vpn.connectedSince) / 1000 else 0
    val timerText = String.format("%02d:%02d:%02d", elapsed / 3600, (elapsed % 3600) / 60, elapsed % 60)

    Column(Modifier.fillMaxSize().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Text(selected?.name ?: s.noServer, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(when (vpn.status) {
            VpnStatus.CONNECTED -> s.connected
            VpnStatus.CONNECTING -> s.connecting
            VpnStatus.DISCONNECTED -> s.disconnected
        }, color = if (vpn.status == VpnStatus.CONNECTED)
            MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        vpn.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(24.dp))
        Button(onClick = onToggleVpn, modifier = Modifier.size(180.dp),
            shape = androidx.compose.foundation.shape.CircleShape) {
            Text(if (vpn.status == VpnStatus.DISCONNECTED) s.connect else s.disconnect,
                fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            StatItem(s.download, formatSpeed(vpn.downloadSpeedBps))
            StatItem(s.upload, formatSpeed(vpn.uploadSpeedBps))
            StatItem(s.timer, timerText)
        }
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = { selected?.let { vm.pingOne(it) } }, enabled = selected != null) {
            val ms = selected?.let { pings[it.id] }
            Text(s.ping + if (ms != null) ": ${if (ms < 0) "timeout" else "$ms ms"}" else "")
        }
    }
}

@Composable
private fun StatItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

// ---------------- Config list ----------------
@Composable
fun ConfigListScreen(vm: MainViewModel, s: Strings, onScanQr: () -> Unit) {
    val configs by vm.configs.collectAsState()
    val settings by vm.settings.collectAsState()
    val pings by vm.pings.collectAsState()
    val context = LocalContext.current
    var showAdd by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<ConfigEntity?>(null) }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            }.getOrNull()
            if (!text.isNullOrEmpty()) vm.importText(text)
        }
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text(s.configs, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            TextButton(onClick = { vm.pingAll() }) { Text(s.pingAll) }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(configs, key = { it.id }) { config ->
                var menuOpen by remember { mutableStateOf(false) }
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .clickable { vm.selectConfig(config.id) }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(config.name, fontWeight = FontWeight.Bold)
                            Text("${config.protocol}  ${config.address}:${config.port}" +
                                if (config.id == settings.selectedConfigId) "  • ${s.selected}" else "",
                                style = MaterialTheme.typography.bodySmall)
                            pings[config.id]?.let { ms ->
                                Text(if (ms < 0) "ping: timeout" else "ping: $ms ms",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text(s.ping) },
                                onClick = { menuOpen = false; vm.pingOne(config) })
                            DropdownMenuItem(text = { Text(s.edit) },
                                onClick = { menuOpen = false; editTarget = config })
                            DropdownMenuItem(text = { Text(s.duplicate) },
                                onClick = { menuOpen = false; vm.duplicateConfig(config) })
                            DropdownMenuItem(text = { Text(s.share) }, onClick = {
                                menuOpen = false
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, config.rawLink)
                                }
                                context.startActivity(Intent.createChooser(intent, s.share))
                            })
                            DropdownMenuItem(text = { Text(s.delete) },
                                onClick = { menuOpen = false; vm.deleteConfig(config) })
                        }
                    }
                }
            }
        }
        val updating by vm.updatingServers.collectAsState()
        Button(onClick = { vm.updateServers() }, enabled = !updating,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Text(if (updating) s.updatingServers else s.updateServers)
        }
        var showGithubSub by remember { mutableStateOf(false) }
        val importingSub by vm.importingSub.collectAsState()
        OutlinedButton(onClick = { showGithubSub = true }, enabled = !importingSub,
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Text(if (importingSub) s.importingSub else s.githubSub)
        }
        if (showGithubSub) {
            AlertDialog(onDismissRequest = { showGithubSub = false },
                title = { Text(s.githubSub) },
                text = {
                    Column {
                        vm.githubSubSources.forEach { (name, url) ->
                            TextButton(onClick = {
                                showGithubSub = false; vm.importGithubSub(url)
                            }) { Text(name) }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showGithubSub = false }) { Text(s.cancel) }
                })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            OutlinedButton(onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                if (!text.isNullOrEmpty()) vm.importText(text)
            }) { Text(s.importClipboard) }
            OutlinedButton(onClick = {
                fileLauncher.launch(arrayOf("*/*"))
            }) { Text(s.importFile) }
            OutlinedButton(onClick = onScanQr) { Text(s.scanQr) }
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.End) {
        FloatingActionButton(onClick = { showAdd = true }) {
            Icon(Icons.Filled.Add, contentDescription = s.addConfig)
        }
    }
    if (showAdd) {
        var text by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { showAdd = false },
            title = { Text(s.addConfig) },
            text = {
                OutlinedTextField(text, { text = it }, label = { Text(s.pasteLink) },
                    modifier = Modifier.fillMaxWidth(), minLines = 3)
            },
            confirmButton = {
                TextButton(onClick = { vm.importText(text); showAdd = false }) { Text(s.add) }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }) { Text(s.cancel) }
            })
    }
    editTarget?.let { target ->
        var name by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(onDismissRequest = { editTarget = null },
            title = { Text(s.edit) },
            text = {
                OutlinedTextField(name, { name = it }, label = { Text(s.name) },
                    modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(onClick = { vm.renameConfig(target, name); editTarget = null }) {
                    Text(s.save)
                }
            },
            dismissButton = {
                TextButton(onClick = { editTarget = null }) { Text(s.cancel) }
            })
    }
}

// ---------------- Logs ----------------
@Composable
fun LogScreen(s: Strings) {
    val lines by LogBus.lines.collectAsState()
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(s.logs, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Row {
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("log", lines.joinToString("\n")))
                }) { Icon(Icons.Filled.ContentCopy, null); Text(s.copy) }
                TextButton(onClick = { LogBus.clear() }) {
                    Icon(Icons.Filled.Delete, null); Text(s.clear)
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(lines) { line ->
                Text(line, style = MaterialTheme.typography.bodySmall,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            }
        }
    }
}

// ---------------- Settings ----------------
@Composable
fun SettingsScreen(vm: MainViewModel, s: Strings) {
    val settings by vm.settings.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(s.settings, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))

        ChoiceRow(s.language, listOf("fa" to "فارسی", "en" to "English"), settings.language) {
            vm.updateSettings { st -> st.copy(language = it) }
        }
        ChoiceRow(s.theme, listOf("system" to s.system, "dark" to s.dark, "light" to s.light),
            settings.theme) { vm.updateSettings { st -> st.copy(theme = it) } }
        ChoiceRow(s.routing, listOf("global" to s.global, "bypass" to s.bypass),
            settings.routing) { vm.updateSettings { st -> st.copy(routing = it) } }
        ChoiceRow(s.core, listOf("xray" to "Xray", "sing-box" to "Sing-box"),
            settings.core) { vm.updateSettings { st -> st.copy(core = it) } }

        var dns1 by remember(settings.dnsPrimary) { mutableStateOf(settings.dnsPrimary) }
        var dns2 by remember(settings.dnsSecondary) { mutableStateOf(settings.dnsSecondary) }
        Row(Modifier.fillMaxWidth()) {
            OutlinedTextField(dns1, { dns1 = it }, label = { Text(s.dns + " 1") },
                modifier = Modifier.weight(1f))
            Spacer(Modifier.size(8.dp))
            OutlinedTextField(dns2, { dns2 = it }, label = { Text(s.dns + " 2") },
                modifier = Modifier.weight(1f))
        }
        TextButton(onClick = {
            vm.updateSettings { it.copy(dnsPrimary = dns1, dnsSecondary = dns2) }
        }) { Text(s.save) }

        SwitchRow(s.bypass, settings.bypassLan) {
            vm.updateSettings { st -> st.copy(bypassLan = it) } }
        SwitchRow(s.killSwitch, settings.killSwitch) {
            vm.updateSettings { st -> st.copy(killSwitch = it) } }
        SwitchRow(s.autoReconnect, settings.autoReconnect) {
            vm.updateSettings { st -> st.copy(autoReconnect = it) } }
        SwitchRow(s.mux, settings.muxEnabled) {
            vm.updateSettings { st -> st.copy(muxEnabled = it) } }
        SwitchRow(s.fragment, settings.fragmentEnabled) {
            vm.updateSettings { st -> st.copy(fragmentEnabled = it) } }
        SwitchRow(s.allowInsecure, settings.allowInsecure) {
            vm.updateSettings { st -> st.copy(allowInsecure = it) } }

        Spacer(Modifier.height(12.dp))
        var subUrl by remember(settings.subscriptionUrl) { mutableStateOf(settings.subscriptionUrl) }
        OutlinedTextField(subUrl, { subUrl = it }, label = { Text(s.subscription) },
            modifier = Modifier.fillMaxWidth())
        Row {
            TextButton(onClick = {
                vm.updateSettings { it.copy(subscriptionUrl = subUrl) }
            }) { Text(s.save) }
            TextButton(onClick = {
                vm.updateSettings { it.copy(subscriptionUrl = subUrl) }
                vm.updateSubscription()
            }) { Text(s.updateSubscription) }
        }

        Spacer(Modifier.height(12.dp))
        SplitTunnelingSection(vm, s, settings)
        Spacer(Modifier.height(16.dp))
        AboutSection()
    }
}

@Composable
private fun ChoiceRow(label: String, options: List<Pair<String, String>>,
                      selected: String, onSelect: (String) -> Unit) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(label, fontWeight = FontWeight.Bold)
        Row {
            options.forEach { (value, text) ->
                if (value == selected) {
                    Button(onClick = { onSelect(value) }, modifier = Modifier.padding(end = 8.dp)) {
                        Text(text)
                    }
                } else {
                    OutlinedButton(onClick = { onSelect(value) },
                        modifier = Modifier.padding(end = 8.dp)) { Text(text) }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Split tunneling: pick installed apps that bypass the VPN. */
@Composable
private fun SplitTunnelingSection(vm: MainViewModel, s: Strings, settings: AppSettings) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val apps = remember {
        context.packageManager.getInstalledApplications(0)
            .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
            .sortedBy { context.packageManager.getApplicationLabel(it).toString() }
    }
    Column {
        TextButton(onClick = { expanded = !expanded }) {
            Text(s.splitTunneling + " (${settings.bypassApps.size})")
        }
        if (expanded) {
            apps.take(100).forEach { app ->
                val label = context.packageManager.getApplicationLabel(app).toString()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = app.packageName in settings.bypassApps,
                        onCheckedChange = { checked ->
                            vm.updateSettings { st ->
                                st.copy(bypassApps = if (checked)
                                    st.bypassApps + app.packageName
                                else st.bypassApps - app.packageName)
                            }
                        })
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
