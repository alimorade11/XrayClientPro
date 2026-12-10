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
