// Effects.java: sound.Play / EmitSound / util.Effect / ScreenShake / ViewPunch, with the game's own
// sounds and particles standing in for Half-Life 2's. Levels are the Lua's dB numbers (75 = an
// ordinary sound); pitches the Lua's 100-based ones.
//
// The Java mod plays Minecraft Java sound events; S maps each one to the Bedrock sound id the game
// has for the same sound (every id is in the installed game's vanilla sound definitions).

import { MolangVariableMap } from "@minecraft/server";
import { clamp, norm, vectorRand } from "./lib/m.js";
import { playersIn, isPlayer, valid } from "./lib/ents.js";

export const S = {
  SPIDER_STEP: "mob.spider.step",
  BONE_BLOCK_STEP: "mob.skeleton.step",
  SILVERFISH_STEP: "mob.silverfish.step",
  GENERIC_SWIM: "random.swim",
  SPIDER_AMBIENT: "mob.spider.say",
  PHANTOM_HURT: "mob.phantom.hurt",
  PHANTOM_BITE: "mob.phantom.bite",
  SLIME_DEATH: "mob.slime.death",
  SLIME_SQUISH: "mob.slime.squish",
  SLIME_ATTACK: "mob.slime.attack",
  PLAYER_ATTACK_KNOCKBACK: "game.player.attack.strong",
  PLAYER_ATTACK_STRONG: "game.player.attack.strong",
  PLAYER_ATTACK_SWEEP: "game.player.attack.nodamage",
  PLAYER_ATTACK_WEAK: "game.player.attack.nodamage",
  TRIDENT_HIT: "item.trident.hit",
  GENERIC_EAT: "random.eat",
  SKELETON_HURT: "mob.skeleton.hurt",
  SKELETON_DEATH: "mob.skeleton.death",
  HONEY_BLOCK_BREAK: "hit.slime",
  BONE_BLOCK_BREAK: "random.break",
  GENERIC_DRINK: "random.drink",
  PLAYER_BURP: "random.burp",
  FLINTANDSTEEL_USE: "fire.ignite",
  BLAZE_SHOOT: "mob.blaze.shoot",
  FIRECHARGE_USE: "mob.ghast.fireball",
  RAVAGER_STUNNED: "mob.ravager.stun",
  LLAMA_SPIT: "mob.llama.spit",
  ZOMBIE_ATTACK_WOODEN_DOOR: "mob.zombie.wood",
  ZOMBIE_ATTACK_IRON_DOOR: "random.anvil_land",
  ZOMBIE_BREAK_WOODEN_DOOR: "mob.zombie.woodbreak",
  ANVIL_LAND: "random.anvil_land",
  DOOR_OPEN: "random.door_open",
  TURTLE_EGG_CRACK: "block.turtle_egg.crack",
  TURTLE_EGG_BREAK: "block.turtle_egg.break",
  TURTLE_EGG_HATCH: "mob.turtle_baby.born",
  PLAYER_LEVELUP: "random.levelup",
  PLAYER_HURT: "game.player.hurt",
  BLAZE_BURN: "mob.blaze.breathe",
  FOX_SLEEP: "mob.fox.sleep",
  VILLAGER_NO: "mob.villager.no",
};

export function volume(level) {
  return Math.max(0.15, Math.pow(2, (level - 75) / 10.0));
}

export function pitch(p) {
  return clamp(p / 100.0, 0.5, 2.0);
}

/** Level.playSound(null, x, y, z, s, HOSTILE, vol, pitch) */
export function play(dimension, p, id, vol, pit) {
  if (!id) return;
  try { dimension.playSound(id, { x: p.x, y: p.y, z: p.z }, { volume: Math.max(0.01, vol), pitch: clamp(pit, 0.5, 2) }); } catch (e) {}
}

/** EmitSound on the crawler: at its body. */
export function sound(c, id, level, pit) {
  play(c.dimension, c.bodyPos(), id, volume(level), pitch(pit));
}

/** sound.Play(path, pos, level, pitch, volume) */
export function at(dimension, p, id, level, pit, vol) {
  play(dimension, p, id, volume(level) * vol, pitch(pit));
}

// ---- particles ----
const DUST = "evilcrawler:dust";

/** One coloured mote (the Java DustParticleOptions), size as Java's scale. */
export function dust(dimension, p, r, g, b, size, vx = 0, vy = 0, vz = 0) {
  try {
    const m = new MolangVariableMap();
    m.setColorRGB("variable.color", { red: r, green: g, blue: b });
    m.setFloat("variable.size", size);
    m.setVector3("variable.velocity", { x: vx, y: vy, z: vz });
    dimension.spawnParticle(DUST, { x: p.x, y: p.y, z: p.z }, m);
  } catch (e) {}
}

export function particle(dimension, id, p) {
  try { dimension.spawnParticle(id, { x: p.x, y: p.y, z: p.z }); } catch (e) {}
}

/** sendParticles(type, x, y, z, count, dx, dy, dz, speed): count of them spread by dx/dy/dz. */
export function spread(dimension, fn, p, count, dx, dy, dz) {
  for (let i = 0; i < count; i++) {
    const g = () => (Math.random() + Math.random() + Math.random() - 1.5) / 1.5;
    fn(p.add(g() * dx, g() * dy, g() * dz));
  }
}

/** BloodImpact (yellow for the crawler's own blood). */
export function blood(dimension, p, yellow, count) {
  const c = yellow ? [0.85, 0.75, 0.1] : [0.55, 0.02, 0.03];
  spread(dimension, (q) => dust(dimension, q, c[0], c[1], c[2], yellow ? 1.2 : 1.3,
    (Math.random() - 0.5) * 0.04, (Math.random() - 0.5) * 0.04, (Math.random() - 0.5) * 0.04), p, count, 0.12, 0.12, 0.12);
}

/** bloodspray: a fountain of red in a direction. */
export function spray(dimension, p, dir, count) {
  for (let i = 0; i < count; i++) {
    const d = norm(dir.add(vectorRand().scale(0.6))).scale(0.15 + Math.random() * 0.25);
    dust(dimension, p, 0.55, 0.02, 0.03, 1.3, d.x, d.y, d.z);
  }
  spread(dimension, (q) => particle(dimension, "minecraft:critical_hit_emitter", q), p, 1, 0.1, 0.1, 0.1);
}

export function sparks(dimension, p) {
  spread(dimension, (q) => particle(dimension, "minecraft:electric_spark_particle", q), p, 8, 0.15, 0.15, 0.15);
  spread(dimension, (q) => particle(dimension, "minecraft:critical_hit_emitter", q), p, 2, 0.1, 0.1, 0.1);
}

/** cball_explode: the sear's flash. */
export function flash(dimension, p) {
  particle(dimension, "minecraft:knockback_roar_particle", p);
  spread(dimension, (q) => particle(dimension, "minecraft:basic_flame_particle", q), p, 30, 0.3, 0.5, 0.3);
  spread(dimension, (q) => particle(dimension, "minecraft:lava_particle", q), p, 6, 0.2, 0.3, 0.2);
}

/** ply:ViewPunch(Angle(p, y, r)): a short rotational shake of that player's camera. */
export function punch(e, p, y, r) {
  if (!isPlayer(e) || !valid(e)) return;
  const k = clamp((Math.abs(p) + Math.abs(y) + Math.abs(r)) / 40, 0.05, 1.5);
  try { e.runCommand(`camerashake add @s ${k.toFixed(2)} 0.15 rotational`); } catch (err) {}
}

/** util.ScreenShake(at, amplitude, ..., radius): every player within radius (units) feels it. */
export function shake(dimension, p, amplitude, radiusUnits) {
  const r = radiusUnits / 40;
  for (const ply of playersIn(dimension)) {
    const d = ply.location ? Math.hypot(ply.location.x - p.x, ply.location.y - p.y, ply.location.z - p.z) : r;
    if (d < r) {
      const k = clamp(amplitude * (1 - d / r) * 0.15, 0.02, 1);
      try { ply.runCommand(`camerashake add @s ${k.toFixed(2)} 0.3 positional`); } catch (err) {}
    }
  }
}

/** Nip(rag): a little bite while it's held. */
export function nip(rag) {
  at(rag.dimension, rag.middle(), S.PLAYER_ATTACK_WEAK, 55, 130 + Math.floor(Math.random() * 31), 0.4);
}
