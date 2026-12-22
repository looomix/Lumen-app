package com.lumen.network.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

private val Context.lumenDataStore: DataStore<Preferences> by preferencesDataStore(name = "lumen_settings")

object Keys {

    val language = stringPreferencesKey("language")
    val theme = stringPreferencesKey("theme")
    val autoConnect = booleanPreferencesKey("auto_connect")
    val warpProfile = stringPreferencesKey("warp_profile")
    val warpEndpoint = stringPreferencesKey("warp_endpoint")
    val endpointCursor = intPreferencesKey("endpoint_cursor")


    val masqueProfile = stringPreferencesKey("masque_profile")

    val masqueLastGood = stringPreferencesKey("masque_last_good")


    val masqueLastGoodByNet = stringPreferencesKey("masque_last_good_by_net")


    val protocol = stringPreferencesKey("protocol")


    val splitMode = stringPreferencesKey("split_mode")


    val splitApps = stringPreferencesKey("split_apps")


    val dnsServer = stringPreferencesKey("dns_server")


    val masqueMtu = intPreferencesKey("masque_mtu")


    val masqueRankByNet = stringPreferencesKey("masque_rank_by_net")


    val probeBeforeConnect = booleanPreferencesKey("probe_before_connect")


    val disclaimerAccepted = booleanPreferencesKey("disclaimer_accepted")
}

/** Ordered per-network cache helpers with LRU eviction. */
object NetCache {
    const val MAX_NET_KEYS = 8

    fun parse(raw: String): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        if (raw.isBlank()) return out
        try {
            val trimmed = raw.trim()
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    val pair = arr.optJSONArray(i) ?: continue
                    val k = pair.optString(0)
                    val v = pair.optString(1)
                    if (k.isNotBlank() && v.isNotBlank()) out[k] = v
                }
            } else {
                val obj = JSONObject(trimmed)
                obj.keys().forEach { k ->
                    val v = obj.optString(k)
                    if (v.isNotBlank()) out[k] = v
                }
            }
        } catch (_: Exception) {
            return LinkedHashMap()
        }
        return out
    }

    fun put(existing: Map<String, String>, key: String, value: String, max: Int = MAX_NET_KEYS): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((k, v) in existing) if (k != key) out[k] = v
        out[key] = value
        while (out.size > max) {
            val oldest = out.keys.firstOrNull() ?: break
            out.remove(oldest)
        }
        return out
    }

    fun encode(map: Map<String, String>): String {
        val arr = JSONArray()
        for ((k, v) in map) arr.put(JSONArray().put(k).put(v))
        return arr.toString()
    }
}

class SettingsStore(private val context: Context) {

    val settings: Flow<LumenSettings> = context.lumenDataStore.data.map { p ->
        LumenSettings(
            language = p[Keys.language] ?: "system",
            theme = ThemeMode.from(p[Keys.theme] ?: "DARK"),
            autoConnect = p[Keys.autoConnect] ?: false,
            warpProfile = WarpProfile.fromJson(p[Keys.warpProfile] ?: ""),
            warpEndpoint = p[Keys.warpEndpoint] ?: "",
            endpointCursor = p[Keys.endpointCursor] ?: 0,
            masqueProfile = p[Keys.masqueProfile] ?: "",
            masqueLastGood = p[Keys.masqueLastGood] ?: "",
            masqueLastGoodByNet = parseHostMap(p[Keys.masqueLastGoodByNet] ?: ""),
            protocol = Protocol.from(p[Keys.protocol] ?: "").key,
            splitMode = (p[Keys.splitMode] ?: "off").let {
                if (it == "include" || it == "exclude") it else "off"
            },
            splitApps = parseList(p[Keys.splitApps] ?: ""),
            dnsServer = p[Keys.dnsServer] ?: "1.1.1.1,1.0.0.1",
            masqueMtu = p[Keys.masqueMtu] ?: 1280,
            masqueRankByNet = parseHostMap(p[Keys.masqueRankByNet] ?: ""),
            probeBeforeConnect = p[Keys.probeBeforeConnect] ?: true,
            disclaimerAccepted = p[Keys.disclaimerAccepted] ?: false
        )
    }

    suspend fun rememberMasqueRank(netKey: String, rankJson: String) {
        if (netKey.isBlank() || rankJson.isBlank()) return
        cacheMutex.withLock {
            val latest = parseHostMap(context.lumenDataStore.data.first()[Keys.masqueRankByNet] ?: "")
            val next = NetCache.put(latest, netKey, rankJson)
            context.lumenDataStore.edit {
                it[Keys.masqueRankByNet] = NetCache.encode(next)
            }
        }
    }

    suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        context.lumenDataStore.edit { it[key] = value }
    }

    suspend fun rememberMasqueHost(netKey: String, host: String) {
        if (netKey.isBlank() || host.isBlank()) return
        cacheMutex.withLock {
            val latest = parseHostMap(context.lumenDataStore.data.first()[Keys.masqueLastGoodByNet] ?: "")
            val next = NetCache.put(latest, netKey, host)
            val json = NetCache.encode(next)
            context.lumenDataStore.edit {
                it[Keys.masqueLastGoodByNet] = json
                it[Keys.masqueLastGood] = host
            }
        }
    }

    companion object {
        private val cacheMutex = Mutex()

        internal fun parseHostMap(raw: String): Map<String, String> = NetCache.parse(raw)

        private fun parseList(raw: String): List<String> {
            if (raw.isBlank()) return emptyList()
            return try {
                val arr = org.json.JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i)
                        if (v.isNotBlank()) add(v)
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
