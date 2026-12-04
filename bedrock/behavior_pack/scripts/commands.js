// Commands.java: every setting of the original as a chat command (the original's evil_crawler_* convars
// and its settings menu). Operators only, as the menu was superadmin-only.
//
// Bedrock custom commands take typed parameters, and a text slot will not take a bare number (ArachnoMod's
// Bedrock port found that the hard way), so the Java /crawler tree is split by what it takes:
//
//   /crawler [help|list|reset|spawn|somewhere|egg|wildegg|stomach|info|highlight|kill] [normal|black|on|off]
//   /crawlerset <setting> [value]      what a setting is and what it is now; or change it (1/0 for switches)
//   /crawlertoggle <switch> <true|false>   switch an on/off setting
//   /crawlercolor <#RRGGBB>            the flesh_color setting, in hex
//   /crawlerpaint <#RRGGBB|reset>      paints the nearest crawler (dyes do it too)
//   /crawlersize <0.25-10>             /crawler changesize: the living crawlers and the next ones
//   /crawlerprompt [true|false]        your own mash prompt (anyone)
//
// Bedrock needs a namespace, so they are registered as evilcrawler:crawler and so on; the game also takes
// them without it. A command callback may not change the world, so everything that does is deferred.

import * as mc from "@minecraft/server";
import * as S from "./settings.js";
import * as Clock from "./lib/clock.js";
import { U } from "./lib/m.js";
import { crawlersIn, eggsIn, CRAWLERS } from "./registry.js";
import { BLACK, NORMAL, PARTS } from "./crawler/consts.js";
import { EvilCrawler } from "./crawler/crawler.js";
import { CrawlerEgg, HALF_Z } from "./egg.js";
import { letLoose, aim } from "./items.js";
import { tryLay } from "./wild_eggs.js";
import * as Hud from "./hud.js";
import { pos, eye, look, nameOf, yaw as yawOf } from "./lib/ents.js";
import { frameOf } from "./crawler/eggs.js";

const PERMISSION = mc.CommandPermissionLevel || {};
const PARAM = mc.CustomCommandParamType || {};
const STATUS = mc.CustomCommandStatus || { Success: 0, Failure: 1 };
const ok = (message) => ({ status: STATUS.Success, message });
const fail = (message) => ({ status: STATUS.Failure, message });

const ACTIONS = ["help", "list", "reset", "spawn", "somewhere", "egg", "wildegg", "stomach", "info", "highlight", "kill"];
const OPTIONS = ["normal", "black", "on", "off"];
const MAX_LISTED = 20;

let onApplied = () => {};

export function registerCommands(applied) {
  onApplied = applied || onApplied;
  if (!mc.system.beforeEvents || !mc.system.beforeEvents.startup) return;
  mc.system.beforeEvents.startup.subscribe((init) => {
    const reg = init.customCommandRegistry;
    try {
      reg.registerEnum("evilcrawler:action", ACTIONS);
      reg.registerEnum("evilcrawler:option", OPTIONS);
      reg.registerCommand({
        name: "evilcrawler:crawler",
        description: "Evil Crawling Thing: help, list, reset, spawn [normal|black], somewhere, egg, wildegg, stomach, info, highlight [on|off], kill",
        permissionLevel: PERMISSION.GameDirectors,
        cheatsRequired: false,
        optionalParameters: [{ type: PARAM.Enum, name: "evilcrawler:action" }, { type: PARAM.Enum, name: "evilcrawler:option" }],
      }, (origin, action, option) => crawler(origin, action, option));

      reg.registerEnum("evilcrawler:setting", S.DEFS.map((d) => d.name));
      reg.registerCommand({
        name: "evilcrawler:crawlerset",
        description: "Show an Evil Crawling Thing setting, or change it (switches take 1/0).",
        permissionLevel: PERMISSION.GameDirectors,
        cheatsRequired: false,
        mandatoryParameters: [{ type: PARAM.Enum, name: "evilcrawler:setting" }],
        optionalParameters: [{ type: PARAM.Float, name: "value" }],
      }, (origin, setting, value) => setCommand(setting, value));

      reg.registerEnum("evilcrawler:switch", S.DEFS.filter((d) => d.isToggle()).map((d) => d.name));
      reg.registerCommand({
        name: "evilcrawler:crawlertoggle",
        description: "Turn an on/off Evil Crawling Thing setting on or off.",
        permissionLevel: PERMISSION.GameDirectors,
        cheatsRequired: false,
        mandatoryParameters: [{ type: PARAM.Enum, name: "evilcrawler:switch" }, { type: PARAM.Boolean, name: "on" }],
      }, (origin, setting, on) => setCommand(setting, on ? 1 : 0));

      reg.registerCommand({
        name: "evilcrawler:crawlercolor",
        description: "The crawlers' flesh colour (the flesh_color setting), as #RRGGBB.",
        permissionLevel: PERMISSION.GameDirectors,
        cheatsRequired: false,
        mandatoryParameters: [{ type: PARAM.String, name: "color" }],
      }, (origin, color) => {
        const v = hex(color);
        if (v === null) return fail("Use #RRGGBB, e.g. #5A282C");
        return setCommand("flesh_color", v);
      });

      reg.registerCommand({
        name: "evilcrawler:crawlerpaint",
        description: "Paints the nearest crawler #RRGGBB (or reset). Dyes do it too.",
        permissionLevel: PERMISSION.GameDirectors,
        cheatsRequired: false,
        mandatoryParameters: [{ type: PARAM.String, name: "color" }],
      }, (origin, color) => paint(origin, color));

      reg.registerCommand({
        name: "evilcrawler:crawlersize",
        description: "Size of the living crawlers and the next ones (0.25-10).",
        permissionLevel: PERMISSION.GameDirectors,
        cheatsRequired: false,
        mandatoryParameters: [{ type: PARAM.Float, name: "size" }],
      }, (origin, size) => changeSize(size));

      reg.registerCommand({
        name: "evilcrawler:crawlerprompt",
        description: "Your own mash prompt while a crawler has you: on or off.",
        permissionLevel: PERMISSION.Any,
        cheatsRequired: false,
        optionalParameters: [{ type: PARAM.Boolean, name: "on" }],
      }, (origin, on) => {
        const p = playerOf(origin);
        if (!p) return fail("Only a player has a mash prompt.");
        if (on === undefined) return ok(`Mash prompt is ${Hud.promptOn(p) ? "on" : "off"}. /crawlerprompt true|false`);
        mc.system.run(() => Hud.setPrompt(p, on));
        return ok(`Mash prompt ${on ? "on" : "off"}.`);
      });
    } catch (e) {
      console.warn(`[evilcrawler] command registration failed: ${e}`);
    }
  });
}

function playerOf(origin) {
  const e = origin && (origin.sourceEntity || origin.initiator);
  return e && e.typeId === "minecraft:player" ? e : null;
}

function whereOf(origin) {
  const p = playerOf(origin);
  if (p) return { dimension: p.dimension, at: pos(p), player: p };
  const e = origin && origin.sourceEntity;
  if (e) return { dimension: e.dimension, at: pos(e), player: null };
  const b = origin && origin.sourceBlock;
  if (b) return { dimension: b.dimension, at: { x: b.location.x, y: b.location.y, z: b.location.z }, player: null };
  return { dimension: mc.world.getDimension("minecraft:overworld"), at: { x: 0, y: 64, z: 0 }, player: null };
}

function hex(raw) {
  const s = String(raw).trim().toLowerCase().replace(/^#/, "").replace(/^0x/, "");
  return /^[0-9a-f]{6}$/.test(s) ? parseInt(s, 16) : null;
}

function later(fn) {
  mc.system.run(() => {
    try { fn(); } catch (e) { console.warn(`[evilcrawler] command failed: ${e}`); }
  });
}

function say(player, text) {
  if (player) try { player.sendMessage(text); } catch (e) {}
  else console.warn(text);
}

function crawler(origin, action, option) {
  const a = String(action || "help").toLowerCase();
  const w = whereOf(origin);
  const p = w.player;
  switch (a) {
    case "help":
      return ok([
        "§4Evil Crawling Thing§7 - port of xandwrp's Garry's Mod addon",
        "§7/crawler list - every setting and its value",
        "§7/crawlerset <setting> [value] - show or change one (try tab); /crawlertoggle <switch> true|false",
        "§7/crawler reset - everything back to the defaults",
        "§7/crawlersize <0.25-10> - resize the living crawlers and the next ones",
        "§7/crawler spawn [normal|black] - spawn one where you look",
        "§7/crawler somewhere | egg | wildegg - out of sight / an egg where you look / a wild egg near you",
        "§7/crawler stomach | info - the nearest crawler (info: its exact position); /crawlerpaint <#RRGGBB|reset>",
        "§7/crawler highlight [on|off] - every crawler and egg shows through walls; lists where they are",
        "§7/crawler kill - remove every crawler",
        "§7/crawlercolor <#RRGGBB> - the flesh colour; /crawlerprompt true|false - your own mash prompt",
      ].join("\n"));
    case "list": {
      const lines = S.DEFS.map((d) => {
        const v = S.get(d.name);
        const changed = Math.abs(v - d.def) > 1e-9;
        return `${changed ? "§6" : "§e"}${d.name}§f = ${S.show(d, v)}§8   (${d.label}, default ${S.show(d, d.def)})`;
      });
      return ok(lines.join("\n"));
    }
    case "reset":
      later(() => {
        S.resetAll();
        S.save();
        onApplied("health");
      });
      return ok("§eEvery Evil Crawling Thing setting is back to its default.");
    case "spawn": {
      if (!p) return fail("Only a player can spawn one where they look.");
      const variant = option === "normal" ? NORMAL : option === "black" ? BLACK : -1;
      later(() => {
        if (EvilCrawler.atLimit()) {
          say(p, EvilCrawler.limitMessage());
          return;
        }
        const tr = aim(p);
        if (!tr) {
          say(p, "§cLook at a block (within 64) to spawn it there.");
          return;
        }
        const c = EvilCrawler.spawnAt(p.dimension, tr.pos, tr.normal, yawOf(p), p);
        if (c && variant >= 0) c.setVariant(variant);
      });
      return ok("");
    }
    case "somewhere":
      later(() => {
        if (EvilCrawler.atLimit()) {
          say(p, EvilCrawler.limitMessage());
          return;
        }
        const c = letLoose(w.dimension, p, p ? eye(p) : w.at);
        say(p, c ? "§4An Evil Crawler is out there somewhere." : "§cNowhere out of sight to put it.");
      });
      return ok("");
    case "egg": {
      if (!p) return fail("Only a player can put an egg where they look.");
      later(() => {
        const tr = aim(p);
        if (!tr) {
          say(p, "§cLook at a block (within 64) to put the egg there.");
          return;
        }
        let fwd = look(p);
        fwd = fwd.subtract(tr.normal.scale(fwd.dot(tr.normal)));
        CrawlerEgg.create(p.dimension, tr.pos.add(tr.normal.scale((HALF_Z + 1) * U)), tr.normal, fwd.lengthSqr() > 1e-4 ? fwd.cross(tr.normal) : null, p.id);
      });
      return ok("");
    }
    case "wildegg": {
      if (!p) return fail("Only a player can have a wild egg put near them.");
      later(() => {
        const egg = tryLay(p.dimension, p);
        if (!egg) say(p, "§cNo dark, hidden, sheltered spot within 20-56 blocks for a wild egg (try underground).");
        else say(p, `§4A wild egg is hidden ${egg.position().distanceTo(pos(p)).toFixed(0)} blocks away.`);
      });
      return ok("");
    }
    case "stomach": {
      const c = nearest(w);
      if (!c) return fail("There's no crawler in this dimension.");
      const st = c.stomach;
      let digested = 0;
      for (const v of st.victims) if (v.digested >= 0) digested++;
      const lines = [`§4Evil Crawling Thing stomach§7  ${st.victims.length} eaten, ${digested} digested, ${st.victims.length - digested} going down`];
      const knows = [];
      if (c.knowledge()) for (const [k, v] of c.knowledge()) knows.push(`${k} ${v.toFixed(2)}`);
      lines.push(`§7${c.getGorged()} parts eaten    Knows ${knows.length ? knows.join(", ") : "nothing"}`);
      const now = Clock.now();
      let shown = 0;
      for (let i = st.victims.length - 1; i >= 0 && shown < 12; i--, shown++) {
        const v = st.victims[i];
        const status = v.digested >= 0 ? `digested after ${(v.digested - v.at).toFixed(1)}s` : `${Math.floor(v.parts * 100 / PARTS.length)}%`;
        lines.push(`§f#${v.n} ${v.name} (${v.kind})  parts ${v.parts}/${PARTS.length}  ${status}${v.weapon ? "  holding " + v.weapon : ""}  ${Math.floor(now - v.at)}s ago`);
      }
      return ok(lines.join("\n"));
    }
    case "info": {
      const c = nearest(w);
      if (!c) return fail("There's no crawler in this dimension.");
      return ok(`§f${c.describe()}\n§7Position: ${where(c.entityPos(), c.dimension, w.at)}`);
    }
    case "highlight": {
      const on = option !== "off";
      later(() => {
        S.set("highlight", on ? 1 : 0);
        S.save();
        if (!on) {
          say(p, "§eHighlight off.");
          return;
        }
        const found = [];
        const here = crawlersIn(w.dimension);
        for (const c of here) found.push({ kind: "crawler", o: c, at: c.entityPos() });
        const eggs = eggsIn(w.dimension).filter((e) => e.intact());
        for (const e of eggs) found.push({ kind: "egg", o: e, at: e.position() });
        const from = w.at;
        const dist = (q) => Math.hypot(q.x - from.x, q.y - from.y, q.z - from.z);
        found.sort((a, b) => dist(a.at) - dist(b.at));
        const lines = [`§eHighlight on: §7${here.length} crawler${here.length === 1 ? "" : "s"} and ${eggs.length} egg${eggs.length === 1 ? "" : "s"} here show their name through walls (for everyone, as far as you can see them). /crawler highlight off to stop.`];
        let shown = 0;
        for (const f of found) {
          if (shown++ >= MAX_LISTED) {
            lines.push(`§7... and ${found.length - MAX_LISTED} more further away.`);
            break;
          }
          lines.push(entry(f, w.dimension, from));
        }
        for (const id of ["minecraft:overworld", "minecraft:nether", "minecraft:the_end"]) {
          if (id === w.dimension.id) continue;
          const n = crawlersIn(id).length, m = eggsIn(id).filter((e) => e.intact()).length;
          if (n + m > 0) lines.push(`§7Also in ${id}: ${n} crawler${n === 1 ? "" : "s"}, ${m} egg${m === 1 ? "" : "s"} (run it there to list them).`);
        }
        say(p, lines.join("\n"));
      });
      return ok("");
    }
    case "kill": {
      let n = 0;
      for (const c of [...CRAWLERS.values()]) {
        if (!c.isRemoved()) n++;
      }
      later(() => {
        for (const c of [...CRAWLERS.values()]) c.discard();
      });
      return ok(`§eRemoved ${n} crawler${n === 1 ? "" : "s"}.`);
    }
  }
  return fail("Usage: /crawler help");
}

function nearest(w) {
  let best = null, bd = Infinity;
  for (const c of crawlersIn(w.dimension)) {
    const b = c.bodyPos();
    const d = Math.hypot(b.x - w.at.x, b.y - w.at.y, b.z - w.at.z);
    if (d < bd) {
      best = c;
      bd = d;
    }
  }
  return best;
}

/** Exact x, y, z (Bedrock chat can't be clicked: the /tp to get there is spelled out), then its block, how far away and which dimension. */
function where(at, dimension, from) {
  const f = (v) => v.toFixed(2);
  const d = Math.hypot(at.x - from.x, at.y - from.y, at.z - from.z);
  return `§bx=${f(at.x)}, y=${f(at.y)}, z=${f(at.z)}§7  (block ${Math.floor(at.x)} ${Math.floor(at.y)} ${Math.floor(at.z)}, ${d.toFixed(0)} blocks away, ${dimension.id})  §8/tp @s ${f(at.x)} ${f(at.y)} ${f(at.z)}`;
}

function entry(f, dimension, from) {
  let what;
  if (f.kind === "crawler") {
    const c = f.o;
    const tags = [];
    if (c.getVariant() === BLACK) tags.push("black");
    if (c.isTamed()) tags.push("tamed");
    if (c.natural) tags.push("natural");
    if (c.rider()) tags.push("ridden by " + nameOf(c.rider()));
    what = `§4Crawler${tags.length ? " (" + tags.join(", ") + ")" : ""}`;
  } else {
    const e = f.o;
    what = `§6${e.wild ? "Wild egg" : "Egg"}, hatches in ${e.hatchIn().toFixed(0)} s`;
  }
  return `${what}§7 at ${where(f.at, dimension, from)}`;
}

function setCommand(setting, value) {
  const name = String(setting);
  const d = S.def(name);
  if (!d) return fail(`No setting called ${name}. /crawler list shows them all.`);
  if (value === undefined || value === null) {
    const range = d.color ? `#RRGGBB, default ${S.show(d, d.def)}` : `range ${S.show(d, d.min)} to ${S.show(d, d.max)}, default ${S.show(d, d.def)}`;
    return ok(`§e${d.label}§f (${d.name}) = ${S.show(d, S.get(name))}\n§7${d.help}\n§8${range}${d.isToggle() ? `  (/crawlertoggle ${d.name} true|false)` : d.color ? `  (/crawlercolor #RRGGBB)` : ""}`);
  }
  const v = Number(value);
  if (!Number.isFinite(v)) return fail(`Not a value for ${name}: ${value}`);
  // what will be stored, worked out without changing anything (the callback may not touch the world)
  let stored = Math.min(d.max, Math.max(d.min, v));
  if (d.color) stored = Math.floor(stored);
  if (d.isToggle()) stored = stored >= 0.5 ? 1 : 0;
  later(() => {
    S.set(name, v);
    S.save();
    onApplied(name);
  });
  let msg = `§e${d.label}§f (${name}) is now ${S.show(d, stored)}`;
  if (Math.abs(stored - v) > 1e-9 && !d.isToggle()) msg += `\n§8(kept inside ${S.show(d, d.min)} to ${S.show(d, d.max)})`;
  return ok(msg);
}

function changeSize(size) {
  const d = S.def("size");
  let stored = Math.min(d.max, Math.max(d.min, Number(size)));
  if (!Number.isFinite(stored)) return fail("Usage: /crawlersize <0.25-10>");
  let n = 0;
  for (const c of CRAWLERS.values()) if (!c.isRemoved() && c.getAct() !== 8 && !c.getRunt()) n++;
  later(() => {
    stored = S.set("size", stored);
    S.save();
    for (const c of CRAWLERS.values()) {
      if (!c.isRemoved() && c.getAct() !== 8 && !c.getRunt()) c.setBorn(stored);
    }
  });
  return ok(`§eCrawler size is now ${S.show(d, stored)} (${n} living one${n === 1 ? "" : "s"} resized).`);
}

function paint(origin, raw) {
  const w = whereOf(origin);
  const c = nearest(w);
  if (!c) return fail("There's no crawler in this dimension.");
  const s = String(raw).trim().toLowerCase();
  if (s === "reset") {
    later(() => c.setColorOverride(-1));
    return ok("");
  }
  const v = hex(s);
  if (v === null) return fail("Use #RRGGBB, e.g. #5A282C");
  later(() => c.setColorOverride(v));
  return ok("");
}
