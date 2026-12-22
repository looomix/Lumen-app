package com.lumen.network.data

import kotlin.math.max

/** Release tag parsing and comparison, tolerant of "v" prefixes and pre-release suffixes. */
object Versioning {
    data class Parsed(val numbers: List<Int>, val prerelease: String)

    fun parse(raw: String): Parsed {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V")
        val dash = trimmed.indexOf('-')
        val core = if (dash >= 0) trimmed.substring(0, dash) else trimmed
        val pre = if (dash >= 0) trimmed.substring(dash + 1) else ""
        val nums = core.split('.').map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        return Parsed(nums, pre)
    }

    /** Returns >0 if a is newer, <0 if b is newer, 0 if equal. */
    fun compare(a: String, b: String): Int {
        val pa = parse(a)
        val pb = parse(b)
        if (pa.numbers.isEmpty() || pa.numbers.all { it == 0 } && pa.prerelease.isEmpty() && a.isBlank()) return -1
        for (i in 0 until max(pa.numbers.size, pb.numbers.size)) {
            val x = pa.numbers.getOrElse(i) { 0 }
            val y = pb.numbers.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        if (pa.prerelease.isEmpty() && pb.prerelease.isNotEmpty()) return 1
        if (pa.prerelease.isNotEmpty() && pb.prerelease.isEmpty()) return -1
        return pa.prerelease.compareTo(pb.prerelease)
    }

    fun isNewer(remote: String, current: String): Boolean {
        if (remote.isBlank()) return false
        return compare(remote, current) > 0
    }
}
