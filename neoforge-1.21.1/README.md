# Evil Crawling Thing

A procedural, IK-legged horror for Minecraft that hunts you by sight, sound and scent, grabs you and
drags you off to eat you. A port of the Garry's Mod addon
[Evil Crawling Thing](https://steamcommunity.com/sharedfiles/filedetails/?id=3818771209) by
Xander P. (xandwrp) to Minecraft Java Edition, by **iR3DN4X**.

- **Minecraft 1.21.1, NeoForge 21.1.x, Java 21.** One jar, nothing else needed.
- Download: CurseForge (the only official source).

## What's in here

| Path | What it is |
| --- | --- |
| `src/main/java/com/ir3dn4x/evilcrawler/` | Settings and `/crawler` commands, scent, hearing, victims, the creature generator (`Morph`), iR3DN4X's Evil API (`Presence`, `Souls`, `Stomach`) |
| `.../entity/` | The crawler, split like the original's Lua: `CrawlerBody` (init.lua), `CrawlerBrain` (sv_brain.lua), `CrawlerAttack` (sv_attack.lua), `CrawlerEggs` (sv_eggs.lua), `EvilCrawler`; plus `Corpse` (the ragdoll), `CrawlerEgg`, `WildEggs` |
| `.../client/` | The leg renderer (cl_init.lua), flesh tubes (cl_flesh.lua), bodies, eggs, the struggle HUD and views |
| `.../mixin/` | One camera mixin for the "being eaten" and pilot views |
| `src/main/resources/` | Textures (the original's flesh), language, the spawn entry for every biome, tags, licence |
| `PORTING_NOTES.md` | Which Lua file went where, units, and every deliberate difference from Garry's Mod |

## Building

No Gradle wrapper is checked in; any Gradle 8.10.x with JDK 21 works:

```
gradle build          # jar in build/libs/
gradle runClient      # a dev client with only this mod
```

On Windows, `run-test-client.ps1` finds JDK 21 and Gradle by itself and starts the same dev client.

## License

Source-available, not open source: see [LICENSE.md](LICENSE.md) (free to play, no commercial reuse, no ports,
no rehosting). The original Garry's Mod addon is MIT-licensed by Xander P.; his notice is included in
`LICENSE.md` as that license requires.
