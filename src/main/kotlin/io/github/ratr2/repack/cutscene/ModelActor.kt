package io.github.ratr2.repack.cutscene

import kr.toxicity.model.api.BetterModel
import kr.toxicity.model.api.animation.AnimationIterator
import kr.toxicity.model.api.animation.AnimationModifier
import kr.toxicity.model.api.bukkit.platform.BukkitAdapter
import kr.toxicity.model.api.profile.ModelProfile
import kr.toxicity.model.api.profile.ModelProfileInfo
import kr.toxicity.model.api.profile.ModelProfileSkin
import org.bukkit.Bukkit
import kr.toxicity.model.api.tracker.DummyTracker
import org.bukkit.Location
import org.bukkit.entity.Player

/**
 * A BetterModel model as an actor: it is shown to the viewer alone and can be moved and animated like any other. Only this class (and nothing that is
 * loaded without it) uses BetterModel, so Repack runs without the plugin; [CutsceneActors] checks for it before it comes here.
 */
class ModelActor private constructor(private val tracker: DummyTracker) : ActorBody {

    override fun moveTo(location: Location) {
        tracker.location(BukkitAdapter.adapt(location))
    }

    override fun remove() {
        runCatching { tracker.close() }
    }

    override fun animate(name: String, mode: String, speed: Float): Boolean = tracker.animate(name, modifier(mode, speed))

    /** A model dies with its own death animation, played once and held on the last frame. */
    override fun die(animation: String?, speed: Float): Boolean = tracker.animate(animation ?: "death", modifier("hold", speed))

    companion object {

        /** Models that BetterModel knows by name, or null when there is none called that. */
        fun exists(name: String, playerModel: Boolean = false): Boolean = (if (playerModel) BetterModel.limb(name) else BetterModel.model(name)).isPresent

        /** A profile that is dressed when its skin has been found: at once when there is one to read, a moment later when it has to be asked for. */
        private fun wearing(plugin: io.github.ratr2.repack.Repack, viewer: Player, skin: String?): ModelProfile.Uncompleted {
            val name = if (skin == null || skin.equals("player", true)) viewer.name else skin
            // Never the viewer's own id: BetterModel ties a model with the id of a player who is here to that player, so it would turn with their mouse and take their pose.
            val id = java.util.UUID.nameUUIDFromBytes("repack-skin:${viewer.uniqueId}:${name.lowercase()}".toByteArray())
            val info = ModelProfileInfo(id, name)
            return object : ModelProfile.Uncompleted {
                override fun info() = info

                override fun complete(): java.util.concurrent.CompletableFuture<ModelProfile> = Skins.resolve(viewer, skin).thenApply { found ->
                    if (found == null) plugin.logger.warning("Cutscene model: no skin was found for $name${if (skin == null || skin.equals("player", true)) " (an offline-mode server has none: set double-skin to the name of an account)" else ""}.")
                    ModelProfile.of(info, found?.let(::skinOf) ?: ModelProfileSkin.EMPTY)
                }
            }
        }

        /** The skin and cape addresses in a profile's textures property. */
        private fun skinOf(profile: com.destroystokyo.paper.profile.PlayerProfile): ModelProfileSkin? {
            val raw = profile.properties.firstOrNull { it.name == "textures" }?.value ?: return null
            return runCatching {
                val textures = com.google.gson.JsonParser.parseString(String(java.util.Base64.getDecoder().decode(raw), Charsets.UTF_8)).asJsonObject.getAsJsonObject("textures")
                val skin = textures.getAsJsonObject("SKIN")
                val slim = skin?.getAsJsonObject("metadata")?.get("model")?.asString == "slim"
                ModelProfileSkin(skin?.get("url")?.asString?.let { java.net.URI(it) }, textures.getAsJsonObject("CAPE")?.get("url")?.asString?.let { java.net.URI(it) }, slim, raw)
            }.getOrNull()
        }

        fun spawn(plugin: io.github.ratr2.repack.Repack, viewer: Player, at: Location, spec: ActorSpec): ModelActor? {
            val name = spec.model ?: return null
            val tracker = if (spec.playerModel) {
                // A player model wears the skin of whoever the file names: the viewer, or someone who is online.
                val renderer = BetterModel.limb(name).orElse(null) ?: return null
                renderer.create(BukkitAdapter.adapt(at), wearing(plugin, viewer, spec.skin))
            } else {
                (BetterModel.model(name).orElse(null) ?: return null).create(BukkitAdapter.adapt(at))
            }
            tracker.spawn(BukkitAdapter.adapt(viewer))
            spec.animation?.let { tracker.animate(it, modifier(spec.mode, spec.speed)) }
            return ModelActor(tracker)
        }

        private fun modifier(mode: String, speed: Float): AnimationModifier = AnimationModifier.builder()
            .type(
                when (mode.lowercase()) {
                    "once" -> AnimationIterator.Type.PLAY_ONCE
                    "hold" -> AnimationIterator.Type.HOLD_ON_LAST
                    else -> AnimationIterator.Type.LOOP
                },
            )
            .speed(speed)
            .build()
    }
}
