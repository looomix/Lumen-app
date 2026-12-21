package com.lumen.network.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import java.util.Locale

/**
 * UI language. SYSTEM follows the device locale; every other entry is an explicit choice.
 * Keys are stable identifiers stored in DataStore, endonyms are shown in the language picker.
 */
enum class AppLanguage(val key: String, val endonym: String) {
    SYSTEM("system", "System"),
    EN("en", "English"),
    ZH_HANS("zh-Hans", "简体中文"),
    ZH_HANT("zh-Hant", "繁體中文"),
    FR("fr", "Français"),
    DE("de", "Deutsch"),
    ES("es", "Español"),
    PT("pt", "Português"),
    JA("ja", "日本語"),
    KO("ko", "한국어"),
    RU("ru", "Русский"),
    HI("hi", "हिन्दी");

    companion object {
        fun from(key: String): AppLanguage {
            // Legacy keys from 1.5.x.
            if (key == "zh") return ZH_HANS
            return entries.firstOrNull { it.key == key } ?: SYSTEM
        }

        /** Resolve SYSTEM against the device locale; everything unknown falls back to English. */
        fun resolve(key: String): AppLanguage {
            val chosen = from(key)
            if (chosen != SYSTEM) return chosen
            val locale = Locale.getDefault()
            val lang = locale.language.lowercase(Locale.ROOT)
            val country = locale.country.uppercase(Locale.ROOT)
            val script = locale.script
            return when (lang) {
                "zh" -> {
                    val traditional = script.equals("Hant", ignoreCase = true) ||
                        country == "TW" || country == "HK" || country == "MO"
                    if (traditional) ZH_HANT else ZH_HANS
                }
                "en" -> EN
                "fr" -> FR
                "de" -> DE
                "es" -> ES
                "pt" -> PT
                "ja" -> JA
                "ko" -> KO
                "ru" -> RU
                "hi" -> HI
                else -> EN
            }
        }
    }
}

/**
 * Non-Composable code (service notifications, ViewModel toasts) reads the active language.
 * The main UI mirrors [current] whenever the language setting changes.
 */
object I18n {
    @Volatile
    var current: AppLanguage = AppLanguage.resolve("system")

    /** Translate an English source string into the active language. */
    fun tr(en: String): String = translate(current, en)

    /** Translate a printf-style template and format it with [args]. */
    fun trf(template: String, vararg args: Any?): String =
        String.format(Locale.US, tr(template), *args)

    internal fun translate(lang: AppLanguage, en: String): String {
        if (lang == AppLanguage.EN) return en
        val table = L10n.table(lang) ?: return en
        return table[en] ?: en
    }
}

/** Compose side subscribes through this CompositionLocal so the whole tree recomposes on change. */
val LocalAppLanguage = compositionLocalOf { AppLanguage.EN }

@Composable
fun tr(en: String): String = I18n.translate(LocalAppLanguage.current, en)

@Composable
fun trf(template: String, vararg args: Any?): String =
    String.format(Locale.US, tr(template), *args)