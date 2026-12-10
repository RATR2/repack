package io.github.ratr2.repack.skript;

import ch.njol.skript.doc.Description;
import ch.njol.skript.doc.Examples;
import ch.njol.skript.doc.Name;
import ch.njol.skript.doc.Since;
import ch.njol.skript.lang.Literal;
import ch.njol.skript.lang.SkriptEvent;
import ch.njol.skript.lang.SkriptParser.ParseResult;
import io.github.ratr2.repack.mod.RepackKeybindEvent;
import org.bukkit.event.Event;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/** Fires when a player with the Repack client mod presses or releases one of its server keys. */
@Name("Repack Key")
@Description({"Fires when a player with the Repack client mod presses or releases one of its keys, \"1\" to \"4\". event-player and event-string (the key) are available."})
@Examples({"on repack key press of \"1\":", "    send \"Ability one\" to event-player"})
@Since("1.0.1")
public class EvtRepackKey extends SkriptEvent {

    static final String[] PATTERNS = {"repack key (press|1¦release) [of %-strings%]"};

    private @Nullable Literal<String> keys;
    private boolean down;

    @Override
    @SuppressWarnings("unchecked")
    public boolean init(Literal<?>[] args, int matchedPattern, ParseResult parseResult) {
        keys = (Literal<String>) args[0];
        down = parseResult.mark != 1;
        return true;
    }

    @Override
    public boolean check(Event event) {
        return event instanceof RepackKeybindEvent key && key.isDown() == down && (keys == null || Arrays.stream(keys.getAll()).anyMatch(wanted -> wanted.equals(key.getKey())));
    }

    @Override
    public String toString(@Nullable Event event, boolean debug) {
        return "repack key " + (down ? "press" : "release") + (keys != null ? " of " + keys.toString(event, debug) : "");
    }
}
