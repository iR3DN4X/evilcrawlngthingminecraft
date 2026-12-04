// Optional timing of the tick's parts. Off in the game (one boolean test per call); the browser perf page
// (devtools/simtest/perf.html) turns it on to see where a tick goes.

export const Prof = { on: false, t: Object.create(null) };

const clock = globalThis.performance && typeof globalThis.performance.now === "function"
  ? () => globalThis.performance.now()
  : () => Date.now();

export function start() {
  return Prof.on ? clock() : 0;
}

export function stop(name, t0) {
  if (Prof.on) Prof.t[name] = (Prof.t[name] || 0) + clock() - t0;
}
