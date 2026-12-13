package io.github.ratr2.repack

import io.github.ratr2.repack.pack.TextRules
import org.bukkit.Bukkit
import io.github.ratr2.repack.edit.BlockBuilder
import org.bukkit.Location
import org.bukkit.block.Block
import org.bukkit.inventory.ItemStack
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit

/**
 * Static entry points for other plugins, callable directly or via reflection. From another thread a call waits for the main thread:
 *
 * ```java
 * Class<?> api = Bukkit.getPluginManager().getPlugin("repack").getClass().getClassLoader()
 *     .loadClass("io.github.ratr2.repack.RepackAPI");
 * boolean placed = (boolean) api.getMethod("place", Location.class, String.class).invoke(null, location, "table");
 * ```
 */
object RepackAPI {

    @Volatile
    internal var plugin: Repack? = null

    /** Runs action on the main thread, waiting for it when called from another one, because the block data is not thread safe. */
    internal fun <T> onMain(fallback: T, action: (Repack) -> T): T {
        val api = plugin ?: return fallback
        if (Bukkit.isPrimaryThread()) return action(api)
        val future = api.server.scheduler.callSyncMethod(api, Callable { action(api) })
        return try {
            future.get(10, TimeUnit.SECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            // The main thread did not get to it in time: it is called off, so it does not run later when the caller has long given up.
            future.cancel(false)
            api.logger.warning("A call to the Repack API from another thread waited 10 seconds for the main thread and was dropped.")
            fallback
        } catch (e: java.util.concurrent.ExecutionException) {
            throw e.cause ?: e
        }
    }

    /** Runs the task on the main thread: now when called from it, else at the next tick. For work that touches inventories, which cannot be done from another thread. */
    @JvmStatic
    fun onMainThread(task: Runnable) {
        val api = plugin ?: return
        if (Bukkit.isPrimaryThread()) task.run() else api.server.scheduler.runTask(api, task)
    }

    @JvmStatic
    fun place(location: Location, id: String): Boolean = place(location, id, 0f)

    @JvmStatic
    fun place(location: Location, id: String, yaw: Float): Boolean = location.world != null && yaw.isFinite() && onMain(false) { it.blocks.place(location, id, yaw) }

    @JvmStatic
    fun remove(location: Location): Boolean = location.world != null && onMain(false) { it.blocks.remove(location.block) }

    @JvmStatic
    fun idAt(block: Block): String? = onMain(null) { it.blocks.idAt(block) }

    @JvmStatic
    fun isCustomBlock(block: Block, id: String?): Boolean {
        val found = idAt(block) ?: return false
        return id == null || found == id
    }

    @JvmStatic
    fun ripple(location: Location, rgb: Int, radius: Double, ticks: Int): Boolean = io.github.ratr2.repack.distortion.DistortionAPI.spawn(location, rgb, radius, ticks)

    @JvmStatic
    fun activeRipples(): Int = io.github.ratr2.repack.distortion.DistortionAPI.activeRipples()

    @JvmStatic
    fun maxRipples(): Int = io.github.ratr2.repack.distortion.DistortionAPI.maxRipples()

    @JvmStatic
    fun item(id: String, amount: Int): ItemStack? = onMain(null) { api -> api.stackFor(id, amount) }

    @JvmStatic
    fun register(id: String, model: String): String? = onMain("Repack is not running.") { it.registerBlock(id, model) }

    @JvmStatic
    fun unregister(id: String): Boolean = onMain(false) { it.unregisterBlock(id) }

    @JvmStatic
    fun reload(): List<String> = onMain(emptyList()) { it.reloadDefinitions() }

    @JvmStatic
    fun edit(id: String): BlockBuilder = onMain(BlockBuilder(null, "Repack is not running.")) { api ->
        val draft = api.gui.editor.open(id)
        BlockBuilder(draft, if (draft == null) "There is no block with the id '$id'." else null)
    }

    @JvmStatic
    fun create(id: String, model: String): BlockBuilder = onMain(BlockBuilder(null, "Repack is not running.")) { api ->
        api.gui.editor.create(id, model).fold(
            onSuccess = { BlockBuilder(it, null) },
            onFailure = { BlockBuilder(null, it.message ?: "Could not make the block.") },
        )
    }

    @JvmStatic
    fun ids(): Set<String> = onMain(emptySet()) { it.blocks.types.toSet() }

    @JvmStatic
    fun itemIds(): Set<String> = onMain(emptySet()) { it.customItems.ids.toSet() }

    @JvmStatic
    fun itemIdOf(stack: ItemStack?): String? = onMain(null) { it.customItems.idOf(stack) }

    @JvmStatic
    fun registerItem(id: String, base: String, model: String?): String? = onMain("Repack is not running.") { it.registerItem(id, base, model) }

    @JvmStatic
    fun unregisterItem(id: String): Boolean = onMain(false) { it.unregisterItem(id) }

    @JvmStatic
    fun editItem(id: String): io.github.ratr2.repack.edit.ItemBuilder = onMain(io.github.ratr2.repack.edit.ItemBuilder(null, "Repack is not running.")) { api ->
        val draft = api.itemEditor.open(id)
        io.github.ratr2.repack.edit.ItemBuilder(draft, if (draft == null) "There is no item '$id'." else null)
    }

    /** A new item. It fails (save says why) when the id is taken; use [createItem] with replace to overwrite an item that has the id. */
    @JvmStatic
    fun createItem(id: String): io.github.ratr2.repack.edit.ItemBuilder = createItem(id, false)

    /** With replace, an existing item of that id is replaced as a whole by the new one, not edited. */
    @JvmStatic
    fun createItem(id: String, replace: Boolean): io.github.ratr2.repack.edit.ItemBuilder = onMain(io.github.ratr2.repack.edit.ItemBuilder(null, "Repack is not running.")) { api ->
        api.itemEditor.create(id, replace).fold(
            onSuccess = { io.github.ratr2.repack.edit.ItemBuilder(it, null) },
            onFailure = { io.github.ratr2.repack.edit.ItemBuilder(null, it.message ?: "Could not make the item.") },
        )
    }

    @JvmStatic
    fun animations(id: String): List<String> = onMain(emptyList()) { api ->
        val model = api.blocks.definitionOf(id)?.model ?: return@onMain emptyList()
        api.modelClips[model].orEmpty()
    }

    @JvmStatic
    fun playAnimation(location: Location, animation: String?): Boolean = playAnimation(location, animation, null)

    /**
     * As above, repeating as mode says: `loop`, `once` (back to the built pose) or `hold` (stays in the last pose). Null or
     * anything else uses the animation's Blockbench setting.
     */
    @JvmStatic
    fun playAnimation(location: Location, animation: String?, mode: String?): Boolean = onMain(false) {
        it.display.play(location, animation?.lowercase(), mode?.let { m -> io.github.ratr2.repack.model.AnimationMode.entries.firstOrNull { e -> e.name.equals(m.trim(), ignoreCase = true) } })
    }

    @JvmStatic
    fun stopAnimation(location: Location): Boolean = playAnimation(location, null)

    @JvmStatic
    fun animationAt(location: Location): String? = onMain(null) { it.display.playing(location) }

    /**
     * Shakes the player's screen at strength 0 to 1 for ticks, fading out. False if the client can't show it (needs the pack
     * and 1.21.6 or newer; Fabulous! graphics before 26.3).
     */
    @JvmStatic
    fun shake(player: org.bukkit.entity.Player, strength: Double, ticks: Int): Boolean = io.github.ratr2.repack.distortion.DistortionAPI.shake(player, strength, ticks)

    @JvmStatic
    fun shake(player: org.bukkit.entity.Player, strength: Double, ticks: Int, rate: Double, balance: Double, roll: Double): Boolean =
        io.github.ratr2.repack.distortion.DistortionAPI.shake(player, strength, ticks, rate, balance, roll)

    @JvmStatic
    fun stopShake(player: org.bukkit.entity.Player) = io.github.ratr2.repack.distortion.DistortionAPI.stopShake(player)

    /**
     * Holds an impact frame on the player's screen for [ticks] (1 to 200), like the frame an anime holds on a hit: the whole picture is drawn as hard black and
     * white, smeared outward in jagged spikes from the focus point, with outlines where one shape stands in front of another, and the focus point draws a shape
     * over it. [type] is `radial` (a burst of wedges), `explosion`, `lightning`, `splotch` or, with a direction, `slash`, `lines`, `shatter` or `stretched` (see the
     * focus point class); [size] is in blocks (0.1 to 64). The focus point has to be in front
     * of the camera. False if the client can't show it (needs the pack and 1.21.6 or newer; Fabulous! graphics before 26.3) or the type is unknown. A new one
     * replaces the running one.
     */
    @JvmStatic
    fun impact(player: org.bukkit.entity.Player, ticks: Int, location: org.bukkit.Location, type: String, size: Double): Boolean =
        io.github.ratr2.repack.distortion.DistortionAPI.impact(player, ticks, location, type, size)

    /** As above, with [rgb] (like 0xFF2030 for red) as the light tone instead of white; the dark tone is always black. */
    @JvmStatic
    fun impact(player: org.bukkit.entity.Player, ticks: Int, rgb: Int, location: org.bukkit.Location, type: String, size: Double): Boolean =
        io.github.ratr2.repack.distortion.DistortionAPI.impact(player, ticks, rgb, location, type, size)

    /** An impact frame with several focus points (up to 15), each its own location, type and size. */
    @JvmStatic
    fun impact(player: org.bukkit.entity.Player, ticks: Int, rgb: Int, foci: List<io.github.ratr2.repack.distortion.DistortionAPI.ImpactFocus>): Boolean =
        io.github.ratr2.repack.distortion.DistortionAPI.impact(player, ticks, rgb, foci)

    /** Adds a focus point to the impact frame the player is in; false when there is none running. */
    @JvmStatic
    fun addImpactFocus(player: org.bukkit.entity.Player, location: org.bukkit.Location, type: String, size: Double): Boolean =
        io.github.ratr2.repack.distortion.DistortionAPI.addImpactFocus(player, location, type, size)

    /** As above, for a type with a direction: [screenAngle] is degrees on the screen, 0 to the right and 90 up. */
    @JvmStatic
    fun addImpactFocus(player: org.bukkit.entity.Player, location: org.bukkit.Location, type: String, size: Double, screenAngle: Double?): Boolean =
        io.github.ratr2.repack.distortion.DistortionAPI.addImpactFocus(player, location, type, size, screenAngle)

    /**
     * The impact frame scene by that name, a new empty one when there is none. Add focus points to it (`add`, `addRelative`), then show it to players in one go
     * with `play(player)`. Scenes are also read from `plugins/Repack/impacts/<name>.yml` (see the guide); a scene built here is not saved.
     */
    @JvmStatic
    fun impactScene(name: String): io.github.ratr2.repack.distortion.ImpactScene = io.github.ratr2.repack.distortion.ImpactScenes.getOrCreate(name)

    /** The names of all impact frame scenes, from files and built at run time. */
    @JvmStatic
    fun impactSceneIds(): List<String> = io.github.ratr2.repack.distortion.ImpactScenes.ids

    /** Shows a scene to a player with its own length and color; false when there is no such scene, it is empty, or the client cannot show it. */
    @JvmStatic
    fun playImpactScene(player: org.bukkit.entity.Player, name: String): Boolean = io.github.ratr2.repack.distortion.ImpactScenes.get(name)?.play(player) ?: false

    @JvmStatic
    fun playImpactScene(player: org.bukkit.entity.Player, name: String, ticks: Int, rgb: Int): Boolean = io.github.ratr2.repack.distortion.ImpactScenes.get(name)?.play(player, ticks, rgb) ?: false

    /** Empties a scene, or removes it when [remove] is true. False when there is no such scene. */
    @JvmStatic
    fun clearImpactScene(name: String, remove: Boolean): Boolean {
        val scene = io.github.ratr2.repack.distortion.ImpactScenes.get(name) ?: return false
        if (remove) io.github.ratr2.repack.distortion.ImpactScenes.remove(name) else scene.clear()
        return true
    }

    @JvmStatic
    fun stopImpact(player: org.bukkit.entity.Player) = io.github.ratr2.repack.distortion.DistortionAPI.stopImpact(player)

    /** Whether the player has loaded Repack's pack and their client can show screen shake and impact frames. */
    @JvmStatic
    fun canShowScreenEffects(player: org.bukkit.entity.Player): Boolean = io.github.ratr2.repack.distortion.DistortionAPI.canShowScreenEffects(player)

    /** Whether the player's client has loaded Repack's pack. */
    @JvmStatic
    fun hasPack(player: org.bukkit.entity.Player): Boolean = onMain(false) { it.sender.hasLoaded(player) }

    @JvmStatic
    fun skyboxIds(): List<String> = onMain(emptyList()) { api -> api.skyboxes?.definitions?.map { it.id }.orEmpty() }

    /**
     * Makes the player see skybox id whatever fits where they are, or none for "none"; null goes back to the one that fits.
     * False if there is no such skybox. Not saved.
     */
    @JvmStatic
    fun setSkybox(player: org.bukkit.entity.Player, id: String?): Boolean = onMain(false) { api -> api.skyboxes?.choose(player, id) ?: false }

    // Custom GUIs. Slot rules (cost, cooldown, permission) belong to the calling plugin: listen for GuiClickEvent and cancel it.

    @JvmStatic
    fun guiManager(): io.github.ratr2.repack.menu.GuiManager? = plugin?.takeIf { it.isEnabled }?.guis

    @JvmStatic
    fun guiIds(): List<String> = onMain(emptyList()) { it.guis.ids }

    @JvmStatic
    fun openGui(player: org.bukkit.entity.Player, id: String): String? = onMain("Repack is not running.") { it.guis.open(player, id) }

    @JvmStatic
    fun openGui(player: org.bukkit.entity.Player, gui: io.github.ratr2.repack.menu.LiveGui) = onMain(Unit) { it.guis.open(player, gui) }

    @JvmStatic
    fun closeGui(player: org.bukkit.entity.Player) = onMain(Unit) { it.guis.close(player) }

    @JvmStatic
    fun guiOf(player: org.bukkit.entity.Player): io.github.ratr2.repack.menu.LiveGui? = onMain(null) { player.openInventory.topInventory.holder as? io.github.ratr2.repack.menu.LiveGui }

    @JvmStatic
    fun createGui(rows: Int, title: String): io.github.ratr2.repack.menu.LiveGui? = onMain(null) { it.guis.create(io.github.ratr2.repack.menu.GuiKind.CHEST, rows, title) }

    /** A new GUI of another kind: "hopper", "dispenser" or "dropper". */
    @JvmStatic
    fun createGui(kind: String, title: String): io.github.ratr2.repack.menu.LiveGui? = onMain(null) { api ->
        io.github.ratr2.repack.menu.GuiKind.of(kind)?.takeIf { it.hasSlots }?.let { api.guis.create(it, 3, title) }
    }

    /** Holds a player's GUI handlers and slot actions, to switch screens without them firing. Always resume. */
    @JvmStatic
    fun pauseGui(player: org.bukkit.entity.Player) = onMain(Unit) { it.guis.pause(player) }

    @JvmStatic
    fun resumeGui(player: org.bukkit.entity.Player) = onMain(Unit) { it.guis.resume(player) }

    @JvmStatic
    fun skyboxOf(player: org.bukkit.entity.Player): String? = onMain(null) { api -> api.skyboxes?.skyboxOf(player)?.id }

    /**
     * Registers a shared text shader rule and returns its marker color, or null when the id is malformed or all markers are taken.
     * Text drawn in the marker (as a GUI text: boss bar title, action bar, scoreboard, chat) is moved by the pack's text shader to
     * [anchor] plus [offsetX]/[offsetY] GUI pixels and drawn in [color]. [source] is where vanilla draws that kind of text, which the
     * offset is measured from. Registering an id again replaces the rule and keeps its marker. Takes effect at the next build and push.
     * Ids should start with the plugin's name (`ethereal:mana`), and a plugin should call [unregisterTextRules] when it disables.
     */
    @JvmStatic
    @JvmOverloads
    fun registerTextRule(
        id: String, anchor: TextRules.Anchor, offsetX: Double, offsetY: Double,
        source: TextRules.Anchor = TextRules.Anchor.TOP_CENTER, sourceX: Double = 0.0, sourceY: Double = 0.0,
        scale: Double = 1.0, color: Int = 0xFFFFFF,
    ): net.kyori.adventure.text.format.TextColor? =
        TextRules.register(id, anchor, offsetX, offsetY, source, sourceX, sourceY, scale, color)?.let { net.kyori.adventure.text.format.TextColor.color(it.marker) }

    /** Removes a text rule. Text still drawn in its marker shows the marker color after the next build. */
    @JvmStatic
    fun unregisterTextRule(id: String): Boolean = TextRules.unregister(id)

    /** Removes every text rule whose id starts with [prefix], such as `ethereal:`. Returns how many. */
    @JvmStatic
    fun unregisterTextRules(prefix: String): Int = TextRules.unregisterAll(prefix)

    /** The marker color of a registered text rule, or null. */
    @JvmStatic
    fun textRuleMarker(id: String): net.kyori.adventure.text.format.TextColor? = TextRules.markerOf(id)?.let { net.kyori.adventure.text.format.TextColor.color(it) }

    /** The ids of all registered text rules. */
    @JvmStatic
    fun textRuleIds(): List<String> = TextRules.all().map { it.id }

    // ---- Animated pictures ----

    /**
     * Registers a sheet of [frames] (1 to 64 pictures of one size, up to 512 pixels) that plays at one frame per [ticksPerFrame] game ticks, and returns its [id]
     * (null when the id, the frames or a number is not acceptable, or all 64 sheets are used). Show it with [animatedPicture]. The client picks the frame from the
     * game clock in the pack's text shader, so what the server sends is the text once and nothing per frame. It takes effect at the next build and push of the pack
     * ([rebuildPack]); before that the text shows the font's missing glyph. Registering an id again replaces the sheet and keeps its glyphs.
     *
     * [height] is the height on screen in the game's pixels (0: the frame's own, the width keeps the proportions); [ascent] how far it stands above the text's baseline
     * (default: its height, so it sits on the baseline); [phase] moves the animation along the game clock, in ticks, 0 to 23999. The clock is the world's, so the
     * animation does not start at frame 0 for each viewer; a picture whose frames times ticks do not divide 24000 jumps once a day. Clients before 1.21.6 show the first
     * frame. Ids should start with the plugin's name (`ethereal:flame`); call [unregisterAnimatedPictures] with `ethereal:` when the plugin disables.
     *
     * [rule] is the id of a text rule ([registerTextRule]): the picture is then moved by that rule, from where the text puts it to the rule's anchor plus its offset (and
     * scaled by the rule's scale), so it can sit at a corner of the screen like text of the rule's marker color. The rule has to be registered when the pack is built.
     */
    @JvmStatic
    @JvmOverloads
    fun registerAnimatedPicture(id: String, frames: List<java.awt.image.BufferedImage>, ticksPerFrame: Int, height: Int = 0, ascent: Int = Int.MIN_VALUE, phase: Int = 0, rule: String? = null): String? =
        io.github.ratr2.repack.pack.Pictures.register(id, frames, ticksPerFrame, height, ascent, phase, rule)?.id

    /**
     * The text that draws a registered picture: for a GUI title (`LiveGui.title(component)`, or after [pictureShift] to place it), a text display's text or a chat
     * line. Its font is `repack:pictures`. Null when there is no such picture. Do not set a color on it: the shader draws the picture as it is.
     */
    @JvmStatic
    fun animatedPicture(id: String): net.kyori.adventure.text.Component? = animatedPicture(id, 0)

    /** The text of a picture for a HUD bar in [slot] (0 to 3): the picture is moved by its rule, shifted up for the slot the way HUD text is ([registerHudRule]). */
    @JvmStatic
    fun animatedPicture(id: String, slot: Int): net.kyori.adventure.text.Component? = io.github.ratr2.repack.pack.Pictures.get(id)?.let { io.github.ratr2.repack.pack.Pictures.component(it, slot) }

    /** The size on screen of a registered picture in the game's pixels (width, height), or null. */
    @JvmStatic
    fun animatedPictureSize(id: String): IntArray? = io.github.ratr2.repack.pack.Pictures.get(id)?.let { intArrayOf(it.width, it.height) }

    /** Text that moves the cursor sideways by [pixels] (negative: left) in the pictures' font, to put a picture where it belongs in a title. */
    @JvmStatic
    fun pictureShift(pixels: Int): net.kyori.adventure.text.Component = io.github.ratr2.repack.pack.Pictures.shift(pixels)

    /** Removes a picture. Text that still has it shows nothing after the next build. */
    @JvmStatic
    fun unregisterAnimatedPicture(id: String): Boolean = io.github.ratr2.repack.pack.Pictures.unregister(id)

    /** Removes every picture whose id starts with [prefix], such as `ethereal:`. Returns how many. */
    @JvmStatic
    fun unregisterAnimatedPictures(prefix: String): Int = io.github.ratr2.repack.pack.Pictures.unregisterAll(prefix)

    @JvmStatic
    fun animatedPictureIds(): List<String> = io.github.ratr2.repack.pack.Pictures.all().map { it.id }

    /** Builds the pack and sends it to everyone, as `/repack reload` does, so changed pictures and text rules reach players. */
    @JvmStatic
    fun rebuildPack() { onMain(Unit) { it.rebuildAndPush { } } }

    // ---- Client mod ----

    /** The version of the optional Repack client mod a player has, or null without it. Its keys fire [io.github.ratr2.repack.mod.RepackKeybindEvent]. */
    @JvmStatic
    fun helperModVersion(player: org.bukkit.entity.Player): String? = onMain(null as String?) { it.helperMod.versionOf(player) }

    // ---- Sidebar and tab list ----

    /**
     * Shows [lines] (at most 15) under [title] as the sidebar of one player, under the [id] of the caller (start it with the plugin's name, `myplugin:stats`: it is
     * cleared when that plugin disables). The newest content set wins over older plugins' and over `hud.sidebar` in config.yml, which need not be enabled. Components, so fonts and
     * glyphs work. Safe from any thread. Returns false when the sidebar is off (another plugin or `hud` found using the scoreboard, see [sidebarAvailable]) or the player is offline.
     */
    @JvmStatic
    fun setSidebar(player: org.bukkit.entity.Player, id: String, title: net.kyori.adventure.text.Component, lines: List<net.kyori.adventure.text.Component>): Boolean =
        plugin?.hudOrNull?.setSidebar(ownerOf(id), player, id, title, lines) ?: false

    /** [setSidebar] owned by [owner], so it is cleared when that plugin disables whatever the id is. */
    @JvmStatic
    fun setSidebar(owner: org.bukkit.plugin.Plugin, player: org.bukkit.entity.Player, id: String, title: net.kyori.adventure.text.Component, lines: List<net.kyori.adventure.text.Component>): Boolean =
        plugin?.hudOrNull?.setSidebar(owner.name.lowercase(), player, id, title, lines) ?: false

    @JvmStatic
    fun clearSidebar(player: org.bukkit.entity.Player, id: String) {
        plugin?.hudOrNull?.clearSidebar(player, id)
    }

    /** The tab list header and footer of one player, with the same rules as [setSidebar]. */
    @JvmStatic
    fun setTabHeaderFooter(player: org.bukkit.entity.Player, id: String, header: net.kyori.adventure.text.Component, footer: net.kyori.adventure.text.Component): Boolean =
        plugin?.hudOrNull?.setTabHeaderFooter(ownerOf(id), player, id, header, footer) ?: false

    @JvmStatic
    fun setTabHeaderFooter(owner: org.bukkit.plugin.Plugin, player: org.bukkit.entity.Player, id: String, header: net.kyori.adventure.text.Component, footer: net.kyori.adventure.text.Component): Boolean =
        plugin?.hudOrNull?.setTabHeaderFooter(owner.name.lowercase(), player, id, header, footer) ?: false

    @JvmStatic
    fun clearTabHeaderFooter(player: org.bukkit.entity.Player, id: String) {
        plugin?.hudOrNull?.clearTabHeaderFooter(player, id)
    }

    /** How [player] appears in everyone's tab list, with the same rules as [setSidebar]. */
    @JvmStatic
    fun setTabName(player: org.bukkit.entity.Player, id: String, name: net.kyori.adventure.text.Component): Boolean =
        plugin?.hudOrNull?.setTabName(ownerOf(id), player, id, name) ?: false

    @JvmStatic
    fun setTabName(owner: org.bukkit.plugin.Plugin, player: org.bukkit.entity.Player, id: String, name: net.kyori.adventure.text.Component): Boolean =
        plugin?.hudOrNull?.setTabName(owner.name.lowercase(), player, id, name) ?: false

    @JvmStatic
    fun clearTabName(player: org.bukkit.entity.Player, id: String) {
        plugin?.hudOrNull?.clearTabName(player, id)
    }

    /** Whether Repack can show a sidebar: false when another plugin uses the scoreboard (and `hud.ignore-conflicts` is off). */
    @JvmStatic
    fun sidebarAvailable(): Boolean = plugin?.hudOrNull?.sidebarAvailable() ?: false

    @JvmStatic
    fun tabListAvailable(): Boolean = plugin?.hudOrNull?.tabListAvailable() ?: false

    /** What switched the sidebar or tab list off, as a sentence, or null when it is available. */
    @JvmStatic
    fun sidebarUnavailableReason(): String? = plugin?.hudOrNull?.sidebarDisabledBy ?: if (plugin == null) "Repack is not running." else null

    @JvmStatic
    fun tabListUnavailableReason(): String? = plugin?.hudOrNull?.tablistDisabledBy ?: if (plugin == null) "Repack is not running." else null

    private fun ownerOf(id: String): String? = id.substringBefore(':', "").lowercase().ifEmpty { null }

    // ---- HUD bars ----

    /**
     * Registers a text rule for a HUD that is drawn in the title of a boss bar shown with [showHudBar]: one [registerTextRule] measured from where vanilla draws the title
     * of the first bar. It works in every slot the bar can be in: the slot travels in the color ([hudMarker] and `animatedPicture(id, slot)`), and the shader moves the
     * text up 19 pixels for each slot. It is one of the 64 rules all plugins share ([textRulesLeft]). Takes effect at the next build and push. Returns false when it is refused
     * (a bad id or number, or no markers left). [unregisterTextRules] with a prefix removes them.
     */
    @JvmStatic
    @JvmOverloads
    fun registerHudRule(id: String, anchor: TextRules.Anchor, offsetX: Double, offsetY: Double, scale: Double = 1.0, color: Int = 0xFFFFFF): Boolean =
        io.github.ratr2.repack.hud.HudRules.register(id, anchor, offsetX, offsetY, scale, color)

    /** How many more text rules can be registered, of the 64 that all plugins share. */
    @JvmStatic
    fun textRulesLeft(): Int = TextRules.left()

    /** The color to draw in for the HUD rule [id] when its bar is in [slot] (0 to 3): the rule's marker with the slot in green. Null when there is no such HUD rule. */
    @JvmStatic
    fun hudMarker(id: String, slot: Int): net.kyori.adventure.text.format.TextColor? = io.github.ratr2.repack.hud.HudRules.marker(id, slot)

    /**
     * Shows a bar that carries a HUD to [player], or changes its title when [id] is already shown to them. The bar is blank (the pack makes the yellow boss bar invisible)
     * and its title is yours to build: [title] is given the slot the bar is in, 0 to 3, which is how many bars the client has before it. Repack keeps the bar after the other
     * bars, so ordinary ones such as `/tpsbar` stay at the top, and asks [title] again when the slot changes (so it should answer the same for the same slot).
     * Use [hudMarker] and `animatedPicture(id, slot)` with the slot you are given. Needs `hud.bars.enabled` (the default); the bar is gone when the player leaves.
     */
    @JvmStatic
    fun showHudBar(player: org.bukkit.entity.Player, id: String, title: java.util.function.IntFunction<net.kyori.adventure.text.Component>) {
        onMain(Unit) { it.hudBars.show(player, id, title) }
    }

    @JvmStatic
    fun hideHudBar(player: org.bukkit.entity.Player, id: String) {
        onMain(Unit) { it.hudBars.hide(player, id) }
    }

    /** The slot a player's HUD bar is in now, or -1 when they have none by that id. */
    @JvmStatic
    fun hudBarSlot(player: org.bukkit.entity.Player, id: String): Int = onMain(-1) { it.hudBars.slot(player, id) }

    // ---- Glyphs and pack conflicts ----

    /**
     * Asks Repack for a character that shows [image] in text, and returns it (null when the id, the picture or the font is not acceptable, or no character is left).
     * Repack picks the character, never gives one twice, remembers it across restarts (`glyphs.yml`), and avoids what the other packs on the server draw, so a plugin
     * keeps no list of its own. The same id gets the same character again. Show it with [glyph]. It takes effect at the next build and push ([rebuildPack]).
     * [height] is the height on screen in the game's pixels (0: the picture's own) and [ascent] how far it stands above the baseline (default: its height).
     * [font] is `repack:glyphs` by default (which only Repack writes to), or `minecraft:default` when the picture has to show without a font set, as in chat.
     * Ids should start with the plugin's name (`ethereal:coin`).
     */
    @JvmStatic
    @JvmOverloads
    fun registerGlyph(id: String, image: java.awt.image.BufferedImage, height: Int = 0, ascent: Int = Int.MIN_VALUE, font: String = "repack:glyphs"): String? {
        val key = runCatching { net.kyori.adventure.key.Key.key(font) }.getOrNull() ?: return null
        return io.github.ratr2.repack.pack.Glyphs.register(id, image, height, ascent, key)?.char?.toString()
    }

    /** The text that shows a registered glyph, with its font set. Null when it is not registered. */
    @JvmStatic
    fun glyph(id: String): net.kyori.adventure.text.Component? = io.github.ratr2.repack.pack.Glyphs.get(id)?.let(io.github.ratr2.repack.pack.Glyphs::component)

    /** The character of a registered glyph, as a one character text, or null. Use [glyph] unless you build the text yourself. */
    @JvmStatic
    fun glyphCharacter(id: String): String? = io.github.ratr2.repack.pack.Glyphs.get(id)?.char?.toString()

    @JvmStatic
    fun unregisterGlyph(id: String): Boolean = io.github.ratr2.repack.pack.Glyphs.unregister(id)

    /** Removes every glyph whose id starts with [prefix], such as `ethereal:`, when the plugin disables. The characters stay reserved for the ids. */
    @JvmStatic
    fun unregisterGlyphs(prefix: String): Int = io.github.ratr2.repack.pack.Glyphs.unregisterAll(prefix)

    @JvmStatic
    fun glyphIds(): List<String> = io.github.ratr2.repack.pack.Glyphs.all().map { it.id }

    /**
     * What Repack's pack and the other packs it hosts do to each other: a file in two packs (one replaces the other, and a text shader in another pack stops Repack's
     * text markers, effects and pictures) and a character two packs draw in the same font. One sentence each; empty when there is nothing, and before the first build.
     */
    @JvmStatic
    fun packConflicts(): List<String> = onMain(emptyList()) { it.packConflicts() }

    // ---- Cutscenes ----

    /** The ids of the cutscenes in `cutscenes/`. */
    @JvmStatic
    fun cutsceneIds(): List<String> = onMain(emptyList()) { it.cutscenes.ids }

    /** Plays a cutscene for a player. Returns what is wrong (no such cutscene, already in one, pack still loading...), or null when it started. */
    @JvmStatic
    fun playCutscene(player: org.bukkit.entity.Player, name: String): String? = onMain("Repack is not running.") { it.cutscenes.play(player, name.lowercase()) }

    /** Ends a player's cutscene now. False when they were not in one. */
    @JvmStatic
    fun stopCutscene(player: org.bukkit.entity.Player): Boolean = onMain(false) { it.cutscenes.stop(player) }

    @JvmStatic
    fun isInCutscene(player: org.bukkit.entity.Player): Boolean = onMain(false) { it.cutscenes.isPlaying(player) }

    /** Adds an action for cutscene events: `call: name` in an event runs it. Register it when your plugin enables; names are not case sensitive. */
    @JvmStatic
    fun registerCutsceneAction(name: String, action: io.github.ratr2.repack.cutscene.CutsceneAction) { onMain(Unit) { it.cutscenes.register(name, action) } }

    @JvmStatic
    fun unregisterCutsceneAction(name: String) { onMain(Unit) { it.cutscenes.unregister(name) } }
}
