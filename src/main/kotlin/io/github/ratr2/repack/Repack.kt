package io.github.ratr2.repack

import io.github.ratr2.repack.block.BlockDefinition
import io.github.ratr2.repack.block.BlockDefinitions
import io.github.ratr2.repack.block.BlockEvents
import io.github.ratr2.repack.block.BlockItems
import io.github.ratr2.repack.block.BlockMenu
import io.github.ratr2.repack.block.GiveCommand
import io.github.ratr2.repack.block.PickBlock
import io.github.ratr2.repack.block.BlockTemplate
import io.github.ratr2.repack.block.Loot
import io.github.ratr2.repack.block.PlacedBlocks
import io.github.ratr2.repack.config.ConfigMigration
import io.github.ratr2.repack.config.ConfigMigrator
import io.github.ratr2.repack.config.ConfigVersions
import io.github.ratr2.repack.display.DisplayManager
import io.github.ratr2.repack.gui.Gui
import io.github.ratr2.repack.gui.GuiPack
import io.github.ratr2.repack.model.LibraryResult
import io.github.ratr2.repack.model.ModelCache
import io.github.ratr2.repack.model.ModelLibrary
import io.github.ratr2.repack.pack.LoadingHold
import io.github.ratr2.repack.pack.PackBuilder
import io.github.ratr2.repack.pack.EraAssets
import io.github.ratr2.repack.pack.PackExport
import io.github.ratr2.repack.pack.PackVariant
import io.github.ratr2.repack.pack.TextEffects
import io.github.ratr2.repack.pack.TextRules
import io.github.ratr2.repack.pack.PackEra
import io.github.ratr2.repack.pack.PackEntry
import io.github.ratr2.repack.pack.PackSender
import io.github.ratr2.repack.pack.SharedHost
import io.github.ratr2.repack.pack.PackStore
import io.github.ratr2.repack.protect.Protections
import io.github.ratr2.repack.skript.SkriptHook
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.RecipeChoice
import org.bukkit.inventory.ShapedRecipe
import org.bukkit.inventory.recipe.CraftingBookCategory
import org.bukkit.plugin.java.JavaPlugin
import java.io.File

class Repack : JavaPlugin() {

    lateinit var store: PackStore
        private set
    lateinit var sender: PackSender
        private set
    private lateinit var hold: LoadingHold
    lateinit var gui: Gui
        private set
    lateinit var blocks: PlacedBlocks
        private set
    lateinit var items: BlockItems
        private set
    lateinit var customItems: io.github.ratr2.repack.item.CustomItems
        private set

    /** The models that came with tile models in the last build, and the tile size: their blocks are shown merged (see DisplayManager). */
    @Volatile var merged: Map<String, Int> = emptyMap()

    @Volatile
    var rigs: Map<String, io.github.ratr2.repack.model.Rig> = emptyMap()
        private set

    val modelClips: Map<String, List<String>> get() = rigs.mapValues { (_, rig) -> rig.clips.map { it.key }.sorted() }.filterValues { it.isNotEmpty() }

    val itemEditor: io.github.ratr2.repack.edit.ItemEditor by lazy { io.github.ratr2.repack.edit.ItemEditor(this) }
    lateinit var host: SharedHost
        private set

    lateinit var extraPacks: io.github.ratr2.repack.pack.ExtraPacks
        private set

    lateinit var devMode: io.github.ratr2.repack.dev.DevMode

    lateinit var limbo: io.github.ratr2.repack.pack.LoginLimbo

    /** Whether Repack keeps this player from being hurt now: in login limbo, in the loading hold, or in a cutscene that is invulnerable (see DamageShield). */
    fun isShielded(player: org.bukkit.entity.Player): Boolean =
        (::limbo.isInitialized && limbo.isInLimbo(player)) || isLoadingHeld(player) || (::cutscenes.isInitialized && cutscenes.isShielded(player))

    /** Whether the loading hold (the freeze while a pack loads) has the player. */
    fun isLoadingHeld(player: org.bukkit.entity.Player): Boolean = ::hold.isInitialized && hold.isHeld(player)

    var sending: Boolean = true
        private set

    fun exportFolder(): File? {
        val path = config.getString("resource-pack.export").orEmpty().trim().ifEmpty { if (sending) return null else "export" }
        return File(path).let { if (it.isAbsolute) it else File(dataFolder, path) }
    }
    lateinit var menu: BlockMenu
        private set
    var ripples: io.github.ratr2.repack.distortion.RippleManager? = null
        private set

    var skyboxes: io.github.ratr2.repack.sky.SkyboxManager? = null
        private set

    lateinit var guis: io.github.ratr2.repack.menu.GuiManager
        private set

    lateinit var clientVersions: ClientVersions
        private set

    var shakes: io.github.ratr2.repack.distortion.ShakeManager? = null

    var impacts: io.github.ratr2.repack.distortion.ImpactManager? = null
        private set
    val players: PlayerSettings by lazy { PlayerSettings(this) }

    /** The chat notices to players, with their switches; see [Notices]. */
    val notices: Notices by lazy {
        Notices(object : NoticeSettings {
            override fun server(key: String, default: Boolean) = config.getBoolean(key, default)
            override fun player(player: java.util.UUID, key: String) = players.bool(player, key)
            override fun setPlayer(player: java.util.UUID, key: String, value: Boolean) = players.set(player, key, value)
        })
    }
    lateinit var display: DisplayManager
        private set

    lateinit var dimensions: io.github.ratr2.repack.dimension.Dimensions
        private set

    lateinit var hud: io.github.ratr2.repack.hud.Hud

    internal val hudOrNull: io.github.ratr2.repack.hud.Hud? get() = if (::hud.isInitialized) hud else null

    lateinit var hudBars: io.github.ratr2.repack.hud.HudBars

    lateinit var helperMod: io.github.ratr2.repack.mod.HelperMod

    lateinit var cutscenes: io.github.ratr2.repack.cutscene.CutsceneManager
        private set

    /** Lets bukkit.yml or another world plugin use a Repack dimension by name: `generator: repack:<name>`. */
    override fun getDefaultWorldGenerator(worldName: String, id: String?): org.bukkit.generator.ChunkGenerator? =
        if (::dimensions.isInitialized && id != null) dimensions.generatorFor(id.lowercase()) else null

    override fun onEnable() {
        saveDefaultConfig()
        migrateConfig()
        saveResource("blocks/_example.yml", true)
        saveResource("skyboxes/_example.yml", true)
        saveResource("guis/_example.yml", true)
        saveResource("impacts/_example.yml", true)
        saveResource("dimensions/_example.yml", true)
        saveResource("cutscenes/_example.yml", true)
        installDefaults()
        store = PackStore(dataFolder)
        sending = config.getBoolean("resource-pack.send", true)
        extraPacks = io.github.ratr2.repack.pack.ExtraPacks(
            dataFolder.parentFile,
            { config.getStringList("resource-pack.extra") },
            { config.getBoolean("resource-pack.send-bettermodel", true) && server.pluginManager.isPluginEnabled("BetterModel") },
            { logger.warning("resource-pack.extra: $it") },
        )
        io.github.ratr2.repack.pack.Glyphs.load(File(dataFolder, "glyphs.yml"))
        io.github.ratr2.repack.pack.Glyphs.occupied = { font -> extraPacks.all().flatMapTo(HashSet()) { it.contents.glyphs[font].orEmpty() } }
        host = SharedHost(this, "repack", 8086) { name -> store.file(name.removeSuffix(".zip"))?.readBytes() ?: extraPacks.bytes(name) }.also { if (sending) it.start() }
        val versions = ClientVersions(this)
        clientVersions = versions
        hold = LoadingHold(this)
        sender = PackSender(this, store, host, versions, hold, sending, extraPacks)
        if (versions.hasViaBackwards) logger.warning("ViaBackwards found: clients older than 1.21.4 will not be able to see Repack blocks.")
        server.pluginManager.registerEvents(sender, this)
        limbo = io.github.ratr2.repack.pack.LoginLimbo(this) { sender.willSend(it) }
        server.pluginManager.registerEvents(limbo, this)
        server.pluginManager.registerEvents(hold, this)
        server.pluginManager.registerEvents(io.github.ratr2.repack.pack.DamageShield(this), this)
        startRipples()
        startSkyboxes()
        serverVersionNotice()
        io.github.ratr2.repack.text.Colors.effects = TextEffects.rules(config.getConfigurationSection("text-effects")).first.associate { it.name to it.triggerHex }
        devMode = io.github.ratr2.repack.dev.DevMode(this)
        server.pluginManager.registerEvents(devMode, this)
        gui = Gui(this)
        server.pluginManager.registerEvents(gui, this)
        guis = io.github.ratr2.repack.menu.GuiManager(this)
        server.pluginManager.registerEvents(guis, this)
        guis.start()
        reloadGuis()
        reloadImpactScenes().forEach { logger.warning(it) }

        blocks = PlacedBlocks(this)
        items = BlockItems(this)
        customItems = io.github.ratr2.repack.item.CustomItems(this)
        display = DisplayManager(this, blocks)
        display.hidden = hold::isHeld
        blocks.listeners += display
        reloadDefinitions()
        server.pluginManager.registerEvents(blocks, this)
        server.pluginManager.registerEvents(display, this)
        menu = BlockMenu(this)
        server.pluginManager.registerEvents(menu, this)
        server.pluginManager.registerEvents(GiveCommand(this), this)
        server.pluginManager.registerEvents(PickBlock(this), this)
        BlockEvents(this, blocks, items, Loot(items), Protections.detect(this)).also {
            server.pluginManager.registerEvents(it, this)
            it.start()
        }
        blocks.start()
        RepackAPI.plugin = this
        cutscenes = io.github.ratr2.repack.cutscene.CutsceneManager(this)
        server.pluginManager.registerEvents(cutscenes, this)
        cutscenes.start()
        cutscenes.load().forEach { logger.warning(it) }
        hud = io.github.ratr2.repack.hud.Hud(this)
        hud.start()
        hudBars = io.github.ratr2.repack.hud.HudBars(this)
        hudBars.start()
        helperMod = io.github.ratr2.repack.mod.HelperMod(this)
        helperMod.start()
        dimensions = io.github.ratr2.repack.dimension.Dimensions(this)
        dimensions.start()
        server.scheduler.runTask(this, Runnable { dimensions.load().forEach { logger.warning(it) } })
        if (sending) {
            if (!store.hasPublished) logger.info("No pack published yet: run /repack build, then /repack push, to send players the pack.")
        } else {
            logger.info("Repack does not send the pack (resource-pack.send: false): it builds it into ${exportFolder()} for another plugin to add as an external zip.")
        }
        lastStamp = stamp()
        pendingBuild = config.getBoolean("workflow.build-on-change", true)
        server.scheduler.runTaskTimer(this, Runnable { watch() }, WATCH_TICKS, WATCH_TICKS)
        server.scheduler.runTaskTimer(this, Runnable { display.scan() }, 10L, 10L)
        server.scheduler.runTaskTimer(this, Runnable { display.animate() }, io.github.ratr2.repack.display.RigDisplays.STEP_TICKS.toLong(), io.github.ratr2.repack.display.RigDisplays.STEP_TICKS.toLong())
        if (server.pluginManager.isPluginEnabled("Skript")) {
            try {
                SkriptHook.register(this)
            } catch (e: Throwable) {
                logger.severe("Could not add Skript syntax, the rest of Repack still works: $e")
            }
        }

        val command = RepackCommand(this)
        lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
            event.registrar().register(command.node(), "Build and push the custom block resource pack")
            event.registrar().register(io.github.ratr2.repack.distortion.DistortionCommand(this).tree("distortion").build(), "Spawn and debug distortion ripples")
        }
    }

    override fun onDisable() {
        if (::cutscenes.isInitialized) runCatching { cutscenes.stopAll() }
        if (::hud.isInitialized) runCatching { hud.stop() }
        if (::hudBars.isInitialized) runCatching { hudBars.stop() }
        if (::helperMod.isInitialized) runCatching { helperMod.stop() }
        RepackAPI.plugin = null
        io.github.ratr2.repack.distortion.DistortionAPI.manager = null
        ripples?.clear()
        shakes?.clear()
        impacts?.clear()
        skyboxes?.close()
        if (::guis.isInitialized) guis.stop()
        recipeKeys.values.forEach { server.removeRecipe(it) }
        if (::hold.isInitialized) hold.endAll()
        if (::devMode.isInitialized) devMode.stop()
        if (::limbo.isInitialized) limbo.releaseAll()
        // Screens that are open when the plugin stops would stay on the players' screens with nothing behind them, and their button items could be taken.
        server.onlinePlayers.forEach { player ->
            val holder = player.openInventory.topInventory.holder
            if (holder is io.github.ratr2.repack.gui.Screen || holder is io.github.ratr2.repack.menu.LiveGui) runCatching { player.closeInventory() }
        }
        // The block models are packets only, so they would stay on the clients' screens after a reload, with a second copy shown on top by the next start.
        if (::display.isInitialized) server.onlinePlayers.forEach { runCatching { display.hideAllFor(it) } }
        if (::host.isInitialized) host.stop()
    }

    private fun startRipples() {
        if (!config.getBoolean("distortion.enabled", true)) return
        val manager = io.github.ratr2.repack.distortion.RippleManager(this, sender)
        val shakes = io.github.ratr2.repack.distortion.ShakeManager(this, sender)
        val impacts = io.github.ratr2.repack.distortion.ImpactManager(this, sender)
        sender.onLoaded = manager::onPackLoaded
        sender.onLost = { player, usedPostEffects ->
            manager.onPackLost(player, usedPostEffects)
            shakes.onPackLost(player)
            impacts.onPackLost(player)
        }
        server.pluginManager.registerEvents(manager, this)
        server.pluginManager.registerEvents(shakes, this)
        server.pluginManager.registerEvents(impacts, this)
        io.github.ratr2.repack.distortion.DistortionAPI.manager = manager
        io.github.ratr2.repack.distortion.DistortionAPI.shakes = shakes
        io.github.ratr2.repack.distortion.DistortionAPI.impacts = impacts
        ripples = manager
        this.shakes = shakes
        this.impacts = impacts
    }

    private fun startSkyboxes() {
        val manager = io.github.ratr2.repack.sky.SkyboxManager(this, sender)
        val loaded = sender.onLoaded
        val lost = sender.onLost
        sender.onLoaded = { player ->
            loaded(player)
            manager.onPackLoaded(player)
        }
        sender.onLost = { player, usedPostEffects ->
            lost(player, usedPostEffects)
            manager.onPackLost(player)
        }
        server.pluginManager.registerEvents(manager, this)
        skyboxes = manager
    }

    private fun serverVersionNotice() {
        if (!config.getBoolean("recommend-latest", true)) return
        val protocol = com.github.retrooper.packetevents.PacketEvents.getAPI().serverManager.version.protocolVersion
        if (protocol < PackEra.newest.minProtocol) logger.info("Repack recommends switching to 26.3+: older versions show the ripple effects only with Fabulous! graphics, and some features need it. (recommend-latest: false in config.yml hides this.)")
    }

    internal fun jar(): File = file

    fun displays(): DisplayManager? = if (::display.isInitialized) display else null

    val modelsFolder: File
        get() = File(dataFolder, "models").apply { mkdirs() }

    val blocksFolder: File
        get() = File(dataFolder, "blocks").apply { mkdirs() }

    val itemsFolder: File
        get() = File(dataFolder, "items").apply { mkdirs() }

    val skyboxesFolder: File
        get() = File(dataFolder, "skyboxes").apply { mkdirs() }

    val guisFolder: File
        get() = File(dataFolder, "guis").apply { mkdirs() }

    val impactsFolder: File
        get() = File(dataFolder, "impacts").apply { mkdirs() }

    /** Reads the impact frame scenes of `impacts/` again. Returns what is wrong with a file. */
    fun reloadImpactScenes(): List<String> = io.github.ratr2.repack.distortion.ImpactScenes.load(impactsFolder)

    /** Reads the GUI files again. A screen that is open keeps what it had; the next time it opens it uses the new files. */
    fun reloadGuis(): List<String> {
        val loaded = io.github.ratr2.repack.menu.GuiLoader.load(guisFolder)
        guis.load(loaded)
        return loaded.errors
    }

    internal val backupsFolder: File
        get() = File(dataFolder, "backups")

    private var lastStamp = emptyMap<String, String>()

    private fun stamp(): Map<String, String> {
        val stamps = HashMap<String, String>()
        for (folder in listOf(modelsFolder, blocksFolder, itemsFolder)) {
            for (file in folder.listFiles { f -> f.isFile && !f.name.startsWith("_") }.orEmpty()) {
                stamps["${folder.name}/${file.name}"] = "${file.length()}:${file.lastModified()}"
            }
        }
        return stamps
    }

    private fun affectedIds(before: Map<String, String>, after: Map<String, String>): Set<String> {
        val ids = HashSet<String>()
        for (key in (before.keys + after.keys).filter { before[it] != after[it] }) {
            val folder = key.substringBefore('/')
            val name = key.substringAfter('/').substringBeforeLast('.').lowercase()
            ids += name
            if (folder == modelsFolder.name) {
                ids += blocks.definitions.values.filter { it.model == name || it.item.model == name }.map { it.id }
            }
        }
        return ids
    }

    fun refreshIfChanged(): Boolean {
        val now = stamp()
        if (now == lastStamp) return false
        val ids = affectedIds(lastStamp, now)
        reloadDefinitions(ids)
        lastStamp = stamp()
        logger.info("Model or block files changed: reloaded ${ids.sorted().joinToString()} (${blocks.types.size} block type(s) in all).")
        return true
    }

    private var fileItems: Map<String, io.github.ratr2.repack.item.ItemDefinition> = emptyMap()

    private val registeredItems = LinkedHashMap<String, io.github.ratr2.repack.item.ItemDefinition>()
    private val unregisteredItems = HashSet<String>()

    /**
     * Reads the item files again. Items registered or unregistered at run time (Skript, the API) are dropped by a full reload, which is what undoes them, but kept
     * when only some files changed ([clearRuntime] false): a file watcher refresh or a saved block must not make them vanish.
     */
    fun reloadItems(clearRuntime: Boolean = true): List<String> {
        val loaded = io.github.ratr2.repack.item.ItemDefinitions.load(itemsFolder, ModelLibrary.ids(modelsFolder))
        loaded.errors.forEach { logger.severe(it) }
        fileItems = loaded.definitions
        if (clearRuntime) {
            registeredItems.clear()
            unregisteredItems.clear()
        }
        applyItems()
        return loaded.errors
    }

    private fun applyItems() {
        customItems.definitions = (fileItems + registeredItems).filterKeys { it !in unregisteredItems }
        if (::blocks.isInitialized) registerRecipes()
        if (server.pluginManager.isPluginEnabled(this)) server.onlinePlayers.forEach { it.updateCommands() }
    }

    private fun modelsInUse(): Set<String> = fileItems.values.mapNotNullTo(HashSet()) { it.model }

    fun registerItem(id: String, base: String, model: String?): String? {
        if (!ID.matches(id)) return "Item ids use only a-z, 0-9, _ and -."
        if (id in customItems.definitions) return "An item with the id '$id' already exists."
        val cleaned = model?.takeIf { it.isNotBlank() }?.let(ModelLibrary::cleanId)
        if (cleaned != null && cleaned !in ModelLibrary.ids(modelsFolder)) return "There is no model file '$cleaned.bbmodel'."
        val yaml = YamlConfiguration().apply { set("base", base); if (cleaned != null) set("model", cleaned) }
        registeredItems[id] = try {
            io.github.ratr2.repack.item.ItemDefinitions.parse(id, yaml)
        } catch (e: io.github.ratr2.repack.block.DefinitionException) {
            return e.message
        }
        unregisteredItems.remove(id)
        applyItems()
        return null
    }

    /** Drops the runtime copy of an item (registered from code, or hidden with unregister), so a file saved under the id is the item. */
    fun forgetRegisteredItem(id: String) {
        registeredItems.remove(id)
        unregisteredItems.remove(id)
    }

    fun unregisterItem(id: String): Boolean {
        if (id !in customItems.definitions) return false
        registeredItems.remove(id)
        if (id in fileItems) unregisteredItems += id
        applyItems()
        return true
    }

    fun stackFor(id: String, amount: Int = 1): ItemStack? {
        // A stack is 1 to 99 items: a script asking for a million would make one that cannot be saved, and a zero or negative one an empty stack.
        val count = amount.coerceIn(1, MAX_STACK)
        return blocks.definitionOf(id)?.let { items.create(it, count) } ?: customItems.definitionOf(id)?.let { customItems.create(it, count) }
    }

    fun giveIds(): List<String> = (blocks.types.sorted() + customItems.ids.sorted()).distinct()

    private var fileDefinitions: Map<String, BlockDefinition> = emptyMap()

    private val registered = LinkedHashMap<String, BlockDefinition>()

    private val unregistered = HashSet<String>()

    private fun createMissingBlockFiles() {
        if (!config.getBoolean("auto-blocks", false)) return
        val itemOnly = modelsInUse()
        for (id in ModelLibrary.ids(modelsFolder).sorted()) {
            val file = File(blocksFolder, "$id.yml")
            if (file.exists() || id in itemOnly) continue
            file.writeText(BlockTemplate.render(id))
            logger.info("Created blocks/$id.yml: edit it to change how the block behaves.")
        }
    }

    private fun migrateConfig() {
        val shippedConfig = getResource("config.yml")?.reader()?.use { it.readText() } ?: return
        val defaults = YamlConfiguration().apply { loadFromString(shippedConfig) }
        ConfigMigrator.gatherBackups(dataFolder, backupsFolder)
        ConfigMigrator.gatherBackups(blocksFolder, File(backupsFolder, "blocks"))
        ConfigMigrator.migrate(File(dataFolder, "config.yml"), ConfigVersions.of(shippedConfig), CONFIG_MIGRATIONS, defaults, backupsFolder)?.let(logger::info)
        reloadConfig()
    }

    private fun migrateBlockFiles() {
        val files = blocksFolder.listFiles { f -> f.isFile && f.extension == "yml" && !f.name.startsWith("_") }.orEmpty()
        for (file in files.sortedBy { it.name }) ConfigMigrator.migrate(file, BlockTemplate.version, backups = File(backupsFolder, "blocks"))?.let(logger::info)
    }

    fun reloadDefinitions(only: Set<String>? = null): List<String> {
        val itemErrors = reloadItems(clearRuntime = only == null)
        migrateBlockFiles()
        createMissingBlockFiles()
        val loaded = BlockDefinitions.load(blocksFolder, ModelLibrary.ids(modelsFolder), only, modelsInUse(), config.getBoolean("auto-blocks", false))
        loaded.errors.forEach { logger.severe(it) }
        if (only == null) {
            fileDefinitions = loaded.definitions
            registered.clear()
            unregistered.clear()
        } else {
            fileDefinitions = fileDefinitions.filterKeys { it !in only } + loaded.definitions
            registered.keys.removeAll(only)
            unregistered.removeAll(only)
        }
        applyDefinitions(only)
        return loaded.errors + itemErrors
    }

    /** Placed blocks keep working; types that are gone stay in the world but show nothing. */
    private fun applyDefinitions(only: Set<String>? = null) {
        val previous = blocks.definitions
        blocks.definitions = (fileDefinitions + registered).filterKeys { it !in unregistered }
        blocks.proxyChanged(previous, blocks.definitions).takeIf { it.isNotEmpty() }?.let {
            logger.info("The proxy block of ${it.sorted().joinToString()} changed: placed blocks of those types follow it.")
        }
        registerRecipes(only)
        if (::display.isInitialized && server.pluginManager.isPluginEnabled(this)) {
            display.refreshAll(only)
            server.onlinePlayers.forEach { it.updateCommands() }
        }
    }

    private val recipeKeys = HashMap<String, NamespacedKey>()

    private fun registerRecipes(only: Set<String>? = null) {
        val stale = recipeKeys.keys.filter { only == null || it in only }
        stale.forEach { server.removeRecipe(recipeKeys.remove(it)!!) }
        for (definition in blocks.definitions.values) {
            if (only != null && definition.id !in only) continue
            val options = definition.recipe ?: continue
            val key = NamespacedKey(this, "block_${definition.id}")
            try {
                val recipe = ShapedRecipe(key, items.create(definition, options.amount))
                recipe.shape(*options.shape.toTypedArray())
                val used = options.shape.joinToString("").toSet() - ' '
                for ((char, name) in options.ingredients) if (char in used && char !in options.exact) recipe.setIngredient(char, Material.matchMaterial(name)!!)
                for ((char, bytes) in options.exact) if (char in used) recipe.setIngredient(char, RecipeChoice.ExactChoice(ItemStack.deserializeBytes(bytes)))
                options.group?.let { recipe.group = it }
                options.category?.let { recipe.category = CraftingBookCategory.valueOf(it.uppercase()) }
                server.addRecipe(recipe)
            } catch (e: RuntimeException) {
                logger.severe("${definition.id}: the recipe could not be registered: ${e.message}")
                continue
            }
            recipeKeys[definition.id] = key
        }
        if (recipeKeys.isNotEmpty() || stale.isNotEmpty()) server.updateRecipes()
    }

    /** The first time Repack runs it adds the table that comes with it. Deleting those files afterwards keeps them deleted. */
    private fun installDefaults() {
        val marker = File(dataFolder, ".defaults-installed")
        if (marker.exists() || !config.getBoolean("install-defaults", true)) return
        for (name in listOf("models/table.bbmodel", "blocks/table.yml")) {
            if (!File(dataFolder, name).exists()) saveResource(name, false)
        }
        marker.writeText("The bundled table was installed. Delete this file to install it again.\n")
        logger.info("Installed the bundled table: models/table.bbmodel and blocks/table.yml.")
    }

    fun registerBlock(id: String, model: String): String? {
        if (!ID.matches(id)) return "Block ids use only a-z, 0-9, _ and -."
        if (model !in ModelLibrary.ids(modelsFolder)) return "There is no model file '$model.bbmodel'."
        if (id in blocks.definitions) return "A block with the id '$id' already exists."
        registered[id] = try {
            BlockDefinitions.parse(id, YamlConfiguration().apply { set("model", model) })
        } catch (e: io.github.ratr2.repack.block.DefinitionException) {
            return e.message ?: "The block could not be made."
        }
        unregistered.remove(id)
        applyDefinitions()
        return null
    }

    fun unregisterBlock(id: String): Boolean {
        if (id !in blocks.definitions) return false
        registered.remove(id)
        if (id in fileDefinitions) unregistered += id
        applyDefinitions()
        return true
    }

    private var building = false

    var exportedTo: String? = null
        private set

    @Volatile
    private var ownContents: io.github.ratr2.repack.pack.PackContents? = null

    private val reportedConflicts = HashSet<String>()

    /** What Repack's last built pack and the extra packs it hosts do to each other (files that replace each other, characters two packs draw). Empty before the first build. */
    fun packConflicts(): List<String> {
        val own = ownContents ?: return emptyList()
        val sources = listOf(io.github.ratr2.repack.pack.PackConflicts.Source("Repack", own)) + extraPacks.all().map { io.github.ratr2.repack.pack.PackConflicts.Source(it.name, it.contents) }
        return io.github.ratr2.repack.pack.PackConflicts.find(sources)
    }

    /** Warns about the conflicts nobody has been told about yet. */
    fun reportPackConflicts() {
        packConflicts().filter { reportedConflicts.add(it) }.forEach { logger.warning("Pack conflict: $it") }
    }

    fun rebuildAndPush(force: Boolean = false, done: (BuildReport) -> Unit) {
        rebuild(force) { report ->
            if (!sending) {
                done(report)
                return@rebuild
            }
            if (!report.rejected && report.entries.isNotEmpty()) {
                if (report.entries == store.published) {
                    report.unchanged = true
                } else {
                    store.publish()
                    report.sent = sender.send(server.onlinePlayers.toList())
                }
            }
            done(report)
        }
    }

    /** A file changed and the pack is rebuilt once no more changes come in, so saving a model several times builds it once. */
    private var pendingBuild = false

    /** Asks for a rebuild like a changed file does: soon, and once for several requests in a row. Nothing happens when workflow.build-on-change is off. */
    fun requestBuild() {
        if (config.getBoolean("workflow.build-on-change", true)) pendingBuild = true
    }

    private fun watch() {
        if (refreshIfChanged() && config.getBoolean("workflow.build-on-change", true)) {
            pendingBuild = true
            return
        }
        if (pendingBuild && !building && stamp() == lastStamp) {
            pendingBuild = false
            rebuild { report ->
                if (report.rejected) {
                    logger.warning("The pack was not rebuilt: ${report.errors.size} error(s), see above. The previous build is kept.")
                } else {
                    logger.info("Rebuilt the pack after a file change: ${report.entries.entries.joinToString { (v, e) -> "${v.id} ${e.sha1.take(8)}" }}. /repack push sends it to players who are online.")
                }
            }
        }
    }

    fun rebuild(force: Boolean = false, fresh: Boolean = false, done: (BuildReport) -> Unit) {
        if (building) {
            done(BuildReport(emptyMap(), emptyList(), emptyList(), listOf("A build is already running."), rejected = true))
            return
        }
        building = true
        val progress = BuildProgress(this)
        progress.start()
        val folder = modelsFolder
        val itemsNow = customItems.definitions.values.toList()
        val itemWarnings = ArrayList<String>()
        // The jar's own time is part of the version, so a new build of the plugin never reads what an older one converted.
        val cache = ModelCache(File(dataFolder, "cache/models"), "${description.version}-${file.lastModified()}")
        // The async build reads a copy of the config and the export folder, both taken here on the main thread: the config can change while the build runs.
        val snap = org.bukkit.configuration.file.YamlConfiguration().apply { loadFromString(config.saveToString()) }
        val exportTo = exportFolder()
        val mergeSize = snap.getInt("display.merge-size", 3)
        server.scheduler.runTaskAsynchronously(this, Runnable {
            var library: LibraryResult? = null
            var skies: io.github.ratr2.repack.sky.LoadedSkyboxes? = null
            var guiFiles: io.github.ratr2.repack.menu.LoadedGuis? = null
            val guiPictureErrors = ArrayList<String>()
            var zips: Map<PackEra, ByteArray>? = null
            var universal: ByteArray? = null
            var failure: String? = null
            try {
                library = ModelLibrary.build(folder, cache, fresh, mergeSize) { done, total ->
                    progress.update(PARSE_SHARE * done / maxOf(total, 1), "converting models $done/$total")
                }
                // A model that failed to convert is missing from the pack, so a pack built around it could replace a working one.
                if (library.errors.isEmpty() || force) {
                    val (rules, ruleErrors) = TextEffects.rules(snap.getConfigurationSection("text-effects"))
                    ruleErrors.forEach { logger.warning(it) }
                    val effects = TextEffects.snippet(rules)
                    val textRules = TextRules.snippet()
                    val pictures = io.github.ratr2.repack.pack.Pictures.all()
                    val shaders = snap.getBoolean("distortion.enabled", true) || effects != null || textRules != null || pictures.isNotEmpty()
                    val loadedGuis = io.github.ratr2.repack.menu.GuiLoader.load(guisFolder).also { guiFiles = it }
                    val gui = GuiPack.files() + io.github.ratr2.repack.menu.GuiBackgrounds.files(loadedGuis.definitions.values, guisFolder, guiPictureErrors) +
                        io.github.ratr2.repack.item.ItemAssets.files(itemsNow, itemsFolder, itemWarnings) +
                        io.github.ratr2.repack.hud.HudBars.sprites(snap.getBoolean("hud.bars.enabled", true))
                    val loadedSkies = io.github.ratr2.repack.sky.SkyboxDefinitions.load(skyboxesFolder).also { skies = it }
                    val skyAssets = io.github.ratr2.repack.sky.SkyboxShaders.assets(loadedSkies.definitions)
                    val eraShaders = PackEra.entries.associateWith { era ->
                        (if (shaders) EraAssets.files(file, era, effects, textRules, pictures) else emptyMap()) + io.github.ratr2.repack.pack.Pictures.files(pictures) + io.github.ratr2.repack.pack.Glyphs.files() + io.github.ratr2.repack.sky.SkyboxShaders.files(era, loadedSkies.definitions)
                    }
                    zips = PackEra.entries.associateWith { era ->
                        progress.update(PARSE_SHARE + (ZIP_SHARE - PARSE_SHARE) * era.ordinal / PackEra.entries.size, "zipping the ${era.id} pack")
                        val files = HashMap(library.files.getValue(era.family))
                        files.putAll(gui)
                        files.putAll(eraShaders.getValue(era))
                        if (io.github.ratr2.repack.sky.SkyboxShaders.supports(era)) files.putAll(skyAssets)
                        files["pack.mcmeta"] = PackBuilder.meta(era)
                        files["pack.png"] = PackBuilder.icon()
                        PackBuilder.zip(files)
                    }
                    ownContents = io.github.ratr2.repack.pack.PackContents.scan(zips!!.getValue(PackEra.newest))
                    if (exportTo != null) {
                        universal = PackBuilder.universal(library.files.getValue(PackVariant.LEGACY) + skyAssets, library.files.getValue(PackVariant.MODERN) + skyAssets, gui, eraShaders)
                    }
                }
            } catch (e: Throwable) {
                failure = "The build failed: ${e.javaClass.simpleName}: ${e.message}"
            }
            var exported: String? = null
            if (zips != null) {
                val folder = exportTo
                if (folder != null) {
                    val main = PackExport.eraOf(snap.getString("resource-pack.export-era").orEmpty()) ?: PackEra.newest
                    exported = try {
                        PackExport.write(folder, zips, main, universal)
                    } catch (e: Exception) {
                        logger.warning("The pack could not be written to $folder: ${e.message}")
                        null
                    }
                }
            }
            server.scheduler.runTask(this, Runnable {
                building = false
                exportedTo = exported
                // Whatever goes wrong from here (a full disk when a pack is stored, a file that cannot be read) must still end the build and tell the one who asked.
                try { Runnable {
                if (failure != null || library == null) {
                    progress.finish(false, "build failed")
                    logger.severe(failure ?: "The build failed.")
                    done(BuildReport(emptyMap(), emptyList(), emptyList(), listOf(failure ?: "The build failed."), rejected = true))
                    return@Runnable
                }
                progress.update(ZIP_SHARE, "loading the block files")
                itemWarnings.forEach { logger.warning(it) }
                if (zips != null) reportPackConflicts()
                guiFiles?.let { loaded ->
                    guiPictureErrors.forEach { logger.warning(it) }
                    if (zips != null) {
                        guis.load(loaded, log = false)
                        guis.built(io.github.ratr2.repack.menu.GuiBackgrounds.glyphs(loaded.definitions.values).keys)
                    }
                }
                skies?.let { loaded ->
                    loaded.errors.forEach { logger.warning(it) }
                    if (zips != null) skyboxes?.load(loaded.definitions)
                    if (loaded.definitions.isNotEmpty() && PackEra.entries.any { !io.github.ratr2.repack.sky.SkyboxShaders.supports(it) }) {
                        logger.info("Skyboxes show for 1.21.6 and newer clients; ${PackEra.entries.filterNot(io.github.ratr2.repack.sky.SkyboxShaders::supports).joinToString { it.label }} do not see them.")
                    }
                }
                val rigFiles = library.files[PackVariant.MODERN].orEmpty()
                merged = if (mergeSize < 2) emptyMap() else library.models.filter { "assets/repack/items/${io.github.ratr2.repack.model.ItemModelGenerator.tileModel(it, mergeSize, 1)}.json" in rigFiles }.associateWith { mergeSize }
                rigs = rigFiles.mapNotNull { (path, bytes) ->
                    val id = path.removePrefix(io.github.ratr2.repack.model.ItemModelGenerator.RIG_FOLDER).removeSuffix(".json")
                    if (!path.startsWith(io.github.ratr2.repack.model.ItemModelGenerator.RIG_FOLDER) || '/' in id) null
                    else runCatching { id to io.github.ratr2.repack.model.Rig.fromJson(String(bytes, Charsets.UTF_8)) }.getOrNull()
                }.toMap()
                library.warnings.forEach { logger.warning(it) }
                library.errors.forEach { logger.severe(it) }
                val definitionErrors = reloadDefinitions()
                if (zips == null) {
                    progress.finish(false, "build rejected, ${library.errors.size} error(s)")
                    done(BuildReport(emptyMap(), library.models, library.warnings, library.errors + definitionErrors, rejected = true))
                    return@Runnable
                }
                val entries = LinkedHashMap<PackEra, PackEntry>()
                for ((era, zip) in zips) entries[era] = store.add(era, zip)
                progress.finish(true, "pack built")
                done(BuildReport(entries, library.models, library.warnings, library.errors + definitionErrors))
                }.run() } catch (e: Throwable) {
                    logger.severe("The build failed after the packs were made: ${e.javaClass.simpleName}: ${e.message}")
                    progress.finish(false, "build failed")
                    done(BuildReport(emptyMap(), emptyList(), emptyList(), listOf("The build failed: ${e.javaClass.simpleName}: ${e.message}"), rejected = true))
                }
            })
        })
    }
}

private val ID = Regex("[a-z0-9_-]+")

internal val CONFIG_MIGRATIONS = listOf(ConfigMigration { yaml ->
    yaml.set("proxy-block", null)
    yaml.set("create-block-files", null)
})

private const val WATCH_TICKS = 100L // 5 seconds

private const val MAX_STACK = 99

private const val PARSE_SHARE = 0.7f
private const val ZIP_SHARE = 0.95f

class BuildReport(
    val entries: Map<PackEra, PackEntry>,
    val models: List<String>,
    val warnings: List<String>,
    val errors: List<String>,
    val rejected: Boolean = false,
) {
    var sent: Int? = null

    var unchanged = false
}
