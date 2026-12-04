package io.github.ratr2.repack.skript;

import ch.njol.skript.doc.Description;
import ch.njol.skript.doc.Examples;
import ch.njol.skript.doc.Name;
import ch.njol.skript.doc.Since;
import ch.njol.skript.lang.Literal;
import ch.njol.skript.lang.SkriptEvent;
import ch.njol.skript.lang.SkriptParser.ParseResult;
import io.github.ratr2.repack.cutscene.CutsceneTriggerEvent;
import org.bukkit.event.Event;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/** Fires when a cutscene reaches a {@code trigger: name} event. event-player and event-string (the name) are available. */
@Name("Cutscene Trigger")
@Description({"Fires when a cutscene reaches a `trigger: name` event. event-player and event-string (the name) are available."})
@Examples({"on cutscene trigger of \"door-opens\":", "    send \"The door opens.\" to event-player"})
@Since("1.0.1")
public class EvtCutsceneTrigger extends SkriptEvent {

    static final String[] PATTERNS = {"cutscene trigger [of %-strings%]"};

    private @Nullable Literal<String> names;

    @Override
    @SuppressWarnings("unchecked")
    public boolean init(Literal<?>[] args, int matchedPattern, ParseResult parseResult) {
        names = (Literal<String>) args[0];
        return true;
    }

    @Override
    public boolean check(Event event) {
        return event instanceof CutsceneTriggerEvent action && (names == null || Arrays.stream(names.getAll()).anyMatch(wanted -> wanted.equalsIgnoreCase(action.getName())));
    }

    @Override
    public String toString(@Nullable Event event, boolean debug) {
        return "cutscene trigger" + (names != null ? " of " + names.toString(event, debug) : "");
    }
}
