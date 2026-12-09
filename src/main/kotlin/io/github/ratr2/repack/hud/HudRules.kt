package io.github.ratr2.repack.hud

import io.github.ratr2.repack.pack.TextRules
import net.kyori.adventure.text.format.TextColor

/**
 * Text rules for a HUD drawn in a boss bar's title. Vanilla draws the title of the bar in slot n at 3 + 19 * n pixels from the top, so a rule that moves the text by
 * its distance from where vanilla puts it has to know the slot. A HUD rule is one text rule measured from slot 0; the slot of the bar travels in the text's color
 * instead: the marker's green channel is 0xF1 for slot 0 and 4 more for each slot (0xF1, 0xF5, 0xF9, 0xFD), so the drop shadows (a quarter: 60, 61, 62, 63) tell
 * the slots apart too, and the shader moves the text up 19 pixels for each slot before it moves it to the rule's place.
 */
object HudRules {

    const val SLOTS = 4
    const val SPACING = 19.0
    const val FIRST_TEXT_Y = 3.0

    /** Registers the rule, which is one of the 64 text rules every plugin shares ([TextRules.left] says how many are free). Returns false when it is refused: a bad id or number, or no markers left. */
    fun register(id: String, anchor: TextRules.Anchor, offsetX: Double, offsetY: Double, scale: Double = 1.0, color: Int = 0xFFFFFF): Boolean =
        TextRules.register(id, anchor, offsetX, offsetY, TextRules.Anchor.TOP_CENTER, 0.0, FIRST_TEXT_Y, scale, color, hud = true) != null

    /** The color to draw in for the rule of [id] when its bar is in [slot] (0 to 3; more is the last): the rule's marker with 4 * slot more in green. */
    fun marker(id: String, slot: Int): TextColor? {
        val rule = TextRules.get(id)?.takeIf { it.hud } ?: return null
        return TextColor.color(rule.marker + 0x000400 * slot.coerceIn(0, SLOTS - 1))
    }
}
