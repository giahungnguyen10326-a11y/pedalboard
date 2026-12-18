/* Shared by reaper/build.js (JSFX) and reaper/clap/gen.js (CLAP): the pedals, their
   parameters and the preset table, read from the web app (js/effects.js, js/presets.js). */
const path = require('path');

const root = path.join(__dirname, '..');
global.window = global.window || {};
require(path.join(root, 'js/effects.js'));
require(path.join(root, 'js/presets.js'));
const { FX, ORDER, PRESETS, SLOTS } = window.PB;

/* The values a preset sets: phaser position, then per pedal "on" + its params, in SLOTS order
   (new pedals last, so the plugins' slider and parameter numbers stay put). */
const VALS = [{ v: 'ph_pos', def: 0 }];
for (const id of SLOTS) {
  VALS.push({ v: `${id}_on`, fx: id, on: true });
  for (const p of FX[id].params) VALS.push({ v: `${id}_${p.id}`, fx: id, p });
}

function presetValues(pr) {
  const order = pr.order || ORDER;
  return VALS.map(d => {
    if (d.v === 'ph_pos') return order.indexOf('phaser') < order.indexOf('wah') ? 1 : 0;
    const f = (pr.fx || {})[d.fx];
    if (d.on) return f && f.on ? 1 : 0;
    const x = f && f.p && f.p[d.p.id];
    if (typeof x !== 'number') return d.p.def;
    return d.p.type === 'switch' ? Math.max(0, Math.min(d.p.options.length - 1, x | 0)) : Math.max(d.p.min, Math.min(d.p.max, x));
  });
}
const TABLE = PRESETS.map(presetValues);

const clean = s => String(s).replace(/[,{}<>]/g, ' ').trim();
const num = v => String(Math.round(v * 1e6) / 1e6);
const step = p => (p.unit === 'Hz' || p.unit === 's' ? 0.01 : p.unit === 'ms' || p.unit === '%' ? 1 : 0.1);

module.exports = { root, FX, ORDER, PRESETS, VALS, TABLE, clean, num, step };
