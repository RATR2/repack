package io.github.ratr2.repack.mod

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/**
 * The bytes between Repack and its optional client mod, on the plugin channel `repack:main`. The mod's `Protocol` class is the other half: the first byte
 * says what a message is, and texts are the game's own (a VarInt length, then UTF-8). Everything that comes in is a client's and is not trusted.
 */
object HelperProtocol {

    const val CHANNEL = "repack:main"
    const val VERSION = 1

    private const val HELLO = 0
    private const val KEY = 1
    private const val LIST = 2
    private const val OPEN = 3
    private const val SAVE = 4
    private const val PREVIEW = 5
    private const val PREVIEW_STOP = 6

    /** A bit of the features: this player may use the cutscene editor. */
    const val FEATURE_EDITOR = 1

    /** The most a client can send in one message is 32767 bytes, so this is the most a saved cutscene can be. */
    const val MAX_FILE = 30_000

    private val NAME = Regex("[a-z0-9][a-z0-9_-]{0,47}")
    private const val MAX_TEXT = 64

    /** The keys the mod has for servers. */
    val KEYS = setOf("1", "2", "3", "4")

    fun validName(name: String) = NAME.matches(name)

    sealed interface Message {
        data class Hello(val protocol: Int, val modVersion: String, val gameVersion: String) : Message
        data class Key(val id: String, val down: Boolean) : Message
        data object ListCutscenes : Message
        data class Open(val name: String) : Message
        data class Save(val name: String, val yaml: String) : Message
        data class Preview(val tick: Int, val playing: Boolean, val json: String?) : Message
        data object PreviewStop : Message
    }

    /** Null for anything that is not one whole, well formed message. */
    fun read(data: ByteArray): Message? = try {
        val input = DataInputStream(ByteArrayInputStream(data))
        val message = when (input.readUnsignedByte()) {
            HELLO -> Message.Hello(input.readUnsignedByte(), text(input), text(input))
            KEY -> Message.Key(text(input), input.readBoolean()).takeIf { it.id in KEYS }
            LIST -> Message.ListCutscenes
            OPEN -> Message.Open(text(input)).takeIf { NAME.matches(it.name) }
            SAVE -> Message.Save(text(input), text(input, MAX_FILE)).takeIf { NAME.matches(it.name) }
            PREVIEW -> Message.Preview(input.readInt(), input.readBoolean(), if (input.readBoolean()) text(input, MAX_FILE) else null)
            PREVIEW_STOP -> Message.PreviewStop
            else -> null
        }
        message?.takeIf { input.available() == 0 }
    } catch (e: IOException) {
        null
    }

    /** The answer to a hello. [features] are bits of what this server offers the mod. */
    fun hello(pluginVersion: String, features: Int): ByteArray {
        val bytes = ByteArrayOutputStream()
        val output = DataOutputStream(bytes)
        output.writeByte(HELLO)
        output.writeByte(VERSION)
        val version = pluginVersion.take(MAX_TEXT).toByteArray(Charsets.UTF_8)
        varInt(output, version.size)
        output.write(version)
        output.writeInt(features)
        return bytes.toByteArray()
    }

    /** The names of the cutscenes, and where the player is: a cutscene made in the editor belongs to a world. */
    fun cutscenes(world: String, x: Double, y: Double, z: Double, names: List<String>): ByteArray = message(LIST) { out ->
        text(out, world)
        out.writeDouble(x)
        out.writeDouble(y)
        out.writeDouble(z)
        varInt(out, names.size)
        names.forEach { text(out, it) }
    }

    /** A cutscene as JSON; empty [json] when there is none by that name. */
    fun file(name: String, json: String): ByteArray = message(OPEN) { out ->
        text(out, name)
        text(out, json)
    }

    /** What came of a save: with no [problems] it was saved and loaded. */
    fun saved(name: String, ok: Boolean, problems: List<String>): ByteArray = message(SAVE) { out ->
        text(out, name)
        out.writeBoolean(ok)
        varInt(out, problems.size.coerceAtMost(20))
        problems.take(20).forEach { text(out, it.take(300)) }
    }

    /** What of a preview could not be shown. */
    fun previewProblems(problems: List<String>): ByteArray = message(PREVIEW) { out ->
        varInt(out, problems.size.coerceAtMost(10))
        problems.take(10).forEach { text(out, it.take(300)) }
    }

    private fun message(type: Int, write: (DataOutputStream) -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).also { it.writeByte(type); write(it) }
        return bytes.toByteArray()
    }

    private fun text(output: DataOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        varInt(output, bytes.size)
        output.write(bytes)
    }

    private fun text(input: DataInputStream, max: Int = MAX_TEXT * 3): String {
        var length = 0
        var shift = 0
        while (true) {
            val byte = input.readUnsignedByte()
            length = length or ((byte and 0x7F) shl shift)
            if (byte and 0x80 == 0) break
            shift += 7
            if (shift > 21) throw IOException("length too long")
        }
        if (length > max || length > input.available()) throw IOException("text too long")
        return String(ByteArray(length).also(input::readFully), Charsets.UTF_8)
    }

    private fun varInt(output: DataOutputStream, value: Int) {
        var rest = value
        while (rest and 0x7F.inv() != 0) {
            output.writeByte(rest and 0x7F or 0x80)
            rest = rest ushr 7
        }
        output.writeByte(rest)
    }
}
