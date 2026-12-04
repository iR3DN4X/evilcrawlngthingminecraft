// The Java mod's per-level sets: EvilCrawler.ALL, Corpse.ALL and the eggs (level.getAllEntities()).
// Each script object is keyed by its Bedrock entity id.

export const CRAWLERS = new Map();
export const CORPSES = new Map();
export const EGGS = new Map();

function inDim(map, dimId) {
  const out = [];
  for (const o of map.values()) if (!o.isRemoved() && (!dimId || o.dimension.id === dimId)) out.push(o);
  return out;
}

/** EvilCrawler.all(level) */
export function crawlersIn(dimension) {
  return inDim(CRAWLERS, dimension && (dimension.id || dimension));
}

export function corpsesIn(dimension) {
  return inDim(CORPSES, dimension && (dimension.id || dimension));
}

export function eggsIn(dimension) {
  return inDim(EGGS, dimension && (dimension.id || dimension));
}

/** EvilCrawler.any() */
export function anyCrawler() {
  for (const c of CRAWLERS.values()) if (!c.isRemoved()) return true;
  return false;
}

/** Living crawlers in the whole world: what the Bedrock max_crawlers setting counts (dead ones rotting
 *  away and stillborn ones don't count). */
export function liveCount() {
  let n = 0;
  for (const c of CRAWLERS.values()) if (!c.isRemoved() && !c.stillborn && c.getAct() !== 8 /* ACT_DEAD */) n++;
  return n;
}

/** EvilCrawler.wild(level): untamed crawlers in this dimension (the natural spawn cap counts these). */
export function wildCount(dimension) {
  let n = 0;
  for (const c of crawlersIn(dimension)) if (!c.isTamed()) n++;
  return n;
}

export function crawlerOf(entity) {
  return entity ? CRAWLERS.get(entity.id) : undefined;
}

export function corpseOf(entity) {
  return entity ? CORPSES.get(entity.id) : undefined;
}

export function eggOf(entity) {
  return entity ? EGGS.get(entity.id) : undefined;
}
