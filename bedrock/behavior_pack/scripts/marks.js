// Marks.java: the fields the Lua hangs on other entities (ply.EvilCrawlerFree, npc.EvilCrawlerVictim,
// ent.EvilCrawlerFiredAt...). One Mark per entity id, dropped with the entity.

export class Mark {
  constructor() {
    /** EvilCrawlerVictim: the crawler striking at or holding it. */
    this.victimOf = null;
    /** EvilCrawlerBody: the body it is inside while taken. */
    this.body = null;
    /** Struggle: EvilCrawlerFree, Credit, PressAt, Escapes, EscapedAt */
    this.free = 0;
    this.credit = NaN;
    this.pressAt = NaN;
    this.escapes = 0;
    this.escapedAt = -Infinity;
    /** EvilCrawlerFiredAt */
    this.firedAt = -Infinity;
    /** EvilCrawlerShrugAt */
    this.shrugAt = -Infinity;
    /** EvilCrawlerHolder */
    this.holder = null;
    this.nextStep = 0;
    /** A player's velocity measured on the server, blocks per second. */
    this.velocity = null;
    this.lastPos = null;
    /** A mob that hit something lately (Bedrock's stand-in for mob.getTarget() != null). */
    this.fightingUntil = -Infinity;
  }
}

const MARKS = new Map();

export function of(e) {
  const id = typeof e === "string" ? e : e.id;
  let m = MARKS.get(id);
  if (!m) {
    m = new Mark();
    MARKS.set(id, m);
  }
  return m;
}

export function peek(e) {
  if (!e) return null;
  const id = typeof e === "string" ? e : e.id;
  return MARKS.get(id) || null;
}

export function drop(id) {
  MARKS.delete(id);
}

export function clear() {
  MARKS.clear();
}

export function all() {
  return MARKS;
}
