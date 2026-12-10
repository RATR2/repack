package io.github.ratr2.repack.skript;

import ch.njol.skript.Skript;
import ch.njol.skript.aliases.ItemType;
import io.github.ratr2.repack.Repack;
import io.github.ratr2.repack.block.CustomBlockEvent;
import io.github.ratr2.repack.block.CustomBlockInteractEvent;
import io.github.ratr2.repack.cutscene.CutsceneTriggerEvent;
import io.github.ratr2.repack.mod.RepackKeybindEvent;
import io.github.ratr2.repack.pack.RepackJoinEvent;
import io.github.ratr2.repack.menu.GuiActionEvent;
import io.github.ratr2.repack.menu.LiveGui;
import org.skriptlang.skript.addon.SkriptAddon;
import org.skriptlang.skript.bukkit.registration.BukkitSyntaxInfos;
import org.skriptlang.skript.registration.SyntaxInfo;
import org.skriptlang.skript.registration.SyntaxRegistry;

/** Registers every Repack syntax element with the registration API of Skript 2.14 and newer. */
final class ModernSyntax {

    private ModernSyntax() {
    }

    static void register(Repack plugin) {
        SkriptAddon addon = Skript.instance().registerAddon(Repack.class, "Repack");
        SyntaxRegistry registry = addon.syntaxRegistry();

        registry.register(SyntaxRegistry.CONDITION, SyntaxInfo.builder(CondIsCustomBlock.class)
                .supplier(CondIsCustomBlock::new).addPatterns(CondIsCustomBlock.PATTERNS).build());
        registry.register(SyntaxRegistry.CONDITION, SyntaxInfo.builder(CondPlayerEffects.class)
                .supplier(CondPlayerEffects::new).addPatterns(CondPlayerEffects.PATTERNS).build());

        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffSpawnRipple.class)
                .supplier(EffSpawnRipple::new).addPatterns(EffSpawnRipple.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffPlaceCustomBlock.class)
                .supplier(EffPlaceCustomBlock::new).addPatterns(EffPlaceCustomBlock.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffRemoveCustomBlock.class)
                .supplier(EffRemoveCustomBlock::new).addPatterns(EffRemoveCustomBlock.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffEditCustomBlock.class)
                .supplier(EffEditCustomBlock::new).addPatterns(EffEditCustomBlock.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffBlockAnimation.class)
                .supplier(EffBlockAnimation::new).addPatterns(EffBlockAnimation.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffShake.class)
                .supplier(EffShake::new).addPatterns(EffShake.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffImpactScene.class)
                .supplier(EffImpactScene::new).addPatterns(EffImpactScene.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffImpact.class)
                .supplier(EffImpact::new).addPatterns(EffImpact.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffEditCustomItem.class)
                .supplier(EffEditCustomItem::new).addPatterns(EffEditCustomItem.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffTextRule.class)
                .supplier(EffTextRule::new).addPatterns(EffTextRule.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffSkybox.class)
                .supplier(EffSkybox::new).addPatterns(EffSkybox.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffCutscene.class)
                .supplier(EffCutscene::new).addPatterns(EffCutscene.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffRegisterCustomBlock.class)
                .supplier(EffRegisterCustomBlock::new).addPatterns(EffRegisterCustomBlock.PATTERNS).build());

        registry.register(SyntaxRegistry.EXPRESSION, SyntaxInfo.Expression.builder(ExprCustomBlockId.class, String.class)
                .supplier(ExprCustomBlockId::new).addPatterns(ExprCustomBlockId.PATTERNS).build());
        registry.register(SyntaxRegistry.EXPRESSION, SyntaxInfo.Expression.builder(ExprCustomBlockIds.class, String.class)
                .supplier(ExprCustomBlockIds::new).addPatterns(ExprCustomBlockIds.PATTERNS).build());
        registry.register(SyntaxRegistry.EXPRESSION, SyntaxInfo.Expression.builder(ExprRepackIds.class, String.class)
                .supplier(ExprRepackIds::new).addPatterns(ExprRepackIds.PATTERNS).build());
        registry.register(SyntaxRegistry.EXPRESSION, SyntaxInfo.Expression.builder(ExprRipples.class, Long.class)
                .supplier(ExprRipples::new).addPatterns(ExprRipples.PATTERNS).build());
        registry.register(SyntaxRegistry.EXPRESSION, SyntaxInfo.Expression.builder(ExprTextRuleMarker.class, String.class)
                .supplier(ExprTextRuleMarker::new).addPatterns(ExprTextRuleMarker.PATTERNS).build());
        registry.register(SyntaxRegistry.EXPRESSION, SyntaxInfo.Expression.builder(ExprCustomBlockItem.class, ItemType.class)
                .supplier(ExprCustomBlockItem::new).addPatterns(ExprCustomBlockItem.PATTERNS).build());

        registry.register(SyntaxRegistry.SECTION, SyntaxInfo.builder(SecCreateGui.class)
                .supplier(SecCreateGui::new).addPatterns(SecCreateGui.PATTERNS).build());
        registry.register(SyntaxRegistry.SECTION, SyntaxInfo.builder(SecMakeSlot.class)
                .supplier(SecMakeSlot::new).addPatterns(SecMakeSlot.PATTERNS).build());
        registry.register(SyntaxRegistry.SECTION, SyntaxInfo.builder(SecGuiRun.class)
                .supplier(SecGuiRun::new).addPatterns(SecGuiRun.PATTERNS).build());
        registry.register(SyntaxRegistry.EFFECT, SyntaxInfo.builder(EffGui.class)
                .supplier(EffGui::new).addPatterns(EffGui.PATTERNS).build());
        registry.register(SyntaxRegistry.EXPRESSION, SyntaxInfo.Expression.builder(ExprGui.class, LiveGui.class)
                .supplier(ExprGui::new).addPatterns(ExprGui.PATTERNS).build());
        registry.register(SyntaxRegistry.EXPRESSION, SyntaxInfo.Expression.builder(ExprGuiIds.class, String.class)
                .supplier(ExprGuiIds::new).addPatterns(ExprGuiIds.PATTERNS).build());
        registry.register(SyntaxRegistry.EXPRESSION, SyntaxInfo.Expression.builder(ExprGuiLayout.class, String.class)
                .supplier(ExprGuiLayout::new).addPatterns(ExprGuiLayout.PATTERNS).build());
        registry.register(SyntaxRegistry.EXPRESSION, SyntaxInfo.Expression.builder(ExprGuiEvent.class, Object.class)
                .supplier(ExprGuiEvent::new).addPatterns(ExprGuiEvent.PATTERNS).build());
        registry.register(BukkitSyntaxInfos.Event.KEY, BukkitSyntaxInfos.Event.builder(EvtGuiAction.class, "Custom GUI Action")
                .supplier(EvtGuiAction::new)
                .addEvent(GuiActionEvent.class)
                .addDescription("Fires when an `event: name` action of a GUI file runs.")
                .addExample("on custom gui action of \"buy\":")
                .addPatterns(EvtGuiAction.PATTERNS)
                .build());

        registry.register(BukkitSyntaxInfos.Event.KEY, BukkitSyntaxInfos.Event.builder(EvtCustomBlockInteract.class, "Custom Block Interact")
                .supplier(EvtCustomBlockInteract::new)
                .addEvent(CustomBlockInteractEvent.class)
                .addDescription("Fires when a player clicks a custom block.")
                .addExample("on custom block interact of \"table\":")
                .addPatterns(EvtCustomBlockInteract.PATTERNS)
                .build());
        registry.register(BukkitSyntaxInfos.Event.KEY, BukkitSyntaxInfos.Event.builder(EvtRepackJoin.class, "Repack Join")
                .supplier(EvtRepackJoin::new)
                .addEvent(RepackJoinEvent.class)
                .addDescription("Fires once a joining player's client has loaded the resource pack (or refused it, failed, timed out, or was never sent one). The normal join event fires before the pack, so use this for GUIs, screen effects and custom blocks. The repack join reason is loaded, failed, timeout or not sent.")
                .addExample("on repack join:")
                .addPatterns(EvtRepackJoin.PATTERNS)
                .build());
        registry.register(BukkitSyntaxInfos.Event.KEY, BukkitSyntaxInfos.Event.builder(EvtCutsceneTrigger.class, "Cutscene Trigger")
                .supplier(EvtCutsceneTrigger::new)
                .addEvent(CutsceneTriggerEvent.class)
                .addDescription("Fires when a cutscene reaches a `trigger: name` event.")
                .addExample("on cutscene trigger of \"door-opens\":")
                .addPatterns(EvtCutsceneTrigger.PATTERNS)
                .build());
        registry.register(BukkitSyntaxInfos.Event.KEY, BukkitSyntaxInfos.Event.builder(EvtRepackKey.class, "Repack Key")
                .supplier(EvtRepackKey::new)
                .addEvent(RepackKeybindEvent.class)
                .addDescription("Fires when a player with the Repack client mod presses or releases one of its keys.")
                .addExample("on repack key press of \"1\":")
                .addPatterns(EvtRepackKey.PATTERNS)
                .build());
        registry.register(SyntaxRegistry.EXPRESSION, SyntaxInfo.Expression.builder(ExprRepackJoinReason.class, String.class)
                .supplier(ExprRepackJoinReason::new).addPatterns(ExprRepackJoinReason.PATTERNS).build());
        registry.register(BukkitSyntaxInfos.Event.KEY, BukkitSyntaxInfos.Event.builder(EvtCustomBlockAction.class, "Custom Block Action")
                .supplier(EvtCustomBlockAction::new)
                .addEvent(CustomBlockEvent.class)
                .addDescription("Fires for everything that happens to a custom block's proxy block: break, explode, piston, burn and more.")
                .addExample("on custom block explode of \"table\":")
                .addPatterns(EvtCustomBlockAction.PATTERNS)
                .build());
    }
}
