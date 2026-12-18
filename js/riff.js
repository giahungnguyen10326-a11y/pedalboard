/* Demo DI guitar riff, synthesised with Karplus-Strong plucked strings,
   so the pedalboard can be tried without a guitar plugged in.
   E minor, 100 BPM, 8 bars: strummed chords, palm-muted chugs, a pentatonic lick. */
(() => {
  const PB = (window.PB = window.PB || {});

  function pluck(out, sr, midi, t0, t1, vel, pm) {
    const f = 440 * Math.pow(2, (midi - 69) / 12);
    const D = sr / f, L = Math.max(2, Math.floor(D - 0.6)), fr = D - 0.5 - L, C = (1 - fr) / (1 + fr);
    const ring = new Float32Array(L);
    const br = pm ? 0.18 : 0.35 + 0.4 * vel;
    let lp = 0, mean = 0;
    for (let i = 0; i < L; i++) { lp += br * (Math.random() * 2 - 1 - lp); ring[i] = lp; mean += lp; }
    mean /= L;
    const pp = Math.max(1, Math.round(L * 0.13)), ex = ring.slice();
    for (let i = 0; i < L; i++) ring[i] = ex[i] - ex[(i + L - pp) % L];
    const T60 = pm ? 0.18 : 4 * Math.pow(82 / f, 0.45);
    const g = Math.pow(10, -3 / (f * T60));
    const s0 = Math.round(t0 * sr), s1 = Math.min(out.length, Math.round(t1 * sr)), fade = Math.round(0.015 * sr);
    let p = 0, prev = 0, ax = 0, ay = 0, pz = 0;
    for (let n = s0; n < s1; n++) {
      const d = ring[p];
      let a = 0.5 * (d + prev) * g;
      prev = d;
      if (pm) { pz += 0.3 * (a - pz); a = pz; }
      const y = C * a + ax - C * ay;
      ax = a; ay = y;
      ring[p] = y;
      if (++p === L) p = 0;
      const left = s1 - n;
      out[n] += d * vel * (left < fade ? left / fade : 1);
    }
  }

  PB.makeRiff = function (ctx) {
    const sr = ctx.sampleRate, e8 = 0.3, B = 8 * e8, total = 8 * B;
    const tuning = [40, 45, 50, 55, 59, 64];
    const CH = {
      Em: [0, 2, 2, 0, 0, 0], C: [-1, 3, 2, 0, 1, 0], G: [3, 2, 0, 0, 0, 3], D: [-1, -1, 0, 2, 3, 2],
      E5: [0, 2, 2, -1, -1, -1], G5: [3, 5, 5, -1, -1, -1], A5: [5, 7, 7, -1, -1, -1],
    };
    const ev = [];
    const strum = (name, t, up, vel, ring, pm = false) => {
      const shape = CH[name], strings = up ? [5, 4, 3, 2] : [0, 1, 2, 3, 4, 5];
      let k = 0;
      for (const s of strings) {
        if (shape[s] < 0) continue;
        ev.push({ s, f: shape[s], t: t + k * 0.011, v: vel * (0.8 + Math.random() * 0.2), ring, pm });
        k++;
      }
    };
    // Bars 1-4: chords, down-down-up-up-down-up.
    ['Em', 'C', 'G', 'D'].forEach((c, i) => {
      [[0, 0], [2, 0], [3, 1], [5, 1], [6, 0], [7, 1]].forEach(([pos, up]) => strum(c, i * B + pos * e8, up, up ? 0.6 : 0.85, 4));
    });
    // Bars 5-6: palm-muted chugs with accents.
    const chug = t => strum('E5', t, 0, 0.9, e8 * 0.9, true);
    for (let k = 0; k < 6; k++) chug(4 * B + k * e8);
    strum('G5', 4 * B + 6 * e8, 0, 1, e8 * 0.95);
    strum('A5', 4 * B + 7 * e8, 0, 1, e8 * 0.95);
    for (let k = 0; k < 4; k++) chug(5 * B + k * e8);
    strum('G5', 5 * B + 4 * e8, 0, 1, 2 * e8 * 0.95);
    strum('A5', 5 * B + 6 * e8, 0, 1, 2 * e8 * 0.95);
    // Bars 7-8: E minor pentatonic lick at the 12th fret.
    const lick = [[5, 15, 1], [5, 12, 1], [4, 15, 1], [4, 12, 1], [3, 14, 1], [3, 12, 1], [2, 14, 2],
      [2, 12, 1], [2, 14, 1], [3, 12, 1], [3, 14, 1], [4, 12, 1], [4, 15, 1], [5, 12, 2]];
    let t = 6 * B;
    for (const [s, f, d] of lick) { ev.push({ s, f, t, v: 1, ring: d * e8 * 1.6, pm: false }); t += d * e8; }

    const len = Math.ceil(total * sr), out = new Float32Array(len);
    for (let s = 0; s < 6; s++) {
      const list = ev.filter(e => e.s === s).sort((a, b) => a.t - b.t);
      list.forEach((e, i) => {
        const end = Math.min(i + 1 < list.length ? list[i + 1].t : total, e.t + e.ring, total);
        pluck(out, sr, tuning[s] + e.f, e.t, end, e.v, e.pm);
      });
    }
    let x1 = 0, y1 = 0, pk = 0;
    for (let i = 0; i < len; i++) {
      const y = out[i] - x1 + 0.995 * y1;
      x1 = out[i]; y1 = y; out[i] = y;
      if (Math.abs(y) > pk) pk = Math.abs(y);
    }
    const k = 0.5 / (pk || 1);
    for (let i = 0; i < len; i++) out[i] *= k;
    const buf = ctx.createBuffer(1, len, sr);
    buf.getChannelData(0).set(out);
    return buf;
  };

  // YIN pitch detector for the tuner. Returns Hz or null.
  PB.detectPitch = function (buf, sr) {
    const n = buf.length;
    let rms = 0;
    for (let i = 0; i < n; i++) rms += buf[i] * buf[i];
    if (Math.sqrt(rms / n) < 0.006) return null;
    const maxLag = Math.min(Math.floor(sr / 60), n >> 1), minLag = Math.floor(sr / 1300), W = n - maxLag;
    if (!PB._yin || PB._yin.length < maxLag + 2) PB._yin = new Float32Array(maxLag + 2);
    const d = PB._yin;
    let run = 0;
    d[0] = 1;
    for (let tau = 1; tau <= maxLag; tau++) {
      let s = 0;
      for (let i = 0; i < W; i++) { const x = buf[i] - buf[i + tau]; s += x * x; }
      run += s;
      d[tau] = run ? (s * tau) / run : 1;
    }
    let tau = -1;
    for (let t = minLag; t < maxLag; t++) {
      if (d[t] < 0.15) { while (t + 1 < maxLag && d[t + 1] < d[t]) t++; tau = t; break; }
    }
    if (tau < 1) return null;
    const a = d[tau - 1], b = d[tau], c = d[tau + 1], den = a - 2 * b + c;
    return sr / (tau + (den ? (a - c) / (2 * den) : 0));
  };
})();
