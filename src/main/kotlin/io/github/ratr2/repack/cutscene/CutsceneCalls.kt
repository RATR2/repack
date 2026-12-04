package io.github.ratr2.repack.cutscene

import org.bukkit.configuration.ConfigurationSection
import org.bukkit.entity.Player

/**
 * An action another plugin adds to the cutscene events, by name: `my-action: { ... }` in an event runs it. [value] is what the key holds in the file (a text,
 * a number, a list) and [config] the whole event, so an action can take more keys than its own.
 */
fun interface CutsceneAction {
    fun run(player: Player, cutscene: String, value: Any?, config: ConfigurationSection)
}

/** Calls Skript functions for the `function:` action. Kept in a class of its own, so Skript's classes are only loaded when the plugin is there. */
internal object SkriptCalls {

    /** Calls the global function [name] with the player where it takes one and [args] for the rest, in order. Returns what is wrong, or null. */
    fun call(name: String, player: Player, args: List<Any?>): String? {
        val function = ch.njol.skript.lang.function.Functions.getGlobalFunction(name) ?: return "there is no Skript function called $name (it must be global: no \"local\")."
        val parameters = function.parameters
        val rest = args.iterator()
        val values = Array<Array<Any?>>(parameters.size) { arrayOf() }
        for ((i, parameter) in parameters.withIndex()) {
            val wanted = parameter.type.c
            values[i] = when {
                wanted.isAssignableFrom(Player::class.java) -> arrayOf(player)
                rest.hasNext() -> arrayOf(coerce(rest.next(), wanted) ?: return "the argument for ${parameter.name} of $name is not a ${parameter.type.codeName}.")
                else -> arrayOf()
            }
        }
        @Suppress("UNCHECKED_CAST")
        function.execute(values as Array<Array<Any>>)
        return null
    }

    private fun coerce(value: Any?, wanted: Class<*>): Any? = when {
        value == null -> null
        wanted.isInstance(value) -> value
        wanted == java.lang.Long::class.java && value is Number -> value.toLong()
        wanted == java.lang.Double::class.java && value is Number -> value.toDouble()
        wanted == java.lang.Integer::class.java && value is Number -> value.toInt()
        wanted == Number::class.java && value is Number -> value
        wanted == String::class.java -> value.toString()
        wanted == java.lang.Boolean::class.java -> value.toString().toBooleanStrictOrNull()
        else -> null
    }
}
