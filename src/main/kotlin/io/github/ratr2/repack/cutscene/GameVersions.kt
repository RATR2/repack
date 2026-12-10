package io.github.ratr2.repack.cutscene

import com.github.retrooper.packetevents.protocol.player.ClientVersion

/**
 * The game versions a cutscene was made for (`versions:` in its file): "26.3" for one, "26.1-26.3" for a range, "26.1+" for it and newer. Versions that
 * share a protocol (1.21.7 and 1.21.8) cannot be told apart, so naming either takes both.
 */
data class GameVersions(val text: String, val min: Int, val max: Int) {

    operator fun contains(protocol: Int) = protocol in min..max

    companion object {
        fun protocolOf(version: String): Int? {
            val key = "V_" + version.trim().replace('.', '_')
            return ClientVersion.entries.firstOrNull { it.name == key }?.protocolVersion
        }

        /** Null when [text] is not a version, a range or a version with a +. */
        fun parse(text: String): GameVersions? {
            val clean = text.trim()
            if (clean.endsWith("+")) return protocolOf(clean.dropLast(1))?.let { GameVersions(clean, it, Int.MAX_VALUE) }
            val parts = clean.split('-')
            if (parts.size > 2) return null
            val min = protocolOf(parts.first()) ?: return null
            val max = protocolOf(parts.last()) ?: return null
            return if (min <= max) GameVersions(clean, min, max) else null
        }
    }
}
