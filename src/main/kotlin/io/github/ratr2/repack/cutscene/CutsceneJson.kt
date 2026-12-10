package io.github.ratr2.repack.cutscene

import com.google.gson.GsonBuilder
import org.bukkit.configuration.ConfigurationSection

/** A cutscene file as JSON, so the editor can read it with what the game ships. */
object CutsceneJson {

    private val gson = GsonBuilder().disableHtmlEscaping().create()

    /** [json] read as one JSON object and written out again; anything else is refused. */
    fun canonical(json: String): String = gson.toJson(com.google.gson.JsonParser.parseString(json).asJsonObject)

    fun of(yaml: ConfigurationSection): String = gson.toJson(plain(yaml))

    private fun plain(value: Any?): Any? = when (value) {
        is ConfigurationSection -> value.getKeys(false).associateWith { plain(value.get(it)) }
        is Map<*, *> -> value.entries.associate { it.key.toString() to plain(it.value) }
        is List<*> -> value.map(::plain)
        else -> value
    }
}
