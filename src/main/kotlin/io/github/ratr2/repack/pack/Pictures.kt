package io.github.ratr2.repack.pack

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextColor
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO

/**
 * Animated pictures for plugins: a sheet of frames of one picture, shown in a GUI title, a text display or any other text. Each frame is a glyph of the font
 * `repack:pictures`, drawn on top of the others and in a color of its own that says which sheet and which frame it is: red 0xF2, green the sheet, blue the
 * frame (its two high bits are the slot, see HudBars). The pack's text shader works out the current frame from the game clock and draws only that one (the others, and every drop shadow, are made
 * invisible), so the server sends the text once and nothing per frame. Like the text rules, the sheets are written into the text shader of every era at build time.
 * Eras before 1.21.6 have no clock in the text shader: they show the first frame.
 *
 * The color is used because a GUI title is drawn with a fixed alpha, so the text_opacity the world markers use does not exist there. The range
 * 0xF20000 to 0xF23FFF is reserved for it, with the shadow colors a quarter of that.
 */
object Pictures {

    val FONT: Key = Key.key("repack", "pictures")

    /** The slots a picture can be drawn for: see HudBars. */
    const val SLOTS = 4
    const val MAX_SHEETS = 64
    const val MAX_FRAMES = 64
    const val MAX_SIZE = 512
    const val MAX_TICKS = 1200
    private const val DAY = 24000
    private const val SIGNATURE = 0xF2
    private const val FIRST_FRAME_GLYPH = 0xE100
    private const val FIRST_BACK_GLYPH = 0xF100
    private const val FIRST_SHIFT_GLYPH = 0xF200
    private val ID = Regex("[a-z0-9_.:/-]+")

    /** The sizes of horizontal shifts the font has, in pixels; any shift is made of them. */
    private val SHIFTS = (0..8).map { 1 shl it }

    /**
     * [frames] are PNG files of the frames. [width] and [height] are the picture's size in the game's pixels on screen (a frame of any resolution is scaled to it),
     * [ascent] how many of those pixels it stands above the text's baseline. [advance] is how far the cursor moves after it, which is also what the other frames are
     * pulled back by.
     */
    class Picture(
        val id: String, val sheet: Int, val frames: List<ByteArray>, val ticksPerFrame: Int, val phase: Int,
        val width: Int, val height: Int, val ascent: Int, val advance: Int,
        /** The id of a text rule whose anchor moves the picture, or null to leave it where the text puts it. */
        val rule: String? = null,
    ) {
        /** The two high bits of the blue channel are the [slot] (0 to 3): which of a HUD rule's slot variants moves the picture. */
        fun marker(frame: Int, slot: Int = 0): Int = (SIGNATURE shl 16) or (sheet shl 8) or (slot.coerceIn(0, SLOTS - 1) shl 6) or frame
    }

    private val pictures = ConcurrentHashMap<String, Picture>()

    /** Bumped on every change, so a build can tell the pack no longer matches. */
    @Volatile var version = 0
        private set

    fun all(): List<Picture> = pictures.values.sortedBy { it.sheet }

    fun get(id: String): Picture? = pictures[id]

    /**
     * Registers or replaces a picture. Replacing keeps the sheet, so text already written with it stays valid. [height] is the height on screen in the game's
     * pixels (0: the height of a frame), and the width keeps the frame's proportions. [phase] moves the animation along the game clock, in ticks. [rule] is the id of a
     * text rule: the shader then moves the picture the way it moves text of that rule's marker color (the picture is drawn where the text puts it, and the rule's
     * move from its source to its anchor, and its scale, are applied to it), so a picture can be anchored to a corner of the screen like the text is. Returns the
     * picture, or null when the id is malformed, the frames are not 1 to 64 pictures of one size up to 512 pixels, a number is out of range or all 64 sheets are used.
     */
    @Synchronized
    fun register(id: String, frames: List<BufferedImage>, ticksPerFrame: Int, height: Int = 0, ascent: Int = Int.MIN_VALUE, phase: Int = 0, rule: String? = null): Picture? {
        if (rule != null && !ID.matches(rule)) return null
        if (!ID.matches(id) || frames.isEmpty() || frames.size > MAX_FRAMES || ticksPerFrame !in 1..MAX_TICKS || phase !in 0 until DAY) return null
        val w = frames[0].width
        val h = frames[0].height
        if (w !in 1..MAX_SIZE || h !in 1..MAX_SIZE || frames.any { it.width != w || it.height != h }) return null
        val shown = if (height == 0) h else height
        if (shown !in 1..MAX_SIZE) return null
        val standing = if (ascent == Int.MIN_VALUE) shown else ascent
        if (standing !in -MAX_SIZE..MAX_SIZE) return null
        val sheet = pictures[id]?.sheet ?: free() ?: return null
        val picture = Picture(id, sheet, frames.map(::encode), ticksPerFrame, phase, scaled(w, shown, h), shown, standing, advanceOf(w, shown, h), rule)
        pictures[id] = picture
        version++
        return picture
    }

    @Synchronized
    fun unregister(id: String): Boolean {
        val removed = pictures.remove(id) != null
        if (removed) version++
        return removed
    }

    @Synchronized
    fun unregisterAll(prefix: String): Int {
        val ids = pictures.keys.filter { it.startsWith(prefix) }
        ids.forEach { pictures.remove(it) }
        if (ids.isNotEmpty()) version++
        return ids.size
    }

    private fun free(): Int? {
        val used = pictures.values.map { it.sheet }.toSet()
        return (0 until MAX_SHEETS).firstOrNull { it !in used }
    }

    private fun scaled(width: Int, height: Int, imageHeight: Int) = Math.round(width.toFloat() * height / imageHeight).coerceAtLeast(1)

    /** How far the game moves the cursor after a glyph of this picture: its width on screen, rounded, and one more for the shadow. */
    fun advanceOf(width: Int, height: Int, imageHeight: Int): Int = (0.5f + width * (height.toFloat() / imageHeight)).toInt() + 1

    /** The game measures a glyph's width to the last column that is not fully transparent, so each frame gets a nearly invisible pixel there and all of them advance alike. */
    private fun encode(image: BufferedImage): ByteArray {
        val copy = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        copy.createGraphics().also { it.drawImage(image, 0, 0, null); it.dispose() }
        val x = copy.width - 1
        if ((0 until copy.height).none { y -> copy.getRGB(x, y) ushr 24 != 0 }) copy.setRGB(x, copy.height - 1, 0x01FFFFFF)
        return ByteArrayOutputStream().also { ImageIO.write(copy, "png", it) }.toByteArray()
    }

    private fun frameGlyph(sheet: Int, frame: Int) = (FIRST_FRAME_GLYPH + sheet * MAX_FRAMES + frame).toChar()
    private fun backGlyph(sheet: Int) = (FIRST_BACK_GLYPH + sheet).toChar()

    /**
     * The text that shows the picture: its frames one on top of the other, in the font and colors the shader looks for. Put it in a title, a text display or
     * anywhere text goes. A color or decoration put on top of it is ignored, as the shader draws the picture as it is.
     */
    fun component(picture: Picture, slot: Int = 0): Component {
        var out = Component.empty()
        for (frame in picture.frames.indices) {
            if (frame > 0) out = out.append(Component.text(backGlyph(picture.sheet)))
            out = out.append(Component.text(frameGlyph(picture.sheet, frame), TextColor.color(picture.marker(frame, slot))))
        }
        return out.font(FONT)
    }

    /** Moves the cursor sideways, right for a positive number of pixels and left for a negative one. */
    fun shift(pixels: Int): Component {
        var rest = Math.abs(pixels)
        val text = StringBuilder()
        for ((i, size) in SHIFTS.withIndex().reversed()) {
            while (rest >= size) {
                text.append((FIRST_SHIFT_GLYPH + i + if (pixels < 0) SHIFTS.size else 0).toChar())
                rest -= size
            }
        }
        return Component.text(text.toString()).font(FONT)
    }

    /** The font and the frames, for the pack. Empty without pictures. */
    fun files(list: List<Picture> = all()): Map<String, ByteArray> {
        if (list.isEmpty()) return emptyMap()
        val files = HashMap<String, ByteArray>()
        val providers = JsonArray()
        providers.add(JsonObject().apply {
            addProperty("type", "space")
            add("advances", JsonObject().apply {
                for ((i, size) in SHIFTS.withIndex()) {
                    addProperty((FIRST_SHIFT_GLYPH + i).toChar().toString(), size)
                    addProperty((FIRST_SHIFT_GLYPH + SHIFTS.size + i).toChar().toString(), -size)
                }
                for (picture in list) addProperty(backGlyph(picture.sheet).toString(), -picture.advance)
            })
        })
        for (picture in list) {
            for ((frame, png) in picture.frames.withIndex()) {
                files["assets/repack/textures/pictures/p${picture.sheet}_$frame.png"] = png
                providers.add(JsonObject().apply {
                    addProperty("type", "bitmap")
                    addProperty("file", "repack:pictures/p${picture.sheet}_$frame.png")
                    addProperty("ascent", picture.ascent)
                    addProperty("height", picture.height)
                    add("chars", JsonArray().apply { add(frameGlyph(picture.sheet, frame).toString()) })
                })
            }
        }
        files["assets/repack/font/pictures.json"] = JsonObject().apply { add("providers", providers) }.toString().toByteArray(Charsets.UTF_8)
        return files
    }

    /**
     * The shader part. With [clock] the frame follows the game clock (GameTime, a fraction of a 24000 tick day: a picture whose frames times ticks
     * do not divide 24000 jumps once a day); without it, the first frame is shown. The call goes after the text rules' own, which declare textPos and textColor.
     */
    fun snippet(list: List<Picture>, clock: Boolean, rules: List<TextRules.Rule> = emptyList()): TextRules.Snippet? {
        if (list.isEmpty()) return null
        val n = list.size
        // The index of each picture's rule in the rules' own tables (the order the text rules' snippet is written in), or -1.
        // Each picture has a rule for each slot: the rule's `id.s<slot>` variant (a HUD rule) or, failing that, the rule itself.
        val ruleIndex = list.flatMap { picture ->
            (0 until SLOTS).map { slot -> rules.indexOfFirst { it.id == "${picture.rule}.s$slot" }.takeIf { it >= 0 } ?: rules.indexOfFirst { it.id == picture.rule } }
        }
        val anchored = ruleIndex.any { it >= 0 }
        fun ints(name: String, value: (Picture) -> Int) = "const int $name[$n] = int[](\n" + list.joinToString(",\n") { "    ${value(it)}" } + "\n);\n"
        val frame = if (clock) "int frame = ((int(floor(GameTime * 24000.0)) + PICTURE_PHASE[sheet]) / PICTURE_TICKS[sheet]) % PICTURE_FRAMES[sheet];" else "int frame = 0;"
        val moveRule = if (!anchored) "" else (
            "|        int r = PICTURE_RULE[sheet * 4 + (b.b >> 6)];\n" +
                "|        if (r >= 0 && ProjMat[3][3] == 1.0) {\n" +
                "|            vec2 gui = vec2(2.0 / ProjMat[0][0], -2.0 / ProjMat[1][1]);\n" +
                "|            vec2 from = RULE_FROM[r] * gui + RULE_FROM_PX[r];\n" +
                "|            vec2 to = RULE_TO[r] * gui + RULE_TO_PX[r];\n" +
                "|            pos.xy = to + (pos.xy - from) * RULE_SCALE[r];\n" +
                "|        }"
            )
        val definitions = buildString {
            append("// Animated pictures registered through RepackAPI.registerAnimatedPicture.\n#define PICTURE_COUNT $n\n\n")
            append(ints("PICTURE_FRAMES") { it.frames.size }).append('\n')
            append(ints("PICTURE_TICKS") { it.ticksPerFrame }).append('\n')
            append(ints("PICTURE_PHASE") { it.phase }).append('\n')
            if (anchored) append("const int PICTURE_RULE[${n * SLOTS}] = int[](\n" + ruleIndex.joinToString(",\n") { "    $it" } + "\n);\n\n")
            append(
                """
                |// A frame is drawn in 0xF2, the sheet, the frame; its drop shadow is a quarter of each channel. Only the current frame is drawn, in its own colors.
                |void applyPictures(inout vec3 pos, inout vec4 c) {
                |    ivec3 b = ivec3(floor(c.rgb * 255.0 + 0.5));
                |    if (b.r == $SIGNATURE && b.g < PICTURE_COUNT && (b.b & 63) < PICTURE_FRAMES[b.g]) {
                |        int sheet = b.g;
                |        $frame
                |        c = (b.b & 63) == frame ? vec4(1.0, 1.0, 1.0, c.a) : vec4(0.0);
$moveRule
                |    } else if (b.r == ${SIGNATURE / 4} && b.g < 16 && b.b < 64) {
                |        c = vec4(0.0);
                |    }
                |}
                |""".trimMargin(),
            )
        }
        return TextRules.Snippet(definitions, "    applyPictures(textPos, textColor);")
    }

    /** Joins the pictures' shader part to the text rules', which come first in the same function, so the shader declares textPos and textColor once. */
    fun merge(rules: TextRules.Snippet?, pictures: TextRules.Snippet?): TextRules.Snippet? {
        if (pictures == null) return rules
        if (rules == null) return TextRules.Snippet(pictures.definitions, "    vec3 textPos = Position;\n    vec4 textColor = Color;\n" + pictures.call)
        return TextRules.Snippet(rules.definitions + "\n" + pictures.definitions, rules.call + "\n" + pictures.call)
    }
}
