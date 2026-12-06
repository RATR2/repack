package io.github.ratr2.repack.pack

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import org.bukkit.configuration.file.YamlConfiguration
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO

/**
 * The characters plugins use for pictures in text. A plugin asks for a glyph by id and gets a character back; Repack picks it, so two plugins never pick the same
 * one, remembers it (in `glyphs.yml`, so the text a plugin saved still shows the same picture after a restart or when the order of registrations changes),
 * and keeps clear of the characters the other packs on the server draw in the same font ([occupied], read from their font files). The pictures go into Repack's pack.
 * The default font is [SHARED] (`repack:glyphs`), which only Repack writes to; a plugin that needs its pictures in `minecraft:default` (so they show in
 * chat without a font) can ask for that font, and gets characters no other pack draws.
 */
object Glyphs {

    val SHARED: Key = Key.key("repack", "glyphs")
    private const val FIRST = 0xE000
    private const val LAST = 0xF8FF
    private const val MAX_SIZE = 512
    private val ID = Regex("[a-z0-9_.:/-]+")

    /** The code points the other packs draw in a font. Set by the plugin from the packs it hosts. */
    @Volatile var occupied: (Key) -> Set<Int> = { emptySet() }

    /** Where the characters Repack hands out are kept; null keeps them in memory only (the tests). */
    @Volatile var store: File? = null

    class Glyph(val id: String, val font: Key, val codepoint: Int, val png: ByteArray, val height: Int, val ascent: Int, val advance: Int) {
        val char: Char get() = codepoint.toChar()
    }

    private val glyphs = ConcurrentHashMap<String, Glyph>()

    // id -> "font codepoint". Kept for good, also for ids that are not registered now: a plugin that comes back gets its characters back.
    private val assigned = java.util.TreeMap<String, Pair<Key, Int>>()

    @Volatile var version = 0
        private set

    @Synchronized
    fun load(file: File?) {
        store = file
        assigned.clear()
        if (file == null || !file.isFile) return
        val yaml = YamlConfiguration.loadConfiguration(file)
        for (id in yaml.getKeys(false)) {
            val parts = yaml.getString(id)?.split(' ') ?: continue
            val font = runCatching { Key.key(parts[0]) }.getOrNull() ?: continue
            val cp = parts.getOrNull(1)?.toIntOrNull(16) ?: continue
            assigned[id] = font to cp
        }
    }

    private fun save() {
        val file = store ?: return
        val yaml = YamlConfiguration()
        for ((id, value) in assigned) yaml.set(id, "${value.first.asString()} %04X".format(value.second))
        runCatching { file.parentFile?.mkdirs(); yaml.save(file) }
    }

    fun all(): List<Glyph> = glyphs.values.sortedWith(compareBy({ it.font.asString() }, { it.codepoint }))

    fun get(id: String): Glyph? = glyphs[id]

    /** The codepoints taken in [font]: by glyphs handed out (also to plugins that are not running now) and by the other packs. */
    private fun taken(font: Key): Set<Int> = assigned.values.filter { it.first == font }.map { it.second }.toSet() + occupied(font)

    /**
     * Registers or replaces a glyph and gives it a character. The same id always gets the same character in the same font. [height] is its height on screen in the
     * game's pixels (0: the picture's own) and [ascent] how far it stands above the baseline (default: its height). Null when the id is malformed, the picture
     * is over 512 pixels, the font name is not a key, or every character in the private use area is taken.
     */
    @Synchronized
    fun register(id: String, image: BufferedImage, height: Int = 0, ascent: Int = Int.MIN_VALUE, font: Key = SHARED): Glyph? {
        if (!ID.matches(id) || image.width !in 1..MAX_SIZE || image.height !in 1..MAX_SIZE) return null
        val shown = if (height == 0) image.height else height
        if (shown !in 1..MAX_SIZE) return null
        val standing = if (ascent == Int.MIN_VALUE) shown else ascent
        if (standing !in -MAX_SIZE..MAX_SIZE) return null
        val known = assigned[id]
        val codepoint = if (known != null && known.first == font && known.second !in occupied(font)) known.second else (FIRST..LAST).firstOrNull { it !in taken(font) } ?: return null
        if (known == null || known.first != font || known.second != codepoint) {
            assigned[id] = font to codepoint
            save()
        }
        val glyph = Glyph(id, font, codepoint, encode(image), shown, standing, Pictures.advanceOf(image.width, shown, image.height))
        glyphs[id] = glyph
        version++
        return glyph
    }

    @Synchronized
    fun unregister(id: String): Boolean {
        val removed = glyphs.remove(id) != null
        if (removed) version++
        return removed
    }

    @Synchronized
    fun unregisterAll(prefix: String): Int {
        val ids = glyphs.keys.filter { it.startsWith(prefix) }
        ids.forEach { glyphs.remove(it) }
        if (ids.isNotEmpty()) version++
        return ids.size
    }

    /** Forgets that an id ever had a character, so it can be given to another. Only for a glyph that no text has saved. */
    @Synchronized
    fun release(id: String): Boolean {
        glyphs.remove(id)
        val removed = assigned.remove(id) != null
        if (removed) { save(); version++ }
        return removed
    }

    fun component(glyph: Glyph): Component = Component.text(glyph.char.toString()).font(glyph.font)

    private fun encode(image: BufferedImage): ByteArray {
        val copy = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        copy.createGraphics().also { it.drawImage(image, 0, 0, null); it.dispose() }
        return ByteArrayOutputStream().also { ImageIO.write(copy, "png", it) }.toByteArray()
    }

    /** The font files and pictures for the pack, a font file for each font the glyphs use. */
    fun files(list: List<Glyph> = all()): Map<String, ByteArray> {
        val files = HashMap<String, ByteArray>()
        for ((font, group) in list.groupBy { it.font }) {
            val providers = JsonArray()
            for (glyph in group) {
                val name = "g%04x".format(glyph.codepoint)
                val folder = "${font.namespace()}_${font.value()}".replace('/', '_')
                files["assets/repack/textures/glyphs/$folder/$name.png"] = glyph.png
                providers.add(JsonObject().apply {
                    addProperty("type", "bitmap")
                    addProperty("file", "repack:glyphs/$folder/$name.png")
                    addProperty("ascent", glyph.ascent)
                    addProperty("height", glyph.height)
                    add("chars", JsonArray().apply { add(glyph.char.toString()) })
                })
            }
            files["assets/${font.namespace()}/font/${font.value()}.json"] = JsonObject().apply { add("providers", providers) }.toString().toByteArray(Charsets.UTF_8)
        }
        return files
    }
}
