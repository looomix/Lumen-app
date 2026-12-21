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
        val current = LinkedHashMap(parseHostMap(context.lumenDataStore.data.first()[Keys.masqueRankByNet] ?: ""))
        current[netKey] = rankJson
        while (current.size > MAX_NET_KEYS) current.remove(current.keys.first())
        context.lumenDataStore.edit {
            it[Keys.masqueRankByNet] = JSONObject(current as Map<*, *>).toString()
        }
    }

    suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        context.lumenDataStore.edit { it[key] = value }
    }

    suspend fun rememberMasqueHost(netKey: String, host: String) {
        if (netKey.isBlank() || host.isBlank()) return
        val current = parseHostMap(context.lumenDataStore.data.first()[Keys.masqueLastGoodByNet] ?: "")
        val merged = LinkedHashMap(current)
        merged[netKey] = host
        while (merged.size > MAX_NET_KEYS) merged.remove(merged.keys.first())
        val json = JSONObject(merged as Map<*, *>).toString()
        context.lumenDataStore.edit {
            it[Keys.masqueLastGoodByNet] = json
            it[Keys.masqueLastGood] = host
        }
    }

    companion object {
        private const val MAX_NET_KEYS = 8


        private fun parseHostMap(raw: String): Map<String, String> {
            if (raw.isBlank()) return emptyMap()
            return try {
                val o = JSONObject(raw)
                buildMap {
                    o.keys().forEach { k ->
                        val v = o.optString(k)
                        if (v.isNotBlank()) put(k, v)
                    }
                }
            } catch (_: Exception) {
                emptyMap()
            }
        }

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
