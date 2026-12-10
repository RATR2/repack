package io.github.ratr2.repack.cutscene

import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.MemoryConfiguration
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

enum class Ease {
    LINEAR, SMOOTH, IN, OUT, IN_OUT, STEP;

    fun apply(t: Double): Double = when (this) {
        LINEAR -> t
        SMOOTH -> t * t * (3 - 2 * t)
        IN -> t * t
        OUT -> 1 - (1 - t) * (1 - t)
        IN_OUT -> -(cos(PI * t) - 1) / 2
        STEP -> if (t >= 1.0) 1.0 else 0.0
    }
}

/** A camera key: where the camera is and which way it looks at tick [at]. Positions and angles are relative to the cutscene's origin unless the cutscene is absolute. */
class CameraKey(val at: Double, val x: Double, val y: Double, val z: Double, val yaw: Double, val pitch: Double, val ease: Ease)

/** Something that happens at a tick: each key of [config] is one action (`shake`, `impact`, `sound`, `title`, `message`, `command`...). */
class TimelineEvent(val at: Int, val config: ConfigurationSection)

/** Where a cutscene starts the player, when it moves them: a place in the world. */
class OriginSpec(val world: String?, val x: Double, val y: Double, val z: Double, val yaw: Double?)

class Cutscene(
    val name: String,
    val length: Int,
    val skippable: Boolean,
    val invulnerable: Boolean,
    /** True when positions are offsets from where the player is (or from [origin]), turned to the way they face; false for coordinates in the world. */
    val relative: Boolean,
    val origin: OriginSpec?,
    /** Whether the player is put back where they were once it ends. */
    val returnPlayer: Boolean,
    val spline: Boolean,
    val camera: List<CameraKey>,
    val events: List<TimelineEvent>,
    val actors: List<ActorSpec> = emptyList(),
    val bars: List<BarKey> = emptyList(),
    /** A mannequin with the viewer's own skin and gear stands where they stand, and their own body is hidden (the game draws the viewer's own body badly from a camera). */
    val bodyDouble: Boolean = true,
    /** The game versions it was made for; null plays for every version. */
    val versions: GameVersions? = null,
)

object CutsceneParser {

    const val MAX_LENGTH = 20 * 60 * 30

    /** What an event of the timeline can do. */
    val ACTIONS = listOf("shake", "impact", "sound", "message", "title", "command", "actor", "function", "trigger", "call", "stop")
    private const val MAX_COORD = 3.0e7

    class Result(val cutscene: Cutscene?, val problems: List<String>)

    fun parse(name: String, yaml: ConfigurationSection): Result {
        val problems = ArrayList<String>()
        fun bad(text: String) { problems += "$name: $text" }

        val keys = ArrayList<CameraKey>()
        for (raw in yaml.getMapList("camera")) {
            val section = sectionOf(raw)
            val at = section.getDouble("at", Double.NaN)
            val pos = numbers(section, "pos", 3)
            if (at.isNaN() || at < 0 || !at.isFinite()) { bad("a camera key needs at: (ticks, 0 or more)."); continue }
            if (pos == null) { bad("the camera key at $at needs pos: [x, y, z]."); continue }
            val rot = numbers(section, "rot", 2) ?: listOf(0.0, 0.0)
            if ((pos + rot).any { !it.isFinite() || Math.abs(it) > MAX_COORD }) { bad("the camera key at $at has a number that is too big."); continue }
            val ease = enumOf<Ease>(section.getString("ease") ?: "smooth") ?: Ease.SMOOTH.also { bad("ease is linear, smooth, in, out, in-out or step.") }
            keys += CameraKey(at, pos[0], pos[1], pos[2], rot[0], rot[1].coerceIn(-90.0, 90.0), ease)
        }
        keys.sortBy { it.at }
        if (keys.isEmpty()) { bad("it needs a camera: list with at least one key."); return Result(null, problems) }

        val events = yaml.getMapList("events").mapNotNull { raw ->
            val section = sectionOf(raw)
            val at = section.getInt("at", -1)
            val actions = section.getKeys(false) - "at"
            val unknown = actions.filter { it !in ACTIONS }
            if (at < 0) { bad("an event needs at: (a tick, 0 or more)."); null }
            else if (unknown.isNotEmpty()) { bad("the event at $at has an action '${unknown.first()}'; the actions are ${ACTIONS.joinToString()}."); null }
            else if (actions.isEmpty()) { bad("the event at $at does nothing: give it one of ${ACTIONS.joinToString()}."); null }
            else if (badActorChange(section)?.also { bad("the event at $at: $it") } != null) null
            else TimelineEvent(at, section)
        }.sortedBy { it.at }

        val last = maxOf(keys.last().at.toInt(), events.lastOrNull()?.at ?: 0)
        val length = if (yaml.contains("length")) yaml.getInt("length").coerceIn(1, MAX_LENGTH) else last.coerceAtLeast(1)
        val originSection = yaml.getConfigurationSection("origin")
        val origin = originSection?.let { OriginSpec(it.getString("world"), it.getDouble("x"), it.getDouble("y"), it.getDouble("z"), if (it.contains("yaw")) it.getDouble("yaw") else null) }
        val actors = ActorParser.parse(yaml, ::bad)
        val bars = BarParser.parse(yaml, ::bad)
        // A version range that cannot be read keeps the cutscene from loading: playing it for the wrong clients is what the line is there to stop.
        val versions = yaml.getString("versions")?.takeIf { it.isNotBlank() }?.let { text ->
            GameVersions.parse(text) ?: run { bad("versions is a game version (26.3), a range (26.1-26.3) or a version and newer (26.1+)."); return Result(null, problems) }
        }
        return Result(
            Cutscene(
                name, length, yaml.getBoolean("skippable", true), yaml.getBoolean("invulnerable", true),
                yaml.getBoolean("relative", true), origin, yaml.getBoolean("return", true), (yaml.getString("path") ?: "spline").equals("spline", true), keys, events, actors, bars, yaml.getBoolean("body-double", true), versions,
            ),
            problems,
        )
    }

    /** What an actor can be told to do by an event. */
    val ACTOR_CHANGES = listOf("pose", "hand", "animation", "mode", "speed", "death", "hurt")

    /** What is wrong with the `actor:` of an event, or null when it is fine (or there is none). */
    private fun badActorChange(event: ConfigurationSection): String? {
        val changes = event.getConfigurationSection("actor") ?: return if (event.contains("actor")) "actor needs the name of an actor and what it does." else null
        for (who in changes.getKeys(false)) {
            val one = changes.getConfigurationSection(who) ?: return "actor $who needs what it does (${ACTOR_CHANGES.joinToString()})."
            val unknown = one.getKeys(false) - ACTOR_CHANGES.toSet()
            if (unknown.isNotEmpty()) return "actor $who: '${unknown.first()}' is not something it can do (${ACTOR_CHANGES.joinToString()})."
        }
        return null
    }

    inline fun <reified T : Enum<T>> enumOf(text: String): T? = enumValues<T>().firstOrNull { it.name.equals(text.replace('-', '_'), true) }

    fun numbers(section: ConfigurationSection, key: String, count: Int): List<Double>? {
        val list = section.getList(key) ?: return null
        val numbers = list.mapNotNull { (it as? Number)?.toDouble() ?: it?.toString()?.toDoubleOrNull() }
        return numbers.takeIf { it.size == count && list.size == count }
    }

    fun sectionOf(raw: Map<*, *>): ConfigurationSection {
        val section = MemoryConfiguration()
        fun put(into: ConfigurationSection, map: Map<*, *>) {
            for ((k, v) in map) {
                val key = k.toString()
                if (v is Map<*, *>) put(into.createSection(key), v) else into.set(key, v)
            }
        }
        put(section, raw)
        return section
    }
}

/** The camera at a time, from its keys: eased between the two around it, along a spline through them when there are three or more. */
object CameraPath {

    class Pose(val x: Double, val y: Double, val z: Double, val yaw: Double, val pitch: Double)

    fun at(keys: List<CameraKey>, spline: Boolean, tick: Double): Pose {
        if (tick <= keys.first().at) return pose(keys.first())
        if (tick >= keys.last().at) return pose(keys.last())
        val i = keys.indexOfLast { it.at <= tick }.coerceAtMost(keys.size - 2)
        val a = keys[i]
        val b = keys[i + 1]
        val span = (b.at - a.at).coerceAtLeast(1e-6)
        val u = b.ease.apply(((tick - a.at) / span).coerceIn(0.0, 1.0))
        val before = keys[(i - 1).coerceAtLeast(0)]
        val after = keys[(i + 2).coerceAtMost(keys.size - 1)]
        fun along(p0: Double, p1: Double, p2: Double, p3: Double) =
            if (spline && keys.size > 2) catmull(p0, p1, p2, p3, u) else p1 + (p2 - p1) * u
        return Pose(
            along(before.x, a.x, b.x, after.x), along(before.y, a.y, b.y, after.y), along(before.z, a.z, b.z, after.z),
            a.yaw + shortest(a.yaw, b.yaw) * u, a.pitch + (b.pitch - a.pitch) * u,
        )
    }

    private fun pose(key: CameraKey) = Pose(key.x, key.y, key.z, key.yaw, key.pitch)

    /** The way from one angle to another that is under half a turn, so the camera does not spin the long way round. */
    fun shortest(from: Double, to: Double): Double {
        var d = (to - from) % 360.0
        if (d > 180) d -= 360
        if (d < -180) d += 360
        return d
    }

    private fun catmull(p0: Double, p1: Double, p2: Double, p3: Double, t: Double): Double =
        0.5 * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t.pow(2) + (-p0 + 3 * p1 - 3 * p2 + p3) * t.pow(3))

    /** A point turned the way the origin faces: local x is to its right, y up, z ahead. */
    fun toWorld(originYawDegrees: Double, x: Double, z: Double): Pair<Double, Double> {
        val yaw = Math.toRadians(originYawDegrees)
        val fx = -sin(yaw)
        val fz = cos(yaw)
        val rx = -cos(yaw)
        val rz = -sin(yaw)
        return (rx * x + fx * z) to (rz * x + fz * z)
    }
}
