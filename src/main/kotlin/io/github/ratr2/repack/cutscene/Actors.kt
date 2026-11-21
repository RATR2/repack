package io.github.ratr2.repack.cutscene

import org.bukkit.Material
import org.bukkit.configuration.ConfigurationSection

/**
 * Someone in a cutscene: a mannequin (a body with a skin, a pose, gear in its hands) that only the viewer sees. It stands at one place or follows a path of
 * keys like the camera's, relative to the cutscene's origin the same way.
 * [bodyDouble] is the mannequin made from `body-double: true`: it is the viewer's own skin and gear, where they stand.
 */
class ActorSpec(
    val name: String,
    /** "player" for the viewer's own skin, a player name for theirs, null for the mannequin's own. */
    val skin: String?,
    val label: String?,
    val pose: String?,
    /** The name of an item it holds. */
    val hand: String?,
    val keys: List<CameraKey>,
    val bodyDouble: Boolean = false,
    /** A BetterModel model that is the actor instead of a mannequin, the animation it starts with, how that repeats (loop, once, hold) and how fast. */
    val model: String? = null,
    val animation: String? = null,
    val mode: String = "loop",
    val speed: Float = 1f,
    /** [model] is a BetterModel player model (from its `players` folder) dressed in [skin], instead of an ordinary model. */
    val playerModel: Boolean = false,
    /** Stays on the ground: at every position the actor's height is the top of the highest solid block at or below its own height (up to 3 blocks above it). */
    val grounded: Boolean = false,
)

object ActorParser {

    val MODES = listOf("loop", "once", "hold")

    /** Whether a name is an item; Material needs a running server, so a test says its own. */
    var isItem: (String) -> Boolean = { Material.matchMaterial(it)?.isItem == true }

    /** Poses a mannequin can hold, by the name a cutscene file uses. */
    val POSES = mapOf(
        "standing" to "STANDING", "crouching" to "SNEAKING", "sneaking" to "SNEAKING", "sleeping" to "SLEEPING",
        "swimming" to "SWIMMING", "flying" to "FALL_FLYING",
    )

    fun parse(yaml: ConfigurationSection, bad: (String) -> Unit): List<ActorSpec> {
        val actors = ArrayList<ActorSpec>()
        if (yaml.getBoolean("body-double", true)) {
            // With double-model the double is a BetterModel player model (it can play animations such as roll) instead of a mannequin.
            val doubleModel = yaml.getString("double-model")?.trim()?.takeIf { it.isNotEmpty() }
            actors += ActorSpec(
                "double", yaml.getString("double-skin")?.trim()?.takeIf { it.isNotEmpty() } ?: "player", null, null, null, listOf(CameraKey(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, Ease.LINEAR)), bodyDouble = true,
                model = doubleModel, playerModel = doubleModel != null,
            )
        }
        val section = yaml.getConfigurationSection("actors") ?: return actors
        for (key in section.getKeys(false)) {
            val one = section.getConfigurationSection(key)
            if (one == null) { bad("actor $key needs settings (skin, pos, pose...)."); continue }
            val playerModelName = one.getString("player-model")?.trim()?.takeIf { it.isNotEmpty() }
            if (playerModelName != null && one.contains("model")) { bad("actor $key: use model or player-model, not both."); continue }
            val model = playerModelName ?: one.getString("model")?.trim()?.takeIf { it.isNotEmpty() }
            val mode = (one.getString("mode") ?: "loop").lowercase()
            if (mode !in MODES) { bad("actor $key: mode is ${MODES.joinToString()}."); continue }
            val speed = one.getDouble("speed", 1.0)
            if (!speed.isFinite() || speed <= 0.0 || speed > 16.0) { bad("actor $key: speed is more than 0 and at most 16."); continue }
            if (model != null && (one.contains("pose") || one.contains("hand") || (playerModelName == null && one.contains("skin")))) {
                bad("actor $key: skin, pose and hand are for a mannequin; a model has its own animations (animation:), and a player-model its skin.")
                continue
            }
            val pose = one.getString("pose")?.lowercase()
            if (pose != null && pose !in POSES) { bad("actor $key: pose is ${POSES.keys.joinToString()}."); continue }
            val hand = one.getString("hand")?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
                if (isItem(name)) name else { bad("actor $key: hand '$name' is not an item."); null }
            }
            val keys = ArrayList<CameraKey>()
            if (one.contains("path")) {
                for (raw in one.getMapList("path")) {
                    val k = CutsceneParser.sectionOf(raw)
                    val at = k.getDouble("at", Double.NaN)
                    val pos = CutsceneParser.numbers(k, "pos", 3)
                    if (at.isNaN() || at < 0 || !at.isFinite()) { bad("actor $key: a path key needs at: (ticks, 0 or more)."); continue }
                    if (pos == null) { bad("actor $key: the path key at $at needs pos: [x, y, z]."); continue }
                    val rot = CutsceneParser.numbers(k, "rot", 2) ?: listOf(0.0, 0.0)
                    val ease = CutsceneParser.enumOf<Ease>(k.getString("ease") ?: "smooth") ?: Ease.SMOOTH
                    keys += CameraKey(at, pos[0], pos[1], pos[2], rot[0], rot[1].coerceIn(-90.0, 90.0), ease)
                }
                keys.sortBy { it.at }
            } else {
                val pos = CutsceneParser.numbers(one, "pos", 3)
                if (pos == null) { bad("actor $key needs pos: [x, y, z] or a path:."); continue }
                val rot = CutsceneParser.numbers(one, "rot", 2) ?: listOf(0.0, 0.0)
                keys += CameraKey(0.0, pos[0], pos[1], pos[2], rot[0], rot[1].coerceIn(-90.0, 90.0), Ease.LINEAR)
            }
            if (keys.isEmpty()) { bad("actor $key has no usable position."); continue }
            actors += ActorSpec(
                key.lowercase(), one.getString("skin")?.trim()?.takeIf { it.isNotEmpty() }, one.getString("name"), pose, hand, keys,
                model = model, animation = one.getString("animation")?.trim()?.takeIf { it.isNotEmpty() }, mode = mode, speed = speed.toFloat(),
                playerModel = playerModelName != null, grounded = one.getBoolean("grounded", false),
            )
        }
        return actors
    }
}
