/* AudioWorklet processors: noise gate, compressor, wah, phaser.
   This file runs in two places:
   - as an AudioWorklet module, where it registers the processors;
   - as a normal page script, where it only exposes its own source, so the app
     can load the processors from a Blob when opened straight from disk (file://). */
function pbProcessors() {
  const clamp = (x, a, b) => (x < a ? a : x > b ? b : x);
  const K = (name, def) => ({ name, defaultValue: def, automationRate: 'k-rate' });

  class Gate extends AudioWorkletProcessor {
    static get parameterDescriptors() { return [K('threshold', -60), K('release', 0.15)]; }
    constructor() {
      super();
      this.env = 0; this.g = 0; this.hold = 0; this.open = false; this.tick = 0; this.sent = null;
    }
    process(inputs, outputs, p) {
      const inp = inputs[0], out = outputs[0];
      if (!inp || !inp.length) return true;
      const sr = sampleRate, n = inp[0].length, nc = inp.length;
      const thr = Math.pow(10, p.threshold[0] / 20), lo = thr * 0.5;
      const ea = Math.exp(-1 / (0.0005 * sr)), er = Math.exp(-1 / (0.04 * sr));
      const ga = Math.exp(-1 / (0.001 * sr)), gr = Math.exp(-1 / (Math.max(0.005, p.release[0]) * 0.2 * sr));
      const holdN = 0.04 * sr;
      for (let i = 0; i < n; i++) {
        let x = 0;
        for (let c = 0; c < nc; c++) { const v = Math.abs(inp[c][i]); if (v > x) x = v; }
        this.env = x > this.env ? ea * this.env + (1 - ea) * x : er * this.env + (1 - er) * x;
        if (this.env > thr) { this.open = true; this.hold = holdN; }
        else if (this.open && this.env < lo) { if (this.hold > 0) this.hold--; else this.open = false; }
        const t = this.open ? 1 : 0, k = t > this.g ? ga : gr;
        this.g = k * this.g + (1 - k) * t;
        for (let c = 0; c < out.length; c++) out[c][i] = inp[c < nc ? c : 0][i] * this.g;
      }
      if ((this.tick += n) >= 2048) {
        this.tick = 0;
        if (this.sent !== this.open) { this.sent = this.open; this.port.postMessage(this.open); }
      }
      return true;
    }
  }

  // Feed-forward compressor with soft knee. No look-ahead, so it adds no latency.
  class Comp extends AudioWorkletProcessor {
    static get parameterDescriptors() {
      return [K('threshold', -30), K('ratio', 4), K('attack', 0.008), K('release', 0.25), K('makeup', 0)];
    }
    constructor() { super(); this.gr = 0; }
    process(inputs, outputs, p) {
      const inp = inputs[0], out = outputs[0];
      if (!inp || !inp.length) return true;
      const sr = sampleRate, n = inp[0].length, nc = inp.length;
      const thr = p.threshold[0], slope = 1 / Math.max(1, p.ratio[0]) - 1, knee = 8;
      const ca = Math.exp(-1 / (Math.max(0.0005, p.attack[0]) * sr));
      const cr = Math.exp(-1 / (Math.max(0.01, p.release[0]) * sr));
      const mk = Math.pow(10, p.makeup[0] / 20);
      for (let i = 0; i < n; i++) {
        let x = 1e-6;
        for (let c = 0; c < nc; c++) { const v = Math.abs(inp[c][i]); if (v > x) x = v; }
        const over = 20 * Math.log10(x) - thr;
        let t = 0;
        if (over >= knee / 2) t = slope * over;
        else if (over > -knee / 2) { const z = over + knee / 2; t = slope * z * z / (2 * knee); }
        const k = t < this.gr ? ca : cr;
        this.gr = k * this.gr + (1 - k) * t;
        const g = Math.pow(10, this.gr / 20) * mk;
        for (let c = 0; c < out.length; c++) out[c][i] = inp[c < nc ? c : 0][i] * g;
      }
      return true;
    }
  }

  // Resonant state-variable filter swept by the playing envelope (auto) or a fixed pedal position.
  class Wah extends AudioWorkletProcessor {
    static get parameterDescriptors() { return [K('auto', 1), K('sens', 0.5), K('pos', 0.1), K('q', 6)]; }
    constructor() {
      super();
      this.env = 0; this.e = 0; this.g = 0.05;
      this.s1 = new Float64Array(8); this.s2 = new Float64Array(8);
    }
    process(inputs, outputs, p) {
      const inp = inputs[0], out = outputs[0];
      if (!inp || !inp.length) return true;
      const sr = sampleRate, n = inp[0].length, nc = inp.length;
      const auto = p.auto[0] > 0.5, sens = p.sens[0] * 10, pos = p.pos[0], k = 1 / Math.max(0.5, p.q[0]);
      const ea = Math.exp(-1 / (0.004 * sr)), er = Math.exp(-1 / (0.15 * sr));
      const lo = 320, hi = 2300, sm = 1 - Math.exp(-8 / (0.02 * sr));
      for (let i = 0; i < n; i++) {
        let x = 0;
        for (let c = 0; c < nc; c++) { const v = Math.abs(inp[c][i]); if (v > x) x = v; }
        this.env = x > this.env ? ea * this.env + (1 - ea) * x : er * this.env + (1 - er) * x;
        if ((i & 7) === 0) {
          const target = clamp(pos + (auto ? this.env * sens : 0), 0, 1);
          this.e += (target - this.e) * sm;
          this.g = Math.tan(Math.PI * lo * Math.pow(hi / lo, this.e) / sr);
        }
        const g = this.g, a1 = 1 / (1 + g * (g + k)), a2 = g * a1, a3 = g * a2;
        for (let c = 0; c < out.length && c < 8; c++) {
          const xi = inp[c < nc ? c : 0][i];
          const v3 = xi - this.s2[c];
          const v1 = a1 * this.s1[c] + a2 * v3;
          const v2 = this.s2[c] + a2 * this.s1[c] + a3 * v3;
          this.s1[c] = 2 * v1 - this.s1[c];
          this.s2[c] = 2 * v2 - this.s2[c];
          out[c][i] = 2.2 * k * v1 + 0.3 * v2;
        }
      }
      return true;
    }
  }

  // 4 or 8 first-order all-pass stages swept exponentially, with feedback.
  class Phaser extends AudioWorkletProcessor {
    static get parameterDescriptors() { return [K('rate', 0.5), K('depth', 0.7), K('fb', 0.35), K('stages', 4)]; }
    constructor() {
      super();
      this.ph = 0; this.a = 0; this.last = new Float64Array(8); this.zx = []; this.zy = [];
      for (let c = 0; c < 8; c++) { this.zx.push(new Float64Array(8)); this.zy.push(new Float64Array(8)); }
    }
    process(inputs, outputs, p) {
      const inp = inputs[0], out = outputs[0];
      if (!inp || !inp.length) return true;
      const sr = sampleRate, n = inp[0].length, nc = inp.length;
      const inc = p.rate[0] / sr, st = p.stages[0] > 6 ? 8 : 4, fb = clamp(p.fb[0], 0, 0.9);
      const fmin = 200, fmax = fmin * Math.pow(2, 1 + 3.6 * clamp(p.depth[0], 0, 1));
      for (let i = 0; i < n; i++) {
        if ((i & 15) === 0) {
          const l = 0.5 - 0.5 * Math.cos(2 * Math.PI * this.ph);
          const t = Math.tan(Math.PI * Math.min(fmin * Math.pow(fmax / fmin, l), sr * 0.45) / sr);
          this.a = (t - 1) / (t + 1);
        }
        this.ph += inc; if (this.ph >= 1) this.ph -= 1;
        const a = this.a;
        for (let c = 0; c < out.length && c < 8; c++) {
          const xi = inp[c < nc ? c : 0][i], zx = this.zx[c], zy = this.zy[c];
          let s = xi + fb * this.last[c];
          for (let j = 0; j < st; j++) { const y = a * s + zx[j] - a * zy[j]; zx[j] = s; zy[j] = y; s = y; }
          this.last[c] = s;
          out[c][i] = 0.6 * (xi + s);
        }
      }
      return true;
    }
  }

  registerProcessor('pb-gate', Gate);
  registerProcessor('pb-comp', Comp);
  registerProcessor('pb-wah', Wah);
  registerProcessor('pb-phaser', Phaser);
}

if (typeof registerProcessor === 'function') {
  pbProcessors();
} else {
  window.PB = window.PB || {};
  window.PB.workletSrc = '(' + pbProcessors.toString() + ')();';
  window.PB.workletFile = document.currentScript ? document.currentScript.src : '';
}
