// Late-bound calls between modules that would otherwise import each other in a circle (an egg hatches a
// crawler; a crawler lays an egg). main.js fills these in at startup.

export const Hooks = {
  /** (dimension, at Vec3, up Vec3, yawDegrees, opts {master, natural, born, runt, stillborn, variant}) -> crawler */
  spawnCrawler: null,
  /** (dimension, at, normal, longAxis, masterId, opts {wild, hatchIn}) -> egg */
  layEgg: null,
};
