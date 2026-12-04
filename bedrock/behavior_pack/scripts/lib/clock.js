// EvilCrawlerMod's clock: CurTime() (server game time in seconds), timer.Simple(seconds, fn) and
// timer.Simple(0, fn) ("later": after everything else this tick).

import { system, world } from "@minecraft/server";

let base = 0;
let ticks = 0;
let order = 0;
const TIMERS = [];   // { at, order, run } kept sorted
let LATER = [];

/** CurTime(): seconds of game time. */
export function now() {
  return base;
}

/** The server tick counter. */
export function tickCount() {
  return ticks;
}

/** Start of a server tick. */
export function beginTick() {
  try {
    ticks = system.currentTick;
  } catch (e) {
    ticks++;
  }
  base = ticks / 20.0;
  while (TIMERS.length && TIMERS[0].at <= base) {
    const t = TIMERS.shift();
    try { t.run(); } catch (e) { console.warn(`[evilcrawler] timer failed: ${e}\n${e && e.stack}`); }
  }
}

/** End of a server tick: the deferred tasks. */
export function endTick() {
  let guard = 0;
  while (LATER.length && guard++ < 8) {
    const run = LATER;
    LATER = [];
    for (const r of run) {
      try { r(); } catch (e) { console.warn(`[evilcrawler] deferred task failed: ${e}\n${e && e.stack}`); }
    }
  }
}

/** timer.Simple(0, fn) */
export function later(fn) {
  LATER.push(fn);
}

/** timer.Simple(seconds, fn) */
export function after(seconds, fn) {
  const t = { at: base + seconds, order: order++, run: fn };
  let i = TIMERS.length;
  while (i > 0 && (TIMERS[i - 1].at > t.at || (TIMERS[i - 1].at === t.at && TIMERS[i - 1].order > t.order))) i--;
  TIMERS.splice(i, 0, t);
}

export function clearTimers() {
  TIMERS.length = 0;
  LATER = [];
}

export function gameTime() {
  try { return world.getAbsoluteTime(); } catch (e) { return ticks; }
}
