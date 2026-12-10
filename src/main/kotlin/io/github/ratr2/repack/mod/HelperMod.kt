package io.github.ratr2.repack.mod

import io.github.ratr2.repack.Repack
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
                if (read.protocol != HelperProtocol.VERSION) return
                clients[player.uniqueId] = Client(read.modVersion)
                // The editor is not there yet, so no features are offered.
                @Suppress("DEPRECATION")
                player.sendPluginMessage(plugin, HelperProtocol.CHANNEL, HelperProtocol.hello(plugin.description.version, 0))
            }
            is HelperProtocol.Message.Key -> key(player, read)
            null -> {}
        }
    }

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
