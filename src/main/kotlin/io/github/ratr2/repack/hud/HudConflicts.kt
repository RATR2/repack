package io.github.ratr2.repack.hud

/** Plugins known to draw the sidebar or the tab list themselves. Two of them on one thing fight over it, so Repack steps aside. */
object HudConflicts {

    val SIDEBAR = listOf("TAB", "AnimatedScoreboard", "FeatherBoard", "Scoreboard-revision", "ScoreboardStats", "SimpleScore")
    val TABLIST = listOf("TAB", "AnimatedTabList", "NametagEdit")

    /** The plugins from [installed] that use the sidebar, with the names they have been installed under. */
    fun sidebar(installed: Collection<String>): List<String> = match(SIDEBAR, installed)

    fun tablist(installed: Collection<String>): List<String> = match(TABLIST, installed)

    private fun match(known: List<String>, installed: Collection<String>): List<String> =
        installed.filter { name -> known.any { it.equals(name, ignoreCase = true) } }
}
