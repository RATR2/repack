package io.github.ratr2.repack.pack

import io.github.ratr2.repack.Repack
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageEvent

/**
 * Keeps players from being hurt while Repack has them in login limbo, in the loading hold or in a cutscene that is invulnerable. Nothing is set on the
 * player: the game's invulnerable flag is theirs (a god mode plugin, creative), and reading it back is not reliable (from 26.3 the getter says whether they
 * can be hurt right now, which is no while a client is loading), so a flag Repack set and "restored" would stay on for good. Damage is cancelled instead.
 * What the flag also does not stop, falling out of the world and commands that kill, is not stopped here either.
 */
class DamageShield(private val plugin: Repack) : Listener {

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    fun onDamage(event: EntityDamageEvent) {
        val player = event.entity as? Player ?: return
        if (event.cause in THROUGH) return
        if (plugin.isShielded(player)) event.isCancelled = true
    }

    private companion object {
        val THROUGH = setOf(EntityDamageEvent.DamageCause.VOID, EntityDamageEvent.DamageCause.KILL, EntityDamageEvent.DamageCause.SUICIDE)
    }
}
