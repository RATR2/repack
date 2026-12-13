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
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.event.server.PluginEnableEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * The sidebar and the tab list, written from config.yml with placeholders. The sidebar is sent to each player as packets of its own (an objective named
 * `repack_hud`), so nothing is added to the server's scoreboard and no player's teams change. When another plugin is found drawing the same thing (by name, or a
 * sidebar shown that is not ours) the feature is switched off for the run and the operators are told.
 * Other plugins set content per player through the API; the newest of them wins over the config's. Setters are safe from any thread, the packets go out on the main one.
 */
class Hud(private val plugin: Repack) : Listener {

    private class Shown(var title: Component = Component.empty(), var lines: List<Component> = emptyList(), var active: Boolean = false, var fromPlugin: Boolean = false)

    private class Entry<T>(val seq: Long, val owner: String?, val value: T)

    private class Header(val header: Component, val footer: Component)

    private val shown = HashMap<UUID, Shown>()
    private val footers = HashMap<UUID, Pair<Component, Component>>()
    private val appliedNames = HashMap<UUID, Component>()
    private var tick = 0L

    private val sidebars = ConcurrentHashMap<UUID, ConcurrentHashMap<String, Entry<Pair<Component, List<Component>>>>>()
    private val headers = ConcurrentHashMap<UUID, ConcurrentHashMap<String, Entry<Header>>>()
    private val names = ConcurrentHashMap<UUID, ConcurrentHashMap<String, Entry<Component>>>()
    private val sequence = AtomicLong()
    private val checkQueued = AtomicBoolean()

    @Volatile
    private var sidebarOff: String? = null

    @Volatile
    private var tabOff: String? = null

    private val listener = object : PacketListenerAbstract() {
        override fun onPacketSend(event: PacketSendEvent) {
            if (event.packetType != PacketType.Play.Server.DISPLAY_SCOREBOARD || sidebarOff != null || !sidebarWanted(settings) || settings.ignoreConflicts) return
            val wrapper = WrapperPlayServerDisplayScoreboard(event)
            if (wrapper.position != SIDEBAR_SLOT || wrapper.scoreName.isEmpty() || wrapper.scoreName == OBJECTIVE) return
            plugin.server.scheduler.runTask(plugin, Runnable { switchOffSidebar("another plugin showed a sidebar") })
        }
    }

    val sidebarDisabledBy: String? get() = sidebarOff
    val tablistDisabledBy: String? get() = tabOff

    private fun sidebarWanted(s: HudSettings) = s.sideEnabled || sidebars.values.any { it.isNotEmpty() }
    private fun tabWanted(s: HudSettings) = s.tabEnabled || headers.values.any { it.isNotEmpty() } || names.values.any { it.isNotEmpty() }

    fun sidebarAvailable() = sidebarOff == null
    fun tabListAvailable() = tabOff == null

    private fun <T> put(map: ConcurrentHashMap<UUID, ConcurrentHashMap<String, Entry<T>>>, player: Player, owner: String?, id: String, value: T): Boolean {
        if (!player.isOnline) return false
        map.computeIfAbsent(player.uniqueId) { ConcurrentHashMap() }.compute(id) { _, old -> Entry(old?.seq ?: sequence.incrementAndGet(), owner ?: old?.owner, value) }
        queueCheck()
        return true
    }

    private fun <T> top(map: ConcurrentHashMap<UUID, ConcurrentHashMap<String, Entry<T>>>, player: UUID): T? = map[player]?.values?.maxByOrNull { it.seq }?.value

    /** Looks for conflicting plugins once content is set, which can be before the next plugin enables. */
    private fun queueCheck() {
        if (!plugin.isEnabled || !checkQueued.compareAndSet(false, true)) return
        plugin.server.scheduler.runTask(plugin, Runnable { checkQueued.set(false); check() })
    }

    /** Shows a sidebar to one player, over the config's and under any plugin that set one after. At most 15 lines. Returns false when the sidebar is off (a conflict) or the player is gone. */
    fun setSidebar(owner: String?, player: Player, id: String, title: Component, lines: List<Component>): Boolean =
        put(sidebars, player, owner, id, title to lines.take(HudSettings.MAX_LINES).toList()) && sidebarOff == null

    fun clearSidebar(player: Player, id: String) {
        sidebars[player.uniqueId]?.remove(id)
    }

    fun setTabHeaderFooter(owner: String?, player: Player, id: String, header: Component, footer: Component): Boolean =
        put(headers, player, owner, id, Header(header, footer)) && tabOff == null

    fun clearTabHeaderFooter(player: Player, id: String) {
        headers[player.uniqueId]?.remove(id)
    }

    fun setTabName(owner: String?, player: Player, id: String, name: Component): Boolean = put(names, player, owner, id, name) && tabOff == null

    fun clearTabName(player: Player, id: String) {
        names[player.uniqueId]?.remove(id)
    }

    private fun forgetOwner(owner: String) {
        for (map in listOf(sidebars, headers, names)) {
            for (entries in map.values) entries.values.removeIf { it.owner == owner }
        }
    }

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
        appliedNames.clear()
        sidebars.clear()
        headers.clear()
        names.clear()
    }

    /** Looks for plugins that use what is switched on, and steps aside for them. */
    private fun check() {
        val s = settings
        if (s.ignoreConflicts) return
        val installed = plugin.server.pluginManager.plugins.map { it.name }.filter { it != plugin.name }
        if (sidebarWanted(s) && sidebarOff == null) HudConflicts.sidebar(installed).firstOrNull()?.let { switchOffSidebar("$it is installed") }
        if (tabWanted(s) && tabOff == null) HudConflicts.tablist(installed).firstOrNull()?.let { switchOffTab("$it is installed") }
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
    fun onPluginDisable(event: PluginDisableEvent) = forgetOwner(event.plugin.name.lowercase())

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
        val id = event.player.uniqueId
        shown.remove(id)
        footers.remove(id)
        appliedNames.remove(id)
        sidebars.remove(id)
        headers.remove(id)
        names.remove(id)
    }

    private fun update() {
        tick++
        val s = settings
        for (player in plugin.server.onlinePlayers) {
            if (plugin.isLoadingHeld(player) || plugin.limbo.isInLimbo(player)) continue
            val id = player.uniqueId
            val state = shown[id]
            if (sidebarOff != null) {
                if (state?.active == true) hideSidebar(player)
            } else {
                val own = top(sidebars, id)
                if (own != null) drawSidebar(player, own.first, own.second, fromPlugin = true)
                else if (s.sideEnabled && (tick % s.sideUpdate == 0L || state?.active != true || state.fromPlugin)) sidebar(player, s)
                else if (!s.sideEnabled && state?.active == true) hideSidebar(player)
            }
            if (tabOff != null) {
                clearTab(player)
            } else {
                val ownHeader = top(headers, id)
                val ownName = top(names, id)
                val due = s.tabEnabled && (tick % s.tabUpdate == 0L || id !in footers || (s.listName.isNotEmpty() && id !in appliedNames))
                if (ownHeader != null) setHeaderFooter(player, ownHeader.header, ownHeader.footer)
                else if (due) configTab(player, s, header = true, name = false)
                else if (!s.tabEnabled) clearHeaderFooter(player)
                if (ownName != null) setName(player, ownName)
                else if (due && s.listName.isNotEmpty()) configTab(player, s, header = false, name = true)
                else if (!s.tabEnabled || s.listName.isEmpty()) clearName(player)
            }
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
        val values = values(player)
        drawSidebar(player, Colors.parse(render(player, s.title, values)), s.lines.map { Colors.parse(render(player, it, values)) }, fromPlugin = false)
    }

    private fun drawSidebar(player: Player, title: Component, lines: List<Component>, fromPlugin: Boolean) {
        val state = shown.getOrPut(player.uniqueId) { Shown() }
        state.fromPlugin = fromPlugin
        if (!state.active) {
            send(player, WrapperPlayServerScoreboardObjective(OBJECTIVE, WrapperPlayServerScoreboardObjective.ObjectiveMode.CREATE, title, WrapperPlayServerScoreboardObjective.RenderType.INTEGER, BlankScoreFormat.INSTANCE))
            send(player, WrapperPlayServerDisplayScoreboard(SIDEBAR_SLOT, OBJECTIVE))
            state.active = true
            state.title = title
            state.lines = emptyList()
        } else if (title != state.title) {
            send(player, WrapperPlayServerScoreboardObjective(OBJECTIVE, WrapperPlayServerScoreboardObjective.ObjectiveMode.UPDATE, title, WrapperPlayServerScoreboardObjective.RenderType.INTEGER, BlankScoreFormat.INSTANCE))
            state.title = title
        }
        for ((i, line) in lines.withIndex()) {
            if (state.lines.getOrNull(i) == line) continue
            send(player, WrapperPlayServerUpdateScore(entry(i), WrapperPlayServerUpdateScore.Action.CREATE_OR_UPDATE_ITEM, OBJECTIVE, lines.size - i, line, BlankScoreFormat.INSTANCE))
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

    private fun configTab(player: Player, s: HudSettings, header: Boolean, name: Boolean) {
        val values = values(player)
        if (header) {
            val head = Colors.parse(s.header.joinToString("\n") { render(player, it, values) })
            val foot = Colors.parse(s.footer.joinToString("\n") { render(player, it, values) })
            setHeaderFooter(player, head, foot)
        }
        if (name && s.listName.isNotEmpty()) setName(player, Colors.parse(render(player, s.listName, values)))
    }

    private fun setHeaderFooter(player: Player, header: Component, footer: Component) {
        if (footers[player.uniqueId] == header to footer) return
        send(player, WrapperPlayServerPlayerListHeaderAndFooter(header, footer))
        footers[player.uniqueId] = header to footer
    }

    private fun setName(player: Player, name: Component) {
        if (appliedNames[player.uniqueId] == name) return
        player.playerListName(name)
        appliedNames[player.uniqueId] = name
    }

    private fun clearHeaderFooter(player: Player) {
        if (footers.remove(player.uniqueId) != null && player.isOnline) send(player, WrapperPlayServerPlayerListHeaderAndFooter(Component.empty(), Component.empty()))
    }

    private fun clearName(player: Player) {
        if (appliedNames.remove(player.uniqueId) != null && player.isOnline) player.playerListName(null)
    }

    private fun clearTab(player: Player) {
        clearHeaderFooter(player)
        clearName(player)
    }

    private fun entry(index: Int) = "repack_%02d".format(index)

    companion object {
        const val OBJECTIVE = "repack_hud"
        const val SIDEBAR_SLOT = 1
        private const val MB = 1024L * 1024L
    }
}
