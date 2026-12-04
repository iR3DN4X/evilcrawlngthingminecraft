// Holding a player in place: the Bedrock stand-in for the Java mod's per-tick connection.teleport().
//
// Java moves a grabbed player to the coil every tick, and a player inside a body to the body's middle.
// On Bedrock a player teleported every tick fights their own client's movement, so the player rides
// an invisible seat (evilcrawler:grip) that the script moves instead, with their movement and
// dismount inputs switched off while it has them (InputPermissionCategory). The seat goes as soon as
// they are let go.

import { InputPermissionCategory } from "@minecraft/server";
import { GRIP_TYPE, valid, teleport, remove, riders, isPlayer } from "./lib/ents.js";

const SEATS = new Map();   // player id -> { seat, player }

function perms(p, on) {
  try {
    const ip = p.inputPermissions;
    ip.setPermissionCategory(InputPermissionCategory.Movement, on);
    ip.setPermissionCategory(InputPermissionCategory.Dismount, on);
  } catch (e) {}
}

/** Keeps the player at `at` (feet) this tick. */
export function hold(p, at) {
  if (!isPlayer(p) || !valid(p)) return;
  let g = SEATS.get(p.id);
  if (!g || !valid(g.seat)) {
    let seat;
    try { seat = p.dimension.spawnEntity(GRIP_TYPE, { x: at.x, y: at.y, z: at.z }); } catch (e) { return; }
    g = { seat, player: p };
    SEATS.set(p.id, g);
    perms(p, false);
  } else if (g.seat.dimension.id !== p.dimension.id) {
    remove(g.seat);
    SEATS.delete(p.id);
    return;
  } else {
    teleport(g.seat, at);
  }
  g.player = p;
  const on = riders(g.seat);
  if (!on.some((r) => r.id === p.id)) {
    try { g.seat.getComponent("minecraft:rideable").addRider(p); } catch (e) {}
  }
}

export function held(p) {
  const g = SEATS.get(p.id);
  return !!g && valid(g.seat);
}

/** Lets them go. */
export function free(p) {
  const id = typeof p === "string" ? p : p.id;
  const g = SEATS.get(id);
  if (!g) return;
  SEATS.delete(id);
  try { g.seat.getComponent("minecraft:rideable").ejectRiders(); } catch (e) {}
  remove(g.seat);
  if (valid(g.player)) perms(g.player, true);
}

/** Seats nobody is held in any more (a player left, a crawler vanished...). */
export function sweep(stillHeld) {
  for (const [id, g] of SEATS) {
    if (!valid(g.player) || !stillHeld(g.player)) free(id);
  }
}

export function seatIds() {
  const s = new Set();
  for (const g of SEATS.values()) if (valid(g.seat)) s.add(g.seat.id);
  return s;
}

export function freeAll() {
  for (const id of [...SEATS.keys()]) free(id);
}
