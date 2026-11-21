package io.github.ratr2.repack.skript;

import ch.njol.skript.Skript;
import ch.njol.skript.doc.Description;
import ch.njol.skript.doc.Examples;
import ch.njol.skript.doc.Name;
import ch.njol.skript.doc.Since;
import ch.njol.skript.lang.Effect;
import ch.njol.skript.lang.Expression;
import ch.njol.skript.lang.SkriptParser.ParseResult;
import ch.njol.util.Kleenean;
import io.github.ratr2.repack.RepackAPI;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.jetbrains.annotations.Nullable;

@Name("Play Cutscene")
@Description({"Plays a cutscene from the cutscenes folder for players, or ends the one they are watching. The camera is an invisible entity they look through, so no mod is needed.",
        "A cutscene that cannot start (no such cutscene, the player is already in one, their pack is still loading) is reported in the console."})
@Examples({"play cutscene \"intro\" for player", "stop cutscene for all players"})
@Since("1.0.0")
public class EffCutscene extends Effect {

    static final String[] PATTERNS = {
            "play [the] cutscene %string% for %players%",
            "(stop|end|skip) [the] cutscene for %players%",
    };

    private int pattern;
    private @Nullable Expression<String> name;
    private Expression<Player> players;

    @Override
    @SuppressWarnings("unchecked")
    public boolean init(Expression<?>[] exprs, int matchedPattern, Kleenean isDelayed, ParseResult parseResult) {
        pattern = matchedPattern;
        if (matchedPattern == 0) {
            name = (Expression<String>) exprs[0];
            players = (Expression<Player>) exprs[1];
        } else {
            players = (Expression<Player>) exprs[0];
        }
        return true;
    }

    @Override
    protected void execute(Event event) {
        if (pattern == 0) {
            String id = name.getSingle(event);
            if (id == null) return;
            for (Player player : players.getArray(event)) {
                String problem = RepackAPI.playCutscene(player, id);
                if (problem != null) Skript.warning("Cutscene " + id + ": " + problem);
            }
        } else {
            for (Player player : players.getArray(event)) RepackAPI.stopCutscene(player);
        }
    }

    @Override
    public String toString(@Nullable Event event, boolean debug) {
        return pattern == 0
                ? "play cutscene " + name.toString(event, debug) + " for " + players.toString(event, debug)
                : "stop cutscene for " + players.toString(event, debug);
    }
}
