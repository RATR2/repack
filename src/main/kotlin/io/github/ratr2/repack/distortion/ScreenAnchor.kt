package io.github.ratr2.repack.distortion

import org.bukkit.Location
import org.bukkit.entity.Player

/**
 * Where a player's screen effects are measured from: their eyes, or the camera of a cutscene they are watching (the place the shot is taken from, facing the
 * way it faces). Shake, ripples and impact frames all ask here, so they follow what the player sees instead of where their body is.
 */
internal object ScreenAnchor {

    /** Set by the cutscenes: the camera of the player's cutscene, or null when they are not in one. */
    @Volatile
    var camera: (Player) -> Location? = { null }

    fun eyes(player: Player): Location = camera(player) ?: player.eyeLocation
}
