# Evil Crawling Thing — the Garry's Mod horror, in Minecraft 🕷️

**It sees you, hears you and follows your scent, then this lightning-fast, wall-crawling horror
from Garry's Mod drags you off to eat.** A port of the Garry's Mod addon
**[Evil Crawling Thing](https://steamcommunity.com/sharedfiles/filedetails/?id=3818771209)** by
**Xander P. (xandwrp)** to Minecraft Java Edition (NeoForge 1.21.1) and Bedrock Edition (an add-on), by
**iR3DN4X**.

Every crawler grows from a seed — 8 to 12 legs of 3 to 5 segments, solved live with real **FABRIK
inverse kinematics** and drawn as flesh, so no two look or move alike. It clings to floors, walls
and ceilings, ducks under low ones, squeezes through vents, swims, and darts at up to ~27 blocks a
second. It **sees** you (crouching halves it, a torch in your hand doubles it), **hears** footsteps,
doors and explosions through walls, and follows the **scent trail** you leave behind. When it
reaches you, a leg coils around you: mash **JUMP** to fight free, or it bites (8 hearts before
armour), drags you off to a lair and eats you. It eats mobs too, and spits out the bones.

Hurt it and it runs, hides and comes back. Six hits and it **rages**; six more in the rage **knock
it out**, and six from players **finish it** — or simply beat down its 100 health. It **learns**:
dodge it, outrun it or slip its grip, and the crawler that finally eats you learns those tricks.
It spawns in the dark in **every dimension** — the Overworld, the Nether, the End and modded ones —
one in four is the **black variant**, and its **eggs** turn up in hidden corners and hatch.

**Tame one and ride it.** Right-click a crawler with the **Crawler Tamer** (a scrap of pale flesh, in
the creative tab) and it follows you around, never attacking anyone; right-click it with an empty
hand to climb on — **W/A/S/D in any direction, the mouse steers**, and it carries you up walls.
**`/crawler highlight`** makes every crawler and egg glow yellow through walls and lists exactly where
each one is. All **61 settings** are live chat commands under `/crawler`, saved to
`config/evilcrawler.json`.

**Current version: 1.0.3** (Java and Bedrock) — taming and riding (in place of the original's pilot
mode), `/crawler highlight`, and creative players no longer interrupt its meals. The full changelog is
at the end of [`CURSEFORGE_LISTING.md`](CURSEFORGE_LISTING.md).

**Bedrock Edition:** the whole mod, ported as is, as an add-on for Minecraft Bedrock 26.40+ (no
experiments) — source in [`bedrock/`](bedrock/). Its settings (the same 61, plus `max_crawlers`) are
saved with each world. **It needs a powerful device**: a PC, a console, or a good phone or tablet.

> ⚠️ **Horror & arachnophobia warning** — it's built to scare you: the movement is realistic on
> purpose, and it eats its prey with plenty of blood. The [CurseForge listing](CURSEFORGE_LISTING.md)
> has the switches that tame it.

**Download:** the only official sources are the mod's **CurseForge pages** (Java and Bedrock) — files
found anywhere else may be modified or malicious.

## Repository layout

One folder per edition: the Java mod, a self-contained Gradle project, and the Bedrock add-on:

| Folder | Loader | Minecraft | Java | Toolchain |
|---|---|---|---|---|
| [`neoforge-1.21.1/`](neoforge-1.21.1/) | NeoForge 21.1.x | 1.21.1 | 21 | ModDevGradle 2.0.141, Gradle 8.10.2 |
| [`bedrock/`](bedrock/) | Bedrock add-on (behavior + resource pack) | Bedrock 26.40+ | — | Script API `@minecraft/server` 2.9.0 (stable); Python 3 generators |

Also here:

- [`CURSEFORGE_LISTING.md`](CURSEFORGE_LISTING.md) — the mod page's full description: every
  feature, command and setting.
- [`neoforge-1.21.1/README.md`](neoforge-1.21.1/README.md) — a map of the source, which is split
  the way the original's Lua is (`CrawlerBody` = init.lua, `CrawlerBrain` = sv_brain.lua,
  `CrawlerAttack` = sv_attack.lua, `CrawlerEggs` = sv_eggs.lua, the renderer = cl_init.lua).
- [`neoforge-1.21.1/PORTING_NOTES.md`](neoforge-1.21.1/PORTING_NOTES.md) — which Lua file went
  where, the units (40 Hammer units = 1 block), and every deliberate difference from Garry's Mod.
- [`bedrock/README.md`](bedrock/README.md) — the add-on's layout, its generators, and how to build and
  test it; [`bedrock/BEDROCK_PORT_NOTES.md`](bedrock/BEDROCK_PORT_NOTES.md) — which Java class went where,
  how the legs and bodies are drawn with no client code, and every difference from the Java mod;
  [`bedrock/CURSEFORGE_LISTING.md`](bedrock/CURSEFORGE_LISTING.md) — the add-on's page description.
- [`EvilCrawlingThingLicense.md`](EvilCrawlingThingLicense.md) — the license (see below).

**On the code:** plain Java on purpose, so the jar needs nothing but NeoForge — no Kotlin, no API
mod. The parts of the Evil API the crawler uses are built in, as iR3DN4X's Evil API (`Presence`,
`Souls`, `Stomach`). The brain runs on the server and the legs are drawn on each client, so
multiplayer needs the jar on both.

## Building

The project builds on its own with Gradle (no wrapper script is committed). Use **JDK 21** and
**Gradle 8.10.x**:

```
# from the repo root
gradle -p neoforge-1.21.1 build       # jar in neoforge-1.21.1/build/libs/
gradle -p neoforge-1.21.1 runClient   # a dev client with only this mod
```

On Windows, [`neoforge-1.21.1/run-test-client.ps1`](neoforge-1.21.1/run-test-client.ps1) finds
JDK 21 and Gradle by itself and starts the dev client.

**Runtime dependencies:** none — just NeoForge 21.1.x on Minecraft 1.21.1.

**Bedrock:** there is nothing to compile. `bash bedrock/devtools/package.sh <output dir>` zips both packs
into `EvilCrawlingThing-Bedrock-<version>.mcaddon` and checks it against the source;
[`bedrock/README.md`](bedrock/README.md) covers the generators, the dev install and the tests.

## License — source-available, NOT open-source

This code is published for transparency, learning, and add-on development. It remains under a
**source-available custom license**: free to play, free to read — but **no commercial reuse, no
ports/re-releases, and no rehosting of the mod files**. Add-on mods, resource/language packs,
modpacks (with acknowledgment), and monetized videos are all welcome. Read
[`EvilCrawlingThingLicense.md`](EvilCrawlingThingLicense.md) for the exact terms before reusing
anything. The same license covers the Bedrock add-on.

The Garry's Mod originals are **MIT-licensed by Xander P.**; his copyright and permission notice
is reproduced at the end of [`EvilCrawlingThingLicense.md`](EvilCrawlingThingLicense.md), and
travels inside the jar and both Bedrock packs (as `LICENSE.md`), as the MIT License requires. It
covers his original work; it does not make this port MIT.

## Credits

- **[Xander P. (xandwrp)](https://github.com/xandwrp)** — creator of the Garry's Mod addon
  **[Evil Crawling Thing](https://steamcommunity.com/sharedfiles/filedetails/?id=3818771209)**
  ([source](https://github.com/xandwrp/evil-crawling-thing-gmod)) and the
  **[Evil API](https://steamcommunity.com/sharedfiles/filedetails/?id=3823740816)**
  ([source](https://github.com/xandwrp/gmod-evil-api)) this mod is ported from. Every leg, every
  sense and every decision the crawler makes is his design. Support him on
  **[Ko-fi](https://ko-fi.com/xandwrp)**.
- **The original addon's community** — the Workshop players whose feedback shaped the crawler,
  among them Nieop, who coded the eggs; every one of them is named in
  [`EvilCrawlingThingLicense.md`](EvilCrawlingThingLicense.md).
- **iR3DN4X** — mod author: the Minecraft ports (Java and Bedrock), and the Minecraft additions —
  100 health and an armour-reduced 8-heart bite, experience on death, `/crawler changesize`, the black variant,
  natural spawning in every dimension, wild eggs, taming and riding (the Crawler Tamer),
  `/crawler highlight` and exact positions in `/crawler info`, the `drag_prey` switch, dye painting,
  and every setting as a chat command.
