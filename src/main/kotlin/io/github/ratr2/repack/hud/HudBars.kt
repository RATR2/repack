package io.github.ratr2.repack.hud

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.event.PacketListenerAbstract
import com.github.retrooper.packetevents.event.PacketSendEvent
import com.github.retrooper.packetevents.protocol.packettype.PacketType
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBossBar
import io.github.ratr2.repack.Repack
import net.kyori.adventure.bossbar.BossBar
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerRespawnEvent
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.EnumSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.function.IntFunction
import javax.imageio.ImageIO

/**
 * Boss bars that carry a HUD: the bar itself is blanked by the pack, and its title is text that text rules ([HudRules]) and animated pictures move to wherever the HUD
 * wants it. A blank bar still takes its place in the list, which pushed every ordinary bar (`/tpsbar`, a boss fight) down. Repack sends these bars itself, keeps
 * them after the other bars (it watches which bars the client has) so the ordinary ones stay at the top, and gives the plugin the slot each is in, so its title
 * is built with the rules of that slot. Plugins do not keep track of the order.
 */
class HudBars(private val plugin: Repack) : Listener {

    private class Carrier(val id: String, val uuid: UUID, var title: IntFunction<Component>) {
        var sent: Component? = null
    }

    private class State {
        /** The bars the client has that are not ours, in the order it got them. */
        val others = LinkedHashSet<UUID>()
        val carriers = LinkedHashMap<String, Carrier>()
    }

    private val states = ConcurrentHashMap<UUID, State>()

    private val listener = object : PacketListenerAbstract() {
        override fun onPacketSend(event: PacketSendEvent) {
            if (event.packetType != PacketType.Play.Server.BOSS_BAR) return
            val player = event.user?.uuid ?: return
            val wrapper = WrapperPlayServerBossBar(event)
            val action = wrapper.action
            if (action != WrapperPlayServerBossBar.Action.ADD && action != WrapperPlayServerBossBar.Action.REMOVE) return
            val state = states.computeIfAbsent(player) { State() }
            val moved = synchronized(state) {
                if (state.carriers.values.any { it.uuid == wrapper.uuid }) return
                if (action == WrapperPlayServerBossBar.Action.ADD) state.others.add(wrapper.uuid) else state.others.remove(wrapper.uuid)
                state.carriers.isNotEmpty()
            }
            // The packet is on its way: what follows it (our bars moved after it, or their titles for the new slots) is sent once it has been.
            if (moved) plugin.server.scheduler.runTask(plugin, Runnable { plugin.server.getPlayer(player)?.let { settle(it, action == WrapperPlayServerBossBar.Action.ADD) } })
        }
    }

    fun start() {
        plugin.server.pluginManager.registerEvents(this, plugin)
        PacketEvents.getAPI().eventManager.registerListener(listener)
    }

    fun stop() {
        PacketEvents.getAPI().eventManager.unregisterListener(listener)
        for (player in plugin.server.onlinePlayers) states[player.uniqueId]?.let { state -> synchronized(state) { state.carriers.values.forEach { send(player, it, WrapperPlayServerBossBar.Action.REMOVE) } } }
        states.clear()
    }

    /**
     * Shows a HUD bar to the player, or changes its title. [title] is given the slot the bar is in (0 is the first place; the rules' markers of that slot are the ones
     * to draw in) and is asked again whenever the slot changes, so it should return the same text for the same slot.
     */
    fun show(player: Player, id: String, title: IntFunction<Component>) {
        val state = states.computeIfAbsent(player.uniqueId) { State() }
        synchronized(state) {
            val known = state.carriers[id]
            if (known != null) {
                known.title = title
                retitle(player, state)
                return
            }
            val carrier = Carrier(id, UUID.nameUUIDFromBytes("repack-hud:$id:${player.uniqueId}".toByteArray()), title)
            state.carriers[id] = carrier
            send(player, carrier, WrapperPlayServerBossBar.Action.ADD, slotOf(state, carrier))
        }
    }

    fun hide(player: Player, id: String) {
        val state = states[player.uniqueId] ?: return
        synchronized(state) {
            val carrier = state.carriers.remove(id) ?: return
            send(player, carrier, WrapperPlayServerBossBar.Action.REMOVE)
            retitle(player, state)
        }
    }

    /** The slot of a player's HUD bar: how many bars the client has before it, 0 to 3. -1 when they have none by that id. */
    fun slot(player: Player, id: String): Int {
        val state = states[player.uniqueId] ?: return -1
        return synchronized(state) { state.carriers[id]?.let { slotOf(state, it) } ?: -1 }
    }

    private fun slotOf(state: State, carrier: Carrier): Int = (state.others.size + state.carriers.values.indexOf(carrier)).coerceIn(0, HudRules.SLOTS - 1)

    private fun settle(player: Player, added: Boolean) {
        val state = states[player.uniqueId] ?: return
        synchronized(state) {
            if (added) {
                // Taken off and put back on, in the same tick, so they are after the bar that was just added.
                state.carriers.values.forEach { send(player, it, WrapperPlayServerBossBar.Action.REMOVE) }
                state.carriers.values.forEach { send(player, it, WrapperPlayServerBossBar.Action.ADD, slotOf(state, it)) }
            } else {
                retitle(player, state)
            }
        }
    }

    private fun retitle(player: Player, state: State) {
        for (carrier in state.carriers.values) {
            val title = carrier.title.apply(slotOf(state, carrier))
            if (title != carrier.sent) send(player, carrier, WrapperPlayServerBossBar.Action.UPDATE_TITLE, slotOf(state, carrier))
        }
    }

    private fun send(player: Player, carrier: Carrier, action: WrapperPlayServerBossBar.Action, slot: Int = 0) {
        val packet = WrapperPlayServerBossBar(carrier.uuid, action)
        when (action) {
            WrapperPlayServerBossBar.Action.ADD -> {
                val title = carrier.title.apply(slot)
                carrier.sent = title
                packet.title = title
                packet.health = 0f
                packet.color = COLOR
                packet.overlay = BossBar.Overlay.PROGRESS
                packet.flags = EnumSet.noneOf(BossBar.Flag::class.java)
            }
            WrapperPlayServerBossBar.Action.UPDATE_TITLE -> {
                val title = carrier.title.apply(slot)
                carrier.sent = title
                packet.title = title
            }
            else -> {}
        }
        PacketEvents.getAPI().playerManager.sendPacket(player, packet)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        states.remove(event.player.uniqueId)
    }

    // Moving to another world or dying can clear the client's bars; ours are sent again after they are back.
    @EventHandler
    fun onWorld(event: PlayerChangedWorldEvent) = resend(event.player)

    @EventHandler
    fun onRespawn(event: PlayerRespawnEvent) = resend(event.player)

    private fun resend(player: Player) {
        if (states[player.uniqueId]?.carriers.isNullOrEmpty()) return
        plugin.server.scheduler.runTaskLater(plugin, Runnable { if (player.isOnline) settle(player, added = true) }, 5L)
    }

    companion object {
        /** The color of the bars that carry a HUD: the pack blanks its pictures, so no other plugin should use it. */
        val COLOR: BossBar.Color = BossBar.Color.YELLOW

        /** The pictures of the carrier bar, fully transparent. Empty when HUD bars are off. */
        fun sprites(enabled: Boolean): Map<String, ByteArray> {
            if (!enabled) return emptyMap()
            val blank = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(182, 5, BufferedImage.TYPE_INT_ARGB), "png", it) }.toByteArray()
            val name = COLOR.name.lowercase()
            return mapOf(
                "assets/minecraft/textures/gui/sprites/boss_bar/${name}_background.png" to blank,
                "assets/minecraft/textures/gui/sprites/boss_bar/${name}_progress.png" to blank,
            )
        }
    }
}
