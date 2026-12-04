// EvilCrawlerMod.java: the clock, the timers, and the hooks the scent, hearing and victim code listen to.
//
// Evil Crawling Thing by iR3DN4X: a port of the Garry's Mod addon by Xander P. (xandwrp), with the parts of
// its Evil API it needs (iR3DN4X's Evil API), to Minecraft Bedrock Edition. See LICENSE.md for the credits.

import { world, system, Difficulty, InputButton, ButtonState, EntityDamageCause } from "@minecraft/server";
import { Vec3 } from "./lib/vec.js";
import { U } from "./lib/m.js";
import * as Clock from "./lib/clock.js";
import { newBlockTick, resetBlockWorlds, blocksOf } from "./lib/blocks.js";
import * as S from "./settings.js";
import * as Marks from "./marks.js";
import * as Grip from "./grip.js";
import * as Hud from "./hud.js";
import * as Thrown from "./thrown.js";
import * as WildEggs from "./wild_eggs.js";
import * as Limbs from "./limbs.js";
import * as P from "./lib/prof.js";
import { Hearing, Presence } from "./api.js";
import { Scent, DROP_INTERVAL } from "./scent.js";
import { Victims } from "./victims.js";
import { Corpse } from "./corpse.js";
import { CrawlerEgg } from "./egg.js";
import { EvilCrawler } from "./crawler/crawler.js";
import { ACT_DEAD } from "./crawler/consts.js";
import { CRAWLERS, CORPSES, EGGS, crawlersIn, anyCrawler, wildCount, crawlerOf, corpseOf, eggOf } from "./registry.js";
import { Hooks } from "./hooks.js";
import { registerCommands } from "./commands.js";
import { useSpawner, useLoose, useEgg } from "./items.js";
import {
  CRAWLER_TYPE, BODY_TYPE, EGG_TYPE, LIMB_TYPE, GRIP_TYPE, valid, pos, isPlayer, isMob, isSpectator, isCreative, onGround,
  crouching, sprinting, vehicle, eye, remove, allPlayers, mainHand, playersIn, tell,
} from "./lib/ents.js";

const DIMENSIONS = ["minecraft:overworld", "minecraft:nether", "minecraft:the_end"];

function dims() {
  const out = [];
  for (const id of DIMENSIONS) {
    try { out.push(world.getDimension(id)); } catch (e) {}
  }
  return out;
}

// ---- late-bound calls ----
Hooks.spawnCrawler = (dimension, at, up, yaw, opts) => EvilCrawler.spawn(dimension, Vec3.of(at), Vec3.of(up), yaw, opts);
Hooks.layEgg = (dimension, at, normal, longAxis, master, opts) => CrawlerEgg.create(dimension, at, normal, longAxis, master, opts);

/** Settings that act on the crawlers already out. */
function applied(name) {
  if (name === "health" || name === "*") for (const c of CRAWLERS.values()) c.refreshHealth();
}
registerCommands(applied);

// ---- adopting what's in the world ----
let started = false;

function adopt(e) {
  if (!valid(e)) return;
  if (e.typeId === CRAWLER_TYPE) {
    if (!CRAWLERS.has(e.id)) EvilCrawler.adopt(e);
  } else if (e.typeId === BODY_TYPE) {
    if (!CORPSES.has(e.id) && !Corpse.load(e)) remove(e);
  } else if (e.typeId === EGG_TYPE) {
    if (!EGGS.has(e.id)) CrawlerEgg.load(e);
  } else if (e.typeId === LIMB_TYPE || e.typeId === GRIP_TYPE) {
    // a tube or seat left over from before the world was saved: whoever owned it redraws it
    if (!ownedIds().has(e.id)) remove(e);
  }
}

function ownedIds() {
  const ids = Grip.seatIds();
  for (const c of CRAWLERS.values()) if (c.limbs && c.limbs.renderer) c.limbs.renderer.ownedIds(ids);
  return ids;
}

function start() {
  if (started) return;
  started = true;
  S.load();
  for (const d of dims()) {
    for (const type of [CRAWLER_TYPE, BODY_TYPE, EGG_TYPE]) {
      let list = [];
      try { list = d.getEntities({ type }); } catch (e) {}
      for (const e of list) adopt(e);
    }
    for (const type of [LIMB_TYPE, GRIP_TYPE]) {
      let list = [];
      try { list = d.getEntities({ type }); } catch (e) {}
      for (const e of list) remove(e);
    }
  }
}

try {
  world.afterEvents.worldLoad.subscribe(() => start());
} catch (e) {
  system.run(() => start());
}

// ---- the tick (ServerTickEvent.Pre / Post) ----
let nextScent = 0;

function tick() {
  if (!started) start();
  Clock.beginTick();
  const now = Clock.now();
  newBlockTick(Clock.tickCount());

  // players' velocity, measured here because the server doesn't simulate their movement; footsteps
  for (const p of allPlayers()) {
    const m = Marks.of(p);
    const mover = vehicle(p) || p;
    const mp = pos(mover);
    if (m.lastPos) m.velocity = mp.subtract(m.lastPos).scale(20);
    m.lastPos = mp;
    footstep(p, m, now);
  }

  // Peaceful: crawlers go, like any monster (shouldDespawnInPeaceful)
  let peaceful = false;
  try { peaceful = world.getDifficulty() === Difficulty.Peaceful; } catch (e) {}

  for (const c of [...CRAWLERS.values()]) {
    if (c.isRemoved()) {
      c.onRemoved();
      continue;
    }
    if (peaceful) {
      c.discard();
      continue;
    }
    try {
      const t0 = P.start();
      c.tick();
      P.stop("crawler", t0);
      const t1 = P.start();
      if (!c.isRemoved() && !c.vanished) Limbs.render(c);
      P.stop("limbs", t1);
    } catch (e) {
      console.warn(`[evilcrawler] crawler tick failed: ${e}\n${e && e.stack}`);
    }
  }
  for (const rag of [...CORPSES.values()]) {
    if (rag.isRemoved()) {
      CORPSES.delete(rag.id);
      continue;
    }
    try { rag.tick(); } catch (e) { console.warn(`[evilcrawler] body tick failed: ${e}\n${e && e.stack}`); }
  }
  for (const egg of [...EGGS.values()]) {
    if (egg.isRemoved()) {
      EGGS.delete(egg.id);
      continue;
    }
    try { egg.tick(); } catch (e) { console.warn(`[evilcrawler] egg tick failed: ${e}\n${e && e.stack}`); }
  }

  // Post
  if (now >= nextScent) {
    nextScent = now + DROP_INTERVAL;
    for (const d of dims()) {
      const out = crawlersIn(d).length > 0;
      let players = [];
      try { players = d.getPlayers(); } catch (e) {}
      if (out || players.length) Scent.of(d).tick(now, out, Victims);
    }
  }
  Hud.showScent(now, dims());
  Presence.tick(now, (id) => { try { return world.getEntity(id); } catch (e) { return undefined; } });
  Thrown.tick(now);
  WildEggs.tick(now, Clock.tickCount());
  Hud.tick((p) => Victims.bodyOf(p));
  Grip.sweep((p) => Victims.held(p));
  Clock.endTick();
}

system.runInterval(() => {
  try { tick(); } catch (e) { console.warn(`[evilcrawler] tick failed: ${e}\n${e && e.stack}`); }
}, 1);

/** PlayerFootstep: walking and running are heard, sneaking isn't. */
function footstep(p, m, now) {
  if (!onGround(p) || crouching(p) || isSpectator(p) || !m.velocity) return;
  const speed = Math.hypot(m.velocity.x, m.velocity.z) / U;
  if (speed < Hearing.SNEAK || now < m.nextStep) return;
  m.nextStep = now + (sprinting(p) ? 0.3 : 0.4);
  Hearing.make(p.dimension, pos(p), sprinting(p) ? Hearing.SPRINT : Hearing.STEP, p, now);
}

// ---- what the scent, hearing and victims hooks listen to ----

world.afterEvents.entitySpawn.subscribe((ev) => {
  const e = ev.entity;
  if (!valid(e)) return;
  if (e.typeId === CRAWLER_TYPE) {
    if (CRAWLERS.has(e.id)) return;   // ours: made by the script
    // a natural spawn (the spawn rules) or a /summon: the Java checkSpawnRules gates on natural ones
    const natural = String(ev.cause) === "Spawned";
    if (natural) {
      const cap = S.get("spawn_cap");
      if (!S.on("natural_spawns") || Math.random() * 100 >= S.get("spawn_chance") || (cap > 0 && wildCount(e.dimension) >= cap)) {
        remove(e);
        return;
      }
    }
    // Bedrock: the max_crawlers limit (a /summon past it says why)
    if (EvilCrawler.atLimit()) {
      if (!natural) {
        const l = e.location;
        for (const pl of playersIn(e.dimension)) {
          const q = pl.location;
          if (Math.hypot(q.x - l.x, q.y - l.y, q.z - l.z) < 64) tell(pl, EvilCrawler.limitMessage());
        }
      }
      remove(e);
      return;
    }
    const c = EvilCrawler.adopt(e);
    c.natural = natural;
    try { c.applyGroups(true); } catch (err) {}
    return;
  }
  if (e.typeId === BODY_TYPE || e.typeId === EGG_TYPE || e.typeId === LIMB_TYPE || e.typeId === GRIP_TYPE) return;
  // a projectile fired: the gunfire
  try {
    const pr = e.getComponent("minecraft:projectile");
    const shooter = pr && pr.owner;
    if (shooter && valid(shooter) && shooter.typeId !== CRAWLER_TYPE) {
      Marks.of(shooter).firedAt = Clock.now();
      Hearing.make(e.dimension, eye(shooter), Hearing.GUNFIRE, shooter, Clock.now());
    }
  } catch (err) {}
});

world.afterEvents.entityLoad.subscribe((ev) => adopt(ev.entity));

world.beforeEvents.entityRemove.subscribe((ev) => {
  const e = ev.removedEntity;
  const id = e.id;
  system.run(() => {
    const c = CRAWLERS.get(id);
    if (c && c.isRemoved()) c.onRemoved();
    const rag = CORPSES.get(id);
    if (rag && rag.isRemoved()) {
      CORPSES.delete(id);
      for (const d of dims()) Scent.of(d).removed(id);
    }
    const egg = EGGS.get(id);
    if (egg && egg.isRemoved()) EGGS.delete(id);
    Marks.drop(id);
  });
});

world.afterEvents.entityDie.subscribe((ev) => {
  const dead = ev.deadEntity;
  if (!valid(dead) && !dead) return;
  const by = ev.damageSource && ev.damageSource.damagingEntity;
  if ((by && by.typeId === CRAWLER_TYPE) || Victims.isVictim(dead) || dead.typeId === CRAWLER_TYPE) return;
  if (isPlayer(dead)) {
    const m = Marks.peek(dead);
    if (m && m.body) return;
  }
  if (isMob(dead) || isPlayer(dead)) {
    try { Scent.of(dead.dimension).reek(pos(dead), null, 3, Clock.now()); } catch (e) {}
  }
});

world.afterEvents.entityHurt.subscribe((ev) => {
  const ent = ev.hurtEntity;
  if (!valid(ent)) return;
  const now = Clock.now();
  if (isPlayer(ent) || isMob(ent)) Scent.hurt(ent, now);
  const by = ev.damageSource && ev.damageSource.damagingEntity;
  if (by && valid(by) && isMob(by)) Marks.of(by).fightingUntil = now + 5;
  // the hurt sound (volume 1: the original's 80 dB) is heard
  if ((isPlayer(ent) || isMob(ent)) && !Victims.isVictim(ent)) Hearing.make(ent.dimension, pos(ent), 1000, ent, now);
});

const IGNORED_CAUSES = new Set([EntityDamageCause.fall, EntityDamageCause.suffocation, EntityDamageCause.drowning,
  EntityDamageCause.flyIntoWall, EntityDamageCause.void, EntityDamageCause.lava, EntityDamageCause.fire, EntityDamageCause.fireTick,
  EntityDamageCause.campfire, EntityDamageCause.soulCampfire, EntityDamageCause.magma, EntityDamageCause.contact,
  EntityDamageCause.freezing].map(String));

/** Damage the engine would deal to our entities is cancelled and counted by the script instead. */
world.beforeEvents.entityHurt.subscribe((ev) => {
  const ent = ev.hurtEntity;
  const by = ev.damageSource ? ev.damageSource.damagingEntity : undefined;
  const cause = ev.damageSource ? ev.damageSource.cause : "";
  const type = ent.typeId;
  if (type === CRAWLER_TYPE) {
    if (EvilCrawler.letThrough) return;
    ev.cancel = true;
    const amount = ev.damage;
    const c = CRAWLERS.get(ent.id);
    // falls, walls and water don't hurt it in the Java mod (causeFallDamage false, isInWall false,
    // canDrownInFluidType false), and as a noPhysics mob no block it is in does (fire, campfires, magma,
    // cactus, powder snow). Lava and burning do: burn.js gives it those on its Java-sized box, so the
    // engine's own (on the entity's 0.01-block speck of a collision box) are dropped here.
    if (!c || IGNORED_CAUSES.has(cause)) return;
    const from = by && valid(by) ? Vec3.of(by.location) : undefined;
    system.run(() => { if (!c.isRemoved()) c.hurt(amount, by && valid(by) ? by : null, from); });
    return;
  }
  if (type === BODY_TYPE) {
    ev.cancel = true;
    const rag = CORPSES.get(ent.id);
    const amount = ev.damage;
    if (rag && by) system.run(() => rag.hurt(amount, valid(by) ? by : null));
    return;
  }
  if (type === EGG_TYPE) {
    ev.cancel = true;
    const egg = EGGS.get(ent.id);
    const amount = ev.damage;
    if (egg && cause !== EntityDamageCause.fall) system.run(() => egg.hurt(amount, by && valid(by) ? by : null));
    return;
  }
  if (type === LIMB_TYPE || type === GRIP_TYPE) {
    ev.cancel = true;
    return;
  }
  if (isPlayer(ent)) {
    // riding a crawler up a wall or under a ledge: not crushed against what it squeezes past
    const v = vehicle(ent);
    if (v && v.typeId === CRAWLER_TYPE && cause === EntityDamageCause.suffocation) {
      ev.cancel = true;
      return;
    }
    const m = Marks.peek(ent);
    if (!m) return;
    // whoever is inside a body takes no blows of their own: those land on the body
    if (m.body && !m.body.isRemoved() && !Corpse.letThrough) {
      ev.cancel = true;
      return;
    }
    // held in the coil: not crushed against walls or hurt by the fall
    if (m.holder && !m.holder.isRemoved()
      && (cause === EntityDamageCause.suffocation || cause === EntityDamageCause.fall)) {
      ev.cancel = true;
      return;
    }
  }
  // someone held or inside a body can't hit anything
  if (by && isPlayer(by) && busy(by)) ev.cancel = true;
});

// loud sounds the script can see; and the blocks it caches change
function changed(dimension, l, r = 1) {
  try { blocksOf(dimension).forgetAround(Math.floor(l.x), Math.floor(l.y), Math.floor(l.z), r); } catch (e) {}
}
world.afterEvents.playerBreakBlock.subscribe((ev) => {
  changed(ev.dimension, ev.block.location);
  Hearing.make(ev.dimension, Vec3.of(ev.block.location).add(0.5, 0.5, 0.5), 1000, ev.player, Clock.now());
});
world.afterEvents.playerPlaceBlock.subscribe((ev) => {
  changed(ev.dimension, ev.block.location);
  Hearing.make(ev.dimension, Vec3.of(ev.block.location).add(0.5, 0.5, 0.5), 1000, ev.player, Clock.now());
});
try {
  world.afterEvents.playerInteractWithBlock.subscribe((ev) => changed(ev.block.dimension, ev.block.location));
} catch (e) {}
try {
  world.afterEvents.explosion.subscribe((ev) => {
    let at = null;
    try { if (ev.source && valid(ev.source)) at = pos(ev.source); } catch (e) {}
    if (!at) {
      try {
        const b = ev.getImpactedBlocks();
        if (b.length) at = Vec3.of(b[Math.floor(b.length / 2)].location);
      } catch (e) {}
    }
    try { blocksOf(ev.dimension).clear(); } catch (e) {}
    if (at) Hearing.make(ev.dimension, at, Hearing.BLAST, ev.source && valid(ev.source) ? ev.source : null, Clock.now());
  });
} catch (e) {}

// ---- the struggle: a jump press while it has you ----
try {
  world.afterEvents.playerButtonInput.subscribe((ev) => {
    if (ev.button !== InputButton.Jump || ev.newButtonState !== ButtonState.Pressed) return;
    const p = ev.player;
    const holder = Victims.holder(p);
    if (holder) {
      Hud.pressed(p);
      holder.struggled(p);
    }
  });
} catch (e) {}

// ---- respawning: fear forgotten, nothing holding you ----
world.afterEvents.playerSpawn.subscribe((ev) => {
  const p = ev.player;
  Presence.forget(p);
  const m = Marks.peek(p);
  if (m) {
    m.body = null;
    m.holder = null;
    m.victimOf = null;
    m.free = 0;
  }
  Grip.free(p);
  Hud.release(p);
  try { p.removeEffect("invisibility"); } catch (e) {}
});

world.afterEvents.playerLeave.subscribe((ev) => {
  Grip.free(ev.playerId);
});

/** Someone held or inside a body can't use or hit anything. */
function busy(p) {
  const m = Marks.peek(p);
  return !!m && ((m.holder && !m.holder.isRemoved()) || (m.body && !m.body.isRemoved()));
}

// ---- items ----
const lastUse = new Map();

function cooled(p) {
  const t = Clock.tickCount();
  if (t - (lastUse.get(p.id) || -100) < 5) return false;
  lastUse.set(p.id, t);
  return true;
}

world.beforeEvents.itemUse.subscribe((ev) => {
  const p = ev.source;
  if (busy(p)) {
    ev.cancel = true;
    return;
  }
  const id = ev.itemStack ? ev.itemStack.typeId : "";
  const item = ev.itemStack;
  // Evil Crawler (somewhere) is used anywhere; the spawner and the egg are used ON a block (below)
  if (id === "evilcrawler:evil_crawler_loose" && cooled(p)) system.run(() => useLoose(p));
});

world.beforeEvents.playerInteractWithBlock.subscribe((ev) => {
  const p = ev.player;
  if (busy(p)) {
    ev.cancel = true;
    return;
  }
  // our items used on a block (the Java useOn): handled here, the block isn't used
  const item = ev.itemStack;
  const id = item ? item.typeId : "";
  if (id !== "evilcrawler:evil_crawler" && id !== "evilcrawler:evil_crawler_egg" && id !== "evilcrawler:evil_crawler_loose") return;
  ev.cancel = true;
  if (!cooled(p)) return;
  if (id === "evilcrawler:evil_crawler") system.run(() => useSpawner(p));
  else if (id === "evilcrawler:evil_crawler_egg") system.run(() => useEgg(p, item));
  else system.run(() => useLoose(p));
});

world.beforeEvents.playerBreakBlock.subscribe((ev) => {
  if (busy(ev.player)) ev.cancel = true;
});

// ---- right-clicking our entities ----
world.beforeEvents.playerInteractWithEntity.subscribe((ev) => {
  const p = ev.player;
  const t = ev.target;
  if (busy(p)) {
    ev.cancel = true;
    return;
  }
  const item = ev.itemStack;
  if (t.typeId === CRAWLER_TYPE) {
    const c = CRAWLERS.get(t.id);
    if (!c) return;
    const id = item ? item.typeId : "";
    const isDye = /_dye$/.test(id);
    const isTamer = id === "evilcrawler:crawler_tamer";
    const ride = !item && c.isTamed() && !crouching(p);
    if (!isDye && !isTamer && !ride) return;
    ev.cancel = true;
    system.run(() => {
      const what = c.interact(p, item);
      if (what === "dye" && !isCreative(p)) {
        try {
          const inv = p.getComponent("minecraft:inventory").container;
          const s = inv.getItem(p.selectedSlotIndex);
          if (s && s.typeId === id) {
            if (s.amount <= 1) inv.setItem(p.selectedSlotIndex, undefined);
            else {
              s.amount -= 1;
              inv.setItem(p.selectedSlotIndex, s);
            }
          }
        } catch (e) {}
      }
    });
    return;
  }
  if (t.typeId === EGG_TYPE) {
    const egg = EGGS.get(t.id);
    if (!egg) return;
    ev.cancel = true;
    system.run(() => egg.interact(p));
  }
});

export { applied };
