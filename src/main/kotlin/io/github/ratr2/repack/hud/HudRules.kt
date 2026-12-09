package io.github.ratr2.repack.hud

import io.github.ratr2.repack.pack.TextRules
import net.kyori.adventure.text.format.TextColor

/**
 * Text rules for a HUD drawn in a boss bar's title. Vanilla draws the title of the bar in slot n at 3 + 19 * n pixels from the top, so a rule that moves the text by
 * its distance from where vanilla puts it has to know the slot. A HUD rule is the same rule four times, one for each slot (`id.s0` to `id.s3`), each measured from its
 * slot; the text is drawn in the marker of the slot its bar is in now (see [HudBars]).
 */
object HudRules {

    const val SLOTS = 4
    const val SPACING = 19.0
    const val FIRST_TEXT_Y = 3.0

    /** Registers the four rules. Returns false (and registers none) when one is refused: a bad id or number, or no markers left. */
    fun register(id: String, anchor: TextRules.Anchor, offsetX: Double, offsetY: Double, scale: Double = 1.0, color: Int = 0xFFFFFF): Boolean {
        val made = (0 until SLOTS).map { slot ->
            TextRules.register("$id.s$slot", anchor, offsetX, offsetY, TextRules.Anchor.TOP_CENTER, 0.0, FIRST_TEXT_Y + slot * SPACING, scale, color)
        }
        if (made.all { it != null }) return true
        (0 until SLOTS).forEach { TextRules.unregister("$id.s$it") }
        return false
    }

    /** The color to draw in for the rule of [id] when its bar is in [slot] (0 to 3; more is the last). */
    fun marker(id: String, slot: Int): TextColor? = TextRules.markerOf("$id.s${slot.coerceIn(0, SLOTS - 1)}")?.let { TextColor.color(it) }
}
