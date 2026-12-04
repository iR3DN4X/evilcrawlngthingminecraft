# Evil Crawling Thing - Bedrock port notes (NeoForge 1.21.1 v1.0.3 -> Bedrock add-on v1.0.3)

The Java mod (`..\evilcrawler-neoforge-1.21.1\`, which follows xandwrp's Lua line by line) ported to the
Bedrock Script API (`@minecraft/server` 2.9.0, stable - no experiments), plain ES-module JavaScript laid
out class for class like the Java. Same 61 settings, same names, defaults, ranges and help text (plus one
Bedrock-only setting, `max_crawlers`); same Garry's Mod units (1 Hammer unit = 1/40 block), same 3 sub-steps
per tick, same seeds growing the same legs.

## Layout

| Path | What |
|---|---|
| `behavior_pack/scripts/main.js` | EvilCrawlerMod.java: the tick, the clock, every event hook (scent, hearing, victims, items, interactions) |
| `behavior_pack/scripts/crawler/{consts,body,brain,attack,eggs,crawler,who}.js` | CrawlerBody, CrawlerBrain, CrawlerAttack, CrawlerEggs, EvilCrawler (one class chain, as in Java); `who.js` = what the brain asks of players, mobs and bodies |
| `behavior_pack/scripts/{corpse,victims,egg,scent,api,marks,settings,morph,commands,items,wild_eggs,effects,debug,thrown,hud,grip}.js` | Corpse, Victims, CrawlerEgg, Scent, Evil API (Stomach/Souls/Hearing/Presence), Marks, Settings, Morph, Commands, CrawlerItems, WildEggs, Effects, Debug, Thrown, ClientSetup (HUD/view/scent view), and the seat that holds players |
| `behavior_pack/scripts/limbs.js` + `tubes.js` + `look.js` | CrawlerRenderer + Flesh: the legs, coils, bites and belly, worked out on the server and streamed to the leg entities; `look.js` = how each tube is coloured (skin + overlay tints) |
| `behavior_pack/scripts/burn.js` | Bedrock-only: lava and burning on the Java-sized box, and the flames (Java gets this from the game) |
| `behavior_pack/scripts/lib/{vec,m,blocks,trace,ents,clock,prof}.js` | Minecraft's Vec3, M.java, block shapes + the block cache, Trace.java (a script ray caster on block shapes), entity helpers, CurTime/timers, optional timing for the perf page |
| `behavior_pack/scripts/data/{mobs,kinds,skins}.js` | GENERATED: every vanilla mob's box size, families, flying and voice; each mob's body texture (both from the installed game); the leg skins' palettes (gen-rp.py) |
| `devtools/gen-mob-table.py`, `gen-rp.py`, `gen-bp.py` | regenerate the data tables, the resource pack models/animations/render controllers/textures and the generated BP entity/item files. Never hand-edit what they write |
| `devtools/render-models.py` | draws the body models with the installed game's own textures to a PNG (`py -3 -I devtools/render-models.py out.png sheep chicken ...`): check every body kind after a game update or a gen-rp change |
| `devtools/simtest/` | browser tests: `smoke.html` (24 checks) and `smoke2.html` (24) run the REAL scripts over `mcstub.js` (a Script API stand-in that validates every property write against the pack's own entity files) and the real Molang through `molang.js` (strict: an unset variable stops the expression, as in game). `perf.html?n=10&size=1` times a tick and counts native calls; `geo.html` draws the egg and a leg segment. Start the `crawler-sim` preview (port 8766) and open `/test/smoke.html` |
| `devtools/package.sh` / `deploy.sh` / `version.sh` | stage a new `.mcaddon` (own folder under `..\BEDROCK_ADDON_STAGED\`), install as dev packs, check the versions agree |

Build: `py -3 -I devtools/gen-mob-table.py`, `py -3 -I devtools/gen-rp.py`, `py -3 -I devtools/gen-bp.py`, then `bash devtools/package.sh`.

## How the crawler is drawn (Bedrock has no client code)

- The crawler entity itself is invisible: hit box (Java's, radius BodyHeight x 0.9, in 18 fixed sizes),
  seat, name tag, the thing mobs fight. It is moved to the body point every tick.
- Every tube (each leg; with `abdomen` on, each belly strand and mouth tip) is one parked
  `evilcrawler:limb` entity: 15 points along the tube, a radius at each, its look and a version number,
  packed into its 32 int properties (two 12-bit numbers per property - exact in Molang's floats; the range
  R in 5 cm steps, up to 204 blocks). The client reads one property a frame (the version, `c3`); on a new
  pose it unpacks the rest and glides the joints over as long as the server took to send it; settled, it
  does nothing. Each of the 14 segments is a regular octagonal prism (four plates 45 degrees apart); the
  last one steps down in three tiers (100 / 62 / 30 %) so the tube ends in a point (round 3: "the legs
  don't converge to a fine point" - a box can't taper, and tilted panels leave fins at the corners).
  Decoded joints match the server's to under half a centimetre in the tests.
- **Colours (round 2)**: a custom entity's render-controller `color` tint is IGNORED by the game (round 1
  drew every crawler in the texture's own pale grey, the black variant white, dyes did nothing). The
  colours are baked instead: 54 SKINS (the flesh texture coloured like a Java leg, lerp(f^3, flesh, bone)
  x shade, root to tip: default, black variant, 16 dyes, 3 shades each). On top, each half of a tube (upper
  segments 0-8, lower 9-13) gets an `overlay_color` tint, which the game does apply (creepers flash with
  it): the rage's heat, the blood stain, the belly strands' shading, and any flesh colour no skin has
  (nearest skin, tinted toward it). Skin and tints: `c0`, `c1`, `c2` (5 bits each of r, g, b, strength).
- **Fibres**: the flesh texture's fibres run along the leg (round 1 ran them across the box sides: stripes).
- Entities are never moved: a re-park spawns replacements and keeps the old ones 4 ticks (the
  zero-flash recipe found on ArachnoMod's Bedrock legs).
- Bodies (round 3): each victim is drawn with ITS OWN vanilla model, material and texture, read from the
  installed game by gen-rp.py (54 mobs + the player's default skin; anything else = a flesh four-legged
  shape). Round 2 put every texture on three shapes of this pack's own, and a texture only fits the model
  it was painted for: sheep, chickens and pigs came out scrambled. How gen-rp copies a model:
  - legacy (1.8) models stay legacy (neverRender etc. behave as in vanilla); legacy inheritance is merged
    the way the game merges it: a bone named again takes the child's fields and keeps BOTH sets of cubes
    (the woolly sheep keeps the sheared sheep's face - its wool texture has none);
  - a model with no texture size uses its texture's real size (the sheep's 64x64 TGA proves it);
  - the vanilla material comes along (the sheep's alpha is a dye mask: alpha-test cut holes in it), except
    multi-texture ones (horse armour, llama decor), swapped for one-texture ones;
  - the rest pose: the animations the mob's controllers play standing still (transitions followed,
    queries 0, adult) are evaluated and their rotations baked in - the wolf's and villagers' bodies and
    arms only take shape that way. "this" in a rotation is the running value ("90 - this" = 90). Positions
    are baked only for the wolf, blaze and guardian (POSITION_BASE), where the renders proved how they're
    written; the newest polar bear model lost its bind pose, so its body is laid down (LAY_BODY);
  - what the mob's own render controllers hide at rest (saddles, bridles, chest bags, uncrossed arms) is
    hidden through the body controller's part_visibility, by kind;
  - the copied "body" bone is renamed `ec_body` (RENAME_BONES): the game gives every model with bones named
    both "head" and "body" a root locator, `armor_offset.default_neck` (where armour sits), and all of one
    entity's models must agree on it. The 45 such vanilla models didn't, and the body entity logged 44
    "model already has a locator armor_offset.default_neck that doesn't exactly match" errors (round 3's
    content log). Round 2's own shapes had a "head" but a "torso" and logged nothing. Bodies wear no
    armour and nothing uses the locator;
  - centred on its standing bounding box (a cube rotated without a pivot turns about its own centre; a
    legacy bind_pose_rotation turns only the bone's own cubes) under the pose bones ec_root > ec_aimy >
    ec_aimp > ec_thrash > ec_lie, which lay it along the body's axis, thrash it, kick its limbs and shrink
    it as it is eaten. The server sends its scale as the victim's height over the mob type's own height.
  Tinted as it is drained (overlay tint). Eggs: the Java ellipsoid, as 15
  octagonal slices, in the Java egg colour (EGG_COLOR x its vertex brightening) on the flesh texture.

## Performance (round 2: "many of them lag the game a lot", "changing the size makes them very slow")

- **Block reads**: every getBlock is a slow native call; a size-10 crawler's legs read 609 a tick in
  round 1. Now an 8x8x8 and a 4x4x4 region are first asked whether they hold anything but air
  (`Dimension.containsBlock`), reads are cached in typed arrays per 16-block section for 30-60 ticks
  (block events forget them at once), and a block costs 2 native calls instead of 5. Size 10: ~34 native
  calls a tick. The cache no longer grows to 200,000 blocks (the content log's memory warning).
- **Legs**: a crawler far from every player (for its size) works its legs out every 2nd, 3rd or 4th tick,
  and with more than 6 drawing, the work is spread further; a tube that moved under R x 0.002 isn't re-sent.
- **Traces**: the ray-box clip no longer allocates (the game's QuickJS has no JIT).
- **max_crawlers** (Bedrock-only setting, default 10, 0 = no limit): most crawlers at once in the world,
  however they come (items, `/crawler spawn`, eggs wait, natural spawns, `/summon`). `/crawlerset max_crawlers 20`.
- Measured in a browser (V8, much faster than the game): 10 crawlers ~1.4 ms a tick; one size-10 0.7 ms.

## Deliberate differences (what Bedrock can't do, and the stand-in)

- **Settings** are saved with the world (a world dynamic property), not in `config/evilcrawler.json`.
- **Commands**: Bedrock's typed parameters can't take a word-or-number slot, so the Java `/crawler` tree is
  split: `/crawler [help|list|reset|spawn|somewhere|egg|wildegg|stomach|info|highlight|kill] [normal|black|on|off]`,
  `/crawlerset <setting> [value]` (switches 1/0), `/crawlertoggle <switch> <true|false>`,
  `/crawlercolor <#RRGGBB>`, `/crawlerpaint <#RRGGBB|reset>`, `/crawlersize <0.25-10>` (= changesize),
  `/crawlerprompt [true|false]`. Chat can't be clicked, so `/crawler info` and `highlight` print the `/tp`.
- **Highlight**: Bedrock has no glowing outline; crawlers and eggs show a yellow name tag through walls.
- **Grabbed / eaten players** ride an invisible seat with movement and dismount switched off (Java teleports
  them every tick); the struggle prompt is the action bar (JUMP box + bone bar); the closing-in vignette
  is the Darkness effect; the view while it eats you is the camera API orbiting the crawler; view punches
  and screen shake are `/camerashake`.
- **A mob kept inside a body** is removed with a record of its kind, name and health (a script can't save a
  mob into an entity the way Java stores NBT); if it gets up, that kind is summoned again with that name
  and health. Variants, equipment and owners are not kept.
- **Bodies** are drawn with each victim's own vanilla model and skin (round 3), as Java draws the victim's
  model; players' bodies wear the default skin (a pack can't use a player's skin), and variants, armour
  and other layers (a villager's clothes, a horse's markings) aren't drawn: the base texture only.
- **Scared mobs run** by being shoved away from the threat (there is no script call to send a vanilla mob
  somewhere). **"Mobs fight back"**: the crawler carries the `monster` and `irongolem` families while it
  is a foe, so golems, zombies and skeletons go for it; a script can't read or clear a mob's target.
- **Hearing**: Bedrock has no "a sound played" event, so noises come from what a script sees: explosions,
  projectiles fired, footsteps, blocks broken/placed/used, and every hit (its hurt sound).
- **Tearing through blocks** breaks them with `/setblock ... destroy` (drops and particles) after Java's
  timing; Bedrock scripts can't show the crack animation or ask a block's hardness (a small table stands in).
- **Fire on the crawler** (round 2, `burn.js`): Java's crawler burns in lava like any mob (15 s alight, 4 a
  hit, 1 a second burning, water puts it out; fire blocks never touch a noPhysics mob) and the game draws
  flames over its box. Bedrock's entity has a 0.01-block collision box, so the script does all of it on the
  Java box and draws the flames itself (particle `evilcrawler:burn`, the game's own flame atlas, sized to
  the box). Fire Aspect, flame arrows and lightning set the entity alight: picked up as burning too.
- **Natural spawns** use spawn rules (every biome, dark, weight 8, monster population) and main.js applies
  `natural_spawns`, `spawn_chance` and `spawn_cap` as each one appears. A `/summon` may count as natural.
- Block shapes are classified by id (slabs, stairs, carpets, snow, beds, fences, doors...); exotic blocks
  are full cubes or empty.

## Not seen in game yet (what to look at first)

Round 3 (bodies with each mob's own model, pointed leg tips) was confirmed by the user in game on
2026-12-03: "The bodies work now, all fixed!" Its content log showed 44 locator errors from the body entity
(harmless; fixed since by renaming the copied "body" bone, see above - that build's in-game look is the one
thing still to confirm). Round 2 was tested by the user (2026-12-03): colours, dyes, paint, crawlercolor,
lava, swimming, death, eggs, rage, dragging, taming/riding, peaceful, scent, abdomen, integration growth,
Nether and End all work; more than 10 crawlers lag their PC (hence max_crawlers and the listing's device
disclaimer). Still unchecked from round 1:
the seat height of a rider and of a grabbed player, the camera while being eaten, the action-bar prompt,
`/crawler` commands registering without the `evilcrawler:` prefix, touch-screen interact buttons, natural
spawning, XP on death, and script time per tick with several crawlers (about 0.2 ms per crawler in a
browser; Bedrock's script engine is several times slower). If the legs are invisible, turn the content log
on first (ArachnoMod's lesson): a Molang or model error says exactly what failed.
