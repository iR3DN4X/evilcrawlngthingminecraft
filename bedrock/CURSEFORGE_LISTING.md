# Evil Crawling Thing — Bedrock Edition

(Yes, _THE_ crawling thing from Garry's Mod — now on Bedrock)

***

Something with too many legs is crawling in the dark. It **sees** you, **hears** you, and **smells the trail you left**. It closes the distance at **27 blocks a second**, coils a leg around you, and drags you off somewhere quiet to eat you. A faithful port of the Garry's Mod addon **[Evil Crawling Thing](https://steamcommunity.com/sharedfiles/filedetails/?id=3818771209)** by **Xander P. (xandwrp)**, brought to Minecraft Bedrock Edition by **iR3DN4X**: the whole Java Edition mod, ported to Bedrock, everything included.

***

## ⚠️💻 A POWERFUL DEVICE IS NEEDED 💻⚠️

**Evil Crawling Thing is heavy.** Every one of a crawler's 8 to 12 legs is worked out live, many times a second, and drawn as its own piece, so a single crawler is far more work for your device than any vanilla mob.

*   **Play it on a PC, a console, a good phone or a good tablet.** Those handle it well.
*   **It will lag heavily on slower devices** (older or budget phones and tablets), especially with several crawlers at once.
*   **At most 10 crawlers can exist at once** by default, however they come (spawn items, commands, eggs, natural spawns). If your device struggles, lower it: `/crawlerset max_crawlers 5`. On a strong device you can raise it, at your own risk: more than 10 at once is heavy even for a good PC. `0` removes the limit.
*   One big crawler (`/crawlersize 10`) runs fine on its own; many big ones at once do not.

***

## ⚠️🕷️ HORROR & ARACHNOPHOBIA WARNING 🕷️⚠️

**This add-on is built to scare you.** **Please read before installing.** The crawler is not a blocky vanilla mob: its 8 to 12 legs are worked out by **live inverse kinematics**, so it twitches, scurries and plants every foot like something alive — the exact kind of movement arachnophobia responds to. It also:

*   **hunts you** — by sight, by sound and by **scent**; hiding behind a wall doesn't wipe your trail;
*   is **fast** — it darts at up to ~27 blocks per second, faster than any sprint;
*   **clings to walls and ceilings** — and drops on you from above;
*   **grabs you** — you have a few seconds to fight free before it drags you off and **eats you** (with plenty of blood);
*   **spawns in the dark everywhere** — caves, the Nether, the End — and its **eggs turn up in hidden corners**.

🕸️There is no "cute mode." If that's a problem for you or the people you play with, start with `/crawlerset attack_players 0` (it leaves players alone), `/crawlerset natural_spawns 0` (no wild spawns) or `/crawlerset spawn_chance 25` (rarer). You have been warned. 🕸️

***

You hear it before you see it: a skittering, clicking rush somewhere in the dark. Then it's in front of you — a knot of flesh-coloured legs, every one of them moving on its own.

Evil Crawling Thing adds a procedurally animated predator that **thinks**. It roams, listens, sniffs out trails, stalks, hunts and chases with a real state machine; it remembers where it last saw you, routes around walls, forces doors, squeezes through vents, leaps gaps, and tears through glass and wood when it's after you. When it's hurt it runs and hides — and comes back. Hurt it enough and it snaps into a **burning rage**. Beat it down in that rage and you can **knock it out** — and finish it.

It's the Garry's Mod crawler, line for line: the same legs grown from the same seeds, the same brain, the same numbers — the same as the Java Edition mod.

***

## 🩸 How it plays

**In survival, it's a predator.** A crawler spawns in the dark (or hatches from an egg hidden in some corner) and goes hunting:

1.  **It finds you.** It catches sight of you, hears your footsteps, doors and explosions, or picks up the scent trail you leave behind, and follows it.
2.  **It closes in.** Darting and freezing, stopping to stare, then rushing: along floors, up walls, across ceilings, through vents and doors.
3.  **It grabs you.** A wind-up, a lunge, and a leg coils around you. **Mash JUMP** (the jump button on a touch screen) to fight free before the bar runs out.
4.  **If it wins,** it bites and carries you somewhere quiet to eat you, a bite at a time — unless a friend hurts it first, which makes it drop you and run.
5.  **You fight back.** Hit it and it runs and hides, then comes back for you. Six hits in half a minute and it **rages**: glowing, burning, throwing things. Six more during the rage **knock it out**, and six more **finish it**. Or simply beat down its 100 health.

It hunts mobs the same way: villagers, animals and monsters are grabbed, carried off and eaten, and the bones spat out.

**In creative, it's a sandbox.** Like any mob, it ignores players in creative: it won't hunt you, and it won't mind you standing right next to it while it eats or lays an egg. Spawn crawlers and eggs from the creative inventory or with commands, **tame one and ride it**, find them all with `/crawler highlight`, and tune every one of its 62 settings live.

***

Evil Crawling Thing runs on:

| Edition | Version | Requires |
| --- | --- | --- |
| **Bedrock** | **26.40 or newer** | Nothing else — one `.mcaddon` (a behavior pack and a resource pack). **No experiments.** Works with **Vibrant Visuals**. **A powerful device** (see above) |
| **Java** | 1.21.1 (NeoForge) | The Java Edition mod of the same name |

***

## 🕷️ Features

*   **A body that's never the same twice.** Every crawler grows from a seed: 8–12 legs of 3–5 segments, each with its own length, thickness, stride and twitch. The legs are solved live with FABRIK inverse kinematics, step in a real gait (neighbours never lift together), arch, wobble, curl and reach. No canned animations at all.
*   **Floors, walls and ceilings.** It reads the surface around it with dozens of probes and turns to cling to whatever it's on — it walks up walls, hangs from ceilings and wraps around edges. Low ceiling? It **ducks**. A one-block crawlspace or vent? It **squeezes** through after you. Water? It **swims**, in strokes. Lava? It **burns**, like any mob.
*   **Senses.** **Sight** builds up — at first it only _glimpses_ you and stops to stare; stay in view and it's _sure_. Crouching halves how well it sees you; a torch or lantern in your hand doubles it; invisibility hides you like it hides you from any mob. **Hearing**: footsteps, block sounds, doors, arrows you fire, explosions — through walls, muffled. **Scent**: everyone leaves a trail that fades over minutes; sprinting, bleeding and fear make it stronger, sneaking makes it faint. It follows trails, picks them back up, and retraces its steps when it loses one.
*   **The hunt.** Roam → listen → search → track → chase → hunt, each with its own stop-start rhythm. It goes to where it last saw you, takes a hunch now and then about where you are (`hunter`), **leaps** gaps, **drops on you from the ceiling**, reroutes around walls and finds the gap in them, **forces doors open (iron ones too)**, and when it's chasing someone it **tears through glass, panes, leaves, wool and wooden blocks** in its way (only with `mobGriefing` on).
*   **The grab.** A wind-up, a lunge, and a leg coils around you. **Mash JUMP** to fight free — a bar shows how close you are, and the coil gets tighter every time you've escaped lately. Break free and it reels back, stunned. Fail, and it bites (**8 hearts**, reduced by armour like any mob's bite), drags you off to a lair and eats you, a bite at a time, while the view pulls out to watch. **Your friends can save you**: hurt it and it drops you and runs.
*   **It eats mobs too.** Villagers, zombies, skeletons, animals — anything that walks and fits. It carries them off kicking and screaming to somewhere quiet, eats them part by part over about half a minute, and **spits out the bones**. Every body is drawn with **that mob's own model and skin**. A player in survival coming close makes it pick the meal up and carry it off again (`/crawlertoggle drag_prey false` makes it eat right where it caught it instead). The smell of a fresh death draws it in from far away, and it comes back for meals it was chased off.
*   **Fighting back.** It runs and hides after it's hurt, then comes back. Six hits in half a minute and it **rages**: its legs glow, it burns whoever it grabs and flings them away, and it throws loose things at you (items, boats, minecarts, TNT). Six hits during the rage **knock it out cold** — and six more from players **kill it**. It also has **100 health** like a proper Minecraft boss, so it can simply be beaten down too. It **learns**: dodge it, outrun it or slip its grip, and the crawler that finally eats you learns those tricks.
*   **Death.** It curls up, rots away in a couple of seconds and is gone. It drops **only experience**.
*   **Spawns like a monster, everywhere.** It spawns on its own in the dark, following the same light rules as any hostile mob, **in every dimension**: the Overworld, the Nether and the End. Natural ones despawn like monsters when nobody's around; there's a cap per dimension (`spawn_cap`, 3).
*   **The black variant.** One in four is **black** — the same thing in black, its leg tips dark bone instead of pale (`black_chance`).
*   **Eggs.** **Wild eggs** turn up in dark, hidden, sheltered corners near players and hatch after a minute (`wild_eggs`). Find one first and you can **break it** (bones and a dead hatchling spill out), **knock it off** the wall, or **pick it up** and put it somewhere else. Bones that touch an egg **feed it** — it hatches 30 seconds sooner. Crawlers can also lay their own after a meal (`eggs`, off by default), choosing secluded nests; there's a population cap.
*   **Other creatures react.** Mobs are scared of it and flee; hostile mobs and golems attack it (`npcs_fight`). Knock it out and everything nearby scatters.
*   **Optional modes from the original:** a stomach with a mouth underneath it (`abdomen`), **integration** mode (it takes bodies in whole, keeps them, swells and gets sharper with each one), growth with every meal (`grow`), and visible scent trails (`show_scent`).
*   **Tame it and ride it.** Use the **Crawler Tamer** (a scrap of pale flesh, in the creative inventory under Equipment) on a crawler and it's yours: it **follows you around**, never goes for players or mobs, and mobs leave it alone. Use it with an **empty hand to climb on** and ride it like a horse: **all four movement keys move it in any direction and the camera steers** (it turns to face wherever you look, and can strafe sideways), sneak to get off. Drive it at a wall and it **climbs the wall with you on its back** (`ride_speed`, 12 blocks a second). A tamed crawler is yours for good (it's saved with the world), lays no eggs and doesn't count toward the natural spawn cap.
*   **Any size.** From a quarter of its Garry's Mod size to ten times it (`/crawlersize`, which resizes the ones already out too), and it can keep growing with every meal (`grow`, up to `grow_max`).
*   **Find them.** `/crawler highlight` puts a **yellow name tag over every crawler and egg, visible through walls**, and lists exactly where each one is, with a ready-made `/tp` line for each; `/crawler info` gives the nearest one's exact x, y, z.
*   **Paint it.** Use any dye on it, or `/crawlerpaint #RRGGBB`. The default flesh colour is a setting too (`/crawlercolor #RRGGBB`).
*   **Fully configurable, live.** All **62 settings** can be changed with commands, saved **with each world**, with defaults, ranges and help in game.

***

## 🎮 Commands

Every command needs **cheats on** and operator rights, except `/crawlerprompt`, which is for every player. Tab-completion knows every command and every setting name. (If Minecraft doesn't recognise `/crawler`, every command also works with the add-on's prefix: `/evilcrawler:crawler`.)

**Help and settings**

| Command | What it does | What it's for |
| --- | --- | --- |
| `/crawler help` | Lists every command | A quick reminder in game |
| `/crawler list` | Every setting and its value | Seeing how your world is set up |
| `/crawlerset <setting>` | What that setting does, its value, its range and its default | Reading the help for one setting |
| `/crawlerset <setting> <value>` | Changes it — live, for everyone, and saved with the world at once. Switches take `1` or `0` | Tuning anything: see **Settings** below |
| `/crawlertoggle <switch> <true\|false>` | Turns an on/off setting on or off | The switches, by name |
| `/crawler reset` | Every setting back to its default | Starting over |

**Bringing crawlers in**

| Command | What it does | What it's for |
| --- | --- | --- |
| `/crawler spawn [normal\|black]` | A crawler on the block you're looking at (up to 64 blocks away) — floor, wall or ceiling — facing you. Leave the variant out and it rolls as usual | Putting one exactly where you want it, or picking the black variant |
| `/crawler somewhere` | One turns up somewhere nobody can see, as far from everyone as it can | A real ambush: you know it's out there, not where |
| `/crawler egg` | An egg on the block you're looking at, glued on if it's a wall or ceiling. It hatches in a minute (`egg_time`) | A nest, or a crawler that turns up a minute from now |
| `/crawler wildegg` | Hides a wild egg in a dark, hidden, sheltered spot 20–56 blocks from you (try underground if there's none) | Trying wild eggs without waiting for one |
| `/crawlersize <0.25-10>` | Sets the size of new crawlers **and** resizes the ones already out (1 = the Garry's Mod size) | Tiny skitterers or a house-sized horror |

**Finding and inspecting**

| Command | What it does | What it's for |
| --- | --- | --- |
| `/crawler highlight [on\|off]` | Every crawler and egg shows a **yellow name tag through walls**, for everyone, and chat lists where each one in your dimension is — nearest first, exact x, y, z, with a `/tp` line for each — and how many there are in the other dimensions. `/crawler highlight off` turns it off | Finding a crawler that got away, or the eggs that turned up |
| `/crawler info` | The nearest crawler's state (what it's doing and thinking), health, size, hunger, anger and goal; whether it's black, natural, tamed or ridden; and its **exact position**, with a `/tp` line | Seeing what it's up to, and where |
| `/crawler stomach` | What the nearest crawler has eaten — each victim, how much of them, how long ago — and the tricks it has learned from the players it ate | Checking its meals and what it has learned |

**Changing and clearing**

| Command | What it does | What it's for |
| --- | --- | --- |
| `/crawlerpaint <#RRGGBB\|reset>` | Paints the nearest crawler; `reset` gives it back its own colour. A dye on it does the same | Telling crawlers apart, or a look of your own |
| `/crawlercolor <#RRGGBB>` | The flesh colour of every crawler that isn't painted (the `flesh_color` setting) | A different-coloured horror everywhere |
| `/crawler kill` | Removes every crawler in every dimension (eggs stay) | Clearing the world |

**Just for you (any player)**

| Command | What it does | What it's for |
| --- | --- | --- |
| `/crawlerprompt [true\|false]` | Shows or hides **your own** mash-JUMP prompt; remembered for you | A cleaner screen, or recording a video |

***

## ⚙️ Settings

Settings are **saved with each world** (every world has its own), and every value can be changed in game with `/crawlerset <setting> <value>` (switches: `1`/`0`, or `/crawlertoggle <switch> true|false`) — it applies at once and saves. Distances marked "units" are the original's Hammer units: **40 units = 1 block**.

**Who it hunts**

| Setting | Default | Range | What it does |
| --- | --- | --- | --- |
| `attack_players` | on (1) | 0 / 1 | **Goes for players.** Crawlers go for players too. At 0 they leave players alone entirely |
| `attack_npcs` | on (1) | 0 / 1 | **Goes for mobs.** Crawlers hunt and eat mobs too. At 0 they only go for ones that hurt them |
| `npcs_fight` | on (1) | 0 / 1 | **Mobs fight back.** Hostile mobs and golems treat crawlers as enemies and attack them |
| `hunter` | 0 | 0 - 5 | **Hunter.** How often a hungry crawler gets a hunch where a player is and goes to look. Higher is more often and closer. At 0 it only finds you on its own |
| `sight_range` | 4000 | 0 - 10000 | **Sight range.** How far crawlers can see (Hammer units; 40 = one block) |
| `hearing` | 1 | 0 - 5 | **Hearing.** How far crawlers hear explosions, arrows, running and other loud sounds. At 0 they're deaf |

**Getting about**

| Setting | Default | Range | What it does |
| --- | --- | --- | --- |
| `burst` | 1100 | 100 - 3000 | **Dart speed.** Top speed of a dart (Hammer units per second; 40 = one block) |
| `open_doors` | on (1) | 0 / 1 | **Opens doors.** Crawlers force doors open, locked or not |
| `squeeze` | on (1) | 0 / 1 | **Squeezes through gaps.** Crawlers shrink down to follow through vents, crawlspaces and low holes |
| `tear` | on (1) | 0 / 1 | **Tears through things.** Crawlers chasing someone rip through glass, panes, leaves, wool and wooden blocks in their way (when mobGriefing is on) |
| `throw` | on (1) | 0 / 1 | **Throws props.** Raging crawlers, and ones being run off, fling loose things (items, boats, minecarts, armour stands, TNT) at whoever's after them |

**Grabbing and eating**

| Setting | Default | Range | What it does |
| --- | --- | --- | --- |
| `damage` | 8 | 0 - 100 | **Bite damage (hearts).** Hearts each bite takes off a player before armour: when it wins the struggle, every bite while it eats you, and the burning grab of a rage. Armour, enchantments and difficulty reduce it as usual |
| `struggle_time` | 3.5 | 0.5 - 15 | **Struggle time.** Seconds a grabbed player has to fight free before going under |
| `escape_tighten` | 0.5 | 0 - 3 | **Coil tightening.** How much harder the coil is to fight out of for each time that player got away lately |
| `sedate_time` | 10 | 0.1 - 60 | **Sedate time.** Seconds a held mob takes to go under |
| `victim_voices` | on (1) | 0 / 1 | **Victims cry out.** Grabbed mobs and players cry out while it has them |
| `eat_corpses` | on (1) | 0 / 1 | **Eats corpses.** Hungry crawlers drag off and eat bodies they find, and come back for ones they dropped |
| `drag_prey` | on (1) | 0 / 1 | **Drags its prey off.** A crawler carries what it catches somewhere quiet (for up to 15 seconds) before it eats it, as in the original, and carries it off again if a player in survival comes close while it eats. At 0 it eats right where it caught it, whoever is watching |
| `digest_time` | 10 | 0 - 120 | **Digest time.** Seconds a crawler leaves players alone after a meal, unless they've hurt it |
| `sated_time` | 90 | 0 - 600 | **Sated time.** Seconds a meal keeps a crawler from going after mobs. Anger shortens it |
| `reroute_time` | 0.6 | 0.1 - 5 | **Reroute time.** Seconds a crawler stays over someone it can't reach before going round another way |

**Fighting back**

| Setting | Default | Range | What it does |
| --- | --- | --- | --- |
| `health` | 100 | 1 - 2048 | **Health.** Hit points of every crawler (Minecraft scale). Changing it refills the living ones |
| `flee` | on (1) | 0 / 1 | **Runs when hurt.** Crawlers run off to hide when they're hurt. At 0 they stand their ground |
| `flee_hits` | 1 | 1 - 50 | **Flee hits.** Hits inside 30 seconds before a crawler runs off to hide |
| `nerve` | 0 | 0 - 10 | **Nerve.** Extra hits it takes to scare a crawler off for each time it's already run |
| `hide_time` | 40 | 0 - 180 | **Hide time.** Seconds, give or take a third, a crawler has to stay unseen after it's hurt before coming back |
| `rage_hits` | 6 | 1 - 50 | **Rage hits.** Hits inside 30 seconds that send a crawler into a rage |
| `rage_time` | 10 | 0 - 60 | **Rage time.** Seconds a rage lasts. At 0 it never rages |
| `npc_hits` | 0.1 | 0 - 1 | **Mob hit weight.** How much a mob's hit counts toward fleeing, rage and knockouts, next to a player's |
| `knockout_hits` | 6 | 0 - 50 | **Knockout hits.** Hits while it's raging that knock it out cold. At 0 it never goes down |
| `knockout_anytime` | off (0) | 0 / 1 | **Knock out anytime.** Knockout hits count when it isn't raging too, inside 30 seconds |
| `knockout_time` | 25 | 1 - 120 | **Knockout time.** Seconds, give or take a fifth, it stays down |
| `tired_time` | 20 | 0 - 120 | **Tired time.** Seconds of chasing it takes to get its full speed back after a knockout. At 0 it wakes up fresh |
| `killable` | on (1) | 0 / 1 | **Killable.** Enough hits from players while it's knocked out kills it |
| `kill_hits` | 6 | 1 - 50 | **Finishing hits.** Hits from players it takes to kill a knocked out crawler |
| `xp` | 50 | 0 - 10000 | **XP on death.** Experience points a crawler drops when it is killed. It drops nothing else |

**Size and growth**

| Setting | Default | Range | What it does |
| --- | --- | --- | --- |
| `size` | 1 | 0.25 - 10 | **Spawn size.** Size of crawlers spawned from now on. Small ones go down in fewer hits, big ones take more. /crawlersize also resizes the living ones |
| `grow` | 0 | 0 - 3 | **Growth.** How much bigger a crawler gets for each body it eats, legs swelling with what it's swallowed. It keeps it until it dies. At 0 it never grows |
| `grow_max` | 5 | 1 - 10 | **Biggest size.** Most a crawler can grow, times its starting size |

**Spawning and eggs**

| Setting | Default | Range | What it does |
| --- | --- | --- | --- |
| `natural_spawns` | on (1) | 0 / 1 | **Spawns naturally.** Crawlers spawn on their own in the dark like any hostile mob, in every dimension: the Overworld, the Nether, the End and modded ones |
| `spawn_chance` | 100 | 0 - 100 | **Spawn chance (%).** How often a natural spawn that picked a crawler goes ahead. Lower it to make them rarer |
| `spawn_cap` | 3 | 0 - 50 | **Natural spawn cap.** Most wild crawlers there can be in one dimension before natural spawning stops (tamed ones don't count). Eggs keep to the population cap instead. At 0 there is no cap |
| `black_chance` | 25 | 0 - 100 | **Black variant (%).** Chance a new crawler is the black variant, the same thing in black. Rolled for natural spawns, eggs and spawn items alike |
| `wild_eggs` | on (1) | 0 / 1 | **Wild eggs.** Eggs turn up on their own in dark, hidden corners near players, and hatch unless someone finds them first |
| `wild_egg_minutes` | 15 | 1 - 240 | **Wild egg time.** Average minutes between wild eggs turning up near each player |
| `eggs` | off (0) | 0 / 1 | **Lays eggs.** Off unless turned on: a server would otherwise get a second crawler sixty seconds after everyone eats. A crawler that has finished eating a body plants one egg somewhere secluded: closed in, out of sight of the open map and of anyone nearby. It then has to eat another body before it can lay again. At 0 they never lay |
| `egg_chance` | 100 | 0 - 100 | **Egg chance (%).** Chance a crawler gets the urge to lay an egg when it finishes eating a body |
| `egg_time` | 60 | 1 - 600 | **Egg gestation.** Seconds an egg takes to hatch into a crawler. Eggs have 10 health: they can be knocked loose, picked up (right click) and put down again, and break when hit or slammed. A broken egg spills bones and a dead hatchling |
| `crawler_cap` | 10 | 0 - 100 | **Population cap.** Most living crawlers there can be before eggs stop hatching. Eggs that are due wait, unhatched, until the count drops below this. At 0 there is no cap |

**Keeping it smooth (Bedrock only)**

| Setting | Default | Range | What it does |
| --- | --- | --- | --- |
| `max_crawlers` | 10 | 0 - 100 | **Crawler limit.** Bedrock only: most crawlers there can be at once in the whole world, however they come (spawn items, /crawler spawn, eggs, natural spawns, /summon). Many crawlers at once are heavy for the game, so this keeps it smooth; raise it on a strong device. Eggs that are due wait. At 0 there is no limit |

**Taming and riding**

| Setting | Default | Range | What it does |
| --- | --- | --- | --- |
| `ride_speed` | 12 | 1 - 40 | **Ride speed.** Blocks per second a tamed crawler goes while you ride it (a sprinting player runs about 5.6). Tame one with the Crawler Tamer, then right-click it with an empty hand |

**Looks and modes**

| Setting | Default | Range | What it does |
| --- | --- | --- | --- |
| `flesh_color` | #5A282C | #RRGGBB | **Flesh colour.** Colour of its flesh (hex RRGGBB). Dyes paint single crawlers over this |
| `abdomen` | off (0) | 0 / 1 | **Stomach.** Gives crawlers a stomach where the legs meet, with a mouth underneath that it feeds through |
| `integrate` | off (0) | 0 / 1 | **Integration mode.** Crawlers take bodies in whole instead of tearing them apart, and keep them. Everyone it's eaten makes it a bit bigger, sharper and quicker to take the next one |
| `show_scent` | off (0) | 0 / 1 | **Show scent trails.** Marks scent trails on the ground for everyone: players amber, mobs green, fear magenta, a trail a crawler is following cyan, and the spot it's heading for ringed |

**Mob fear (Evil API)**

| Setting | Default | Range | What it does |
| --- | --- | --- | --- |
| `presence_fear` | 1 | 0 - 5 | **Mob fear.** How easily mobs get scared of anything evil, and how long it stays with them. At 0 nothing scares them |
| `presence_flee` | on (1) | 0 / 1 | **Scared mobs run.** Scared mobs run from anything evil that gets close. At 0 they stay put but still remember being scared |

**Debug**

| Setting | Default | Range | What it does |
| --- | --- | --- | --- |
| `debug` | off (0) | 0 / 1 | **Debug.** Master debug: reports every egg-laying check with its numbers and thresholds, and shows the crawler's state and goal |
| `debug_probes` | off (0) | 0 / 1 | **Debug probes.** Draw the surface probes as particles |
| `debug_scent` | off (0) | 0 / 1 | **Debug scent.** Draw scent trails and the crawler's goal line |
| `highlight` | off (0) | 0 / 1 | **Highlight.** Debug: every crawler and egg shows a yellow name tag through walls, for everyone, so you can find them. /crawler highlight turns it on and lists exactly where they all are; /crawler highlight off turns it off |
| `puppet` | off (0) | 0 / 1 | **Puppet.** Debug: every crawler walks to wherever the player who spawned it is aiming and attacks mobs near there, instead of hunting on its own |

***

## 🥚 Items, and meeting it

You don't have to do anything: in the dark — caves, the Nether, the End — one will find you. To bring one yourself, open the creative inventory:

| Item | Where | What it does |
| --- | --- | --- |
| **Evil Crawler** | Nature → Spawn Eggs | Use it on a block: a crawler appears there — floor, wall or ceiling — facing you |
| **Evil Crawler (somewhere)** | Nature → Spawn Eggs | Use it: one turns up somewhere nobody can see |
| **Evil Crawler Egg** | Nature → Spawn Eggs | Use it on a block to lay it (it sticks to walls and ceilings); it hatches in a minute |
| **Crawler Tamer** | Equipment | A scrap of pale flesh. Use it on a crawler to tame it |

And with your hands:

*   **A dye** on a crawler paints it.
*   **An empty hand** on a tamed crawler climbs on; **sneak** to get off.
*   **Use an egg** to pick it up — it keeps its time — and lay it somewhere else. **Hit an egg** to knock it off a wall, or to break it (bones and a dead hatchling spill out). **Drop a bone** on an egg and it hatches 30 seconds sooner.

Or use `/crawler spawn`. Like vanilla mobs, it **ignores players in Creative or Spectator** — switch to Survival to be hunted.

***

## 📦 How to install

**You need Minecraft Bedrock Edition 26.40 or newer** on Windows, Android or iOS/iPadOS, and **a powerful device** (see the top of this page). **No experiments needed**, and it works with **Vibrant Visuals**. Xbox, PlayStation and Switch can't import add-on files themselves.

1.  **Download** the `.mcaddon` file from the **Files** tab.
2.  **Open it with Minecraft.** On Windows, double-click it. On a phone or tablet, open it from your downloads and choose Minecraft. Minecraft opens and imports two packs: the behavior pack and the resource pack.
3.  **Turn it on for a world.** Create a new world, or open an existing world's settings. Under **Behavior Packs**, find **Evil Crawling Thing v1.0.3 (Behavior Pack)** and press **Activate**. Its resource pack is added automatically. Turn **cheats on** if you want to use the commands.
4.  **Play.** Crawlers spawn in the dark on Easy, Normal and Hard. In Creative, the **Evil Crawler** spawn item puts one where you look.

**Good to know**

*   **Import says the pack is already installed?** Then it is. Go straight to step 3.
*   **Updating from an older version?** Import the new file. Your worlds keep their settings, because they're saved in the world. The pack names show the version, so check the world's **Behavior Packs** say the new version. If one still says an older version, remove it and activate the new one.
*   **No crawlers and no items?** The behavior pack isn't active in that world. Check the world's **Behavior Packs** tab.
*   Works in new and existing worlds. Back up an existing world first, as with any add-on.
*   Like any behavior pack, it may make Minecraft turn achievements off for that world.
*   Tested in single-player on Windows. Realms and dedicated servers are untested so far. Reports are welcome.

***

## 🧭 Bedrock vs. Java

This is the Java Edition mod (v1.0.3) brought over whole: the same crawler, the same brain, the same 61 settings. The differences are what Bedrock itself decides:

*   **It needs a powerful device**, and has one extra setting for it: `max_crawlers` (10 by default), the most crawlers there can be at once. Crawlers far from everyone also work their legs out a little less often (they still move smoothly).
*   **Settings live in the world**, not in a config file, so every world has its own.
*   **Commands are split.** A Bedrock command can't take a word or a number in the same place, so the settings have `/crawlerset` and `/crawlertoggle`, and resizing, painting and the flesh colour have commands of their own (`/crawlersize`, `/crawlerpaint`, `/crawlercolor`).
*   **Highlight is a name tag.** Bedrock has no glowing outline, so `/crawler highlight` shows a yellow name tag through walls instead, and chat can't be clicked, so it prints the `/tp` lines for you to use.
*   **No creative tab of its own.** Bedrock add-ons can't add one, so the items sit in the vanilla tabs (see Items).
*   **Bodies** are drawn with each victim's own model and skin; players' bodies wear the default skin (an add-on can't use a player's own).
*   **A mob kept whole inside a body** (integration mode) comes back as the same kind of mob with its name and health, but not its variant or equipment.
*   **Hearing** works from what an add-on can see happen: explosions, arrows, footsteps, blocks broken, placed and used, and every hit. Bedrock has no "a sound played" event.
*   **Tearing through blocks** breaks them without the cracking animation.
*   **Three dimensions.** Bedrock has no modded dimensions: it spawns in the Overworld, the Nether and the End.
*   **When it has you**, you're held in place, the edges of your view darken, and while it eats you the camera circles it.

***

## 📜 Full changelog

### v1.0.3 (latest) — first Bedrock release

*   **The whole Java Edition mod (v1.0.3), ported to Bedrock**: the IK body and gait, the senses (sight, hearing, scent), the full brain and state machine, grabs and mash-to-escape, dragging and eating, flee / hide / rage / knockout / finishing hits, eggs, wild eggs and nests, mob fear, learning players' tricks, integration mode, the stomach, scent trails, taming and riding, `/crawler highlight`, the black variant, dyes, natural spawning in the dark, 100 health, the 8-heart bite and experience on death. All 61 settings, saved with the world.
*   **Made for Bedrock**: the `max_crawlers` limit (10 at once by default), and leg work spread out for crawlers far away, so the game stays smooth. Eaten mobs are drawn with their own model and skin, as on Java.

***

## ❓ FAQ

**Why does it lag?** Each crawler is a lot of work for your device (see **A powerful device is needed** at the top). Lower the limit with `/crawlerset max_crawlers 5`, keep big ones (`/crawlersize`) few, and play on a PC, a console, or a good phone or tablet. On slower devices it will lag heavily.

**How do I get away when it grabs me?** Mash your **jump** button as fast as you can — the bar in the prompt fills as you struggle. Every escape you've made lately makes the next one harder. If it wins, it bites and drags you off; anyone nearby who hurts it makes it let go.

**It killed me in a couple of bites!** Each bite is **8 hearts before armour** — a full set of diamond or netherite takes most of that off. Lower it with `/crawlerset damage <hearts>`.

**It's ignoring me.** It ignores players in Creative or Spectator, and for 10 seconds after a meal (unless you hurt it). Also check `/crawlerset attack_players`.

**Can I kill it?** Yes: beat its 100 health down, or the original way — make it rage (6 hits), knock it out in the rage (6 more), then finish it while it's down (6 hits from players). `/crawlertoggle killable false` makes it unkillable.

**Can I ride it?** Yes. Take the **Crawler Tamer** from the creative inventory (Equipment) and use it on a crawler: it's tamed, follows you, and never attacks anyone. Use it with an empty hand to climb on. **All four movement keys** move it in any direction and the camera steers; **sneak** gets you off. It even climbs walls with you on it. Change its speed with `/crawlerset ride_speed <blocks per second>`.

**It carries its food around and doesn't eat it!** That's the crawler being shy, as in the original: it carries what it catches somewhere quiet (up to 15 seconds away) before eating, takes about half a minute to eat a body, and if a player **in survival** comes within about 8 blocks while it eats, it picks the meal up and carries it off again. Players in creative or spectator never bother it, so in creative you can stand right next to it and watch. Want it to eat on the spot? `/crawlertoggle drag_prey false`. Its eggs (`/crawlertoggle eggs true`) and its growth in integration mode come from finishing a meal, so they only show once it's eaten in peace.

**Its legs turned dark red after it ate.** That's blood: the legs it bit with are stained after a meal, and the stain fades over about a minute.

**I can't find it (or its eggs)!** Run `/crawler highlight`: every crawler and egg shows a yellow name tag through walls, and chat lists exactly where each one is, with a `/tp` line for each. `/crawler highlight off` when you're done. `/crawler info` gives the nearest one's exact position too.

**There are too many / too few.** `spawn_chance` (how often), `spawn_cap` (most per dimension), `natural_spawns` (on/off), `max_crawlers` (most at once, everywhere), and `wild_eggs` / `wild_egg_minutes` for the eggs.

**The commands don't work.** Turn **cheats on** for the world, and make sure you're an operator. If `/crawler` isn't recognised, use `/evilcrawler:crawler` (and `/evilcrawler:crawlerset`, and so on).

**Does it work with Vibrant Visuals?** Yes.

**Is it really the same as the Garry's Mod one?** As close as Minecraft allows: same legs from the same seeds, same brain, same numbers (distances scaled so it's the same size next to you as in Garry's Mod), and the same as the Java Edition mod. The differences: Minecraft sounds instead of Half-Life 2's, a "body" standing in for ragdolls, a health pool, a few blocks and items standing in for props, taming and riding instead of pilot mode, and what Bedrock itself decides (see **Bedrock vs. Java**).

***

## 🙏 Credits & license

Created by **iR3DN4X**. Based on **[Evil Crawling Thing](https://steamcommunity.com/sharedfiles/filedetails/?id=3818771209)** for Garry's Mod by **Xander P. (xandwrp)**.

Every leg, every sense and every decision this crawler makes comes from Xander's original addon — I ported it to Minecraft and made it at home here. Please go support the original creator:

*   🕷️ **Original addon (Steam Workshop):** [https://steamcommunity.com/sharedfiles/filedetails/?id=3818771209](https://steamcommunity.com/sharedfiles/filedetails/?id=3818771209)
*   🔧 **Source (GitHub):** [https://github.com/xandwrp/evil-crawling-thing-gmod](https://github.com/xandwrp/evil-crawling-thing-gmod)
*   ☕ **Ko-fi:** [https://ko-fi.com/xandwrp](https://ko-fi.com/xandwrp)

The original addon credits the community whose feedback shaped the crawler — sicbink9, SaucySantana, DanteG10413, CelestialCrowArts, MUłТŁΞ, Austinsupreme1 ("basically QA at this point"), Ultimate Doge, ShadowLurker1, CKchaos, unaxi-29, Turtrenold, Spaceman Spiff, Thedeadmemelord, StrawWagen, tygress1985, Hachiware, -spooky_Elliot2009-, WONDER☆KNIGHT, bonk, Kaynsus, Matbrirod, Shaggy Guy, johnppjc, jackfrond the spongebob fan, Galok, Hashbrown, countsamson, Lord of Cheese, time machine, marshalman22, Rusty Chevrolet, Zkryhn, dbramblet, CorpseFound!, ronon_dex, Judezma7, \*BEATBOXER\*, maple, General dr thrax, Kn1ghtLion, MidTierMusician, tracevacation221, MarbleMan, Joel, con, LittlePlenty, nindzalv, NighthunterGPX, Caleb, Ted Bennett, moonfoxx0411, reinferno, Fella45, Bob ye, the sun is leaking, Hagrid, Barely Lucid, Daenthio, Lightfeather57, CashB0t, Lady_Gendercide, ALoneMissileTank, dandan, xyz96, Wild orangutan, Maxerboter, Ormi, Limak333, i have ror2 alloyed collective, and Nieop (who coded the eggs). Their work is in here too.

The original addon is released under the **MIT License**; its notice travels inside each of this add-on's packs (`LICENSE.md`).

### 📄 License

**Copyright © iR3DN4X.** Evil Crawling Thing is **source-available freeware**: free to download and play, forever — but not open-source, and not free to re-use commercially. This license applies to **all versions and editions** of the mod and add-on; the copy bundled with the latest release (`LICENSE.md` inside each pack) is the license in force.

Evil Crawling Thing is a port of **[Evil Crawling Thing](https://steamcommunity.com/sharedfiles/filedetails/?id=3818771209)** and the parts of its Evil API it uses, by **Xander P. (xandwrp)**, used under the MIT License; those portions remain his. All remaining content not belonging to Mojang/Microsoft or the above is the property of iR3DN4X.

**You MAY:**

*   **Play the add-on** in any context, including on servers and Realms of any size.
*   Feature it in **videos, streams, and other media — monetized or not** (that is not "commercial use" of the add-on's assets).
*   Create and publish **resource packs and language packs** for it.
*   Create **add-ons** that depend on, extend, or interact with this add-on. Prior contact is appreciated, not required — I'd love to see what you make: **Private Message me on CurseForge:** @ iR3DN4X
*   Create **non-commercial derivative works** with credit — **except ports** (below).

**You may NOT:**

*   Re-use this add-on's assets or code **commercially** anywhere else.
*   **Port or re-release this add-on** for other Minecraft versions, editions, platforms, games, or media — official ports are made by me and planned ahead. If you want one, ask.
*   **Rehost or redistribute the add-on files** outside my official pages. If you downloaded this `.mcaddon` anywhere else, it may be modified or malicious — the only official source is this CurseForge page.

For anything not covered here, ask: **@iR3DN4X**.

Ported to Minecraft Bedrock Edition by **iR3DN4X**.

### 🎆 Supporters 🎆

*   _Be the first! Bug reports and ideas in the comments get credited here, or donate to my PayPal for more amazing mods!_ 🕷️
