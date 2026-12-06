package io.github.ratr2.repack.pack

import net.kyori.adventure.key.Key

/** Finds what one pack does to another's files and characters, so the plugins that share a server do not each have to keep track of it. */
object PackConflicts {

    class Source(val name: String, val contents: PackContents)

    /** The paths the game merges across packs, which do not replace each other. */
    private val MERGED = listOf(Regex("pack\\.mcmeta"), Regex("pack\\.png"), Regex("assets/[^/]+/font/.+\\.json"), Regex("assets/[^/]+/lang/.+"), Regex("assets/[^/]+/sounds\\.json"), Regex("assets/[^/]+/atlases/.+\\.json"))

    private val TEXT_SHADERS = setOf(
        "assets/minecraft/shaders/core/rendertype_text.vsh", "assets/minecraft/shaders/core/rendertype_text.fsh",
        "assets/minecraft/shaders/core/text.vsh", "assets/minecraft/shaders/core/text.fsh",
    )

    fun merged(path: String) = MERGED.any { it.matches(path) }

    /**
     * What clashes between the packs, as sentences: a file in more than one pack (the first listed pack is Repack's) and a character that more than one pack
     * draws in the same font. A pack that replaces a text shader is told apart, because that stops Repack's markers, effects and pictures.
     */
    fun find(sources: List<Source>): List<String> {
        val out = ArrayList<String>()
        val owners = HashMap<String, MutableList<String>>()
        for (source in sources) for (path in source.contents.files) if (!merged(path)) owners.getOrPut(path) { ArrayList() } += source.name
        for ((path, names) in owners.toSortedMap()) {
            if (names.size < 2) continue
            val who = names.joinToString(" and ")
            out += if (path in TEXT_SHADERS) "$who both have the text shader $path: only one is used, and Repack's markers, text effects and animated pictures stop working if it is not Repack's."
            else "$who both have the file $path: the one from the pack lower in the list is replaced."
        }
        val drawn = HashMap<Pair<Key, Int>, MutableList<String>>()
        for (source in sources) for ((font, chars) in source.contents.glyphs) for (c in chars) drawn.getOrPut(font to c) { ArrayList() } += source.name
        val clashes = drawn.filterValues { it.distinct().size > 1 }.entries.groupBy({ it.key.first to it.value.distinct() }, { it.key.second })
        for ((key, chars) in clashes.entries.sortedBy { it.key.first.asString() }) {
            val (font, names) = key
            val sorted = chars.sorted()
            val shown = sorted.take(5).joinToString(", ") { "U+%04X".format(it) } + if (sorted.size > 5) " and ${sorted.size - 5} more" else ""
            out += "${names.joinToString(" and ")} both draw $shown in the font ${font.asString()}: the pack on top wins, and the text of the other shows the wrong picture."
        }
        return out
    }
}
