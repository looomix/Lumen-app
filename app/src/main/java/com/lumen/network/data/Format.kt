package com.lumen.network.data

import java.util.Locale

/**
 * 字节数 → 人类可读文本。
 *
 * 首页、通知栏、自检各写过一套一样的 when，改一处忘一处就会出现
 * 「通知说 1.2MB、首页说 1.2 MB」。统一放这里，顺便固定 locale：
 * 默认 locale 在某些地区会把小数点写成逗号。
 */
fun formatBytes(bytes: Long): String = when {
    bytes < 0 -> "—"
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    else -> String.format(Locale.US, "%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0)
}
