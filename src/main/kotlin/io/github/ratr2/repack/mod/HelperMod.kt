package io.github.ratr2.repack.mod

import io.github.ratr2.repack.Repack
import io.github.ratr2.repack.RepackCommand
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.plugin.messaging.PluginMessageListener
import java.util.UUID

/** Talks to players who have the optional Repack client mod: answers its hello and turns its keys into [RepackKeybindEvent]s. */
class HelperMod(private val plugin: Repack) : Listener, PluginMessageListener {

    private class Client(val version: String) {
        val held = HashSet<String>()
        var second = 0L
        var count = 0
        var previewSecond = 0L
        var previews = 0
    }

    private val clients = HashMap<UUID, Client>()

    fun start() {
        plugin.server.messenger.registerOutgoingPluginChannel(plugin, HelperProtocol.CHANNEL)
        plugin.server.messenger.registerIncomingPluginChannel(plugin, HelperProtocol.CHANNEL, this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    fun stop() {
        plugin.server.messenger.unregisterIncomingPluginChannel(plugin)
        plugin.server.messenger.unregisterOutgoingPluginChannel(plugin)
        clients.clear()
    }

    /** The version of the mod a player has, or null without it. */
    fun versionOf(player: Player): String? = clients[player.uniqueId]?.version

    override fun onPluginMessageReceived(channel: String, player: Player, message: ByteArray) {
        if (channel != HelperProtocol.CHANNEL) return
        when (val read = HelperProtocol.read(message)) {
            is HelperProtocol.Message.Hello -> {
                // One hello a visit: another would start its key limit over.
                if (read.protocol != HelperProtocol.VERSION || player.uniqueId in clients) return
                clients[player.uniqueId] = Client(read.modVersion)
                val features = if (player.hasPermission(RepackCommand.ADMIN)) HelperProtocol.FEATURE_EDITOR else 0
                @Suppress("DEPRECATION")
                send(player, HelperProtocol.hello(plugin.description.version, features))
            }
            is HelperProtocol.Message.Key -> key(player, read)
            HelperProtocol.Message.ListCutscenes -> if (mayEdit(player)) player.location.let { at -> send(player, HelperProtocol.cutscenes(player.world.name, at.x, at.y, at.z, plugin.cutscenes.editorIds)) }
            is HelperProtocol.Message.Open -> if (mayEdit(player)) send(player, HelperProtocol.file(read.name, plugin.cutscenes.json(read.name).orEmpty()))
            is HelperProtocol.Message.Save -> if (mayEdit(player)) {
                val (ok, problems) = plugin.cutscenes.save(read.name, read.yaml)
                send(player, HelperProtocol.saved(read.name, ok, problems))
                if (ok) plugin.logger.info("${player.name} saved the cutscene ${read.name} from the editor.")
            }
            is HelperProtocol.Message.Preview -> if (mayEdit(player) && mayPreview(player)) {
                val problems = plugin.cutscenes.preview(player, read.json, read.tick, read.playing)
                if (problems.isNotEmpty()) send(player, HelperProtocol.previewProblems(problems))
            }
            HelperProtocol.Message.PreviewStop -> plugin.cutscenes.stopPreview(player)
            null -> {}
        }
    }

    /** Checked on every request: the hello only says what to show. A cutscene can run console commands, so editing is for admins. */
    private fun mayEdit(player: Player) = clients.containsKey(player.uniqueId) && player.hasPermission(RepackCommand.ADMIN)

    /** Staging spawns entities, so only so many a second. */
    private fun mayPreview(player: Player): Boolean {
        val client = clients[player.uniqueId] ?: return false
        val now = System.currentTimeMillis() / 1000
        if (now != client.previewSecond) {
            client.previewSecond = now
            client.previews = 0
        }
        return ++client.previews <= MAX_PER_SECOND
    }

    private fun send(player: Player, data: ByteArray) = player.sendPluginMessage(plugin, HelperProtocol.CHANNEL, data)

    private fun key(player: Player, key: HelperProtocol.Message.Key) {
        val client = clients[player.uniqueId] ?: return
        // A changed client can send what it likes: only changes count, and only so many a second.
        val now = System.currentTimeMillis() / 1000
        if (now != client.second) {
            client.second = now
            client.count = 0
        }
        if (++client.count > MAX_PER_SECOND) return
        val changed = if (key.down) client.held.add(key.id) else client.held.remove(key.id)
        if (changed) plugin.server.pluginManager.callEvent(RepackKeybindEvent(player, key.id, key.down))
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        clients.remove(event.player.uniqueId)
    }

    private companion object {
        const val MAX_PER_SECOND = 40
    }
}
