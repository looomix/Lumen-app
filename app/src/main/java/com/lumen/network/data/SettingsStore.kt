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
    /** 界面语言：system / zh / en。 */
    val language = stringPreferencesKey("language")
    val theme = stringPreferencesKey("theme")
    val autoConnect = booleanPreferencesKey("auto_connect")
    val warpProfile = stringPreferencesKey("warp_profile")
    val warpEndpoint = stringPreferencesKey("warp_endpoint")
    val endpointCursor = intPreferencesKey("endpoint_cursor")

    /** MASQUE 档案 JSON（独立设备注册，与 WARP-WG 档案互不影响）。 */
    val masqueProfile = stringPreferencesKey("masque_profile")


    /** 上次 MASQUE 成功的入口 IP（全局兜底）。 */
    val masqueLastGood = stringPreferencesKey("masque_last_good")

    /** 按网络指纹记的上次成功入口：{"cell":"162.159.198.2","wifi":"162.159.198.1"}。 */
    val masqueLastGoodByNet = stringPreferencesKey("masque_last_good_by_net")

    /** 连接协议：auto / h3 / h2 / wg。 */
    val protocol = stringPreferencesKey("protocol")

    /** 分应用代理：off / include / exclude。 */
    val splitMode = stringPreferencesKey("split_mode")

    /** 分应用清单（JSON 数组，包名）。 */
    val splitApps = stringPreferencesKey("split_apps")

    /** 隧道内 DNS 服务器地址（逗号分隔）。 */
    val dnsServer = stringPreferencesKey("dns_server")

    /** 上次探测得到的安全 MTU（1280 / 1310 / 1360）。 */
    val masqueMtu = intPreferencesKey("masque_mtu")

    /** 按网络指纹缓存的入口测速排序：{"cell":"{\"rank\":.., \"at\":..}"}。 */
    val masqueRankByNet = stringPreferencesKey("masque_rank_by_net")

    /** 是否在连接前做入口测速（默认开）。 */
    val probeBeforeConnect = booleanPreferencesKey("probe_before_connect")

    /** 首次启动的免责声明确认；只在用户点「我已阅读并同意」后置 true。 */
    val disclaimerAccepted = booleanPreferencesKey("disclaimer_accepted")
}

/**
 * 设置只保留 WARP 需要的东西。
 * 旧版本存下来的路由规则、DNS、广告拦截、上游 SOCKS5 等键不再读取，等于自动失效。
 */
class SettingsStore(private val context: Context) {

    val settings: Flow<LumenSettings> = context.lumenDataStore.data.map { p ->
        LumenSettings(
            language = (p[Keys.language] ?: "system").let {
                if (it == "zh" || it == "en") it else "system"
            },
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

    /**
     * 记下这个网络下的入口测速结果（JSON 字符串）。
     * 蜂窝和 Wi-Fi 对同一批入口的可达性完全不同，必须分开记。
     */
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

    /**
     * 记下「这个网络下哪个入口能用」。
     *
     * 家宽、公司 Wi-Fi、两张卡的蜂窝对 MASQUE 入口的放行情况并不一样：
     * 全局只记一个入口，换网络后就会拿着错的那个去拨、白等一轮超时。
     * 只保留最近 [MAX_NET_KEYS] 个网络，避免这个 map 无限增长。
     */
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

        /** 解析 host map；坏数据一律当空表，不让它把整页设置拖崩。 */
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
