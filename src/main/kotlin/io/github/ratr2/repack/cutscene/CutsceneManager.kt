package io.github.ratr2.repack.cutscene

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.protocol.entity.data.EntityData
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes
import com.github.retrooper.packetevents.protocol.player.Equipment
import com.github.retrooper.packetevents.protocol.player.EquipmentSlot
import com.github.retrooper.packetevents.protocol.world.Location as PacketLocation
import com.github.retrooper.packetevents.util.Vector3d
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBundle
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCamera
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity
import io.github.ratr2.repack.Repack
import io.github.ratr2.repack.RepackAPI
import io.github.ratr2.repack.text.Colors
import io.github.ratr2.repack.mod.HelperProtocol
import io.github.retrooper.packetevents.util.SpigotReflectionUtil
import net.kyori.adventure.text.Component
import net.kyori.adventure.title.Title
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.SoundCategory
import org.bukkit.attribute.Attribute
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerToggleSneakEvent
import org.bukkit.persistence.PersistentDataType
import java.io.File
import java.time.Duration
import java.util.UUID

/**
 * Plays cutscenes from `cutscenes/<name>.yml`. The camera is an invisible display only the viewer is told about, which the client is made to look through
 * (the camera packet), so it works with no mod. While it runs the player is kept still and safe, and everything about them is put back afterwards; what is
 * put back is also saved in the player's own data, so a server that stops during a cutscene cannot leave anyone stuck in it.
 */
class CutsceneManager(private val plugin: Repack) : Listener {

    private class Saved(
        val mode: GameMode, val allowFlight: Boolean, val flying: Boolean,
        /** Whether Repack set the invisible flag for the cutscene (so it is the one to clear). Never read from the player: a spectator reads as invisible with the flag off. */
        val madeInvisible: Boolean,
        val walkSpeed: Float, val flySpeed: Float, val jump: Double?, val location: Location,
    )

    private class Session(
        val cutscene: Cutscene, val saved: Saved, val origin: Location, val cameraId: Int,
        var camera: Location? = null, var tick: Int = 0, var nextEvent: Int = 0, val actors: MutableList<ActorRuntime> = ArrayList(), var skipped: Boolean = false,
    )

    /** What the editor is looking at: the actors of a cutscene, staged for one player who is not locked or moved. */
    private class Preview(var session: Session, var json: String) {
        var playing = false
        var applied = 0
    }

    private val previews = HashMap<UUID, Preview>()

    private val definitions = LinkedHashMap<String, Cutscene>()
    private val sessions = HashMap<UUID, Session>()

    // What a player was before a cutscene, in their own data: "mode invulnerable allowFlight flying invisible walk fly jump".
    private val savedKey = NamespacedKey(plugin, "cutscene-before")

    val folder: File get() = File(plugin.dataFolder, "cutscenes")

    val ids: List<String> get() = definitions.keys.toList()

    fun get(name: String): Cutscene? = definitions[name.lowercase()]

    /** Actions other plugins added, run by `call: name` in an event. */
    private val custom = java.util.concurrent.ConcurrentHashMap<String, CutsceneAction>()

    fun register(name: String, action: CutsceneAction) { custom[name.lowercase()] = action }

    fun unregister(name: String) { custom.remove(name.lowercase()) }

    fun isPlaying(player: Player) = sessions.containsKey(player.uniqueId)

    /** Whether the player is in a cutscene that keeps them from being hurt. */
    fun isShielded(player: Player) = sessions[player.uniqueId]?.cutscene?.invulnerable == true

    fun start() {
        // Screen effects (shake, ripples, impact frames) are laid out from where the camera looks while a cutscene plays.
        io.github.ratr2.repack.distortion.ScreenAnchor.camera = { player -> sessions[player.uniqueId]?.camera ?: previews[player.uniqueId]?.session?.camera }
        plugin.server.scheduler.runTaskTimer(plugin, Runnable(::tick), 1L, 1L)
    }

    /** Reads every file in `cutscenes/`. Problems come back as text; a file with a problem that makes it unusable is left out. */
    fun load(): List<String> {
        folder.mkdirs()
        val problems = ArrayList<String>()
        val found = LinkedHashMap<String, Cutscene>()
        val files = folder.listFiles { f -> f.isFile && f.extension in setOf("yml", "yaml") && !f.name.startsWith("_") }.orEmpty().sortedBy { it.name }
        for (file in files) {
            val result = try {
                CutsceneParser.parse(file.nameWithoutExtension.lowercase(), YamlConfiguration().apply { load(file) })
            } catch (e: org.bukkit.configuration.InvalidConfigurationException) {
                problems += "${file.name}: not valid YAML (${e.message?.lineSequence()?.firstOrNull()})"
                continue
            } catch (e: java.io.IOException) {
                problems += "${file.name}: ${e.message}"
                continue
            } catch (e: Exception) {
                problems += "${file.name}: ${e.javaClass.simpleName}: ${e.message}"
                continue
            }
            problems += result.problems
            result.cutscene?.let { found[it.name] = it }
        }
        definitions.clear()
        definitions.putAll(found)
        loaded = files.filter { it.nameWithoutExtension.lowercase() in found }.associateBy { it.nameWithoutExtension.lowercase() }
        return problems
    }

    /** The file each loaded cutscene came from: its name may differ in case from the id, or end in .yaml. */
    private var loaded: Map<String, File> = emptyMap()

    /** The names the editor can ask for. */
    val editorIds: List<String> get() = ids.filter(HelperProtocol::validName)

    /** A cutscene's file as JSON, for the editor; null when there is none, or it cannot be read. */
    fun json(name: String): String? {
        val file = loaded[name] ?: return null
        if (file.length() > MAX_EDIT_BYTES) {
            plugin.logger.warning("Cutscene $name is too big for the editor (${file.length()} bytes).")
            return null
        }
        return try {
            CutsceneJson.of(YamlConfiguration().apply { load(file) })
        } catch (e: Exception) {
            plugin.logger.warning("Cutscene $name could not be read for the editor: ${e.message}")
            null
        }
    }

    /**
     * Writes a cutscene from the editor and reads the files again. Nothing is written when the text does not make a cutscene; the file it replaces is
     * kept in `backups/cutscenes`, dated. Returns whether it was saved, and what is wrong with it.
     */
    fun save(name: String, json: String): Pair<Boolean, List<String>> {
        // Only JSON is taken: it is read strictly and written out again before it is read as YAML, so nothing YAML can do (aliases) gets in.
        val yaml = YamlConfiguration()
        val parsed = try {
            yaml.loadFromString(CutsceneJson.canonical(json))
            CutsceneParser.parse(name, yaml)
        } catch (e: Exception) {
            return false to listOf("$name: ${e.message}")
        }
        if (parsed.cutscene == null) return false to parsed.problems
        return try {
            folder.mkdirs()
            val old = loaded[name]
            // A file that is there but did not load is someone's work with a mistake in it: it is not the editor's to write over.
            if (old == null) folder.listFiles()?.firstOrNull { it.nameWithoutExtension.equals(name, true) && it.extension.lowercase() in setOf("yml", "yaml") }
                ?.let { return false to listOf("${it.name} is there but does not load: fix or remove it first.") }
            val target = old ?: File(folder, "$name.yml")
            if (old != null) {
                val backups = File(plugin.backupsFolder, "cutscenes").apply { mkdirs() }
                old.copyTo(File(backups, "$name-${System.currentTimeMillis()}.${old.extension}"), overwrite = true)
            }
            // Written beside it first, so a full disk does not leave half a file.
            val next = File(folder, "${target.name}.new")
            next.writeText(yaml.saveToString())
            java.nio.file.Files.move(next.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            load()
            true to parsed.problems
        } catch (e: java.io.IOException) {
            false to listOf("$name could not be written: ${e.message}")
        }
    }

    /**
     * Stages a cutscene at [tick] for the editor. [json] is given when it changed. While [playing] it runs on by itself, with the effects a viewer would
     * get; commands, scripts and other plugins' actions are never run from a preview. Returns what could not be shown.
     */
    fun preview(player: Player, json: String?, tick: Int, playing: Boolean): List<String> {
        if (isPlaying(player)) return emptyList()
        val known = previews[player.uniqueId]
        val text = json ?: known?.json ?: return emptyList()
        var preview = known
        val problems = ArrayList<String>()
        // Going back past an actor event is done by staging them again; otherwise they only move.
        val rewound = known != null && known.session.cutscene.events.take(known.applied).any { it.at > tick && it.config.contains("actor") }
        if (preview == null || text != preview.json || rewound) {
            val cutscene = try {
                val yaml = YamlConfiguration().apply { loadFromString(CutsceneJson.canonical(text)) }
                // A cutscene with no camera key yet still has its actors to look at.
                if (yaml.getMapList("camera").isEmpty()) yaml.set("camera", listOf(mapOf("at" to 0, "pos" to listOf(0, 0, 0))))
                CutsceneParser.parse("preview", yaml).also { problems += it.problems }.cutscene
            } catch (e: Exception) {
                problems += e.message.orEmpty()
                null
            }
            if (cutscene == null) return problems
            val origin = originOf(cutscene, player) ?: return listOf("Its world is not loaded.")
            if (origin.world != player.world) return listOf("Go to its world to see its actors.")
            stopPreview(player)
            val saved = Saved(player.gameMode, player.allowFlight, player.isFlying, false, player.walkSpeed, player.flySpeed, null, player.location.clone())
            val session = Session(cutscene, saved, origin, ScreenCameraIds.next())
            preview = Preview(session, text)
            previews[player.uniqueId] = preview
            startActors(player, session)
            val shown = session.actors.map { it.spec.name }.toSet()
            cutscene.actors.filter { it.name !in shown }.forEach { problems += "Not shown: ${it.name}${it.model?.let { m -> " (model $m)" }.orEmpty()}. The server console says why." }
        }
        if (tick < preview.session.tick) preview.applied = preview.session.cutscene.events.count { it.at <= tick }
        preview.playing = playing
        stage(player, preview, tick.coerceIn(0, preview.session.cutscene.length), effects = false)
        return problems
    }

    fun stopPreview(player: Player) {
        val preview = previews.remove(player.uniqueId) ?: return
        preview.session.actors.forEach { it.remove() }
        if (preview.session.cutscene.bodyDouble && player.isOnline) player.updateInventory()
    }

    /** Puts a preview at a tick: the actors where they are then, and every event up to it that has not been applied. */
    private fun stage(player: Player, preview: Preview, tick: Int, effects: Boolean) {
        val session = preview.session
        val cutscene = session.cutscene
        session.tick = tick
        val at = worldPose(cutscene, session.origin, CameraPath.at(cutscene.camera, cutscene.spline, tick.toDouble()))
        session.camera = Location(session.origin.world, at.x, at.y, at.z, at.yaw, at.pitch)
        moveActors(session, tick)
        while (preview.applied < cutscene.events.size && cutscene.events[preview.applied].at <= tick) {
            val event = cutscene.events[preview.applied++]
            for (key in event.config.getKeys(false)) {
                // Scrubbing only changes the actors; sounds, titles and shakes come when it plays.
                if (key != "actor" && !(effects && key in PREVIEW_EFFECTS)) continue
                try {
                    action(player, session, key, event.config.get(key), event.config)
                } catch (e: Exception) {
                    plugin.logger.warning("Cutscene preview, tick ${event.at}, $key: ${e.message}")
                }
            }
        }
    }

    /** Starts a cutscene for a player. Returns what is wrong, or null when it started. */
    fun play(player: Player, name: String): String? {
        val cutscene = get(name) ?: return "There is no cutscene called $name."
        stopPreview(player)
        if (isPlaying(player)) return "${player.name} is already in a cutscene."
        if (!player.isOnline || player.isDead) return "${player.name} cannot watch one right now."
        if (plugin.isLoadingHeld(player) || plugin.limbo.isInLimbo(player)) return "${player.name}'s pack is still loading."
        cutscene.versions?.let { if (plugin.clientVersions.protocolOf(player) !in it) return "${cutscene.name} is made for ${it.text}, which ${player.name}'s game is not." }

        val saved = Saved(
            player.gameMode, player.allowFlight, player.isFlying,
            // A player who already reads as invisible (a spectator does, with the flag off) is left alone, and so is what they get back.
            cutscene.bodyDouble && !player.isInvisible,
            player.walkSpeed, player.flySpeed,
            player.getAttribute(Attribute.JUMP_STRENGTH)?.baseValue, player.location.clone(),
        )
        val origin = originOf(cutscene, player)
            ?: return "The origin of ${cutscene.name} is in a world that is not loaded."
        remember(player, saved)
        val session = Session(cutscene, saved, origin, ScreenCameraIds.next())
        sessions[player.uniqueId] = session
        try {
            lock(player, cutscene, saved)
            if (cutscene.origin != null) player.teleport(origin)
            plugin.server.pluginManager.callEvent(CutsceneStartEvent(player, cutscene.name))
        } catch (e: Exception) {
            finish(player, skipped = true)
            return "Could not start: ${e.javaClass.simpleName}: ${e.message}"
        }
        return null
    }

    /** Ends a player's cutscene now. False when they were not in one. */
    fun stop(player: Player): Boolean {
        if (!isPlaying(player)) return false
        finish(player, skipped = true)
        return true
    }

    fun stopAll() {
        for (id in sessions.keys.toList()) Bukkit.getPlayer(id)?.let { runCatching { finish(it, skipped = true) } }
        sessions.clear()
        for (id in previews.keys.toList()) Bukkit.getPlayer(id)?.let { runCatching { stopPreview(it) } }
    }

    private fun originOf(cutscene: Cutscene, player: Player): Location? {
        val spec = cutscene.origin
        if (spec != null) {
            val world = if (spec.world != null) Bukkit.getWorld(spec.world) else player.world
            return world?.let { Location(it, spec.x, spec.y, spec.z, (spec.yaw ?: player.location.yaw.toDouble()).toFloat(), 0f) }
        }
        return player.location.clone().also { it.pitch = 0f }
    }

    private fun lock(player: Player, cutscene: Cutscene, saved: Saved) {
        // The player stays in their own game mode, so their body is drawn in the shot. With the camera on something that is not a player the client draws no
        // hotbar, health or experience, so the interface is mostly gone without any mode change. They are held still instead, and sneaking skips (see onSneak).
        // Not hurt while it plays is kept by DamageShield (the game's invulnerable flag is the player's own).
        player.walkSpeed = 0f
        player.flySpeed = 0f
        player.getAttribute(Attribute.JUMP_STRENGTH)?.baseValue = 0.0
        if (saved.madeInvisible) player.isInvisible = true
    }

    private fun unlock(player: Player, saved: Saved) {
        player.gameMode = saved.mode
        player.allowFlight = saved.allowFlight
        if (saved.allowFlight && saved.flying) player.isFlying = true
        if (saved.madeInvisible) player.isInvisible = false
        player.walkSpeed = saved.walkSpeed
        player.flySpeed = saved.flySpeed
        player.getAttribute(Attribute.JUMP_STRENGTH)?.let { attribute -> saved.jump?.let { attribute.baseValue = it } }
    }

    private fun remember(player: Player, saved: Saved) {
        player.persistentDataContainer.set(
            savedKey, PersistentDataType.STRING,
            "${saved.mode.name} v2 ${saved.allowFlight} ${saved.flying} ${saved.madeInvisible} ${saved.walkSpeed} ${saved.flySpeed} ${saved.jump ?: ""}".trim(),
        )
    }

    private fun tick() {
        for ((id, preview) in previews.entries.toList()) {
            val player = Bukkit.getPlayer(id) ?: continue
            if (!preview.playing) continue
            val next = preview.session.tick + 1
            if (next > preview.session.cutscene.length) preview.playing = false
            else stage(player, preview, next, effects = true)
        }
        for (id in sessions.keys.toList()) {
            val session = sessions[id] ?: continue
            val player = Bukkit.getPlayer(id)
            if (player == null || !player.isOnline) {
                sessions.remove(id)
                continue
            }
            try {
                frame(player, session)
            } catch (e: Exception) {
                plugin.logger.warning("Cutscene ${session.cutscene.name} failed for ${player.name}: ${e.javaClass.simpleName}: ${e.message}")
                finish(player, skipped = true)
            }
        }
    }

    private fun frame(player: Player, session: Session) {
        val cutscene = session.cutscene
        val t = session.tick
        val pose = CameraPath.at(cutscene.camera, cutscene.spline, t.toDouble())
        val at = worldPose(cutscene, session.origin, pose)
        val players = PacketEvents.getAPI().playerManager
        session.camera = Location(session.origin.world, at.x, at.y, at.z, at.yaw, at.pitch)
        when {
            t == 0 -> {
                players.sendPacket(player, WrapperPlayServerBundle())
                players.sendPacket(player, WrapperPlayServerSpawnEntity(session.cameraId, UUID.randomUUID(), EntityTypes.ITEM_DISPLAY, at, 0f, 0, Vector3d.zero()))
                players.sendPacket(player, WrapperPlayServerEntityMetadata(session.cameraId, listOf(EntityData(TELEPORT_DURATION, EntityDataTypes.INT, 1))))
                players.sendPacket(player, WrapperPlayServerBundle())
            }
            else -> players.sendPacket(player, WrapperPlayServerEntityTeleport(session.cameraId, at, false))
        }
        if (t == 0) startActors(player, session)
        moveActors(session, t)
        // The camera is switched on a tick after the entity exists, and again now and then in case the client dropped it.
        if (t == 1 || t % 40 == 0) players.sendPacket(player, WrapperPlayServerCamera(session.cameraId))
        while (session.nextEvent < cutscene.events.size && cutscene.events[session.nextEvent].at <= t) {
            run(player, session, cutscene.events[session.nextEvent++])
            // A stop ends it: nothing after it runs.
            if (sessions[player.uniqueId] !== session) return
        }
        if (t >= cutscene.length) {
            finish(player, skipped = false)
            return
        }
        session.tick++
    }

    private fun startActors(player: Player, session: Session) {
        val specs = session.cutscene.actors
        if (specs.isEmpty()) return
        for (spec in specs) {
            val at = if (spec.bodyDouble) session.origin else actorLocation(session, spec, 0.0)
            val body = if (spec.model != null) modelActor(player, at, spec, session) else mannequinActor(player, at, spec, session)
            body?.let { session.actors += ActorRuntime(it, spec) }
        }
        if (session.cutscene.bodyDouble) {
            // Worn armor and held items show on an invisible body, so the real ones are emptied on the viewer's side only; they come back when it ends.
            val empty = com.github.retrooper.packetevents.protocol.item.ItemStack.EMPTY
            val slots = listOf(
                EquipmentSlot.HELMET, EquipmentSlot.CHEST_PLATE, EquipmentSlot.LEGGINGS, EquipmentSlot.BOOTS, EquipmentSlot.MAIN_HAND, EquipmentSlot.OFF_HAND,
            ).map { Equipment(it, empty) }
            PacketEvents.getAPI().playerManager.sendPacket(player, WrapperPlayServerEntityEquipment(player.entityId, slots))
        }
    }

    private fun mannequinActor(player: Player, at: Location, spec: ActorSpec, session: Session): ActorBody? {
        if (!MannequinActor.supported()) {
            plugin.logger.warning("Cutscene ${session.cutscene.name}: the mannequin ${spec.name} needs a 1.21.9 or newer server.")
            return null
        }
        return MannequinActor.spawn(plugin, player, at, spec)
    }

    private fun modelActor(player: Player, at: Location, spec: ActorSpec, session: Session): ActorBody? {
        if (!plugin.server.pluginManager.isPluginEnabled("BetterModel")) {
            plugin.logger.warning("Cutscene ${session.cutscene.name}: ${spec.name} is the model ${spec.model}, which needs the BetterModel plugin.")
            return null
        }
        return try {
            ModelActor.spawn(plugin, player, at, spec) ?: null.also {
                plugin.logger.warning("Cutscene ${session.cutscene.name}: BetterModel has no ${if (spec.playerModel) "player model (in its players folder)" else "model"} called ${spec.model}.")
            }
        } catch (e: Throwable) {
            plugin.logger.warning("Cutscene ${session.cutscene.name}: the model ${spec.model} could not be shown: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    private fun actorLocation(session: Session, spec: ActorSpec, tick: Double): Location {
        val cutscene = session.cutscene
        val pose = CameraPath.at(spec.keys, cutscene.spline, tick)
        val at = worldPose(cutscene, session.origin, pose)
        val place = Location(session.origin.world, at.x, at.y, at.z, at.yaw, at.pitch)
        return if (spec.grounded) place.also { it.y = groundAt(it) } else place
    }

    /** The top of the highest solid block at or below a place (looking from 3 blocks above it), or the place's own height when there is none close. */
    private fun groundAt(place: Location): Double {
        val world = place.world ?: return place.y
        val from = place.clone().add(0.0, GROUND_REACH, 0.0)
        val hit = world.rayTraceBlocks(from, org.bukkit.util.Vector(0.0, -1.0, 0.0), GROUND_REACH + GROUND_DEPTH, org.bukkit.FluidCollisionMode.NEVER, true)
        return hit?.hitPosition?.y ?: place.y
    }

    private fun moveActors(session: Session, t: Int) {
        for (runtime in session.actors) {
            // The double stays where the player stands; others follow their path (one key is a place to stand).
            if (runtime.spec.bodyDouble || runtime.spec.keys.size < 2) continue
            runtime.body.moveTo(actorLocation(session, runtime.spec, t.toDouble()))
        }
    }

    private fun worldPose(cutscene: Cutscene, origin: Location, pose: CameraPath.Pose): PacketLocation {
        if (!cutscene.relative) return PacketLocation(pose.x, pose.y, pose.z, pose.yaw.toFloat(), pose.pitch.toFloat())
        val (dx, dz) = CameraPath.toWorld(origin.yaw.toDouble(), pose.x, pose.z)
        return PacketLocation(origin.x + dx, origin.y + pose.y, origin.z + dz, (origin.yaw + pose.yaw).toFloat(), pose.pitch.toFloat())
    }

    private fun finish(player: Player, skipped: Boolean) {
        val session = sessions.remove(player.uniqueId) ?: return
        val players = PacketEvents.getAPI().playerManager
        if (player.isOnline) {
            players.sendPacket(player, WrapperPlayServerCamera(player.entityId))
            players.sendPacket(player, WrapperPlayServerDestroyEntities(session.cameraId))
            session.actors.forEach { it.remove() }
            unlock(player, session.saved)
            // The gear that was hidden on the viewer's side is theirs to see again.
            if (session.cutscene.bodyDouble) player.updateInventory()
            if (session.cutscene.returnPlayer && (session.cutscene.origin != null)) player.teleport(session.saved.location)
            player.persistentDataContainer.remove(savedKey)
        }
        if (plugin.isEnabled && player.isOnline) plugin.server.pluginManager.callEvent(CutsceneEndEvent(player, session.cutscene.name, skipped))
    }

    private fun run(player: Player, session: Session, event: TimelineEvent) {
        for (key in event.config.getKeys(false)) {
            if (key == "at") continue
            if (sessions[player.uniqueId] !== session) return
            try {
                action(player, session, key, event.config.get(key), event.config)
            } catch (e: Exception) {
                plugin.logger.warning("Cutscene ${session.cutscene.name}, tick ${event.at}, $key: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    private fun action(player: Player, session: Session, key: String, value: Any?, whole: ConfigurationSection) {
        fun section(): ConfigurationSection = whole.getConfigurationSection(key) ?: org.bukkit.configuration.MemoryConfiguration()
        when (key) {
            "shake" -> section().let { RepackAPI.shake(player, it.getDouble("strength", 0.5), it.getInt("ticks", 20), it.getDouble("rate", 0.5), it.getDouble("balance", 0.5), it.getDouble("roll", 0.3)) }
            "impact" -> {
                val s = section()
                val scene = (value as? String) ?: s.getString("scene") ?: return
                val ticks = s.getInt("ticks", 0)
                val color = s.getString("color")?.removePrefix("#")?.toIntOrNull(16)
                if (ticks > 0 || color != null) RepackAPI.playImpactScene(player, scene, ticks, color ?: 0xFFFFFF) else RepackAPI.playImpactScene(player, scene)
            }
            "function" -> {
                val s = section()
                val name = (value as? String) ?: s.getString("name") ?: return
                val args = (s.getList("args") ?: emptyList<Any?>()).map { (it as? String)?.let { t -> plugin.guis.text(player, t) } ?: it }
                if (!plugin.server.pluginManager.isPluginEnabled("Skript")) { plugin.logger.warning("Cutscene ${session.cutscene.name}: function $name needs Skript."); return }
                SkriptCalls.call(name, player, args)?.let { plugin.logger.warning("Cutscene ${session.cutscene.name}: $it") }
            }
            "trigger" -> plugin.server.pluginManager.callEvent(CutsceneTriggerEvent(player, session.cutscene.name, value.toString()))
            "call" -> {
                val s = section()
                val name = ((value as? String) ?: s.getString("name") ?: return).lowercase()
                val action = custom[name]
                if (action == null) plugin.logger.warning("Cutscene ${session.cutscene.name}: no plugin has added the action '$name'.")
                else action.run(player, session.cutscene.name, value, whole)
            }
            "sound" -> {
                val s = section()
                val name = (value as? String) ?: s.getString("name") ?: return
                player.playSound(player.location, name, SoundCategory.MASTER, s.getDouble("volume", 1.0).toFloat(), s.getDouble("pitch", 1.0).toFloat())
            }
            "message" -> player.sendMessage(Colors.parse(plugin.guis.text(player, value.toString())))
            "title" -> {
                val s = section()
                val title: Component = Colors.parse(plugin.guis.text(player, if (value is String) value else s.getString("title") ?: ""))
                val sub: Component = Colors.parse(plugin.guis.text(player, s.getString("subtitle") ?: ""))
                player.showTitle(Title.title(title, sub, Title.Times.times(Duration.ofMillis(s.getInt("fade-in", 10) * 50L), Duration.ofMillis(s.getInt("stay", 40) * 50L), Duration.ofMillis(s.getInt("fade-out", 10) * 50L))))
            }
            "command" -> for (line in (value as? List<*>)?.map { it.toString() } ?: listOf(value.toString())) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line.removePrefix("/").replace("{player}", player.name).let { plugin.guis.text(player, it) })
            }
            "actor" -> section().let { changes ->
                for (who in changes.getKeys(false)) {
                    val change = changes.getConfigurationSection(who) ?: continue
                    val runtime = session.actors.firstOrNull { it.spec.name == who.lowercase() } ?: continue
                    // death: true (a model's "death" animation) or death: <animation name>, with speed: to play it faster; hurt: true.
                    change.get("death")?.takeIf { it != false }?.let { value ->
                        if (!runtime.body.die((value as? String)?.takeIf { it.isNotBlank() }, change.getDouble("speed", 1.0).toFloat().coerceIn(0.05f, 16f))) {
                            plugin.logger.warning("Cutscene ${session.cutscene.name}: ${runtime.spec.name} has no death animation${(value as? String)?.let { " '$it'" } ?: " (a model needs an animation called death, or name one: death: my_animation)"}.")
                        }
                    }
                    if (change.getBoolean("hurt", false)) runtime.body.hurt()
                    change.getString("pose")?.let { runtime.body.pose(it) }
                    change.getString("hand")?.let { runtime.body.hand(it) }
                    change.getString("animation")?.let { name ->
                        if (!runtime.body.animate(name, change.getString("mode") ?: "loop", change.getDouble("speed", 1.0).toFloat())) {
                            plugin.logger.warning("Cutscene ${session.cutscene.name}: ${runtime.spec.name} has no animation '$name'.")
                        }
                    }
                }
            }
            "stop" -> finish(player, skipped = false)
            else -> plugin.logger.warning("Cutscene ${session.cutscene.name}: '$key' is not an action (${CutsceneParser.ACTIONS.joinToString()}).")
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onJoin(event: PlayerJoinEvent) {
        val player = event.player
        val text = player.persistentDataContainer.get(savedKey, PersistentDataType.STRING) ?: return
        player.persistentDataContainer.remove(savedKey)
        // A cutscene that never ended (the server stopped in it): the player gets back what they had.
        val parts = text.split(' ')
        if (parts.size < 7) return
        runCatching {
            player.gameMode = GameMode.valueOf(parts[0])
            // "v2" marks this version's save. An older one has the invulnerable flag there, and had set invisible and invulnerable for the cutscene, so both are cleared.
            if (parts[1] != "v2") {
                player.isInvulnerable = false
                player.isInvisible = false
            } else if (parts[4].toBoolean()) {
                player.isInvisible = false
            }
            player.allowFlight = parts[2].toBoolean()
            player.walkSpeed = parts[5].toFloat()
            player.flySpeed = parts[6].toFloat()
            parts.getOrNull(7)?.toDoubleOrNull()?.let { jump -> player.getAttribute(Attribute.JUMP_STRENGTH)?.baseValue = jump }
        }
    }

    @EventHandler
    fun onWorldChange(event: org.bukkit.event.player.PlayerChangedWorldEvent) = stopPreview(event.player)

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        stopPreview(event.player)
        val session = sessions[event.player.uniqueId] ?: return
        // They are leaving: only what is saved with them needs undoing, there is nobody to send packets to.
        sessions.remove(event.player.uniqueId)
        session.actors.forEach { it.remove() }
        unlock(event.player, session.saved)
        if (session.cutscene.returnPlayer && session.cutscene.origin != null) event.player.teleport(session.saved.location)
        event.player.persistentDataContainer.remove(savedKey)
    }

    /** Sneaking skips the cutscene when it can be skipped; when it cannot, the camera is sent again in case the client left it. */
    @EventHandler
    fun onSneak(event: PlayerToggleSneakEvent) {
        val session = sessions[event.player.uniqueId] ?: return
        if (!event.isSneaking) return
        if (session.cutscene.skippable) finish(event.player, skipped = true)
        else PacketEvents.getAPI().playerManager.sendPacket(event.player, WrapperPlayServerCamera(session.cameraId))
    }

    private companion object {
        val PREVIEW_EFFECTS = setOf("shake", "impact", "sound", "message", "title")
        const val MAX_EDIT_BYTES = 200_000L
        const val TELEPORT_DURATION = 10
        const val GROUND_REACH = 3.0
        const val GROUND_DEPTH = 24.0
    }
}

internal object ScreenCameraIds {
    fun next(): Int = SpigotReflectionUtil.generateEntityId()
}

/** An actor in a running cutscene: its mannequin, and where it goes. */
class ActorRuntime(val body: ActorBody, val spec: ActorSpec) {
    fun remove() = body.remove()
}
