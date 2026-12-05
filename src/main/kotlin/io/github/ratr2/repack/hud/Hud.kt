package io.github.ratr2.repack.hud

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.event.PacketListenerAbstract
import com.github.retrooper.packetevents.event.PacketSendEvent
import com.github.retrooper.packetevents.protocol.packettype.PacketType
import com.github.retrooper.packetevents.protocol.score.BlankScoreFormat
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDisplayScoreboard
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerListHeaderAndFooter
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerResetScore
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerScoreboardObjective
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateScore
import io.github.ratr2.repack.Repack
import io.github.ratr2.repack.text.Colors
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.server.PluginEnableEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The sidebar and the tab list, written from config.yml with placeholders. The sidebar is sent to each player as packets of its own (an objective named
 * `repack_hud`), so nothing is added to the server's scoreboard and no player's teams change. When another plugin is found drawing the same thing (by name, or a
 * sidebar shown that is not ours) the feature is switched off for the run and the operators are told.
 */
class Hud(private val plugin: Repack) : Listener {

    private class Shown(var title: String = "", var lines: List<String> = emptyList(), var active: Boolean = false)

    private val shown = HashMap<UUID, Shown>()
    private val footers = HashMap<UUID, Pair<String, String>>()
    private var tick = 0L

    @Volatile
    private var sidebarOff: String? = null

    @Volatile
    private var tabOff: String? = null

    private val listener = object : PacketListenerAbstract() {
        override fun onPacketSend(event: PacketSendEvent) {
            if (event.packetType != PacketType.Play.Server.DISPLAY_SCOREBOARD || sidebarOff != null || !settings.sideEnabled || settings.ignoreConflicts) return
            val wrapper = WrapperPlayServerDisplayScoreboard(event)
            if (wrapper.position != SIDEBAR_SLOT || wrapper.scoreName.isEmpty() || wrapper.scoreName == OBJECTIVE) return
            plugin.server.scheduler.runTask(plugin, Runnable { switchOffSidebar("another plugin showed a sidebar") })
        }
    }

    val sidebarDisabledBy: String? get() = sidebarOff
    val tablistDisabledBy: String? get() = tabOff

    private val settings: HudSettings get() = HudSettings.read(plugin.config)

    fun start() {
        plugin.server.pluginManager.registerEvents(this, plugin)
        PacketEvents.getAPI().eventManager.registerListener(listener)
        plugin.server.scheduler.runTaskTimer(plugin, Runnable { update() }, 20L, 1L)
        check()
    }

    fun stop() {
        PacketEvents.getAPI().eventManager.unregisterListener(listener)
        for (player in plugin.server.onlinePlayers) {
            hideSidebar(player)
            clearTab(player)
        }
        shown.clear()
        footers.clear()
    }

    /** Looks for plugins that use what is switched on, and steps aside for them. */
    private fun check() {
        val s = settings
        if (s.ignoreConflicts) return
        val installed = plugin.server.pluginManager.plugins.map { it.name }.filter { it != plugin.name }
        if (s.sideEnabled && sidebarOff == null) HudConflicts.sidebar(installed).firstOrNull()?.let { switchOffSidebar("$it is installed") }
        if (s.tabEnabled && tabOff == null) HudConflicts.tablist(installed).firstOrNull()?.let { switchOffTab("$it is installed") }
    }

    private fun switchOffSidebar(why: String) {
        if (sidebarOff != null) return
        sidebarOff = why
        plugin.server.onlinePlayers.forEach(::hideSidebar)
        tell("The Repack sidebar is switched off for this run: $why and is also using the scoreboard. Turn one of them off, or set hud.ignore-conflicts: true to use both.")
    }

    private fun switchOffTab(why: String) {
        if (tabOff != null) return
        tabOff = why
        plugin.server.onlinePlayers.forEach(::clearTab)
        tell("The Repack tab list is switched off for this run: $why and is also writing the tab list. Turn one of them off, or set hud.ignore-conflicts: true to use both.")
    }

    private fun tell(text: String) {
        plugin.logger.warning(text)
        plugin.server.onlinePlayers.filter { it.hasPermission("repack.admin") }.forEach { it.sendMessage(Component.text(text, NamedTextColor.YELLOW)) }
    }

    @EventHandler
    fun onPluginEnable(event: PluginEnableEvent) = check()

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {
        val player = event.player
        if (!player.hasPermission("repack.admin")) return
        // A plugin that enables after Repack is found now, when someone is there to be told.
        plugin.server.scheduler.runTaskLater(plugin, Runnable {
            if (!player.isOnline) return@Runnable
            sidebarOff?.let { player.sendMessage(Component.text("The Repack sidebar is switched off: $it.", NamedTextColor.YELLOW)) }
            tabOff?.let { player.sendMessage(Component.text("The Repack tab list is switched off: $it.", NamedTextColor.YELLOW)) }
        }, 40L)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        shown.remove(event.player.uniqueId)
        footers.remove(event.player.uniqueId)
    }

    private fun update() {
        tick++
        val s = settings
        for (player in plugin.server.onlinePlayers) {
            if (plugin.isLoadingHeld(player) || plugin.limbo.isInLimbo(player)) continue
            if (s.sideEnabled && sidebarOff == null) {
                if (tick % s.sideUpdate == 0L || shown[player.uniqueId]?.active != true) sidebar(player, s)
            } else if (shown[player.uniqueId]?.active == true) hideSidebar(player)
            if (s.tabEnabled && tabOff == null) {
                if (tick % s.tabUpdate == 0L || player.uniqueId !in footers) tab(player, s)
            } else if (player.uniqueId in footers) clearTab(player)
        }
    }

    /** The values every line can use, besides the player's own and PlaceholderAPI's. */
    private fun values(player: Player): Map<String, String> {
        val runtime = Runtime.getRuntime()
        val used = (runtime.totalMemory() - runtime.freeMemory()) / MB
        val max = runtime.maxMemory() / MB
        val tps = plugin.server.tps.firstOrNull() ?: 20.0
        val at = player.location
        return mapOf(
            "displayname" to net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacyAmpersand().serialize(player.displayName()),
            "online" to plugin.server.onlinePlayers.size.toString(),
            "max" to plugin.server.maxPlayers.toString(),
            "tps" to "%.1f".format(tps.coerceAtMost(20.0)),
            "mspt" to "%.1f".format(plugin.server.averageTickTime),
            "ram" to used.toString(),
            "ram_max" to max.toString(),
            "ram_percent" to (used * 100 / max.coerceAtLeast(1)).toString(),
            "ping" to player.ping.toString(),
            "world" to player.world.name,
            "x" to at.blockX.toString(), "y" to at.blockY.toString(), "z" to at.blockZ.toString(),
            "time" to java.time.LocalTime.now().withNano(0).toString(),
        )
    }

    private fun render(player: Player, text: String, values: Map<String, String>): String = plugin.guis.text(player, text, values)

    private fun send(player: Player, packet: com.github.retrooper.packetevents.wrapper.PacketWrapper<*>) =
        PacketEvents.getAPI().playerManager.sendPacket(player, packet)

    private fun sidebar(player: Player, s: HudSettings) {
        val state = shown.getOrPut(player.uniqueId) { Shown() }
        val values = values(player)
        val title = render(player, s.title, values)
        val lines = s.lines.map { render(player, it, values) }
        if (!state.active) {
            send(player, WrapperPlayServerScoreboardObjective(OBJECTIVE, WrapperPlayServerScoreboardObjective.ObjectiveMode.CREATE, Colors.parse(title), WrapperPlayServerScoreboardObjective.RenderType.INTEGER, BlankScoreFormat.INSTANCE))
            send(player, WrapperPlayServerDisplayScoreboard(SIDEBAR_SLOT, OBJECTIVE))
            state.active = true
            state.title = title
            state.lines = emptyList()
        } else if (title != state.title) {
            send(player, WrapperPlayServerScoreboardObjective(OBJECTIVE, WrapperPlayServerScoreboardObjective.ObjectiveMode.UPDATE, Colors.parse(title), WrapperPlayServerScoreboardObjective.RenderType.INTEGER, BlankScoreFormat.INSTANCE))
            state.title = title
        }
        for ((i, line) in lines.withIndex()) {
            if (state.lines.getOrNull(i) == line) continue
            send(player, WrapperPlayServerUpdateScore(entry(i), WrapperPlayServerUpdateScore.Action.CREATE_OR_UPDATE_ITEM, OBJECTIVE, lines.size - i, Colors.parse(line), BlankScoreFormat.INSTANCE))
        }
        for (i in lines.size until state.lines.size) send(player, WrapperPlayServerResetScore(entry(i), OBJECTIVE))
        state.lines = lines
    }

    private fun hideSidebar(player: Player) {
        val state = shown[player.uniqueId] ?: return
        if (!state.active) return
        state.active = false
        state.lines = emptyList()
        if (player.isOnline) send(player, WrapperPlayServerScoreboardObjective(OBJECTIVE, WrapperPlayServerScoreboardObjective.ObjectiveMode.REMOVE, Component.empty(), WrapperPlayServerScoreboardObjective.RenderType.INTEGER))
    }

    private fun tab(player: Player, s: HudSettings) {
        val values = values(player)
        val header = s.header.joinToString("\n") { render(player, it, values) }
        val footer = s.footer.joinToString("\n") { render(player, it, values) }
        if (footers[player.uniqueId] != header to footer) {
            send(player, WrapperPlayServerPlayerListHeaderAndFooter(Colors.parse(header), Colors.parse(footer)))
            footers[player.uniqueId] = header to footer
        }
        if (s.listName.isNotEmpty()) player.playerListName(Colors.parse(render(player, s.listName, values)))
    }

    private fun clearTab(player: Player) {
        if (footers.remove(player.uniqueId) != null && player.isOnline) {
            send(player, WrapperPlayServerPlayerListHeaderAndFooter(Component.empty(), Component.empty()))
            player.playerListName(null)
        }
    }

    private fun entry(index: Int) = "repack_%02d".format(index)

    companion object {
        const val OBJECTIVE = "repack_hud"
        const val SIDEBAR_SLOT = 1
        private const val MB = 1024L * 1024L
    }
}
