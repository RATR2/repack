package io.github.ratr2.repack.cutscene

import org.bukkit.Location

/** What a cutscene can do with an actor, whatever it is made of: a mannequin, or a BetterModel model. */
interface ActorBody {

    fun moveTo(location: Location)

    fun remove()

    /** A pose, for a body that has them (a mannequin). */
    fun pose(name: String) {}

    /** What it holds, for a body that has hands (a mannequin). */
    fun hand(item: String) {}

    /** The actor dies. [animation] names a model's own death animation (the default is "death") and [speed] plays it faster. False when there is none to play. */
    fun die(animation: String?, speed: Float): Boolean = false

    /** The actor flinches (a mannequin). */
    fun hurt() {}

    /** Plays an animation, for a body that has them (a model). [mode] is loop, once or hold. False when there is none by that name. */
    fun animate(name: String, mode: String, speed: Float): Boolean = false
}
