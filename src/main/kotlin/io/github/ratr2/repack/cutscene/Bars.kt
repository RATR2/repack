package io.github.ratr2.repack.cutscene

import org.bukkit.configuration.ConfigurationSection

/** Placeholder for cinematic bar keys; filled in with the bars runtime. */
class BarKey(val at: Double, val config: ConfigurationSection)

object BarParser {
    fun parse(yaml: ConfigurationSection, bad: (String) -> Unit): List<BarKey> =
        yaml.getMapList("bars").mapNotNull { raw ->
            val section = CutsceneParser.sectionOf(raw)
            if (!section.contains("at")) { bad("a bars key needs at:."); null } else BarKey(section.getDouble("at"), section)
        }
}
