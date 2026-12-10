package com.myname.xrayclient.data

import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

/**
 * Parses standard share links into stored configs and builds the full Xray JSON
 * configuration used by the core. Supported: vless://, vmess://, trojan://, ss://,
 * WireGuard .conf text, OpenVPN .ovpn text (stored; OpenVPN engine not bundled),
 * raw Xray JSON, and multi-link text / subscription bodies (optionally base64).
 */
object ConfigParser {

    fun parseAny(text: String, source: String = "manual"): List<ConfigEntity> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        // OpenVPN profile file
        if (trimmed.contains("client") && (trimmed.contains("remote ") || trimmed.contains("<ca>"))) {
            return listOf(parseOpenVpn(trimmed, source))
        }
        // WireGuard config file
        if (trimmed.contains("[Interface]") && trimmed.contains("[Peer]")) {
            return listOfNotNull(parseWireGuard(trimmed, source))
        }
        // Raw Xray JSON config
        if (trimmed.startsWith("{")) {
            parseXrayJson(trimmed, source)?.let { return listOf(it) }
        }
        // Subscription bodies are often one base64 blob containing many links
        val decoded = tryBase64Decode(trimmed)
        val body = if (decoded != null && decoded.contains("://")) decoded else trimmed
        return body.lines().map { it.trim() }.filter { it.contains("://") }
            .mapNotNull { parseLink(it, source) }
    }

    fun parseLink(link: String, source: String = "manual"): ConfigEntity? = try {
        when {
            link.startsWith("vless://") -> parseVless(link, source)
            link.startsWith("vmess://") -> parseVmess(link, source)
            link.startsWith("trojan://") -> parseTrojan(link, source)
            link.startsWith("ss://") -> parseShadowsocks(link, source)
            else -> null
        }
    } catch (e: Exception) { null }

    // ---------- helpers ----------
    private fun nameOf(uri: Uri, fallback: String): String {
        val frag = uri.fragment?.let { URLDecoder.decode(it, "UTF-8") }?.trim()
        return if (!frag.isNullOrEmpty()) frag else fallback
    }

    private fun query(uri: Uri): Map<String, String> =
        uri.queryParameterNames.associateWith { uri.getQueryParameter(it) ?: "" }

    private fun tryBase64Decode(s: String): String? = try {
        val clean = s.replace("\n", "").replace("\r", "").replace(" ", "")
        String(Base64.decode(clean, Base64.DEFAULT), Charsets.UTF_8)
    } catch (e: Exception) { null }

    /** Builds streamSettings (transport + TLS/Reality) shared by vless/trojan/vmess. */
    private fun streamSettings(q: Map<String, String>, host: String): JSONObject {
        val network = q["type"] ?: q["net"] ?: "tcp"
        val security = q["security"] ?: if (q["tls"] == "tls") "tls" else "none"
        val stream = JSONObject().put("network", network).put("security", security)
        when (network) {
            "ws" -> stream.put("wsSettings", JSONObject()
                .put("path", q["path"] ?: "/")
                .put("headers", JSONObject().put("Host", q["host"] ?: host)))
            "grpc" -> stream.put("grpcSettings", JSONObject()
                .put("serviceName", q["serviceName"] ?: q["path"] ?: ""))
            "httpupgrade" -> stream.put("httpupgradeSettings", JSONObject()
                .put("path", q["path"] ?: "/").put("host", q["host"] ?: host))
            "xhttp" -> stream.put("xhttpSettings", JSONObject()
                .put("path", q["path"] ?: "/").put("host", q["host"] ?: host))
            "tcp" -> if ((q["headerType"] ?: "") == "http") {
                stream.put("tcpSettings", JSONObject().put("header", JSONObject()
                    .put("type", "http").put("request", JSONObject()
                        .put("path", JSONArray().put(q["path"] ?: "/"))
                        .put("headers", JSONObject().put("Host", JSONArray().put(q["host"] ?: host))))))
            }
        }
        if (security == "tls") {
            stream.put("tlsSettings", JSONObject()
                .put("serverName", q["sni"] ?: q["host"] ?: host)
                .put("allowInsecure", q["allowInsecure"] == "1" || q["allowInsecure"] == "true")
                .apply {
                    q["fp"]?.let { put("fingerprint", it) }
                    q["alpn"]?.let { put("alpn", JSONArray(it.split(","))) }
                })
        } else if (security == "reality") {
            stream.put("realitySettings", JSONObject()
                .put("serverName", q["sni"] ?: host)
                .put("fingerprint", q["fp"] ?: "chrome")
                .put("publicKey", q["pbk"] ?: "")
                .put("shortId", q["sid"] ?: "")
                .put("spiderX", q["spx"] ?: "/"))
        }
        return stream
    }

    // ---------- protocols ----------
    private fun parseVless(link: String, source: String): ConfigEntity {
        val uri = Uri.parse(link)
        val host = uri.host ?: throw IllegalArgumentException("no host")
        val port = if (uri.port > 0) uri.port else 443
        val q = query(uri)
        val outbound = JSONObject()
            .put("tag", "proxy").put("protocol", "vless")
            .put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject()
                .put("address", host).put("port", port)
                .put("users", JSONArray().put(JSONObject()
                    .put("id", uri.userInfo ?: "")
                    .put("encryption", q["encryption"] ?: "none")
                    .apply { q["flow"]?.let { put("flow", it) } })))))
            .put("streamSettings", streamSettings(q, host))
        return ConfigEntity(name = nameOf(uri, "VLESS $host"), protocol = "vless",
            address = host, port = port, rawLink = link, outboundJson = outbound.toString(), source = source)
    }

    private fun parseVmess(link: String, source: String): ConfigEntity {
        val json = JSONObject(tryBase64Decode(link.removePrefix("vmess://"))
            ?: throw IllegalArgumentException("bad vmess"))
        val host = json.optString("add"); val port = json.optString("port").toIntOrNull() ?: 443
        val q = mapOf(
            "type" to json.optString("net", "tcp"), "security" to json.optString("tls", "none"),
            "host" to json.optString("host"), "path" to json.optString("path"),
            "sni" to json.optString("sni"), "headerType" to json.optString("type"))
        val outbound = JSONObject()
            .put("tag", "proxy").put("protocol", "vmess")
            .put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject()
                .put("address", host).put("port", port)
                .put("users", JSONArray().put(JSONObject()
                    .put("id", json.optString("id"))
                    .put("alterId", json.optString("aid").toIntOrNull() ?: 0)
                    .put("security", json.optString("scy", "auto")))))))
            .put("streamSettings", streamSettings(q, host))
        return ConfigEntity(name = json.optString("ps").ifEmpty { "VMess $host" }, protocol = "vmess",
            address = host, port = port, rawLink = link, outboundJson = outbound.toString(), source = source)
    }

    private fun parseTrojan(link: String, source: String): ConfigEntity {
        val uri = Uri.parse(link)
        val host = uri.host ?: throw IllegalArgumentException("no host")
        val port = if (uri.port > 0) uri.port else 443
        val q = query(uri).toMutableMap()
        if (!q.containsKey("security")) q["security"] = "tls"
        val outbound = JSONObject()
            .put("tag", "proxy").put("protocol", "trojan")
            .put("settings", JSONObject().put("servers", JSONArray().put(JSONObject()
                .put("address", host).put("port", port)
                .put("password", URLDecoder.decode(uri.userInfo ?: "", "UTF-8")))))
            .put("streamSettings", streamSettings(q, host))
        return ConfigEntity(name = nameOf(uri, "Trojan $host"), protocol = "trojan",
            address = host, port = port, rawLink = link, outboundJson = outbound.toString(), source = source)
    }

    private fun parseShadowsocks(link: String, source: String): ConfigEntity {
        val uri = Uri.parse(link)
        var method: String; var password: String; var host: String; var port: Int
        if (uri.host != null && uri.userInfo != null) {
            // ss://base64(method:password)@host:port#name
            val decoded = tryBase64Decode(URLDecoder.decode(uri.userInfo, "UTF-8"))
                ?: URLDecoder.decode(uri.userInfo, "UTF-8")
            method = decoded.substringBefore(":"); password = decoded.substringAfter(":", "")
            host = uri.host!!; port = if (uri.port > 0) uri.port else 8388
        } else {
            // ss://base64(method:password@host:port)#name
            val decoded = tryBase64Decode(link.removePrefix("ss://").substringBefore("#"))
                ?: throw IllegalArgumentException("bad ss")
            val inner = Uri.parse("ss://$decoded")
            method = inner.userInfo?.substringBefore(":") ?: ""
            password = inner.userInfo?.substringAfter(":", "") ?: ""
            host = inner.host ?: throw IllegalArgumentException("no host")
            port = if (inner.port > 0) inner.port else 8388
        }
        val outbound = JSONObject()
            .put("tag", "proxy").put("protocol", "shadowsocks")
            .put("settings", JSONObject().put("servers", JSONArray().put(JSONObject()
                .put("address", host).put("port", port)
                .put("method", method).put("password", password))))
        return ConfigEntity(name = nameOf(uri, "Shadowsocks $host"), protocol = "shadowsocks",
            address = host, port = port, rawLink = link, outboundJson = outbound.toString(), source = source)
    }

    private fun parseWireGuard(text: String, source: String): ConfigEntity? {
        fun value(key: String): String = text.lines()
            .firstOrNull { it.trim().startsWith("$key", true) }
            ?.substringAfter("=", "")?.trim() ?: ""
        val endpoint = value("Endpoint")
        val host = endpoint.substringBeforeLast(":").trim('[', ']')
        val port = endpoint.substringAfterLast(":").toIntOrNull() ?: 51820
        if (host.isEmpty()) return null
        val outbound = JSONObject()
            .put("tag", "proxy").put("protocol", "wireguard")
            .put("settings", JSONObject()
                .put("secretKey", value("PrivateKey"))
                .put("address", JSONArray(value("Address").split(",").map { it.trim() }))
                .put("peers", JSONArray().put(JSONObject()
                    .put("publicKey", value("PublicKey"))
                    .put("endpoint", endpoint)
                    .apply { value("PresharedKey").takeIf { it.isNotEmpty() }?.let { put("preSharedKey", it) } }))
                .put("mtu", value("MTU").toIntOrNull() ?: 1280))
        return ConfigEntity(name = "WireGuard $host", protocol = "wireguard",
            address = host, port = port, rawLink = text, outboundJson = outbound.toString(), source = source)
    }

    private fun parseOpenVpn(text: String, source: String): ConfigEntity {
        val remote = text.lines().firstOrNull { it.trim().startsWith("remote ") }
            ?.trim()?.split(Regex("\\s+")) ?: emptyList()
        val host = remote.getOrNull(1) ?: ""
        val port = remote.getOrNull(2)?.toIntOrNull() ?: 1194
        // Stored for management; connecting needs an OpenVPN engine (not bundled, see README).
        return ConfigEntity(name = "OpenVPN $host", protocol = "openvpn",
            address = host, port = port, rawLink = text, outboundJson = "", source = source)
    }

    private fun parseXrayJson(text: String, source: String): ConfigEntity? {
        val root = JSONObject(text)
        val outbounds = root.optJSONArray("outbounds") ?: return null
        for (i in 0 until outbounds.length()) {
            val ob = outbounds.getJSONObject(i)
            val proto = ob.optString("protocol")
            if (proto in listOf("freedom", "blackhole", "dns", "loopback")) continue
            ob.put("tag", "proxy")
            val server = ob.optJSONObject("settings")?.let {
                it.optJSONArray("vnext")?.optJSONObject(0) ?: it.optJSONArray("servers")?.optJSONObject(0)
            }
            return ConfigEntity(name = "Xray JSON ${server?.optString("address") ?: proto}",
                protocol = proto, address = server?.optString("address") ?: "",
                port = server?.optInt("port", 443) ?: 443,
                rawLink = text, outboundJson = ob.toString(), source = source)
        }
        return null
    }

    /**
     * Builds the complete Xray configuration: TUN inbound (fd is passed to the core),
     * the selected proxy outbound, direct/block outbounds, DNS and routing rules.
     */
    fun buildXrayConfig(config: ConfigEntity, settings: AppSettings): String {
        val outbound = JSONObject(config.outboundJson)
        if (settings.allowInsecure) {
            outbound.optJSONObject("streamSettings")?.optJSONObject("tlsSettings")
                ?.put("allowInsecure", true)
        }
        if (settings.muxEnabled) {
            outbound.put("mux", JSONObject().put("enabled", true).put("concurrency", 8))
        }
        if (settings.fragmentEnabled) {
            // Fragment is applied through a freedom outbound chained via sockopt dialerProxy.
            outbound.optJSONObject("streamSettings")?.put("sockopt",
                JSONObject().put("dialerProxy", "fragment"))
        }
        val outbounds = JSONArray()
            .put(outbound)
            .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
            .put(JSONObject().put("tag", "block").put("protocol", "blackhole"))
        if (settings.fragmentEnabled) {
            outbounds.put(JSONObject().put("tag", "fragment").put("protocol", "freedom")
                .put("settings", JSONObject().put("fragment", JSONObject()
                    .put("packets", "tlshello").put("length", "100-200").put("interval", "10-20"))))
        }
        val rules = JSONArray()
        if (settings.bypassLan || settings.routing == "bypass") {
            rules.put(JSONObject().put("type", "field").put("outboundTag", "direct")
                .put("ip", JSONArray().put("geoip:private")))
        }
        val root = JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("dns", JSONObject().put("servers",
                JSONArray().put(settings.dnsPrimary).put(settings.dnsSecondary)))
            .put("inbounds", JSONArray()
                .put(JSONObject().put("tag", "tun").put("protocol", "tun")
                    .put("settings", JSONObject().put("name", "xray0").put("MTU", 1500))
                    .put("sniffing", JSONObject().put("enabled", true)
                        .put("destOverride", JSONArray().put("http").put("tls"))))
                .put(JSONObject().put("tag", "socks").put("port", 10808)
                    .put("listen", "127.0.0.1").put("protocol", "socks")
                    .put("settings", JSONObject().put("udp", true))))
            .put("outbounds", outbounds)
            .put("routing", JSONObject().put("domainStrategy", "IPIfNonMatch").put("rules", rules))
            .put("stats", JSONObject())
            .put("policy", JSONObject().put("system", JSONObject()
                .put("statsOutboundUplink", true).put("statsOutboundDownlink", true)))
        return root.toString()
    }
}
