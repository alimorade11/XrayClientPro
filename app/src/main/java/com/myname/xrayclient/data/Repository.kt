package com.myname.xrayclient.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import android.util.Base64

/** Repository layer between ViewModel and data sources (Room + network). */
class ConfigRepository(private val dao: ConfigDao) {
    val configs: Flow<List<ConfigEntity>> = dao.observeAll()

    suspend fun addFromText(text: String, source: String = "manual"): Int {
        val parsed = ConfigParser.parseAny(text, source)
        parsed.forEach { dao.insert(it) }
        return parsed.size
    }

    suspend fun update(config: ConfigEntity) = dao.update(config)
    suspend fun delete(config: ConfigEntity) = dao.delete(config)
    suspend fun duplicate(config: ConfigEntity) =
        dao.insert(config.copy(id = 0, name = config.name + " (copy)"))
    suspend fun getById(id: Long): ConfigEntity? = dao.getById(id)

    /** Downloads a subscription URL and replaces previously imported subscription configs. */
    suspend fun updateSubscription(url: String): Int = withContext(Dispatchers.IO) {
        val body = URL(url).openConnection().apply {
            connectTimeout = 15000; readTimeout = 15000
            setRequestProperty("User-Agent", "XrayClientPro/1.0.0")
        }.getInputStream().bufferedReader().readText()
        val parsed = ConfigParser.parseAny(body, source = "subscription")
        if (parsed.isNotEmpty()) {
            dao.deleteSubscriptionConfigs()
            parsed.forEach { dao.insert(it) }
        }
        parsed.size
    }

    /** Well-known public GitHub subscription sources (verified live). */
    val githubSubSources = listOf(
        "V2RayAggregator" to
            "https://raw.githubusercontent.com/mahdibland/V2RayAggregator/master/sub/sub_merge.txt",
        "TGParse" to
            "https://raw.githubusercontent.com/Surfboardv2ray/TGParse/main/splitted/mixed",
        "v2rayNG-Config" to
            "https://raw.githubusercontent.com/ALIILAPRO/v2rayNG-Config/main/sub.txt"
    )

    /**
     * Downloads a public subscription from GitHub and replaces previously
     * imported GitHub-subscription configs. Capped so the list stays usable.
     */
    suspend fun importGithubSubscription(url: String): Int = withContext(Dispatchers.IO) {
        val body = URL(url).openConnection().apply {
            connectTimeout = 20000; readTimeout = 60000
            setRequestProperty("User-Agent", "XrayClientPro/1.4.0")
        }.getInputStream().bufferedReader().readText()
        val parsed = ConfigParser.parseAny(body, source = "github-sub")
            .distinctBy { it.address + ":" + it.port }
            .take(300)
        if (parsed.isEmpty()) throw IllegalStateException("No valid config in subscription")
        dao.deleteGithubSubConfigs()
        parsed.forEach { dao.insert(it) }
        parsed.size
    }

    /**
     * Fetches the public VPN Gate server list, keeps the best United States
     * OpenVPN servers (residential volunteer hosts, port 443 preferred),
     * and replaces previously fetched VPN Gate configs. Username/password
     * for VPN Gate is the public "vpn"/"vpn".
     */
    suspend fun updateVpnGateUs(): Int = withContext(Dispatchers.IO) {
        var body: String? = null
        for (url in listOf("https://www.vpngate.net/api/iphone/",
                           "http://www.vpngate.net/api/iphone/")) {
            body = runCatching {
                URL(url).openConnection().apply {
                    connectTimeout = 20000; readTimeout = 30000
                    setRequestProperty("User-Agent", "XrayClientPro/1.2.0")
                }.getInputStream().bufferedReader().readText()
            }.getOrNull()
            if (!body.isNullOrEmpty() && body.contains("vpn_servers")) break
            body = null
        }
        val text = body ?: throw IllegalStateException("VPN Gate list unreachable")
        data class Row(val ip: String, val score: Long, val cfg: String, val port: Int)
        val rows = mutableListOf<Row>()
        for (line in text.lines()) {
            if (line.startsWith("*") || line.startsWith("#") || line.isBlank()) continue
            val f = line.split(",")
            if (f.size < 15 || f[6] != "US") continue
            val cfg = runCatching {
                String(Base64.decode(f.last().trim(), Base64.DEFAULT))
            }.getOrNull() ?: continue
            val remote = cfg.lines().firstOrNull { it.trim().startsWith("remote ") }
                ?.trim()?.split(Regex("\\s+")) ?: continue
            val port = remote.getOrNull(2)?.toIntOrNull() ?: continue
            rows += Row(f[1], f[2].toLongOrNull() ?: 0L, cfg, port)
        }
        val best = rows.sortedWith(
            compareByDescending<Row> { it.port == 443 }.thenByDescending { it.score }
        ).take(5)
        if (best.isEmpty()) throw IllegalStateException("No US server in VPN Gate list")
        dao.deleteVpnGateConfigs()
        for (r in best) {
            var cfg = r.cfg.replace("#auth-user-pass", "auth-user-pass")
            if (!cfg.contains("auth-user-pass")) cfg += "\nauth-user-pass\n"
            dao.insert(ConfigEntity(
                name = "VPN Gate US ${r.ip}",
                protocol = "openvpn",
                address = r.ip,
                port = r.port,
                rawLink = cfg,
                outboundJson = "",
                source = "vpngate",
                username = "vpn",
                password = "vpn"
            ))
        }
        best.size
    }

    /** TCP-connect latency to the server host:port, or -1 on failure. */
    suspend fun ping(config: ConfigEntity): Long = withContext(Dispatchers.IO) {
        if (config.address.isEmpty()) return@withContext -1L
        val start = System.currentTimeMillis()
        try {
            Socket().use { it.connect(InetSocketAddress(config.address, config.port), 5000) }
            System.currentTimeMillis() - start
        } catch (e: Exception) { -1L }
    }

    /** Pings every config in parallel. */
    suspend fun pingAll(configs: List<ConfigEntity>): Map<Long, Long> = coroutineScope {
        configs.map { c -> async { c.id to ping(c) } }.awaitAll().toMap()
    }
}
