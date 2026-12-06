package io.github.ratr2.repack.pack

import com.google.gson.JsonParser
import net.kyori.adventure.key.Key
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * What a resource pack holds that can get in another pack's way: its files, and which characters each font draws. The game merges fonts from every pack (the
 * topmost pack wins for a character they both define) but a file of the same path replaces the one below it, so those two cases are checked differently.
 */
class PackContents(val files: Set<String>, val glyphs: Map<Key, Set<Int>>) {

    companion object {
        val EMPTY = PackContents(emptySet(), emptyMap())

        private val FONT = Regex("assets/([a-z0-9_.-]+)/font/(.+)\\.json")

        /** Reads the zip's file names and its font files. A pack that cannot be read, or a font file that is not valid, counts for what could be read. */
        fun scan(zip: ByteArray): PackContents {
            val files = LinkedHashSet<String>()
            val glyphs = HashMap<Key, MutableSet<Int>>()
            try {
                ZipInputStream(ByteArrayInputStream(zip)).use { stream ->
                    while (true) {
                        val entry = stream.nextEntry ?: break
                        if (entry.isDirectory) continue
                        files += entry.name
                        val font = FONT.matchEntire(entry.name) ?: continue
                        val key = runCatching { Key.key(font.groupValues[1], font.groupValues[2]) }.getOrNull() ?: continue
                        // A font file is small; one that is not is not read.
                        val bytes = stream.readNBytes(MAX_FONT_BYTES)
                        glyphs.getOrPut(key) { HashSet() } += charactersOf(String(bytes, Charsets.UTF_8))
                    }
                }
            } catch (e: java.io.IOException) {
                // What was read so far is all there is.
            }
            return PackContents(files, glyphs)
        }

        private const val MAX_FONT_BYTES = 4 * 1024 * 1024

        /** The code points a font file's bitmap and space providers define. Providers that draw from a file (TrueType, unihex) are not read. */
        fun charactersOf(json: String): Set<Int> {
            val out = HashSet<Int>()
            val providers = runCatching { JsonParser.parseString(json).asJsonObject.getAsJsonArray("providers") }.getOrNull() ?: return out
            for (element in providers) {
                val provider = element as? com.google.gson.JsonObject ?: continue
                when (provider.get("type")?.asString?.removePrefix("minecraft:")) {
                    "bitmap" -> provider.getAsJsonArray("chars")?.forEach { row ->
                        row.asString.codePoints().filter { it != 0 }.forEach { out += it }
                    }
                    "space" -> provider.getAsJsonObject("advances")?.keySet()?.forEach { key -> key.codePoints().forEach { out += it } }
                }
            }
            return out
        }
    }
}
