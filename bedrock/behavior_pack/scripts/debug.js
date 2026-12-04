// Debug.java: debugoverlay, as particles - the surface probes (debug_probes), the line to its goal with
// the state over it (debug_scent / debug), and the egg reports (debug, to the content log like MsgN).

import { U, lerpV } from "./lib/m.js";
import * as Effects from "./effects.js";
import { playersIn, actionBar } from "./lib/ents.js";
import { tickCount } from "./lib/clock.js";

const STATE_COLOR = {
  roam: [0.47, 0.47, 0.47], search: [1, 0.78, 0], listen: [0.7, 1, 0], scavenge: [0.55, 0, 0], track: [1, 0.47, 0],
  hunt: [1, 0, 0], chase: [1, 0.24, 0.24], flee: [0, 0.78, 1], hide: [0, 0.31, 0.63], watch: [1, 0, 1], rage: [1, 0.24, 0],
};

export function probe(c, from, to) {
  if (tickCount() % 2 !== 0) return;
  Effects.dust(c.dimension, to, 0, 0.78, 1, 0.5);
}

export function goal(c) {
  if (!c.goal) return;
  const col = STATE_COLOR[c.state] || [1, 1, 1];
  const a = c.bodyPos(), b = c.goal;
  const n = Math.min(40, Math.max(2, Math.floor(a.distanceTo(b) / 0.5)));
  for (let i = 0; i <= n; i++) Effects.dust(c.dimension, lerpV(i / n, a, b), col[0], col[1], col[2], 0.8);
  const text = (c.state === null ? "puppet" : c.state) + " " + (c.hits ? c.hits.length : 0);
  for (const p of playersIn(c.dimension)) {
    const l = p.location;
    if ((l.x - a.x) ** 2 + (l.y - a.y) ** 2 + (l.z - a.z) ** 2 < 64 * 64) actionBar(p, "[crawler] " + text);
  }
}

/** MsgN(string.format("[egg #%d] %s", ...)): to the content log. */
export function say(c, msg) {
  console.warn(`[evilcrawler] [egg #${c.id}] ${msg}`);
}
