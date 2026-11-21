package io.github.ratr2.repack.cutscene

import com.destroystokyo.paper.profile.PlayerProfile
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds the skin an actor wears. A player on an online-mode server has one in their profile. On an offline-mode server (or a name that is not a player
 * who is here) there is none to read, so the skin of the account with that name is asked for, which takes a moment and is remembered.
 */
object Skins {

    private val byName = ConcurrentHashMap<String, CompletableFuture<PlayerProfile?>>()

    fun hasSkin(profile: PlayerProfile): Boolean = profile.properties.any { it.name == "textures" }

    /** The profile with the skin for [skin]: "player" (or nothing) is the viewer's own, anything else is the name of a player who is here or of an account. Null when there is none. */
    fun resolve(viewer: Player, skin: String?): CompletableFuture<PlayerProfile?> {
        if (skin == null || skin.equals("player", true)) {
            val own = viewer.playerProfile
            return if (hasSkin(own)) CompletableFuture.completedFuture(own) else lookup(viewer.name)
        }
        Bukkit.getPlayerExact(skin)?.playerProfile?.takeIf(::hasSkin)?.let { return CompletableFuture.completedFuture(it) }
        return lookup(skin)
    }

    private fun lookup(name: String): CompletableFuture<PlayerProfile?> = byName.computeIfAbsent(name.lowercase()) {
        try {
            Bukkit.createProfile(name).update().thenApply { profile -> profile.takeIf(::hasSkin) }.exceptionally { null }
        } catch (e: RuntimeException) {
            CompletableFuture.completedFuture(null)
        }
    }

    /** Forgets what was found, so the next cutscene asks again (a failed lookup is not remembered forever). */
    fun forget() = byName.clear()
}
