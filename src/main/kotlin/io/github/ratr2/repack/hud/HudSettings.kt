package io.github.ratr2.repack.hud

import org.bukkit.configuration.ConfigurationSection

/** What `hud:` in config.yml says. Read again on every update, so a reload of the config is all a change needs. */
class HudSettings(
    val ignoreConflicts: Boolean,
    val tabEnabled: Boolean,
    val header: List<String>,
    val footer: List<String>,
    /** How each player is named in the tab list; empty leaves the names alone. */
    val listName: String,
    val tabUpdate: Int,
    val sideEnabled: Boolean,
    val title: String,
    val lines: List<String>,
    val sideUpdate: Int,
) {
    companion object {
        const val MAX_LINES = 15

        fun read(config: ConfigurationSection?): HudSettings {
            val hud = config?.getConfigurationSection("hud")
            val tab = hud?.getConfigurationSection("tablist")
            val side = hud?.getConfigurationSection("sidebar")
            return HudSettings(
                hud?.getBoolean("ignore-conflicts", false) ?: false,
                tab?.getBoolean("enabled", false) ?: false,
                lines(tab, "header"), lines(tab, "footer"),
                tab?.getString("name") ?: "",
                (tab?.getInt("update", 20) ?: 20).coerceIn(1, 1200),
                side?.getBoolean("enabled", false) ?: false,
                side?.getString("title") ?: "",
                lines(side, "lines").take(MAX_LINES),
                (side?.getInt("update", 20) ?: 20).coerceIn(1, 1200),
            )
        }

        private fun lines(section: ConfigurationSection?, key: String): List<String> {
            val value = section?.get(key) ?: return emptyList()
            return if (value is List<*>) value.map { it.toString() } else value.toString().split('\n')
        }
    }
}
