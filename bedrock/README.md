# Evil Crawling Thing — Bedrock Edition add-on

The whole Java Edition mod (v1.0.3) as an add-on for **Minecraft Bedrock 26.40+**, written on the stable
Script API (`@minecraft/server` 2.9.0, no experiments). It's the same crawler with the same brain: the
same legs grown from the same seeds, the same numbers, and the same 61 settings, plus one of its own,
`max_crawlers`. The scripts are laid out class for class like the Java source in
[`../neoforge-1.21.1/`](../neoforge-1.21.1/). The add-on carries the Java mod's version number.

**It needs a powerful device**: a PC, a console, or a good phone or tablet. Each crawler's 8 to 12 legs are
worked out live and drawn piece by piece, and slower devices lag heavily.

**Download:** the only official source is the add-on's CurseForge page. See the root
[`README.md`](../README.md) and [`EvilCrawlingThingLicense.md`](../EvilCrawlingThingLicense.md): the same
source-available license covers this add-on (a copy is `LICENSE.md` in each pack, with Xander P.'s MIT
notice at the end).

## Layout

| Path | What |
|---|---|
| `behavior_pack/` | The entities (`evilcrawler:evil_crawler`, the invisible crawler with the hit box; `evilcrawler:limb`, one per leg; `evilcrawler:body`, a victim's body; `evilcrawler:evil_crawler_egg`; `evilcrawler:grip`, the seat that holds a grabbed player), the items (the Evil Crawler and Evil Crawler (somewhere) spawn items, the Evil Crawler Egg, the Crawler Tamer), the spawn rule and the scripts |
| `behavior_pack/scripts/crawler/` | `CrawlerBody`, `CrawlerBrain`, `CrawlerAttack`, `CrawlerEggs`, `EvilCrawler`: one class chain, as in the Java mod (and in the original Lua) |
| `behavior_pack/scripts/` | `main.js` (the tick and every event hook), the legs (`limbs.js`, `tubes.js`, `look.js`), bodies, eggs, scent, the Evil API, settings, commands, items, wild eggs, fire (`burn.js`), and `lib/` (vectors, block cache, ray tracing) |
| `resource_pack/` | The leg-tube model and its smoothing script, the body models, the egg, the flame particle, textures and the language file |
| `devtools/` | The generators, packaging and install scripts, and browser test pages (`simtest/`) |
| [`BEDROCK_PORT_NOTES.md`](BEDROCK_PORT_NOTES.md) | The full map: which Java class went where, how the legs and the bodies are drawn with no client code, performance, and every deliberate difference from the Java mod. It names the folders as they are on the author's PC: `..\evilcrawler-neoforge-1.21.1\` is `../neoforge-1.21.1/` here |
| [`CURSEFORGE_LISTING.md`](CURSEFORGE_LISTING.md) | The add-on's CurseForge description |

Much of the add-on is **generated**; edit the generators, not their output:

- `devtools/gen-mob-table.py` writes `behavior_pack/scripts/data/mobs.js` (every vanilla mob's size, families,
  flying and voice).
- `devtools/gen-rp.py` writes the resource pack's models, animations, render controllers and textures,
  plus `behavior_pack/scripts/data/{kinds,skins}.js`. A victim's body is drawn with that mob's own vanilla
  model, material and texture, so this one reads the installed game.
- `devtools/gen-bp.py` writes the generated behavior pack entity and item files.

The generators need Python 3. `gen-mob-table.py` and `gen-rp.py` read the installed game's vanilla packs (by
default from `C:\XboxGames\Minecraft for Windows\Content`; pass another path as the first argument). Their
output is committed, so you only need them after a game update. Then run `devtools/render-models.py out.png sheep
horse villager ...`, which draws the body models with the game's own textures, to check them.

## Building a release

There is nothing to compile. `bash devtools/package.sh <output dir>` zips both packs into
`EvilCrawlingThing-Bedrock-<version>.mcaddon` and checks the result against the source; with no argument
it makes a new dated folder under `../BEDROCK_ADDON_STAGED/`. `devtools/version.sh` checks that every
version in both manifests agrees.

To try the packs in game while developing, quit Minecraft and run `bash devtools/deploy.sh`: it installs
both packs as development packs under `%APPDATA%\Minecraft Bedrock\Users\Shared\games\com.mojang\` and
checks the copies against the source. Then start Minecraft again.

## Tests

`devtools/simtest/smoke.html` and `smoke2.html` (24 checks each) run the real scripts over `mcstub.js`, a
stand-in for `@minecraft/server` that checks every property write against the pack's own entity files,
and evaluate the real Molang with `molang.js`. `perf.html` times a tick; `geo.html` draws the egg and a
leg segment. Serve them from this folder, in PowerShell (the root must be a full path), with

```
powershell -File devtools\serve.ps1 -Port 8766 -Root "$PWD\behavior_pack\scripts"
```

and open `http://localhost:8766/test/smoke.html`.
