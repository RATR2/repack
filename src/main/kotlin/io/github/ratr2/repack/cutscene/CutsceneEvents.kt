package io.github.ratr2.repack.cutscene

import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.HandlerList

/** A cutscene is about to run for a player, after their state is saved and before the first frame. */
class CutsceneStartEvent(val player: Player, val name: String) : Event() {
    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}

/** A cutscene reached a `trigger: name` event: for a script or a plugin to act on (a Skript `on cutscene trigger`, or a Bukkit listener). */
class CutsceneTriggerEvent(val player: Player, val cutscene: String, val name: String) : Event() {
    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}

/** A cutscene is over for a player and they are back as they were. [skipped] is true when they ended it themselves or something stopped it before its length. */
class CutsceneEndEvent(val player: Player, val name: String, val skipped: Boolean) : Event() {
    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}
