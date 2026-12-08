package com.lumen.network.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import java.util.Locale

/** 界面语言。system 表示跟随系统，其余两个是用户手动选择。 */
enum class AppLanguage(val key: String) {
    SYSTEM("system"),
    ZH("zh"),
    EN("en");

    companion object {
        fun from(key: String): AppLanguage =
            entries.firstOrNull { it.key == key } ?: SYSTEM

        /** 解析成实际渲染语言：system 按系统 Locale，非中文一律英文。 */
        fun resolve(key: String): AppLanguage = when (from(key)) {
            EN -> EN
            ZH -> ZH
            SYSTEM -> if (Locale.getDefault().language.startsWith("zh")) ZH else EN
        }
    }
}

/**
 * 非 Composable 代码（Service 通知、ViewModel toast）读取当前语言。
 * 主界面在每次语言变化时同步这个值。
 */
object I18n {
    @Volatile
    var current: AppLanguage = AppLanguage.resolve("system")

    fun tr(zh: String, en: String): String = if (current == AppLanguage.EN) en else zh
}

/** Compose 侧通过 CompositionLocal 订阅语言，切换后整棵界面自动重组。 */
val LocalAppLanguage = compositionLocalOf { AppLanguage.ZH }

@Composable
fun tr(zh: String, en: String): String =
    if (LocalAppLanguage.current == AppLanguage.EN) en else zh
