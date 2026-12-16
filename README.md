# A Little More: Endurance

Adds new ways to climb, descend, and cross terrain, with a shared stamina system.

![Three paragliders, five grappling hooks, stamina mixtures and elixirs, and a hook handle on a display wall.](docs/media/endurance-items.png)

## Features

- 🪝 **Grappling hooks.** Swing across gaps, reel yourself up to a ledge, or
  lower yourself. Jump off a taut chain to keep your momentum, or hold the
  hook in your off hand to mine while hanging.
- 🧗 **Chains wrap around blocks.** The chain bends around solid edges as
  you throw the hook or swing. Bends take up part of the chain's reach, and
  the hook can catch a block on its way down.
- ⛓️ **Five hook materials.** Copper, iron, gold, diamond, and netherite give
  the hook different reach and durability. A diamond hook keeps its
  enchantments when upgraded to netherite.
- **Replaceable grips.** Fit a soft handle to spend 20% less stamina while hanging,
  or a stabilizing handle to steady your aim when you stop steering. At a smithing
  table, leave the template empty and place the hook and replacement in the other
  two slots. The old grip is lost.
- ✨ **Hook enchantments.** Long Reach extends the chain, Agility lets you
  reel in faster, and Gentle Touch protects fragile blocks from the hook.
- 🪂 **Three paragliders.** Basic, Woven, and Reinforced Gliders slow your
  fall and can fold or reopen in midair. Woven and Reinforced Gliders can
  gain height in updrafts from fire, lit campfires, or supported active geysers.
  Hold Left Ctrl to descend through an updraft without folding the canopy.
- ⚡ **Shared stamina.** Sprinting, swimming, climbing, gliding, and hanging
  from a hook use the same bar. Recover stamina on solid ground, or turn
  stamina off in the mod settings. A sound warns you when about three seconds
  remain while hanging or gliding.
- 🧪 **Stamina elixirs.** Energizing Elixirs restore stamina. Enduring Elixirs
  give you extra stamina for a short time. You can make both over a campfire.
- ⚙️ **Optional integrations.** Recover stamina on **Create** chain conveyors
  and hook onto moving blocks with **Sable**. Add **Create Aeronautics**
  alongside both to use stamina when hanging from handles or riding ropes.
  Hooks, loose parts, chains and thrown heads use flat sprites. Install
  **Held Models** on the client to enable 3D hooks, parts and folded gliders.
  Each hook setting also controls its chain and thrown head. Open gliders
  keep their flight model in either mode.

[Glider descent chart](docs/media/glider-descent.svg)

## Play

**Minecraft 1.21.1 · NeoForge 21.1.248 · Java 21.** Install the mod on both the
client and server for multiplayer. Find the gear in the
**A Little More: Endurance** Creative tab.

[Player guide](https://alittlemore-craft.github.io/docs/en/mods/endurance/) · [Gallery](https://alittlemore-craft.github.io/docs/en/mods/endurance/gallery/) · [Stamina settings](https://alittlemore-craft.github.io/docs/en/mods/endurance/configuration/) · [Integrations](https://alittlemore-craft.github.io/docs/en/mods/endurance/integrations/)

## Equipment add-ons

Register a [HookItem](src/test/java/testhook/SlateHooks.java) or
[GliderItem](src/test/java/testwing/SkyWings.java) through your own item register
on both sides. The examples build separately with
`./gradlew testhookJar testwingJar` into `build/test-addons/`.

- Give the hook its own head item, repair predicate, reach and enchantability.
  The head model renders in the `none` display context during a throw. The server
  calls `canAttach` on eligible blocks before spending durability. Keep the filter
  free of side effects. Use the [hook tag, recipe and model predicate](src/test/addons/testhook)
  to integrate enchantments, assembly and the deployed grip.
  In model overrides, `endurance:grip` is 0 for standard handles, 0.5 for
  soft handles and 1 for stabilizing handles. For a custom deployed model,
  center the grip at (8, 4, 8) and the chain socket at (8, 9.2, 8).
- Supply a [standalone open canopy model](src/test/addons/testwing) with the
  bar centered at (8, 5, 8). Positive `verticalSpeed` means lift. Use the same
  deterministic response on both sides. Endurance handles steep descent,
  emergency openings, player tracking and stamina. If you register your own
  client item extension, supply the arm pose in that extension.

## Credits

Endurance is released under [GPL-3.0-or-later](https://www.gnu.org/licenses/gpl-3.0.html).
Tictim's [Paragliders](https://www.curseforge.com/minecraft/mc-mods/paragliders)
inspired Endurance's stamina system and paragliders.
Hook recycling, loot, enchantment definitions and the fragile-block tag adapt
MIT-licensed content from [Yori3o's Grappling Hooks](https://modrinth.com/mod/yori3os-grappling-hooks).
See the [hook provenance and credits](https://github.com/alittlemore-craft/endurance/blob/main/src/main/resources/META-INF/licenses/HOOK-CONTENT.md).
