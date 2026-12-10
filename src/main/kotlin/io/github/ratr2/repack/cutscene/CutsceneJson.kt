package io.github.ratr2.repack.cutscene

import com.google.gson.GsonBuilder
import org.bukkit.configuration.ConfigurationSection

/** A cutscene file as JSON, so the editor can read it with what the game ships. */
object CutsceneJson {

    private val gson = GsonBuilder().disableHtmlEscaping().create()

    fun of(yaml: ConfigurationSection): String = gson.toJson(plain(yaml))

    private fun plain(value: Any?): Any? = when (value) {
        is ConfigurationSection -> value.getKeys(false).associateWith { plain(value.get(it)) }
        is Map<*, *> -> value.entries.associate { it.key.toString() to plain(it.value) }
        is List<*> -> value.map(::plain)
        else -> value
    }
}
