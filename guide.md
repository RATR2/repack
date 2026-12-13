# Repack guide

Repack adds visual effects (ripples, screen shake, skyboxes, animated text) and Blockbench-made custom blocks and items to a Paper server. Players need no mod, only the resource pack Repack builds and sends. This guide is for server owners. For Skript and Java, see [dev.md](dev.md).

## What you need

- Paper 1.21.4 or newer. Repack is built for Java 21, so it runs on the Java 21 of a 1.21.x server and on newer Java.
- The [PacketEvents](https://github.com/retrooper/packetevents) plugin (the Spigot jar, 2.14.0 or newer). Repack does not start without it.
- Optional: [ViaVersion](https://github.com/ViaVersion/ViaVersion) (and ViaBackwards) so players on other client versions get the right pack, WorldGuard for protected regions, Skript for scripting.

Clients from 1.21.4 to 26.3 are supported. Older clients cannot show the models and get a short notice in chat.

## Install

1. Put `repack.jar` and the PacketEvents jar in `plugins/` and start the server.
2. The first start adds a ready-made `table` block (`models/table.bbmodel` and `blocks/table.yml`). Set `install-defaults: false` in `config.yml` before the first start to skip it.
3. Set `resource-pack.public-host` in `plugins/Repack/config.yml` to your server's address (see [Pack hosting](#pack-hosting)).
4. Wait a few seconds for the first pack to build, then join (or rejoin) to get it, run `/repack give table` and place it.

## Making a block

1. Make a model in Blockbench (Java Block/Item model) and **embed the textures** when you save it.
2. Put the `.bbmodel` file in `plugins/Repack/models/`. The file name is the model's id: `chair.bbmodel` is the model `chair`. Use a-z, 0-9, `_` and `-`; other characters in a file name become `_`. A model is only a model: it is not a block yet.
3. Save the file. A few seconds later Repack rebuilds the pack, quietly. New players get it when they join, and `/repack reload` or `/repack push` sends it to the ones online. Nothing needs a restart.
4. Make a block from it: `/repack` > Block builder > New block, pick an id and the model. Then `/repack give chair`, and place it.

The builder writes `plugins/Repack/blocks/chair.yml` with every option. You can also write that file by hand, and several blocks can share one model. If you would rather have every model be a block at once, set `auto-blocks: true` in `config.yml`.

What Blockbench features carry over:
- Cubes with their faces, textures and UV, and the Display tab (hand, inventory, ground, item frame, head, shelf). A model that only uses these is a plain vanilla block model, which every client from 1.21.4 shows.
- Rotated groups, cubes rotated freely on any axis or by any angle, cubes reaching outside -16 to 32, and animations work by splitting the model into bones (see [Bones and animations](#bones-and-animations)). Meshes are skipped with a warning.
- Animated textures and other element types (locators, null objects) are not supported yet and are skipped with a warning.

## The pack: build and send

Repack rebuilds the pack by itself and only sends it when you say so:

- **Saving a model or block file** rebuilds the pack a few seconds later. It is silent: nobody online is sent anything, and only the console and the operators' progress bar show it.
- **`/repack push`** sends the pack to everyone online, and **`/repack push <player>`** sends it to one player. It publishes the latest build first.
- **`/repack reload`** reads the block files, rebuilds the pack and pushes it to everyone online, unless it came out the same as the pack last pushed.
- **A player who joins** gets the newest build, even one that was never pushed. Set `resource-pack.join-latest-build: false` to give joiners only the pack that was last pushed.
- A build with errors is never used. The previous build stays, and the errors are in the chat and the console.
- **While a pack loads:** the screen freezes while a client reloads a pack. From the moment the client reports it has downloaded a pack Repack just sent it (a push or a join) until it has loaded it, for 20 seconds at most, the player is held. They cannot be hurt and cannot move (the server puts their position back, they are held in the air without falling, and they are allowed to hover so the server does not kick them for flying). They cannot attack, use items, break, place, drop or interact with anything. They see no other entities at all, and every block around them, air included, looks like black concrete (all but the two they stand in). All of it is sent to that player only, and the real blocks and entities come back when it is done. The same player cannot be held again for two minutes, so a modified client that fakes its status gains only a few seconds of standing still. Their normal settings are put back when it ends, if they leave, or if the server stops. Turn it off with `resource-pack.invulnerable-while-loading`, the black blocks with `resource-pack.black-blocks-while-loading`, and change the size with `resource-pack.loading-radius`.

Two settings under `workflow:` in `config.yml` control the building:

| Key | Default | |
|---|---|---|
| `build-on-change` | `true` | Rebuild a few seconds after a model or block file is saved. `false` leaves it to `/repack reload` and `/repack build`. |
| `progress-bar` | `true` | Show operators the build progress. |

`/repack build` only builds. It sends nothing and publishes nothing, so you can check a build and then `/repack push` it.

Repack builds one pack per client version range (`legacy` for 1.21.4 to 1.21.8 and `modern` for 1.21.9 and newer, the older one without the shelf display setting) and sends each player the one that fits their client. `/repack status` shows both.

Converted models are cached in `plugins/Repack/cache/models/`, one file per model, named by the model's id and a hash of its file. A build only converts the models that changed, and the first build after a restart reuses the cache too. The cache is thrown away when Repack's version changes. If a model looks stale anyway, for example on a development build with an unchanged version number, run `/repack build fresh`, or delete that folder.

If another plugin that uses the same scheme is installed too, both send their packs in one request when a player joins, so there is a single "accept the resource pack" prompt.

## Commands

`/repack` alone opens the settings screens for everyone: personal settings, and for those with `repack.settings` the server settings. Every other command needs `repack.admin` (given to operators by default); `/repack distortion` needs `repack.distortion.spawn` or `repack.distortion.debug`. `/give` also works with Repack's ids.

| Command | |
|---|---|
| `/repack reload [blocks\|config\|host\|all]` | With no argument: reads the block files, rebuilds the pack and pushes it to everyone online. `blocks` only reads the block files, `config` the config, `host` restarts the pack server (use it after changing the port), `all` does all of it. |
| `/repack build [force\|fresh]` | Only rebuilds the pack. It refuses when a model has errors; `force` builds without those models. `fresh` converts every model again instead of using the cache. |
| `/repack push [players]` | Publishes the latest build and sends it to the players you name, or to everyone online. They cannot be hurt until it has loaded. |
| `/repack visible <players>` | Clears the game's invisible flag. Only for players an older Repack left invisible for good (a cutscene started in spectator mode did). |
| `/repack vulnerable <players>` | Clears the game's invulnerable flag. Only for players an older Repack (1.1.0 and before) left invulnerable for good after login limbo or the loading hold. |
| `/repack status` | Built and published packs per version, and the pack server. |
| `/repack give <id> [amount] [players]` | Gives the item that places a block. |
| `/give @s repack:<id> [count]` | The same through vanilla `/give`, with tab completion. |
| `/repack builder [id]` | The block builder: edit a block's settings, item and recipe in screens (see [The block builder](#the-block-builder)). |
| `/repack menu` | A screen with every block item. Click to take one, shift-click for 64. |
| `/repack place <id> [pos]` and `/repack remove [pos]` | Place or remove a block without an item. |
| `/repack list` | The ids that can be placed. |
| `/repack animate <animation\|none> [loop\|once\|hold\|default] [pos]` | Makes the block you look at (or at pos) play an animation from the start, for testing. |
| `/repack distortion spawn <hex> <radius> <ticks> [pos]` | A ripple of that color growing to that radius in blocks over that many ticks. Also `/distortion ...`. |
| `/repack shake <players> <strength> <ticks> [rate balance roll]` | Shakes the screen of those players, fading out. 1.21.6 and newer clients with the pack. |
| `/repack skybox set\|off\|clear <players> [id]`, `/repack skybox list` | Choose the skybox of players, or list the skyboxes (see [Skyboxes](#skyboxes)). |
| `/repack gui open <id> [players]`, `list`, `reload`, `close <players>`, `template <id>` | Open a custom GUI (see [Custom GUIs](#custom-guis)), list them, read the files again, close players' screens, or write a numbered picture to paint a GUI's screen on. |
| `/repack distortion debug [on\|off]` | Shows outlines and the raw data of the ripples. 26.3 and newer clients only. |

## Block files

`blocks/<id>.yml` holds the settings of one block. Every key is optional, and `blocks/_example.yml` (rewritten on every start) explains each one. The most used:

```yaml
model: chair            # the .bbmodel to show; two blocks can share one model

proxy:
  block: BARRIER        # the invisible real block under the model: what players click and collide with
  mode: custom          # custom: breaking.time sets the mining time. vanilla: the proxy block's own speed
  vanilla-interaction: false   # true keeps what the proxy block does on right click (a smithing table's menu)

breaking:
  time: 1.5             # seconds
  tool: pickaxe         # any, pickaxe, axe, shovel, hoe, sword, shears
  tier: stone           # weakest tool material that gets drops
  drops-need-tool: true
  xp: 0

drops:
  - block: self
  - item: DIAMOND
    amount: 1-2
    chance: 0.25

explosion: {resistant: false, drops: false}
piston: block           # block (will not move) or destroy

display:
  offset: [0, 0, 0]
  scale: [1.0, 1.0, 1.0]      # one number or x, y, z
  view-range: 1.0             # multiplies the 64 block draw distance, up to 100
  brightness: 15              # leave out to light it like the world around it
  rotate-to-placer: false
  context: none               # which Display tab setting the placed block uses

item:
  base: PAPER
  name: "&bChair"
  lore: ["&7Sit down."]
  glint: false
  model: chair_item           # a different model for the item than for the block

recipe:
  shape: ["aba", "bcb", "aba"]
  ingredients: {a: AMETHYST_SHARD, b: DIAMOND, c: SMITHING_TABLE}
  amount: 1
```

To make a second block from the same model, copy the file (`chair2.yml`) and keep `model:` pointing at the same `.bbmodel`.

Edits to a block file are picked up a few seconds after you save it, and only that block is reloaded. A file with a mistake is reported with the file name and the problem, and that block is not loaded until it is fixed: blocks of that type that are already placed stay in the world but show nothing.

### The block builder

`/repack builder` opens a list of every block, and `/repack builder <id>` opens one block. Everything in the block file can be changed there, and the same checks as for a hand-edited file apply. A block is written to `blocks/<id>.yml` only when you press **Save**, and that block is reloaded at once. Changes you have not saved are kept until you save, press "Throw away changes", or leave the server.

- **New block:** the "New block" button asks for an id (an anvil screen: type the name, then take the result), then shows the models in `models/` to pick one.
- **Numbers and choices:** buttons. Click adds or switches to the next, right click goes back, shift makes the step bigger.
- **Drops:** click an item in your own inventory to add a drop. Click raises the chance, shift click the amount, and Q removes it.
- **The exact item:** in the Item screen, put an item on your cursor and click the slot, or shift click it in your inventory. It is saved exactly, with its name, lore, enchantments and any custom data, and `item.stack` in the file holds it. "Use the block's model" says whether Repack puts the block's model on it or leaves the model the item already has, for example one from another pack.
- **The recipe:** a 3x3 grid like a dropper. Put an item on your cursor and click a slot, or shift click an item in your inventory to fill the next free slot. Custom items are kept exactly (`recipe.exact` in the file), and "Exact items" does the same for plain ones. The result slot sets how many it makes.

Only operators (`repack.admin`) can open it. With pictures for the screens (see dev.md) they look like custom screens; without them they are plain chests with vanilla items, which work the same.

### How a block behaves

- The model is a packet-only item display. Nothing is spawned on the server and nothing is saved in the world for it. Placed blocks are stored in the chunk data and survive restarts.
- Players mine and click the **proxy block**, a normal block that is hidden under the model. `BARRIER` is solid. `LIGHT` and `STRUCTURE_VOID` can be walked through.
- Models are shown to a player only while that player has the block's chunk loaded, and the client stops drawing them past `view-range`.
- Mining and reach follow the player's block interaction range. Creative players break blocks instantly.
- Changing `proxy.block` of a block that is already placed moves the placed blocks over to the new proxy as their chunks load.
- WorldGuard is checked when someone starts mining, breaks or clicks, and when placing. A denied action shows no mining progress and does nothing.

## Sending the pack through another plugin

By default Repack hosts the pack itself and sends it (`resource-pack.public-host` and `port`). If you already use a plugin that sends a resource pack, such as ItemsAdder or CraftEngine, set `resource-pack.send: false` and restart. Repack then starts no pack server and sends nothing; each build is written to `plugins/Repack/export/` (or the folder in `resource-pack.export`) as `repack.zip`, with a file per client version next to it (`repack-26.3.zip` and so on). Add `repack.zip` as an external zip in that plugin's settings, which is how BetterModel is added too, and it sends it with its own pack. `resource-pack.export-era` says which client version `repack.zip` is made for, 26.3 and newer by default; the sending plugin sends one pack to everybody, so pick the version most of your players use.

With `send: true` you can still set `resource-pack.export` to also write the zips. Ripples need to know when a player's client has loaded the pack: when Repack does not send it, any server pack a client loads counts.

## Pack hosting

Repack runs a small web server for the pack, by default on port **8086**. Players' clients download from it, so:

1. Set `resource-pack.public-host` in `config.yml` to your server's public address. If it is empty and `server-ip` is empty too, players are told to download from `localhost`, which cannot work, and the log warns about it.
2. Make sure `resource-pack.port` is open to players in your firewall.
3. After changing the port or address run `/repack reload host`. No restart is needed.

If another plugin that uses the same scheme is installed, the first plugin that starts hosts the server for all of them, and the others serve their packs under it. Turn that off with `resource-pack.share-host: false`.

### Other plugins' packs

Some plugins build a resource pack and leave sending it to you (BetterModel writes `plugins/BetterModel/build.zip`). Repack can host and send those with its own: they arrive in the same request when a player joins and on `/repack push`, each as a pack of its own next to Repack's. BetterModel's is picked up by itself when the plugin is installed (`resource-pack.send-bettermodel: false` turns that off), and any other zip inside the plugins folder goes in `resource-pack.extra`, like `extra: ["MyPlugin/pack.zip"]`. A file that changed is read again, so after a plugin rebuilds its pack, `/repack push` sends the new one. Players need Minecraft 1.20.3 or newer to hold more than one server pack.

## config.yml

| Key | Default | |
|---|---|---|
| `debug` | `false` | Logs clicks and mining, to find out why something does not work. |
| `install-defaults` | `true` | Install the bundled table the first time. |
| `auto-blocks` | `false` | Every model is also a block, with a `blocks/<id>.yml` written for it. Off: models are blocks only when you make one. |
| `messages.no-permission` | text | Sent when a protection plugin says no. Empty for no message. |
| `resource-pack.public-host` / `port` / `bind` | empty / `8086` / `0.0.0.0` | Where the pack server listens and what players are told. |
| `resource-pack.share-host` | `true` | Share the pack server with other plugins that use the same scheme. |
| `resource-pack.extra` | `[]` | Zip files inside the plugins folder (other plugins' packs) that Repack hosts and sends with its own. |
| `resource-pack.send-bettermodel` | `true` | Send BetterModel's pack (`BetterModel/build.zip`) when BetterModel is installed. |
| `resource-pack.join-delay-ticks` | `40` | Wait after a player joins before sending the pack. |
| `resource-pack.join-latest-build` | `true` | Joiners get the newest build. `false`: only the pack last pushed. |
| `resource-pack.invulnerable-while-loading` | `true` | Players are held (safe, still, no entities visible) while a pack loads. |
| `resource-pack.black-blocks-while-loading` | `true` | The blocks around them look black while it loads. |
| `resource-pack.loading-radius` | `8` | How far around the player, up to 16. |
| `resource-pack.send-gap-ticks` | `20` | Minimum time between packs from different plugins to one player. |
| `resource-pack.required` / `prompt` | `false` / text | Kick players who decline, and the text of the prompt. |
| `client-notices` | `true` | One switch for all the chat notices Repack sends players. |
| `notices.<id>` | `true` | One switch for each kind: `version` (their game version is too old), `shaderpacks` (shaderpacks do not work with this server, said a few seconds after they join) and `fabulous` (some effects need Fabulous! graphics; said once, a few seconds after the pack first loads for a player on a version before 26.3). Every notice ends with a clickable [here] that turns that notice off for the player. Players can also switch each off for themselves: `/repack notices` lists them, `/repack notices off` turns all off and `/repack notices shaderpacks off` one, or use Notices in the `/repack` settings screen. |
| `recommend-latest` | `true` | The console recommends 26.3+ when the server runs something older. |
| `distortion.enabled` | `true` | The ripple effects: their shaders go into the pack and the effects are available. Needs a restart. |
| `text-effects.*` | two effects | Animated text, see [Animated text](#animated-text). |
| `workflow.*` | see above | Automatic rebuilding and the progress bar. |
| `gui.textures` | `true` | Use the pictures for the builder screens when there are any. |

Every settings file starts with `config-version` and a note not to edit it. When a new Repack version changes the shipped `config.yml` or the block template, the file is updated on the next start: new options are added, your values and comments are kept, and the old file is saved as `<name>.bak-<version>` if anything besides the version changed.

## Bones and animations

A model that a single vanilla model cannot hold (it has animations, a rotated group, a cube rotated on several axes or by an odd angle, or a cube outside -16 to 32) is split into **bones**, the way BetterModel does it. Every group of the outliner is a bone, and so is every cube with a rotation vanilla cannot draw. The pack gets one small vanilla model for each bone, and the game shows one item display for each: nothing but plain item models, so it needs no shaders and works on every client from 1.21.4 on. Rotations and animations only change the transform of each display. The model you hold or see in an inventory is still the single plain model (without the rotations).

Animations are the Blockbench ones, and each repeats the way Blockbench says: `loop` over and over, `once` one time and then settles back into the pose the model is built in (over a quarter of a second), and `hold` one time and then stays in its last pose. A block file can override that with `display.animation-mode` (`loop`, `once` or `hold`), and the API, the command and Skript can too. Bones are the groups of the outliner; position, rotation and scale keyframes with linear, catmull-rom and step curves are used (bezier handles are treated as catmull-rom, and Molang expressions count as 0). ### Idle, place and break

Three animation names do something on their own. An animation called **idle** loops all the time (`display.animation` can name another one instead, and `display.animation-mode` changes how it repeats; a stopped idle stays stopped until the block is shown again). An animation called **place** plays once when the block is placed, and the block cannot be broken (or blown up) until it is over, then idle starts. An animation called **break** plays when a player breaks the block, before it goes (`display.break-animation: delay`, the default): the block is held in its last pose and goes when the animation ends. With `linger` the block goes at once and only its model stays for the animation, which is also what happens when something other than a player breaks it (an explosion, a piston, creative mode); `off` skips it. A block with none of these just shows the model as built.

A block plays one all the time when `display.animation` in its block file is the animation's name in lowercase (`Spin Fast` is `spin_fast`), and every copy of a block plays in step. Set from a script or another plugin, `RepackAPI.playAnimation` and the Skript effect `play animation "spin" on custom block at ...` start one on a single block (and `stop the animation of custom block at ...` stops it); that is not saved. Only blocks use bones: the model in a hand or an inventory is the single plain model, and nothing is drawn as a separate entity. Animations are sent about ten times a second, and the client blends between the steps.

Limits: the scale of the block is applied on top of the bones, which is exact for an even scale only, and a model with many bones sends more packets while it plays.

## Custom items

An item is a file in `items/` (`items/ruby.yml`), made like a block: `base` (the vanilla item), `model` (a `.bbmodel` in `models/`, optional), `name` and `lore` (with `&c` codes and `<#rrggbb>` colors), `glint`, and for developers `components` (raw item components as in `/give`, like `[minecraft:custom_data={a:1}]`). A saved exact item can also be the item: it decides everything but the model. A model that only items use does not turn into a block. Players get items the way they get blocks: `/repack give ruby`, `/give @s repack:ruby`, the `/repack menu` screen, Skript and the Java API.

An item can be a flat picture instead of a model: put `ruby.png` in the `items/` folder next to `ruby.yml` (it is found by the item's name, or name another file with `texture: other.png`), and the item is that picture in the world, in hands and in inventories. Do not give it a `model` as well. `parent: handheld` holds it like a tool instead of an item. An animated picture works the way it does in vanilla: a tall strip with a `ruby.png.mcmeta` file beside it.

`display:` changes how an item is drawn, for a picture or for a model (on top of the display settings the .bbmodel already has). Each place takes `rotation`, `translation` and `scale`, three numbers each, and any of them can be left out:

```yaml
texture: ruby.png
display:
  gui:                    # in inventories
    rotation: [30, 225, 0]
    scale: [0.9, 0.9, 0.9]
  firstperson_righthand:
    translation: [1, 2, 0]
```

The places are `gui`, `ground`, `fixed` (item frames), `head`, `thirdperson_righthand`, `thirdperson_lefthand`, `firstperson_righthand` and `firstperson_lefthand`. The game limits moving to 80 and scale to 4, so bigger numbers are cut down with a warning when you build. Pictures and display changes go into the pack at the next build, like models.

Edit them in the game with `/repack` > Item builder: pick an item or make a new one, then set the base item (click an item in your inventory), name, lore, shine, model, exact item and components, and press Save. In the block builder, right click the Item button of a block to make the block use a registered item (`item.registered: ruby` in the block file); the block then places itself from that item. Or leave it alone and use the block's own item settings, or an exact item.

Text typed into the anvil keeps the `&` and `<#rrggbb>` color codes.

## Animated text

Text in certain colors can move: a shine sweeping along it, a pulse, a wave, a strobe or a rainbow. It is the shader pack r4tshader, built into Repack. Under `text-effects.effects` in `config.yml` each effect has a name, a `trigger` color and a `from` and `to` color for the gradient, a `type` (`shine`, `pulse`, `wave`, `strobe` or `rainbow`) and tuning numbers (`speed`, `frequency`, `bias`, `hot-exponent`, `hot-strength`, `offset`); `text-effects.defaults` fills in what an effect leaves out. Any text drawn in the trigger color is animated, in chat, on signs, in item names and anywhere else, and so is its drop shadow. Use the color directly (`&#ff0cff` or `<#ff0cff>`) or the effect's name, `<fx:pink>`, in an item or block name or lore. It works for 1.21.6 and newer clients and goes into the pack at the next build; `enabled: false` leaves it out. The two effects that ship are `pink` (`#ff0cff`) and `teal` (`#0e5e6e`).

Nametags and other see-through text are not animated.

**Known incompatibility:** since r4tshader was merged into Repack, its animated text effects do not work on text displays (the `text_display` entity). Text in chat, item names, signs and the like is what the effects are made for.


## Ripple effects

A ripple spawned at a spot in the world distorts the screen of players who have the pack, in the color and size you give. From 26.3 on it works with any graphics setting; on 1.21.4 to 26.2 players see it only with Fabulous! graphics. Spawn one with `/repack distortion spawn 55CCFF 8 40` (color, radius in blocks, ticks), from Skript with `spawn a ripple at ...`, or from Java with `RepackAPI.ripple`. Up to 256 ripples show at once. The pack has one build per client version, because the shaders differ in every game version.

## Screen shake

Part of the same effects as the ripples: `/repack shake <players> <strength> <ticks> [rate balance roll]` shakes the screen of the players you name. Strength is 0 to 1 and the shake fades out over the ticks (strength is squared, so a weak shake stays gentle). The optional numbers, each 0 to 1, say how fast it jitters (`rate`), how much of it is up and down rather than sideways (`balance`, 0.5 is even) and how much it turns the picture (`roll`). A second shake while one runs only replaces it when it is at least as strong as what is left. It works for 1.21.6 and newer clients that have the pack loaded; on 1.21.6 to 26.2 players see it only with Fabulous! graphics, and from 26.3 on the pack adds the shake as a post effect only while a player shakes. From Skript: `shake player's screen with strength 0.5 for 40 ticks`, `stop shaking player's screen`; from Java: `RepackAPI.shake(player, 0.5, 40)`. It needs the `repack.distortion.shake` permission (operators have it) and switches off with `distortion.enabled`.

An impact frame is the frame an anime holds on a hit. For a few ticks the whole screen is drawn as a hard black and white picture, smeared outward in jagged spikes from the nearest of its focus points, with a thin outline wherever a shape stands in front of something farther away. Each focus point draws a shape of its own over it, with a black edge. Four are round: `radial` (a burst of wedges), `explosion` (a jagged blast with spikes), `lightning` (branches that zigzag away from the point) and `splotch` (an ink blot with drops). Four follow a direction: `slash` (one long tapered streak through the point), `lines` (parallel speed lines), `shatter` (straight cracks with forks) and `stretched` (the blast, long and thin). `/repack impact <players> <ticks> <type> <size> [pos [hex [angle]]]` shows one: `ticks` is how long it holds (1 to 200), `size` is how big the shape is in blocks (0.1 to 64), `pos` is the focus point (eight blocks ahead of each player's eyes when left out), `hex` is the light tone (`ffffff` by default; the dark tone is always black) and `angle` is the direction on the screen in degrees (0 to the right, 90 up). For example `/repack impact @a 4 explosion 6` or `/repack impact @a 6 slash 8 ~ ~1 ~ ff2030 30`. The shapes change every other tick. A focus point has to be in front of the camera, and a new impact frame replaces the one running.

A scene is several focus points that are set up first and shown together. Scenes are files in `plugins/Repack/impacts/` (`_example.yml` shows the format): `ticks`, `color` and a list of `focus` entries, each with a `type`, a `size`, and `right`, `up` and `forward` in blocks from where the scene is played (the player's eyes; forward is 8 when left out) and, for the types with a direction, an `angle`. `/repack impact scene <players> <name> [ticks [hex]]` plays one, `/repack impact scene list` names them and `/repack impact scene reload` reads the files again. Scenes can also be built from Skript and Java (see [dev.md](dev.md)). It works for the same clients as the shake (the pack loaded, 1.21.6 or newer, and Fabulous! graphics before 26.3), needs the `repack.distortion.impact` permission (operators have it) and switches off with `distortion.enabled`.

Login limbo keeps a player out of sight while their client gets the pack. From the moment they join until their client has loaded it, they are hidden from the tab list and from every other player, they cannot be hurt, and their join message is held back. So nobody sees someone standing still while the pack downloads, and nobody can fight a player who is about to leave. They come out when their client has loaded the pack, or has refused or failed to load it, or after `limbo.timeout-seconds` (30). Then they appear, their join message is sent, and the notices follow (the shaderpack notice, a few seconds later). `limbo.join-message` is what the join message becomes (empty keeps the normal one, `{player}` is the name and `&` codes work, like `&e{player} has arrived`), `limbo.send-join-message: false` sends none at all, and `limbo.enabled: false` switches limbo off. While in limbo a player cannot chat either (`limbo.block-chat: false` allows it; commands always work, so a login plugin still does). A player who leaves while in limbo is never announced, so no quit message is sent either (and with `limbo.send-join-message: false` the quit message is skipped for good, since their join was never announced), and with a required pack that a client refuses, the player stays in limbo until the server disconnects them. If another plugin had already cleared the join message (a vanish plugin), none is sent when they come out. A player's invulnerability from before limbo is saved with them, so a server that stops in limbo gives it back on their next join. Only players who are sent the pack are held: a client too old for it, or a server with no pack built and pushed yet, is not.

Dev mode is for building a server from the game. `/repack devmode` turns it on for you (admins only), and it stays on until you turn it off or leave the server: when you come back it is off, and you are told so. While it is on, `/repack upload <kind>` gives you a link to a web page on the pack server (the same address and port as the pack, at `/uploader`), where you drop a file from your computer. There is no outside service: your browser talks to your server. The link carries a token that is made for you and for that one kind of file, and it stops working when dev mode is off. A link takes only files of its kind, in its extension, up to a size limit: `model` (.bbmodel), `skybox` (.yml), `skybox-image` (.png), `skybox-shader` (.glsl), `impact` (.yml), `gui` (.yml), `gui-picture` (.png) and `item` (.yml). Every file is checked before it is saved with the same code that loads it from its folder, so what the page accepts loads, and what it refuses comes back with the reason. A file of the same name is replaced, with the old one kept in `backups/uploads`. After a save the pack is rebuilt like for any changed file, and `/repack test` builds it and sends it to you only, `/repack test revert` gives you the published pack back and `/repack test push` sends the new one to everyone. The page is plain HTTP, like the pack download, and the link is a secret: use it on the machine the server runs on or a network you trust, and set `resource-pack.public-host` so the link is not `localhost`. To reach the uploader through a domain of your own, with a reverse proxy in front that can also give it HTTPS, set `dev.public-url` (for example `https://dev.example.com`): links then start with it, and the proxy has to pass `/uploader` on to the pack server and allow uploads of 32 MB. By default the page shares the pack server's port. Set `dev.port` to a port above 0 to give the uploader a server of its own instead (and `dev.bind` to choose the address it listens on, such as `127.0.0.1` behind a proxy on the same machine): that server is only open while someone is in dev mode, serves nothing but the upload page, and works whichever plugin runs the pack server. Without `dev.port` it needs Repack to run the pack server itself, and dev mode says so when another plugin hosts it.

Repack owns the pack's only text shader, so other plugins register text rules with it instead of shipping a shader. `RepackAPI.registerTextRule("ethereal:mana", Anchor.BOTTOM_CENTER, -91.0, -40.0)` returns a marker color. Text drawn in that color (a boss bar title, the action bar, a scoreboard line) is moved by the shader to the anchor plus the offset in GUI pixels, and drawn in the `color` you gave (white by default). Vanilla places each kind of text somewhere, so the offset is measured from `source` (the top center by default, where a boss bar title hangs; `sourceX` and `sourceY` fine-tune it), and `scale` resizes the text. Up to 64 rules; registering an id again replaces the rule and keeps its marker. Rules live only in memory, so register them when your plugin enables and call `unregisterTextRules("ethereal:")` when it disables. A rule takes effect at the next `/repack build` and `push`, in every client version. Marker colors are `#F0F100` plus a multiple of 4 in the blue channel.

Animated pictures work the same way. `RepackAPI.registerAnimatedPicture("ethereal:flame", frames, ticksPerFrame)` takes 1 to 64 same-size images (up to 512 pixels) and `animatedPicture(id)` gives the text that shows it: put it in a GUI title (`LiveGui.title(component)`, placed with `pictureShift(pixels)`) or a text display. The client picks the frame from the game clock in the pack's text shader, so the server sends the text once and nothing per frame. Optional: `height` (size on screen in GUI pixels), `ascent` (how far it stands above the baseline) and `phase` (ticks along the clock). `rule` is the id of a text rule: the shader then moves the picture the way it moves text of that rule's marker color (from where the text puts it to the rule's anchor and offset, scaled by the rule's scale), so a picture can sit at a corner of the screen like text. The rule has to be registered when the pack is built; an id that is not registered leaves the picture where the text puts it. Frames are glyphs of the font `repack:pictures`, each drawn in the color `#F2` + sheet + frame (reserved with its shadow colors, `#F20000` to `#F23FFF`), so a color set on the text is ignored. The clock is the world's, so it does not start at frame 0 for each viewer, and a picture whose frames times ticks do not divide 24000 jumps once a day. Clients before 1.21.6 show the first frame. Takes effect at the next build and push (`RepackAPI.rebuildPack()`); `unregisterAnimatedPictures("ethereal:")` when the plugin disables.

## Skyboxes

A skybox replaces the sky around a player: a picture of the whole sky wrapped around them, or a small piece of GLSL that works out the color of every direction. Skyboxes are files in `plugins/Repack/skyboxes/`, and only players with the pack on a 1.21.6 or newer client see them (at most 24 can exist). `_example.yml` in that folder explains every option; the short version:

1. Put `forest.png` (a panorama of the whole sky, twice as wide as it is high) in the folder, and write `forest.yml` next to it. An empty file is enough: it uses `forest.png`, or else `forest.glsl`. For a sky that comes with Repack write `source: builtin:stars` (the others are `gradient` and `clouds`).
2. Say where it shows with `when:` (`dimensions`, `worlds`, `biomes`), how it ranks with `priority`, and who sees it with `permission`. A skybox shows for a player when everything in `when` that is not empty fits where they are; if several fit, the highest priority wins, then the one that names more. The check runs when they join, change world or biome.
3. `/repack build`.

A GLSL sky is only the statements that end by setting `color`, with the direction `dir`, the time of day `skyTime`, the player's height `skyHeight`, a clock `skyAnim` and helpers such as `skyGradient`, `skyNoise`, `skyFbm`, `skyStars` and `skySunDirection` (the list is in `_example.yml`). Your GLSL is only checked by the player's game when it loads the pack, so try a new sky on one client first.

A `.sky` file is a sky of whole functions instead: it is pasted as it is, so it can declare its own functions, constants and structs (keep their names unique, with a prefix of your own), up to 256 KB, and must define `vec3 skyEntry(vec3 dir, float skyTime, float skyHeight, float skyAnim)`, which returns the finished color from 0 to 1. Use it as `<id>.sky` beside `<id>.yml` or with `source: name.sky`. It goes into the item shader, so an error in it breaks item drawing on that client, and a big one makes the pack take longer to link when it loads.

A sky is real geometry at twice the view distance, so what a client draws farther than that (the far terrain of Distant Horizons or Voxy) is hidden behind it. `far: true` in its yml draws that sky at the far plane instead, behind everything. It is off by default and has only been checked with a GLSL validator, so try it on one client first, with clouds on, with and without improved transparency.

Make someone see a particular one with `/repack skybox set <players> <id>`, `off <players>` for none, `clear <players>` to go back to the one that fits, and `list`. Not saved: it lasts until they leave. From Skript: `set player's skybox to "stars"`, `hide player's skybox`, `reset player's skybox`.

How it works: each player gets a display that only they see (nothing is spawned on the server), scaled inside out around them and sent as a passenger of their own entity, so it moves with them exactly. The pack replaces the game's item shader with the same one plus a branch that draws a sprite whose alpha is a sky code as a sky; it changes nothing for any other item, but another pack that replaces that same shader would clash with it. The time of day and the height reach the sky through the color of the item. The idea is [SkyboxEngine](https://github.com/Dragoncraft000/SkyboxEngine)'s (MIT, in NOTICE).

## Custom GUIs

A custom GUI is a screen you design: a chest, hopper, dispenser or dropper full of buttons, a text prompt, or one of the game's own dialog windows. Each file in `plugins/Repack/guis/` is one GUI, named after the file (`shop.yml` is `shop`). `_example.yml` in that folder (rewritten on every start) lists every option; this is the short version.

```yaml
title: "&6Shop"
rows: 3
layout:                    # a character for each slot
  - "#########"
  - "#  a b  #"
  - "####c####"
slots:
  "#": { item: black_stained_glass_pane, name: " " }
  a:
    item: diamond
    name: "&bBuy a diamond"
    on-click: [ "console: give {player} diamond", "message: &aThanks!" ]
  c: { item: barrier, name: Close, on-click: [ close ] }
```

Open it with `/repack gui open shop`, from another GUI's `open: shop` action, from Skript, or from a plugin (see [dev.md](dev.md)). Items are vanilla names or the id of a Repack item or block. `{player}` works in text, and so do PlaceholderAPI's `%placeholders%` when it is installed.

- **Actions** run in order when a slot is clicked, or when the GUI opens (`on-open`) or closes (`on-close`): `command` (as the player), `console`, `message`, `open`, `close`, `back` (to the GUI before), `refresh`, `sound` and `event` (tells a script or plugin). A slot can say what each kind of click does (`on-left-click`, `on-right-click`, `on-shift-click`, `on-middle-click`, `on-drop`), and `on-click` covers the rest.
- **Layouts and slots are separate.** Every character you define a slot for stays defined, even if the layout does not use it yet, so changing the layout (from a script, say) can bring a slot into view. `indexes:` defines slots by number instead.
- **Templates.** A file with `template: true` cannot be opened, only copied: another file says `from: border` and starts as a copy of it, changing only what it writes. A new GUI per player is made from the file each time it opens, unless it says `shared: true`.
- **Live and animated.** `update: 20` redraws names and lore every second, for placeholders that change. A slot with `frames: [emerald, diamond]` and `frame-ticks: 10` cycles through its items.
- **Taking items.** Slots are locked by default. `removable: true` on a slot, or on the GUI (for the slots with no actions), lets players take or put items.
- **Switching screens.** Opening another GUI from an action never runs the first one's `on-close`. Plugins and scripts can also pause a player's GUI handlers while they swap screens (see dev.md).
- **Other kinds.** `type: anvil` asks for a line of text (`on-submit` gets it as `{input}`), and `type: dialog` is the game's own window with text, number, checkbox and choice inputs and buttons (their values are `{input.<name>}`). Dialogs need a 1.21.6 or newer client and no pack; older players get the GUI named in `fallback`.

### Pictures as screens

Put a PNG in the guis folder and name it, and it becomes the GUI's screen:

```yaml
background:
  image: shop.png
  holes: off
```

Repack makes the font, sizes and positions it for you at the next `/repack build`. The picture is fitted to the screen, so any size works, and one drawn at 2x or 4x stays sharp. `/repack gui template shop` writes a numbered guide picture to paint over. The game draws the picture on top of the items, so slots need see-through squares. If your picture already has them, leave `holes: off`. Otherwise `holes: container` cuts them over this GUI's slots, and `holes: all` over the player's inventory too.

## Dimensions

A dimension is an extra world Repack generates, from `plugins/Repack/dimensions/<name>.yml` (copy `_example.yml`, which is documented line by line) or from the API. Run `/repack dimension load` to make it, `/repack dimension tp <name>` to go there (it also takes any world name, and `overworld`), `/repack dimension back` to return, `/repack dimension list`, and `/repack dimension stats` for what generation costs. The world is created when the server starts too, and works with `bukkit.yml` through `generator: repack:<name>`. Changing a dimension's terrain needs a restart, and a world that has been generated keeps its chunks until you delete its folder.

- `base: vanilla` keeps the game's terrain and adds features and structures on top. `noise` makes terrain from noise (perlin, value or cellular, with fbm, ridged or ping-pong fractals, the same knobs as FastNoise and SkNoise), `flat` and `void` are empty.
- `layers` say what the ground is made of from the surface down, `features` are veins of a block inside the terrain, `structures` are small buildings written as layers of text. Any block can be a vanilla material or a custom block written `repack:<id>`.
- Terrain is made off the main thread. Custom blocks are written as their proxy block and registered on the main thread when the chunk loads, within a small time budget per tick, so generating does not stall the server.
- From code: `Repack.dimensions.define(name, section)` takes the same keys as a file (a `MemoryConfiguration` works), and returns the problems it found.

### Keeping many custom blocks cheap

Every custom block is an entity the player's client has to draw, which is what costs frames, not the server.

- `display.render-distance` in `config.yml` (default 48 blocks, 0 for no limit) is how far from a player blocks have their model. A dimension file can set its own `render-distance`.
- `hide-buried: true` in a dimension does not send the model of a block that has a solid block on every side. Breaking a neighbour sends it. A custom block counts as open, because its proxy does not hide what is behind it.
- `display.merge-size` (default 3) lets blocks of one model that have no rotation, scale, offset or special light share entities: one entity shows up to 3 x 3 of them, so a flat surface is a ninth of the entities. The pack gets a model for every combination of blocks in a tile (511 for 3 x 3, 15 for 2 x 2), so a model is left out when its cubes would make that too many or when it reaches outside its own block. Changing the setting needs `/repack build` and `/repack push`.
- A proxy that is a villager job site (smithing table, lectern, barrel, blast furnace and similar) makes vanilla search for villages every time one is placed. Thousands of them in a chunk freeze the server for seconds, so use barrier, light or a plain block for blocks that generate in bulk.
- A chunk's custom block data is stored in the chunk. A chunk with a lot of them keeps the data compressed, because vanilla cannot save a string over 64 KB.

## Cutscenes

A cutscene is a timeline in `plugins/Repack/cutscenes/<name>.yml` (copy `_example.yml`, which documents every key). Play it with `/repack cutscene play <name> [players]`, end it with `/repack cutscene stop [players]`, and reload the files with `/repack cutscene reload`. It works in vanilla: nobody needs a mod.

- **Camera.** An invisible display that only the viewer is told about, which their client is made to look through. `camera:` is a list of keys with `at` (tick), `pos: [x, y, z]`, `rot: [yaw, pitch]` and `ease` (linear, smooth, in, out, in-out, step). The camera glides along a spline through three or more keys (`path: linear` for straight lines). With `relative: true` (the default) positions are measured from where the player stands: x to their right, y up, z ahead of the way they face, so one cutscene plays anywhere. `origin:` teleports the player to a place first (and back at the end with `return: true`). The camera has to stay within the chunks the player has loaded.
- **Interface and the player.** The player stays in their own game mode and is held still: they cannot walk, jump or fly, and they are invulnerable (`invulnerable`). Their body is in the shot (`hide-player: true` makes it invisible). With the camera on something that is not a player, the game draws no hotbar, health or experience, so most of the interface is gone; chat, titles and boss bars stay. Everything is put back afterwards, and what is put back is saved in the player's own data, so a server that stops mid-cutscene does not leave anyone stuck.
- **Skipping.** `skippable: true` lets the player end it by sneaking; with `false` sneaking does nothing.
- **Versions.** `versions: "26.3"`, `"26.1-26.3"` or `"26.1+"` limits a cutscene to the game versions it was made for; a player on another is not shown it. Left out, it plays for all.
- **Events.** `events:` entries run at a tick, with any of: `shake`, `impact` (a scene name, or `{scene, ticks, color}`), `sound`, `message`, `title`, `command` (run as the console, `{player}` is their name), `actor`, `function` (a global Skript function: `function: {name: my_fn, args: [1, "text"]}`; the player is passed to a parameter that takes one), `trigger` (fires a Bukkit event, and Skript's `on cutscene trigger of "name"`), `call` (an action another plugin added with `RepackAPI.registerCutsceneAction`) and `stop`. `message`, `title`, `command` and `args` take PlaceholderAPI `%placeholders%` when it is installed. Screen effects (shake, ripples, impact frames) are laid out from the camera while a cutscene plays.
- **From code.** Skript: `play cutscene "intro" for player`, `stop cutscene for player`. Java: `RepackAPI.playCutscene(player, "intro")` (returns what is wrong, or null), `stopCutscene`, `isInCutscene`, and the `CutsceneStartEvent` and `CutsceneEndEvent` Bukkit events.

- **Body double.** The game draws a player's own body badly from a camera (the arm and hitbox show, the body does not), so a cutscene puts a mannequin (a body with a skin, from 1.21.9) with the player's skin and gear where they stand, and hides their own body (`body-double: true`, the default; `false` leaves nobody in the shot). Their worn gear is hidden on their side only and comes back when the cutscene ends.
- **Actors.** `actors:` are more mannequins that only the viewer sees. Each has a `skin` (`player` for the viewer's own, or a player's name; leave it out for the mannequin's own), a `name` shown above it, a `pose` (standing, crouching, sleeping, swimming, flying), a `hand` item, and either one `pos`/`rot` to stand at or a `path:` of keys like the camera's (`at`, `pos`, `rot`, `ease`) that it walks along, measured from the origin the same way. They need a 1.21.9 or newer server. An actor can be a [BetterModel](https://modrinth.com/plugin/bettermodel) model instead (`model: demon_knight`, with `animation:`, `mode:` loop, once or hold, and `speed:`), which needs the BetterModel plugin; it moves along the same `pos`/`path`. Events change them while it plays: `actor: { guard: { pose: sleeping }, boss: { animation: attack, mode: once } }`. `death: true` kills one: a mannequin falls over and stays lying where it is, and a model plays its `death` animation (or the one you name, `death: my_animation`) and holds the last frame. `speed:` next to it plays a model's death faster, and `hurt: true` makes a mannequin flinch. `grounded: true` on an actor keeps it on the ground: at every position its height is the top of the highest solid block at or below the height the file gives it (looked for from 3 blocks above it), so a path over uneven ground stays on the ground. It needs open air above the actor, and is for mannequins and models alike. The body double is the actor called `double`. `double-model: steve` makes it a BetterModel player model (from BetterModel's `players` folder) in the player's skin instead of a mannequin, which can play that model's animations (`steve` has `roll`): `actor: { double: { animation: roll, mode: once } }`. An actor can be one too, with `player-model: steve` and a `skin`. The double wears the player's own skin; `double-skin: Notch` names another (a player who is here, or an account). A server in offline mode (or behind a proxy that does not forward skins) has no skin to read for its players, so the double is plain until a `double-skin` names an account, which is looked up once and remembered.

Not built yet: cinematic bars and the helper mod's editor.

## Limits the plugin keeps

These are checked when files are read, and a file that breaks one is reported by name instead of loading wrong. A drop gives at most 99 items. A skybox picture is at most 8192 by 4096, and a skybox shader may not have `#version`, `#include`, `void main`, unbalanced braces or an unclosed comment. A text effect's numbers are held to the ranges the editor offers, and two effects whose trigger colors are within 4 of each other in every channel are refused (the shader cannot tell them apart). A text rule marker color is `#F0F100` plus a multiple of 4 in the blue channel. An impact scene's `color` is six hex digits, and its offsets and angles stay within a million. Dialog inputs use only a-z, 0-9 and `_` for names (`token` and `button` are taken), and number, text and options inputs must have a start, step, length and choices the game accepts. Adventure mode players cannot place or mine custom blocks, and a model that is still used by another block's item or a custom item is not moved to the trash when a block is deleted.

A block type's proxy is remembered in `proxies.yml`, so changing `proxy.block` in a file and restarting moves the placed blocks to the new proxy instead of forgetting them. The builder refuses to save a block or item whose file changed after you opened it (open it again, or throw away your changes). Dialog answers from a client are held to what the dialog offered: text is cut to its length, numbers kept in their range, and a choice that was not offered is dropped. The loading hold keeps what a player was before it in their own data, so a server that stops during it gives it back on their next join. Scripts that register items at run time keep them when a block or item is saved, and lose them with a full `reload`.

A shared GUI (`shared: true`) is one inventory shown to everyone, so it is drawn with no player's values: `{player}` and `{uuid}` are empty in it and PlaceholderAPI text is left out. A block whose proxy falls (sand, gravel) keeps being a custom block: it is carried on the falling block and is a custom block again at the block of that material nearest to where it lands (while it falls, players see the plain proxy block).

**Compatibility notes.** The effects use text displays with a text opacity of 121, 122 or 123 as markers that the pack's shaders read, so another resource pack, a shader or a server pack that changes the text shader, or ordinary text with exactly one of those opacities, can clash with them. `explosion.resistant` and `piston` may do nothing with the default barrier proxy: the game treats a barrier as unbreakable by explosions and immovable by pistons, so those two options need another `proxy.block`. WorldEdit changes work with custom blocks as far as the plugin has been tried (it handles the changed blocks as other plugins do); a block pasted from a clipboard copies only its proxy block, not the custom block data.


## Troubleshooting

- Animated text effects (`text-effects`) do not show on text displays. This is a known incompatibility from when r4tshader was merged into Repack.

- **A player did not get the pack.** `/repack status` should list a published pack. Check `public-host`, the port, and the console for "Could not open the pack server". The player's client must be 1.21.4 or newer.
- **`/repack list` shows nothing.** Only `.bbmodel` files directly in `models/` count. Look at the console for errors with the file name.
- **"Build rejected".** One or more models have errors, listed in chat and the console. Fix them, or use `/repack build force` to build without those models.
- **A model looks wrong.** Warnings on build list what was dropped, such as an unsupported rotation. Textures must be embedded in the `.bbmodel`.
- **The block takes too long or too short to mine.** `breaking.time` only applies with `proxy.mode: custom`. In `vanilla` mode the proxy block's speed is used.
- **Clicking the block does the proxy's job (a menu opens).** Set `proxy.vanilla-interaction: false`, which is the default.
- **A GUI does not open or shows an error.** `/repack gui reload` prints what is wrong with each file, with the file's name. A new or changed picture needs `/repack build` before its screen shows; until then the GUI shows its title as plain text.
- **Something else is wrong.** Set `debug: true`, repeat the action, and read the console.

## Sidebar and tab list

`hud:` in config.yml draws a sidebar and a tab list (header, footer and each player's name) with placeholders. Both are off until you enable them. Text takes `&` colors, `<#rrggbb>`, `<fx:name>`, any character (an icon or a pack glyph as `"\uE000"` in quotes) and `{player}`, `{displayname}`, `{online}`, `{max}`, `{tps}`, `{mspt}`, `{ram}`, `{ram_max}`, `{ram_percent}`, `{ping}`, `{world}`, `{x}`, `{y}`, `{z}`, `{time}`, plus PlaceholderAPI's `%placeholders%`. The sidebar has up to 15 lines and is sent to each player as packets, so the server's scoreboard and players' teams are untouched. `update` is the ticks between updates; the config reloads with `/repack reload`.

If TAB or another plugin that draws the sidebar or tab list is installed, or something else shows a sidebar, Repack switches that part off for the run and tells the console and operators (`repack.admin`) what to turn off. `hud.ignore-conflicts: true` runs both anyway. Plugins can show their own with `RepackAPI.setSidebar(player, "myplugin:stats", title, lines)`, `setTabHeaderFooter` and `setTabName` (components, per player, from any thread; `clearSidebar`, `clearTabHeaderFooter`, `clearTabName` take them away). The newest plugin's content wins over older ones and over the config, which need not be enabled. It is cleared when the player leaves or the plugin named before the colon of the id disables (or pass the plugin as the first argument). `sidebarAvailable()` and `tabListAvailable()` say whether a conflicting plugin switched it off, and the setters return false then.

## Glyphs and pack conflicts

Plugins that put pictures in text do not have to keep a list of characters. `RepackAPI.registerGlyph("ethereal:coin", image)` returns a character that Repack picks: it never gives one twice, remembers it in `glyphs.yml` (so saved text keeps its picture after a restart, and the same id always gets the same character), and avoids every character the other packs on the server draw in the same font. `glyph(id)` gives the text to show it. By default glyphs are in the font `repack:glyphs`, which only Repack writes; pass `font = "minecraft:default"` for a picture that has to show without a font, as in chat. They reach players at the next build and push (`rebuildPack()`); `unregisterGlyphs("ethereal:")` when the plugin disables (the characters stay reserved for the ids).

Repack also reads the extra packs it hosts (`resource-pack.extra`, BetterModel) and tells you what clashes with its own pack: a file in both (the lower pack is replaced, and a text shader there stops the text markers, effects and animated pictures) and a character both draw in one font. They are logged after a build, listed by `/repack glyphs`, and returned by `RepackAPI.packConflicts()`. Packs that Repack does not host are not seen.

## HUD bars

A plugin that draws a HUD in text (moved to the corners by text rules, with animated pictures) needs a boss bar to carry the text. A blank bar still takes its place in the list and pushed every ordinary bar (`/tpsbar`, a boss fight) down, and a rule has to know which place the bar is in. Repack takes care of both. The pack makes the YELLOW boss bar invisible (`hud.bars.enabled`, on by default: no other plugin should use a yellow bar), `RepackAPI.showHudBar(player, "ufcore:hud") { slot -> title }` shows the bar and keeps it after the other bars, so the ordinary ones stay at the top, and `hideHudBar` removes it. The `slot` (0 to 3: how many bars the client has before it) is given to your title builder, which is asked again whenever it changes. Register the rules with `registerHudRule(id, anchor, x, y, scale, color)`, which is one text rule (of the 64 all plugins share; `textRulesLeft()` says how many are free) measured from where vanilla draws the first bar's title. Draw in `hudMarker(id, slot)`: the marker with the slot in its green channel (`F1`, `F5`, `F9`, `FD`), and the shader moves the text up 19 pixels for each slot. A picture whose `rule` is that id is shifted the same way when it is asked for with `animatedPicture(id, slot)`. Repack sends and tracks these bars itself, so a plugin keeps no list of what the other plugins show. Plugins that blank the yellow bar in a pack of their own should stop: `/repack glyphs` shows the clash.

## Client mod

Repack has an optional Fabric client mod. Nothing needs it. Before 26.3 (1.21.11, 26.1, 26.2) it also runs the shake, ripples and impact frames without Fabulous graphics. With it, players get four unbound keys (Controls, "Repack") that a server can use: Skript `on repack key press of "1":` and `on repack key release of "1":`, or the Bukkit `RepackKeybindEvent`. `RepackAPI.helperModVersion(player)` says whether a player has it.

### Cutscene editor

On 26.1 and newer, admins (`repack.admin`) with the mod bind "Open the editor" and pick or name a cutscene. The world behind the editor is the preview, from a camera of its own: hold the right mouse button to look and fly (WASD, space, shift, ctrl to go faster, the wheel for speed). `K` (or `+ Key`) adds a camera key where you are looking, at the playhead; drag keys and events along the timeline; click a key for its easing, to set it to your view, or to delete it; `Space` plays; the arrows step; `Ctrl+Z`/`Ctrl+Y` undo and redo; `Ctrl+S` saves. The versions box limits which game versions see it. A cutscene is bound to the world (it plays at its place there: the viewer is taken to it, then put back) or to the player (it plays wherever the viewer is, turned their way); pick one when creating it, or switch in Options, which keeps the shot you see. The server stages the preview for you alone: the body double and actors, BetterModel animations, and while playing the shakes and sounds (the editor hides the HUD, so titles and messages are not seen there). Commands, Skript functions and triggers never run from a preview. `E` (or `+ Add event`) adds an event at the playhead: title, message, sound, shake, impact frame, actor animation, command, trigger, Skript function or stop; select one and press `Enter` (or `Edit`) to change it. An event with several actions, and the actors themselves, are still written by hand. Terrain only shows as far as your own chunks are loaded. Comments in a file are lost when the editor saves it; the old file is kept in `backups/cutscenes`.
