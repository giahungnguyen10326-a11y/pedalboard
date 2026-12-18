#!/usr/bin/env node
/* Builds reaper/Pedalboard.jsfx from the web app's pedal and preset definitions
   (js/effects.js, js/presets.js), so knobs, ranges and presets stay in step.
   The DSP itself lives in reaper/dsp.eel (EEL2), written to match js/effects.js.

   node reaper/build.js                      -> reaper/Pedalboard.jsfx
   node reaper/build.js --preset 5 --out x   -> a copy whose defaults are preset 5 (for tests) */
const fs = require('fs');
const path = require('path');

const { root, FX, PRESETS, VALS, TABLE, clean, num, step } = require('./model');

const arg = (k, d) => { const i = process.argv.indexOf(k); return i > 0 ? process.argv[i + 1] : d; };
const defPreset = Math.max(1, Math.min(PRESETS.length, +arg('--preset', 1)));
const outFile = path.resolve(arg('--out', path.join(__dirname, 'Pedalboard.jsfx')));

const DEF = TABLE[defPreset - 1];

/* ---- sliders ---- */
const S = [];
const names = PRESETS.map(p => clean(p.name));
S.push(`slider1:preset=${defPreset}<0,${PRESETS.length},1{— Tuỳ chỉnh —,${names.join(',')}}>Preset`);
S.push('slider2:in_ch=0<0,2,1{Trộn trái + phải,Trái (Input 1),Phải (Input 2)}>Kênh vào');
S.push('slider3:in_db=0<-12,24,0.1>Input (dB)');
S.push('slider4:out_db=-6<-40,6,0.1>Master (dB)');
S.push('slider5:quality=1<0,1,1{Tiết kiệm CPU,Cao (oversampling 2x)}>Chất lượng tầng méo');
VALS.forEach((d, i) => {
  const n = i + 6, dv = num(DEF[i]);
  if (d.v === 'ph_pos') S.push(`slider${n}:ph_pos=${dv}<0,1,1{Sau EQ (mặc định),Trước Wah / Overdrive}>Vị trí Phaser`);
  else if (d.on) S.push(`slider${n}:${d.v}=${dv}<0,1,1{Tắt,Bật}>━━ ${clean(FX[d.fx].name).toUpperCase()} ━━`);
  else if (d.p.type === 'switch') S.push(`slider${n}:${d.v}=${dv}<0,${d.p.options.length - 1},1{${d.p.options.map(clean).join(',')}}>${FX[d.fx].name} › ${clean(d.p.label)}`);
  else S.push(`slider${n}:${d.v}=${dv}<${d.p.min},${d.p.max},${step(d.p)}${d.p.curve === 'log' ? ':log' : ''}>${FX[d.fx].name} › ${clean(d.p.label)}${d.p.unit ? ` (${d.p.unit})` : ''}`);
});

const NV = VALS.length;
const list = (fn, sep) => VALS.map((d, i) => fn(d.v, i)).join(sep);
const gen = `
NV = ${NV}; NP = ${PRESETS.length};
function apply_vals(b) ( ${list((v, i) => `${v} = b[${i}];`, ' ')} );
function save_vals(b) ( ${list((v, i) => `b[${i}] = ${v};`, ' ')} );
function same_vals(b) ( ${list((v, i) => `${v} == b[${i}]`, ' && ')}; );
function fill_presets() local(p) (
  p = PT;
${TABLE.map((row, k) => `  // ${k + 1}. ${PRESETS[k].name}\n  ${row.map(v => `p[0] = ${num(v)}; p += 1;`).join(' ')}`).join('\n')}
);`;

const dsp = fs.readFileSync(path.join(__dirname, 'dsp.eel'), 'utf8');
const out = dsp
  .replaceAll('{{SLIDERS}}', S.join('\n'))
  .replaceAll('{{GENERATED}}', gen.trim())
  .replaceAll('{{COUNT}}', String(PRESETS.length));
const bad = out.split(/\r?\n/).map(l => l.replace(/\/\/.*$/, '')).find(l => /\{\{|\b\d+(\.\d+)?e[-+]?\d/.test(l));
if (bad) throw new Error('Unreplaced placeholder or exponent literal (EEL2 has none): ' + bad);
fs.writeFileSync(outFile, out.replace(/\r?\n/g, '\r\n'), 'utf8');
console.log(`Wrote ${path.relative(root, outFile)}: ${S.length} sliders, ${PRESETS.length} presets, default preset ${defPreset} (${PRESETS[defPreset - 1].name}).`);
