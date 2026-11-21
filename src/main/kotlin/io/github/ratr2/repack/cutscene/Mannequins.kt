package io.github.ratr2.repack.cutscene

import io.papermc.paper.datacomponent.item.ResolvableProfile
import io.github.ratr2.repack.Repack
import io.github.ratr2.repack.text.Colors
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.EntityEffect
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Registry
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.Pose
import org.bukkit.event.entity.CreatureSpawnEvent
import org.bukkit.inventory.ItemStack

/**
 * A mannequin (the entity from 1.21.9: a body with a skin that stands where it is put) that one player is shown and nobody else. It is a real entity on the
 * server that is hidden from everyone by default, so it can be moved with teleports; it is never saved. The mannequin's own settings are reached by
 * reflection, because the plugin is built against an API from before it existed.
 */
class MannequinActor private constructor(private val entity: LivingEntity) : ActorBody {

    override fun moveTo(location: Location) {
        if (entity.isValid) entity.teleport(location)
    }

    override fun remove() {
        if (entity.isValid) entity.remove()
    }

    override fun pose(name: String) {
        poseOf(name)?.let { entity.setPose(it, true) }
    }

    override fun die(animation: String?, speed: Float): Boolean {
        // The game's own death: the body turns over and lies there, red for a moment. It is not removed, so it stays in the shot.
        if (entity.isValid) entity.playEffect(EntityEffect.DEATH)
        return true
    }

    override fun hurt() {
        if (entity.isValid) entity.playEffect(EntityEffect.HURT)
    }

    override fun hand(item: String) {
        Material.matchMaterial(item)?.let { entity.equipment?.setItemInMainHand(ItemStack(it)) }
    }

    companion object {

        private val type: EntityType? by lazy { Registry.ENTITY_TYPE.get(NamespacedKey.minecraft("mannequin")) }

        /** False before 1.21.9, where there is no such entity. */
        fun supported(): Boolean = type != null

        fun spawn(plugin: Repack, viewer: Player, at: Location, spec: ActorSpec): MannequinActor? {
            val kind = type ?: return null
            val world = at.world ?: return null
            val spawned = world.spawnEntity(at, kind, CreatureSpawnEvent.SpawnReason.CUSTOM) { e ->
                e.isVisibleByDefault = false
                e.isPersistent = false
            } as? LivingEntity ?: return null
            try {
                spawned.setGravity(false)
                spawned.isInvulnerable = true
                spawned.isSilent = true
                spawned.isCollidable = false
                call(spawned, "setImmovable", true)
                // The default label ("NPC") is hidden; a name given in the file is shown instead.
                call(spawned, "setDescription", null)
                // The skin can take a moment to find (an offline-mode server has none to read), so it is put on when it arrives.
                if (spec.skin != null) {
                    Skins.resolve(viewer, spec.skin).thenAccept { found ->
                        plugin.server.scheduler.runTask(plugin, Runnable {
                            if (spawned.isValid && found != null) call(spawned, "setProfile", ResolvableProfile.resolvableProfile(found))
                            else if (spawned.isValid) plugin.logger.warning("Cutscene actor ${spec.name}: no skin was found for ${spec.skin}${if (spec.skin.equals("player", true)) " (${viewer.name}; an offline-mode server has none: set double-skin to the name of an account)" else ""}.")
                        })
                    }
                }
                spec.label?.let {
                    spawned.customName(Colors.parse(it))
                    spawned.isCustomNameVisible = true
                }
                spec.pose?.let { poseOf(it)?.let { pose -> spawned.setPose(pose, true) } }
                val gear = spawned.equipment
                if (spec.bodyDouble && gear != null) {
                    val mine = viewer.equipment
                    gear.helmet = mine.helmet
                    gear.chestplate = mine.chestplate
                    gear.leggings = mine.leggings
                    gear.boots = mine.boots
                    gear.setItemInMainHand(mine.itemInMainHand)
                    gear.setItemInOffHand(mine.itemInOffHand)
                }
                spec.hand?.let { name -> Material.matchMaterial(name)?.let { gear?.setItemInMainHand(ItemStack(it)) } }
                viewer.showEntity(plugin, spawned)
            } catch (e: Exception) {
                spawned.remove()
                plugin.logger.warning("A cutscene mannequin could not be made: ${e.javaClass.simpleName}: ${e.message}")
                return null
            }
            return MannequinActor(spawned)
        }

        internal fun poseOf(name: String): Pose? = ActorParser.POSES[name.lowercase()]?.let { runCatching { Pose.valueOf(it) }.getOrNull() }

        /** Calls a method of the mannequin by its name; an argument of null is allowed. */
        private fun call(target: Any, name: String, argument: Any?) {
            val method = target.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 1 } ?: return
            method.invoke(target, argument)
        }
    }
}
