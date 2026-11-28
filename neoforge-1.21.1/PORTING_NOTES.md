# Evil Crawling Thing - port notes (Garry's Mod -> NeoForge 1.21.1)

Source: the two Garry's Mod addons by Xander P. (xandwrp), the crawler and its Evil API, identical to
GitHub xandwrp/evil-crawling-thing-gmod @ 7a58935 and xandwrp/gmod-evil-api @ e1f1cb9, both MIT. In
this mod the Evil API parts are iR3DN4X's Evil API.

## Added in Minecraft (not in the original)
- Black variant (`black_chance`, 25%), natural spawning in the dark in every dimension (`natural_spawns`,
  `spawn_chance`, `spawn_cap`, biome modifier `evil_crawler_spawns.json`), wild eggs (`wild_eggs`,
  `wild_egg_minutes`), `/crawler spawn black`, `/crawler wildegg`.

## Where each Lua file went

| Lua | Java |
|---|---|
| `sh_settings.lua` (+ the Evil API `sh_settings`, `sh_presence` rows) | `Settings.java`, `Commands.java` (`/crawler`) |
| `sh_morph.lua`, `sh_ik.lua` | `Morph.java` (same RNG and call order: a seed grows the same legs) |
| `shared.lua` | `entity/CrawlerBody.java` (acts, parts, NetworkVars as synced data) |
| `init.lua` | `entity/CrawlerBody.java` (SenseSurface, Headroom, SafeMove, Crawl), `entity/EvilCrawler.java` (Initialize, Think) |
| `sv_brain.lua` | `entity/CrawlerBrain.java` |
| `sv_attack.lua` | `entity/CrawlerAttack.java` |
| `sv_eggs.lua` | `entity/CrawlerEggs.java` |
| `evil_crawler_egg/*` | `entity/CrawlerEgg.java`, `client/EggRenderer.java` |
| `evil_crawler_loose.lua` | `CrawlerItems.letLoose` (item "Evil Crawler (somewhere)", `/crawler somewhere`) |
| `sv_scent.lua` | `Scent.java`, `net/Net.showScent` |
| `sv_hearing.lua` | `Hearing.java` + the hooks in `EvilCrawlerMod` |
| `sv_victim.lua` | `Victims.java`, `entity/Corpse.java` (the ragdoll) |
| `sh_struggle.lua`, `cl_struggle.lua` | `CrawlerAttack.struggled`, `client/ClientSetup` (HUD, input, views), `mixin/CameraMixin` |
| `cl_init.lua`, `cl_flesh.lua` | `client/CrawlerRenderer.java`, `client/Flesh.java` |
| `cl_scent.lua` | `client/ClientSetup.showScent` |
| `cl_remains.lua` | partly: a body shrinks and darkens as it's eaten (no stump meshes yet) |
| `cl_stomach.lua` + Evil API `sv_stomach`, `cl_stomach` | `Stomach.java`, `/crawler stomach` (chat, not a window) |
| Evil API `sv_soul.lua` | `Souls.java` |
| Evil API `sh_presence.lua` | `Presence.java` |
| Evil API `sh_claim`, `sh_freeze`, `sh_mash`, `sh_pose`, `sv_down`, `sv_hitbox`, `cl_down`, `cl_mash`, `cl_pose` | not used by the crawler (they serve the API's other entities) |

## Units and time
- 1 Hammer unit = 1/40 block (the 72-unit player is 1.8 blocks), so every distance keeps its size next
  to the player. Constants stay in units in the code and are multiplied by `M.U`.
- Garry's Mod thinks ~66 times a second; the crawler runs 3 sub-steps per Minecraft tick (60/s).
- CurTime() = server game time in seconds.

## Deliberate differences (Minecraft-side choices)
- **Health**: 100 hit points (`health`). It still flees, rages, gets knocked out and can be finished
  off by hits exactly as the original; running out of health also kills it. `killable 0` keeps it alive.
- **Death**: it curls up, rots away for ~1 s and vanishes; it drops only experience (`xp`, 50).
- **Damage**: `damage` = 8 hearts (pre-armour mob attack) for: winning the struggle (the original
  turned you into a ragdoll there), every rip while it eats you, and the burning grab of a rage (the
  original incinerated outright). Nips while it holds you are the original's 2 of 100 health (0.4).
- **Size**: `size` goes 0.25-10; `/crawler changesize` also resizes the living ones.
- **Props**: "tears through props" breaks blocks in the `evilcrawler:tearable` tag (glass, panes,
  leaves, wool, planks/slabs/stairs/fences, beds, iron bars...) while chasing, if mobGriefing allows.
  "Throws props" flings loose entities (items, boats, minecarts, armour stands, falling blocks, TNT).
- **Doors**: wooden and iron doors, trapdoors and fence gates are forced open.
- **Ragdolls**: a `body` entity stands in; it shows the victim's own model or the player's skin.
- **NPCs**: Minecraft mobs. Edible = walking mobs 0.75-2.5 blocks tall and up to 1.5 wide.
  `npcs_fight`: hostile mobs and golems target it.
- **Hearing**: Minecraft sounds of volume >= 0.9 (block, hostile, neutral, player sounds), projectiles
  fired (the gunfire), explosions, footsteps.
- **Flashlight**: holding a light-giving block (torch, lantern...) or glowing.
- **god mode / noclip / notarget**: creative, spectator. **ai_disabled**: the crawler's NoAI tag.
- **Sounds**: Half-Life 2's are Valve's; Minecraft sounds stand in.
- **Egg**: drawn as an ellipsoid of the melon's size, right click picks it up, the item puts it down.
- **Pilot**: the eaten player stays alive but hidden inside it and drives; hold sneak to let go (they
  die then and respawn), instead of use.
- **Stomach view**: `/crawler stomach` prints it in chat.
