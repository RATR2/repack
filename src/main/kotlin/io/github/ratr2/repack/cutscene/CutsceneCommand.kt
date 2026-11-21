package io.github.ratr2.repack.cutscene

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import io.github.ratr2.repack.Repack
import io.github.ratr2.repack.RepackCommand
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.command.brigadier.argument.ArgumentTypes
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.entity.Player

/**
 * ```
 * /repack cutscene play <name> [players]   plays it for those players (default: you)
 * /repack cutscene stop [players]          ends it for those players
 * /repack cutscene list                    the cutscenes that are loaded
 * /repack cutscene reload                  reads the files in cutscenes/ again
 * ```
 */
class CutsceneCommand(private val plugin: Repack) {

    fun tree(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("cutscene")
        .requires { it.sender.hasPermission(RepackCommand.ADMIN) }
        .then(
            Commands.literal("play").then(
                Commands.argument("name", StringArgumentType.word())
                    .suggests { _, b -> plugin.cutscenes.ids.filter { it.startsWith(b.remainingLowerCase) }.forEach(b::suggest); b.buildFuture() }
                    .executes { play(it, listOfNotNull(it.source.sender as? Player)) }
                    .then(Commands.argument("players", ArgumentTypes.players()).executes { play(it, targets(it)) })
            )
        )
        .then(
            Commands.literal("stop")
                .executes { stop(it, listOfNotNull(it.source.sender as? Player)) }
                .then(Commands.argument("players", ArgumentTypes.players()).executes { stop(it, targets(it)) })
        )
        .then(Commands.literal("list").executes(::list))
        .then(Commands.literal("reload").executes(::reload))

    private fun targets(context: CommandContext<CommandSourceStack>): List<Player> =
        context.getArgument("players", PlayerSelectorArgumentResolver::class.java).resolve(context.source).filterIsInstance<Player>()

    private fun say(context: CommandContext<CommandSourceStack>, text: String, color: NamedTextColor = NamedTextColor.GRAY) = context.source.sender.sendMessage(Component.text(text, color))

    private fun play(context: CommandContext<CommandSourceStack>, players: List<Player>): Int {
        if (players.isEmpty()) return say(context, "Name a player (the console has none).", NamedTextColor.RED).let { 0 }
        val name = StringArgumentType.getString(context, "name").lowercase()
        var started = 0
        for (player in players) {
            val problem = plugin.cutscenes.play(player, name)
            if (problem != null) say(context, problem, NamedTextColor.RED) else started++
        }
        if (started > 0) say(context, "Playing $name for $started player(s).", NamedTextColor.GREEN)
        return started
    }

    private fun stop(context: CommandContext<CommandSourceStack>, players: List<Player>): Int {
        val ended = players.count { plugin.cutscenes.stop(it) }
        say(context, "Ended $ended cutscene(s).", NamedTextColor.GREEN)
        return ended
    }

    private fun list(context: CommandContext<CommandSourceStack>): Int {
        if (plugin.cutscenes.ids.isEmpty()) say(context, "No cutscenes. Add a file to plugins/repack/cutscenes/ (see _example.yml) and run /repack cutscene reload.")
        for (name in plugin.cutscenes.ids) {
            val c = plugin.cutscenes.get(name) ?: continue
            say(context, "$name: ${c.length} ticks, ${c.camera.size} camera keys, ${c.events.size} events")
        }
        return Command.SINGLE_SUCCESS
    }

    private fun reload(context: CommandContext<CommandSourceStack>): Int {
        val problems = plugin.cutscenes.load()
        problems.forEach { say(context, it, NamedTextColor.YELLOW) }
        say(context, "Loaded ${plugin.cutscenes.ids.size} cutscene(s).", NamedTextColor.GREEN)
        return Command.SINGLE_SUCCESS
    }
}
