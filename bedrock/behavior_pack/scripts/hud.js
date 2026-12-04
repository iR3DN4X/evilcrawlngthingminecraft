// ClientSetup.java (cl_struggle.lua, cl_scent.lua) on Bedrock. An add-on has no client code, so each
// piece is done from the server with what the game offers a script:
//
//   - the mash prompt (the JUMP key box and the bone-coloured "free" bar): the player's action bar,
//     refreshed while it has them; /crawlerprompt on|off (saved on the player) turns it off;
//   - the screen closing in while it has you (Pressure): the Darkness effect's pulsing vignette;
//   - "no walking off": the seat in grip.js and its input locks;
//   - the view while it eats you (cl_struggle's Devoured view): the player's camera is set to orbit the
//     crawler (or the body) with camera.setCamera, and given back when they are free;
//   - ViewPunch and ScreenShake: /camerashake (effects.js);
//   - the scent trails (show_scent): coloured motes on the ground, as cl_scent.lua draws them.

import { Vec3 } from "./lib/vec.js";
import { U, UP, clamp, lerp, lerpV, norm, anyRight } from "./lib/m.js";
import * as Trace from "./lib/trace.js";
import * as Clock from "./lib/clock.js";
import * as S from "./settings.js";
import * as Marks from "./marks.js";
import * as Effects from "./effects.js";
import { Scent } from "./scent.js";
import { crawlersIn } from "./registry.js";
import { valid, isPlayer, actionBar, playersIn, eye, allPlayers } from "./lib/ents.js";
import { ACT_GRAPPLE } from "./crawler/consts.js";

const STATE = new Map();   // player id -> { holder, free, shown, focus, orbitUp, viewing }

function st(p) {
  let s = STATE.get(p.id);
  if (!s) {
    s = { holder: null, free: 0, shown: 0, focus: null, orbitUp: null, viewing: false, pressedAt: -10 };
    STATE.set(p.id, s);
  }
  return s;
}

/** Net.struggle(player, holder, free): who has them and how free they are (holder null = let go). */
export function struggle(p, holder, free) {
  if (!isPlayer(p)) return;
  const s = st(p);
  s.holder = holder;
  s.free = free;
  if (!holder) {
    s.shown = 0;
    try { p.onScreenDisplay.setActionBar(" "); } catch (e) {}
  }
}

export function pressed(p) {
  st(p).pressedAt = Clock.now();
}

/** /crawlerprompt: evil_crawler_struggle_prompt, per player. */
export function promptOn(p) {
  try {
    const v = p.getDynamicProperty("evilcrawler:prompt");
    return v !== false;
  } catch (e) { return true; }
}

export function setPrompt(p, on) {
  try { p.setDynamicProperty("evilcrawler:prompt", !!on); } catch (e) {}
}

function bar(k, width) {
  const n = Math.round(clamp(k, 0, 1) * width);
  return "§f" + "|".repeat(n) + "§8" + "|".repeat(width - n);
}

/** The struggle HUD, the pressure and the devoured view, for every player, every tick. */
export function tick(bodyOf) {
  const now = Clock.now();
  for (const p of allPlayers()) {
    const s = st(p);
    const holder = s.holder && !s.holder.isRemoved() ? s.holder : null;
    if (!holder) s.holder = null;
    // the mash prompt
    if (holder && holder.getAct() === ACT_GRAPPLE) {
      s.shown = lerp(0.75, s.shown, s.free);
      const span = Math.max(0.5, S.get("struggle_time"));
      const k = clamp((now - holder.getActStart()) / span, 0, 1);
      if (promptOn(p)) {
        const pulse = now - s.pressedAt < 0.12;
        actionBar(p, `${pulse ? "§f" : "§7"}[ §l${"JUMP"}§r${pulse ? "§f" : "§7"} ]  ${bar(s.shown, 30)}`);
      }
      if (k > 0.2) try { p.addEffect("darkness", 30, { showParticles: false, amplifier: 0 }); } catch (e) {}
    }
    // the view from inside
    const body = bodyOf(p);
    if (body) {
      view(p, s, body);
      if (Clock.tickCount() % 20 === 0) try { p.addEffect("darkness", 40, { showParticles: false }); } catch (e) {}
    } else if (s.viewing) {
      s.viewing = false;
      s.focus = s.orbitUp = null;
      try { p.camera.clear(); } catch (e) {}
    }
  }
  for (const id of [...STATE.keys()]) {
    if (!allPlayers().some((p) => p.id === id)) STATE.delete(id);
  }
}

/** ClientSetup.view: orbit the crawler eating you (or the body you are in). */
function view(p, s, body) {
  const eater = body.holder && !body.holder.isRemoved() && body.holder.getVictim() === body ? body.holder : null;
  const want = eater ? eater.bodyPos() : body.position().add(0, 0.3, 0);
  const wantUp = eater ? norm(eater.bodyUp) : UP;
  const dt = 0.05;
  s.focus = s.focus ? lerpV(Math.min(1, dt * 6), s.focus, want) : want;
  s.orbitUp = s.orbitUp ? norm(lerpV(Math.min(1, dt * 3), s.orbitUp, wantUp)) : wantUp;
  let yawDeg = 0, pitchDeg = 0;
  try {
    const r = p.getRotation();
    yawDeg = r.y;
    pitchDeg = r.x;
  } catch (e) {}
  const rt = Clock.now();
  const yaw = (yawDeg + 180 + rt * 7) * Math.PI / 180;
  let around = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
  around = around.subtract(s.orbitUp.scale(around.dot(s.orbitUp)));
  if (around.lengthSqr() < 1e-4) around = anyRight(s.orbitUp);
  around = norm(around);
  const pitch = clamp(-pitchDeg + 25, 5, 75) * Math.PI / 180;
  const outDir = around.scale(Math.cos(pitch)).add(s.orbitUp.scale(Math.sin(pitch)));
  const reach = (eater ? eater.bodyHeight() : 40) * 3.6 * U;
  const tr = Trace.line(p.dimension, s.focus, s.focus.add(outDir.scale(reach)));
  const at = tr.hit ? tr.pos.add(tr.normal.scale(6 * U)) : s.focus.add(outDir.scale(reach));
  try {
    p.camera.setCamera("minecraft:free", {
      location: at.plain(),
      facingLocation: s.focus.plain(),
      easeOptions: { easeTime: 0.1 },
    });
    s.viewing = true;
  } catch (e) {
    try {
      p.camera.setCamera("minecraft:free", { location: at.plain(), facingLocation: s.focus.plain() });
      s.viewing = true;
    } catch (e2) {}
  }
}

export function release(p) {
  const s = STATE.get(p.id);
  if (s && s.viewing) {
    try { p.camera.clear(); } catch (e) {}
  }
  STATE.delete(p.id);
}

// ---- ShowScent: the scent trails, drawn for everyone when show_scent is on ----
const SHOW_INTERVAL = 0.5, SHOW_RANGE = 2500, SHOW_MAX = 600;
let nextShow = 0;

export function showScent(now, dimensions) {
  if (now < nextShow) return;
  nextShow = now + SHOW_INTERVAL;
  if (S.get("show_scent") === 0 && S.get("debug_scent") === 0) return;
  for (const dim of dimensions) {
    const players = playersIn(dim);
    if (!players.length) continue;
    const scent = Scent.of(dim);
    const heads = new Set(), followed = new Set();
    for (const c of crawlersIn(dim)) {
      const node = c.followedNode();
      if (node && !node.dead) {
        heads.add(node);
        followed.add(node.trail);
      }
    }
    const r = SHOW_RANGE * U, r2 = r * r;
    let budget = SHOW_MAX;
    const pulse = 0.75 + 0.25 * Math.sin(now * 6);
    const near = (pt) => players.some((pl) => eye(pl).distanceToSqr(pt) < r2);
    for (const trail of scent.trailList()) {
      let last = null;
      let node = trail.first;
      const npc = !!trail.first && trail.first.npc;
      const base = followed.has(trail) ? [40, 220, 255] : npc ? [90, 220, 90] : [255, 170, 40];
      while (node && budget > 0) {
        if (!node.dead && near(node.pos)) {
          if (!node.ground) {
            const tr = Trace.line(dim, node.pos.add(0, 8 * U, 0), node.pos.subtract(0, 72 * U, 0));
            node.ground = tr.hit ? tr.pos : node.pos;
            node.normal = tr.hit ? tr.normal : UP;
          }
          const strength = Math.min(1, Scent.intensity(node, now));
          const a = lerp(strength, 0.2, 1);
          const c = node.fear ? [230, 60, 200] : base;
          const lift = 1.5 * U;
          const g = node.ground.add(node.normal.scale(lift));
          Effects.dust(dim, g, c[0] / 255 * a, c[1] / 255 * a, c[2] / 255 * a, lerp(strength, 0.5, 1.4));
          if (last && node.prev === last && last.ground) {
            const m = lerpV(0.5, node.ground, last.ground).add(0, lift, 0);
            Effects.dust(dim, m, c[0] / 255 * a, c[1] / 255 * a, c[2] / 255 * a, 0.4);
          }
          if (heads.has(node)) {
            for (let i = 0; i < 8; i++) {
              const ang = i / 8.0 * Math.PI * 2 + now * 1.5;
              const rr = 0.55 * pulse;
              Effects.dust(dim, node.ground.add(Math.cos(ang) * rr, lift, Math.sin(ang) * rr), 0.16, 0.86, 1, 1);
            }
            for (let i = 0; i < 6; i++) Effects.dust(dim, node.ground.add(0, i * 0.27, 0), 0.16, 0.86, 1, 0.7);
          }
          last = node;
          budget--;
        }
        node = node.next;
      }
    }
  }
}
