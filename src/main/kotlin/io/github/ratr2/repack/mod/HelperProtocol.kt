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
    private const val MAX_TEXT = 64

    /** The keys the mod has for servers. */
    val KEYS = setOf("1", "2", "3", "4")

    sealed interface Message {
        data class Hello(val protocol: Int, val modVersion: String, val gameVersion: String) : Message
        data class Key(val id: String, val down: Boolean) : Message
    }

    /** Null for anything that is not one whole, well formed message. */
    fun read(data: ByteArray): Message? = try {
        val input = DataInputStream(ByteArrayInputStream(data))
        val message = when (input.readUnsignedByte()) {
            HELLO -> Message.Hello(input.readUnsignedByte(), text(input), text(input))
            KEY -> Message.Key(text(input), input.readBoolean()).takeIf { it.id in KEYS }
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

    private fun text(input: DataInputStream): String {
        var length = 0
        var shift = 0
        while (true) {
            val byte = input.readUnsignedByte()
            length = length or ((byte and 0x7F) shl shift)
            if (byte and 0x80 == 0) break
            shift += 7
            if (shift > 14) throw IOException("length too long")
        }
        // A character is at most 3 bytes here.
        if (length > MAX_TEXT * 3) throw IOException("text too long")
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
