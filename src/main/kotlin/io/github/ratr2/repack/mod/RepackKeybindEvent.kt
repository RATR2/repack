package io.github.ratr2.repack.mod

import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.HandlerList

/** A player with the Repack client mod pressed ([isDown]) or released one of its server keys, "1" to "4". */
class RepackKeybindEvent(val player: Player, val key: String, val isDown: Boolean) : Event() {
    override fun getHandlers() = handlerList

    companion object {
        @JvmStatic
        val handlerList = HandlerList()
    }
}
