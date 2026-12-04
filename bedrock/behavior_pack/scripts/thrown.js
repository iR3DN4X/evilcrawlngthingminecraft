// Thrown.java: props a crawler has flung (ENT:Hurl). A flung prop in Garry's Mod hurts whoever it hits
// through the physics engine; loose things in Minecraft don't, so each one is watched for two seconds
// and the blow lands when it reaches its target.

import { valid, box, boxesIntersect, inflate, hurt as hurtEntity, isPlayer } from "./lib/ents.js";
import { EntityDamageCause } from "@minecraft/server";

const FLIGHTS = [];

export function track(prop, target, by, mass, now) {
  FLIGHTS.push({ prop, target, by, mass, until: now + 2 });
}

export function tick(now) {
  for (let i = FLIGHTS.length - 1; i >= 0; i--) {
    const f = FLIGHTS[i];
    const targetGone = typeof f.target.isRemoved === "function" ? f.target.isRemoved() : !valid(f.target);
    if (now > f.until || !valid(f.prop) || targetGone) {
      FLIGHTS.splice(i, 1);
      continue;
    }
    if (typeof f.target.isRemoved === "function") continue;   // only living entities take the blow
    if (boxesIntersect(inflate(box(f.prop), 0.3), box(f.target))) {
      const dmg = Math.max(1, Math.min(10, f.mass / 15));
      hurtEntity(f.target, dmg, f.by && f.by.entity, EntityDamageCause.projectile);
      FLIGHTS.splice(i, 1);
    }
  }
}

export function clear() {
  FLIGHTS.length = 0;
}
