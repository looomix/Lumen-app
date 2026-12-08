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
import kotlinx.coroutines.flow.map

private val Context.lumenDataStore: DataStore<Preferences> by preferencesDataStore(name = "lumen_settings")

object Keys {
    val theme = stringPreferencesKey("theme")
    val autoConnect = booleanPreferencesKey("auto_connect")
    val warpProfile = stringPreferencesKey("warp_profile")
    val warpEndpoint = stringPreferencesKey("warp_endpoint")
    val endpointCursor = intPreferencesKey("endpoint_cursor")

    /** MASQUE 档案 JSON（独立设备注册，与 WARP-WG 档案互不影响）。 */
    val masqueProfile = stringPreferencesKey("masque_profile")

    /** 上次 MASQUE 成功的协议：h2 / h3，空表示还没记录（首次用 auto 全试一遍）。 */
    val masqueMode = stringPreferencesKey("masque_mode")

    /** 上次 MASQUE 成功的入口 IP，下次优先尝试。 */
    val masqueLastGood = stringPreferencesKey("masque_last_good")
}

/**
 * 设置只保留 WARP 需要的东西。
 * 旧版本存下来的路由规则、DNS、广告拦截、上游 SOCKS5 等键不再读取，等于自动失效。
 */
class SettingsStore(private val context: Context) {

    val settings: Flow<LumenSettings> = context.lumenDataStore.data.map { p ->
        LumenSettings(
            theme = ThemeMode.from(p[Keys.theme] ?: "DARK"),
            autoConnect = p[Keys.autoConnect] ?: false,
            warpProfile = WarpProfile.fromJson(p[Keys.warpProfile] ?: ""),
            warpEndpoint = p[Keys.warpEndpoint] ?: "",
            endpointCursor = p[Keys.endpointCursor] ?: 0,
            masqueProfile = p[Keys.masqueProfile] ?: "",
            masqueMode = p[Keys.masqueMode] ?: "",
            masqueLastGood = p[Keys.masqueLastGood] ?: ""
        )
    }

    suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        context.lumenDataStore.edit { it[key] = value }
    }
}
