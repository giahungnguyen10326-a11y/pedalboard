/* Effect units. Each FX entry describes a pedal (name, colours, knobs) and
   create(ctx) builds its audio graph and returns a unit:
   { input, output, set(paramId, value), setOn(bool) }. */
(() => {
  const PB = (window.PB = window.PB || {});
  const dB = d => Math.pow(10, d / 20);
  const ramp = (param, v, ctx, tc = 0.02) => param.setTargetAtTime(v, ctx.currentTime, tc);

  function bq(ctx, type, f, Q = 0.707, g = 0) {
    const b = ctx.createBiquadFilter();
    b.type = type; b.frequency.value = f; b.Q.value = Q; b.gain.value = g;
    return b;
  }
  function gain(ctx, v = 1) { const g = ctx.createGain(); g.gain.value = v; return g; }
  function mono(ctx) {
    const g = ctx.createGain();
    g.channelCount = 1; g.channelCountMode = 'explicit'; g.channelInterpretation = 'speakers';
    return g;
  }
  function chain(...nodes) { for (let i = 0; i < nodes.length - 1; i++) nodes[i].connect(nodes[i + 1]); return nodes[nodes.length - 1]; }
  // Curve covering inputs in [-range, range]; feed it through a gain of drive/range.
  function curve(fn, range, n = 8192) {
    const c = new Float32Array(n);
    for (let i = 0; i < n; i++) c[i] = fn(((i / (n - 1)) * 2 - 1) * range);
    return c;
  }
  function shaper(ctx, fn, range) { const s = ctx.createWaveShaper(); s.curve = curve(fn, range); s.oversample = '4x'; return s; }
  // Control-rate helpers built from native nodes (no AudioWorklet, so nothing to load and no latency).
  const ABS = curve(Math.abs, 1, 1025);
  function follower(ctx, fc) { // rectify then smooth: a simple envelope follower
    const a = ctx.createWaveShaper(); a.curve = ABS;
    const lp = bq(ctx, 'lowpass', fc, 0.5);
    a.connect(lp);
    return { input: a, output: lp, lp };
  }
  const smoothstep = t => (t <= 0 ? 0 : t >= 1 ? 1 : t * t * (3 - 2 * t));

  // Bypass shell: input -> dry -> output, input -> send -> [effect] -> ret -> output.
  // With trails, switching off stops feeding the effect but lets its tail ring out.
  // A switched-off unit is cut from its input after the fade, so its nodes go silent and stop costing CPU.
  function shell(ctx, trails = false) {
    const u = { input: gain(ctx), output: gain(ctx), dry: gain(ctx, 0), send: gain(ctx), ret: gain(ctx), on: true, linked: true };
    chain(u.input, u.dry, u.output);
    u.input.connect(u.send);
    u.ret.connect(u.output);
    let t = 0;
    u.setOn = on => {
      u.on = on;
      clearTimeout(t);
      if (on && !u.linked) { u.input.connect(u.send); u.linked = true; }
      ramp(u.dry.gain, on ? 0 : 1, ctx, 0.008);
      ramp(u.send.gain, on ? 1 : 0, ctx, 0.008);
      if (!trails) ramp(u.ret.gain, on ? 1 : 0, ctx, 0.008);
      if (!on && u.linked) t = setTimeout(() => { if (!u.on && u.linked) { u.input.disconnect(u.send); u.linked = false; } }, 80);
    };
    return u;
  }

  const knob = (id, label, def, extra) => Object.assign({ id, label, min: 0, max: 10, def }, extra);
  const sw = (id, label, options, def) => ({ id, label, type: 'switch', options, def });

  const FX = {};

  FX.gate = {
    name: 'Gate', sub: 'Chặn tiếng ù, rè', color: '#c3c7ce', ink: '#16171a',
    params: [
      knob('threshold', 'Thresh', -60, { min: -90, max: -20, unit: 'dB' }),
      knob('release', 'Release', 150, { min: 20, max: 500, unit: 'ms', curve: 'log' }),
    ],
    // The envelope, scaled so the threshold sits at 1, opens the gate between 0.5 and 1.
    create(ctx) {
      const u = shell(ctx), vca = gain(ctx, 0), env = follower(ctx, 30), pre = gain(ctx);
      const th = ctx.createWaveShaper(), sm = bq(ctx, 'lowpass', 80, 0.5);
      th.curve = curve(x => smoothstep((x - 0.5) / 0.5), 4, 4096);
      chain(u.send, vca, u.ret);
      u.send.connect(env.input);
      chain(env.output, pre, th, sm, vca.gain);
      u.set = (k, v) => {
        if (k === 'threshold') ramp(pre.gain, 1 / (dB(v) * 4), ctx);
        else ramp(env.lp.frequency, 4 / (2 * Math.PI * (v / 1000)), ctx);
      };
      return u;
    },
  };

  FX.comp = {
    name: 'Comp', sub: 'Nén, kéo dài tiếng', color: '#2f6fde', ink: '#ffffff',
    params: [
      knob('sustain', 'Sustain', 5),
      knob('attack', 'Attack', 8, { min: 1, max: 50, unit: 'ms', curve: 'log' }),
      knob('level', 'Level', 0, { min: -12, max: 12, unit: 'dB' }),
    ],
    // Feed-forward: envelope / threshold -> gain curve (soft knee) -> VCA. No look-ahead, no added latency.
    create(ctx) {
      const R = 64, u = shell(ctx), vca = gain(ctx, 0), mk = gain(ctx), env = follower(ctx, 20), pre = gain(ctx);
      const gc = ctx.createWaveShaper();
      chain(u.send, vca, mk, u.ret);
      u.send.connect(env.input);
      chain(env.output, pre, gc, vca.gain);
      let sus = -1, lvl = 0;
      const setSus = v => {
        if (v === sus) return;
        sus = v;
        const slope = 1 / (2 + v * 1.2) - 1, knee = 6;
        gc.curve = curve(x => {
          const d = 20 * Math.log10(Math.max(Math.abs(x), 1e-6));
          if (d <= -knee / 2) return 1;
          if (d >= knee / 2) return dB(slope * d);
          const z = d + knee / 2;
          return dB((slope * z * z) / (2 * knee));
        }, R, 4096);
        ramp(pre.gain, 1 / (dB(-12 - v * 4) * R), ctx);
      };
      const setMk = () => ramp(mk.gain, dB(lvl + sus * 1.2 + Math.max(0, sus - 5) * 1.2), ctx);
      u.set = (k, v) => {
        if (k === 'attack') ramp(env.lp.frequency, 1 / (2 * Math.PI * (v / 1000) * 2), ctx);
        else { if (k === 'sustain') setSus(v); else lvl = v; setMk(); }
      };
      setSus(5);
      return u;
    },
  };

  FX.wah = {
    name: 'Wah', sub: 'Auto-wah hoặc cố định', color: '#26282d', ink: '#f2f2f2',
    params: [
      sw('mode', 'Kiểu', ['Auto', 'Pedal'], 0),
      knob('sens', 'Sens', 5),
      knob('pos', 'Pedal', 1),
      knob('reso', 'Reso', 5),
    ],
    // Resonant band-pass; in Auto the playing envelope pushes its frequency up.
    create(ctx) {
      const u = shell(ctx), m = mono(ctx), bp = bq(ctx, 'bandpass', 600, 6), out = gain(ctx, 4);
      const env = follower(ctx, 9), sens = gain(ctx, 0);
      chain(u.send, m, bp, out, u.ret);
      m.connect(env.input);
      chain(env.output, sens, bp.frequency);
      let mode = 0, sv = 5, pos = 1;
      const upd = () => {
        ramp(bp.frequency, 350 * Math.pow(2300 / 350, pos / 10), ctx);
        ramp(sens.gain, mode === 0 ? (sv / 10) * 16000 : 0, ctx);
      };
      u.set = (k, v) => {
        if (k === 'reso') { ramp(bp.Q, 2 + v * 0.9, ctx); return; }
        if (k === 'mode') mode = v;
        else if (k === 'sens') sv = v;
        else pos = v;
        upd();
      };
      return u;
    },
  };

  FX.od = {
    name: 'Overdrive', sub: 'Mềm, ấm, đẩy dải mid', color: '#e8c23a', ink: '#1b1b1b',
    params: [knob('drive', 'Drive', 4), knob('tone', 'Tone', 5), knob('level', 'Level', 6)],
    create(ctx) {
      const u = shell(ctx), R = 60;
      const hp = bq(ctx, 'highpass', 160, 0.6), hump = bq(ctx, 'peaking', 720, 0.8, 6);
      const pre = gain(ctx), sh = shaper(ctx, x => Math.tanh(x + 0.2) - Math.tanh(0.2), R);
      const dc = bq(ctx, 'highpass', 25, 0.7), clean = gain(ctx, 0.6), sum = gain(ctx);
      const tone = bq(ctx, 'lowpass', 3000, 0.55), out = gain(ctx);
      u.send.connect(clean).connect(sum); // the unclipped signal is mixed back in, like the classic circuit
      chain(u.send, hp, hump, pre, sh, dc, sum, tone, out, u.ret);
      u.set = (k, v) => {
        if (k === 'drive') ramp(pre.gain, (2 * Math.pow(60, v / 10)) / R, ctx);
        else if (k === 'tone') ramp(tone.frequency, 700 * Math.pow(10, v / 10), ctx);
        else ramp(out.gain, dB((v - 6) * 4 - 19), ctx);
      };
      return u;
    },
  };

  FX.dist = {
    name: 'Distortion', sub: 'Gắt, dày, hoặc fuzz', color: '#d7263d', ink: '#ffffff',
    params: [sw('mode', 'Kiểu', ['Dist', 'Fuzz'], 0), knob('gain', 'Gain', 6), knob('tone', 'Tone', 5), knob('level', 'Level', 5)],
    create(ctx) {
      const u = shell(ctx), R = 120;
      const hp = bq(ctx, 'highpass', 100, 0.7), pre = gain(ctx);
      const sh = ctx.createWaveShaper(); sh.oversample = '4x';
      const dc = bq(ctx, 'highpass', 25, 0.7), tone = bq(ctx, 'lowpass', 2500, 0.6), fizz = bq(ctx, 'lowpass', 7500, 0.7), out = gain(ctx);
      chain(u.send, hp, pre, sh, dc, tone, fizz, out, u.ret);
      const curves = [
        curve(x => x / Math.pow(1 + Math.pow(Math.abs(x), 2.5), 0.4), R),
        curve(x => (x > 0 ? 1 - Math.exp(-x) : -0.7 * (1 - Math.exp(1.6 * x))), R),
      ];
      let mode = 0, g = 6;
      const setGain = () => ramp(pre.gain, ((mode ? 8 : 4) * Math.pow(mode ? 60 : 80, g / 10)) / R, ctx);
      sh.curve = curves[0];
      u.set = (k, v) => {
        if (k === 'mode') { mode = v ? 1 : 0; sh.curve = curves[mode]; ramp(hp.frequency, mode ? 40 : 100, ctx); setGain(); }
        else if (k === 'gain') { g = v; setGain(); }
        else if (k === 'tone') ramp(tone.frequency, 500 * Math.pow(14, v / 10), ctx);
        else ramp(out.gain, dB((v - 5) * 3 - 23), ctx);
      };
      return u;
    },
  };

  // Two tube-like gain stages, a tone stack, then a gently saturating power stage.
  FX.amp = {
    name: 'Amp', sub: 'Tiền khuếch đại đèn, 3 kênh', kind: 'amp', color: '#1c1c1f', ink: '#ecebe6',
    params: [
      sw('channel', 'Kênh', ['Clean', 'Crunch', 'Lead'], 1),
      knob('gain', 'Gain', 5), knob('bass', 'Bass', 5), knob('mid', 'Middle', 5),
      knob('treble', 'Treble', 5), knob('presence', 'Presence', 5), knob('master', 'Master', 6),
    ],
    create(ctx) {
      const u = shell(ctx), R1 = 200, R2 = 20;
      const hp = bq(ctx, 'highpass', 70, 0.7), bright = bq(ctx, 'highshelf', 2500, 0.7, 0);
      const g1 = gain(ctx), s1 = shaper(ctx, x => Math.tanh(x + 0.25) - Math.tanh(0.25), R1);
      const dc = bq(ctx, 'highpass', 30, 0.7), inter = bq(ctx, 'lowpass', 7000, 0.6), tight = bq(ctx, 'highpass', 90, 0.6);
      const g2 = gain(ctx), s2 = shaper(ctx, Math.tanh, R2);
      const bass = bq(ctx, 'lowshelf', 110), mid = bq(ctx, 'peaking', 650, 0.7), treb = bq(ctx, 'highshelf', 2600);
      const pg = gain(ctx, 0.9 / 8), pw = shaper(ctx, Math.tanh, 8), pres = bq(ctx, 'highshelf', 4500), trim = gain(ctx), vol = gain(ctx);
      pw.oversample = '2x';
      chain(u.send, hp, bright, g1, s1, dc, inter, tight, g2, s2, bass, mid, treb, pg, pw, pres, trim, vol, u.ret);
      const CH = [
        { a: 1, b: 7, g2: 0.6, tr: 0.63, br: 4, tight: 60 },
        { a: 2, b: 15, g2: 2, tr: 0.122, br: 2, tight: 90 },
        { a: 6, b: 30, g2: 5, tr: 0.068, br: 0, tight: 140 },
      ];
      let ch = 1, gn = 5;
      const upd = () => {
        const c = CH[ch];
        ramp(g1.gain, (c.a * Math.pow(c.b, gn / 10)) / R1, ctx);
        ramp(g2.gain, c.g2 / R2, ctx);
        ramp(trim.gain, c.tr, ctx);
        ramp(bright.gain, c.br, ctx);
        ramp(tight.frequency, c.tight, ctx);
      };
      const tn = v => (v - 5) * 2.6;
      u.set = (k, v) => {
        if (k === 'channel') { ch = Math.max(0, Math.min(2, v | 0)); upd(); }
        else if (k === 'gain') { gn = v; upd(); }
        else if (k === 'bass') ramp(bass.gain, tn(v), ctx);
        else if (k === 'mid') ramp(mid.gain, tn(v), ctx);
        else if (k === 'treble') ramp(treb.gain, tn(v), ctx);
        else if (k === 'presence') ramp(pres.gain, (v - 5) * 2, ctx);
        else ramp(vol.gain, dB((v - 6) * 3), ctx);
      };
      return u;
    },
  };

  // Speaker cabinet + microphone as a filter model.
  FX.cab = {
    name: 'Cab', sub: 'Thùng loa và mic', kind: 'cab', color: '#2b2a28', ink: '#eeeae2',
    params: [
      sw('type', 'Thùng', ['1x12', '2x12', '4x12'], 2),
      knob('mic', 'Mic', 5), knob('body', 'Body', 5),
      knob('level', 'Level', 0, { min: -12, max: 12, unit: 'dB' }),
    ],
    create(ctx) {
      const u = shell(ctx);
      const hp = bq(ctx, 'highpass', 75, 0.8), res = bq(ctx, 'peaking', 110, 1.4), scoop = bq(ctx, 'peaking', 450, 1, -3);
      const pres = bq(ctx, 'peaking', 2600, 1.3, 3), lp1 = bq(ctx, 'lowpass', 5200, 0.75), lp2 = bq(ctx, 'lowpass', 5200, 0.55), out = gain(ctx);
      chain(u.send, hp, res, scoop, pres, lp1, lp2, out, u.ret);
      const T = [
        { hp: 95, res: 135, lp: 6200, sc: -2 },
        { hp: 80, res: 115, lp: 5600, sc: -3 },
        { hp: 68, res: 100, lp: 4800, sc: -4.5 },
      ];
      let ty = 2, mic = 5, body = 5, lvl = 0;
      const upd = () => {
        const t = T[ty], lp = t.lp * (0.65 + mic * 0.07);
        ramp(hp.frequency, t.hp, ctx); ramp(res.frequency, t.res, ctx); ramp(res.gain, body * 0.9, ctx); ramp(scoop.gain, t.sc, ctx);
        ramp(lp1.frequency, lp, ctx); ramp(lp2.frequency, lp, ctx);
        ramp(pres.gain, 0.5 + mic * 0.6, ctx); ramp(pres.frequency, 2000 + mic * 120, ctx);
        ramp(out.gain, dB(lvl - 2), ctx);
      };
      u.set = (k, v) => {
        if (k === 'type') ty = Math.max(0, Math.min(2, v | 0));
        else if (k === 'mic') mic = v;
        else if (k === 'body') body = v;
        else lvl = v;
        upd();
      };
      return u;
    },
  };

  /* Cat voice. Every picked note opens a "mouth" and lets it close again over Time: a fast envelope minus a
     slow one (a 1-pole leaky integrator, rock-solid at sub-1 Hz where a float32 BiquadFilter drifts) jumps on
     each attack and decays back to zero over Time, sweeping two formant band-passes u -> i -> e -> a -> o -> u
     ("me-o-w"). The mouth also shapes the volume, quiet when shut. Bend delays the note a little while the
     mouth opens, so the pitch scoops up into it like a cry. The picking is heard on the side input (u.side),
     which the engine feeds with the guitar as it enters the chain: after drive or an amp the notes are too
     squashed to tell one pick from the next.
     reaper/dsp.eel and reaper/clap/pedalboard.cpp keep copies of these numbers (MV, MEOW_V). */
  const MEOW_V = [[0, 320, 750], [0.12, 480, 950], [0.3, 760, 1250], [0.6, 500, 1900], [1, 300, 2300]]; // mouth, F1, F2: u o a e i
  const MEOW_SIZE = [1.35, 1.1, 0.82]; // formant scale: kitten, house cat, big cat
  function meowF(c, k) {
    c = Math.min(1, Math.max(0, c));
    const i = c > 0.6 ? 3 : c > 0.3 ? 2 : c > 0.12 ? 1 : 0, a = MEOW_V[i], b = MEOW_V[i + 1];
    return a[k] * Math.pow(b[k] / a[k], (c - a[0]) / (b[0] - a[0]));
  }
  const MEOW_SENS = v => 4 * Math.pow(30, v / 10);   // envelope gain from the Sens knob (a DI pick jumps ~0.03)
  const MEOW_OUT = 5.5;                               // make-up gain: the band-passes keep only a slice of the note
  const meowAmp = c => { const o = Math.min(1, Math.max(0, c) / 0.3); return 0.3 + 0.7 * o * o * (3 - 2 * o); };
  PB.meowF = meowF;

  FX.meow = {
    name: 'Mèo', sub: 'Gảy là kêu meo meo', color: '#f78fb3', ink: '#3a0a24', art: 'cat',
    params: [
      sw('voice', 'Giọng', ['Nhỏ', 'Vừa', 'Lớn'], 1), // kitten, house cat, big cat
      knob('sens', 'Sens', 6),
      knob('time', 'Time', 450, { min: 120, max: 1500, unit: 'ms', curve: 'log' }),
      knob('bend', 'Bend', 4),
      knob('level', 'Level', 0, { min: -12, max: 12, unit: 'dB' }),
    ],
    create(ctx) {
      const u = shell(ctx), m = mono(ctx), env = follower(ctx, 10), sens = gain(ctx);
      // Slow envelope via native 128-sample feedback quantum: slow[k] = (1-a)*fast[k] + a*slow[k-1].
      const slowIn = gain(ctx, 0.01), slowSum = gain(ctx, 1), slowDl = ctx.createDelay(0.05), slowFb = gain(ctx, 0.99);
      const slowNeg = gain(ctx, -1), ctrl = gain(ctx, 1);
      slowDl.delayTime.value = 0;
      const s1 = ctx.createWaveShaper(), s2 = ctx.createWaveShaper(), mouth = ctx.createWaveShaper(), amp = ctx.createWaveShaper();
      mouth.curve = curve(x => Math.max(0, x), 1, 2049);
      amp.curve = curve(meowAmp, 1, 2049);
      const dl = ctx.createDelay(0.05), bend = gain(ctx, 0), vca = gain(ctx, 0), out = gain(ctx);
      const f1 = bq(ctx, 'bandpass', 0, 5), f2 = bq(ctx, 'bandpass', 0, 7), f3 = bq(ctx, 'bandpass', 2900, 5);
      chain(u.send, m, dl);
      dl.connect(f1).connect(vca);
      chain(dl, f2, gain(ctx, 0.7), vca);
      chain(dl, f3, gain(ctx, 0.25), vca);
      chain(vca, out, u.ret);
      u.side = gain(ctx);
      chain(env.output, slowIn, slowSum);
      chain(slowSum, slowDl, slowFb, slowSum);
      env.output.connect(ctrl);
      chain(slowSum, slowNeg, ctrl, sens);
      // The side input is cut, like the send, once the pedal is off.
      const setOn = u.setOn;
      let linked = false, t = 0;
      u.setOn = on => {
        setOn(on);
        clearTimeout(t);
        if (on && !linked) { u.side.connect(env.input); linked = true; }
        if (!on && linked) t = setTimeout(() => { if (!u.on && linked) { u.side.disconnect(env.input); linked = false; } }, 80);
      };
      chain(sens, s1, f1.frequency);
      chain(sens, s2, f2.frequency);
      chain(sens, mouth, bend, dl.delayTime);
      chain(sens, amp, vca.gain);
      let voice = -1;
      const setVoice = v => {
        if (v === voice) return;
        voice = v;
        const k = MEOW_SIZE[v];
        s1.curve = curve(x => meowF(x, 1) * k, 1, 2049);
        s2.curve = curve(x => meowF(x, 2) * k, 1, 2049);
        ramp(f3.frequency, 2900 * k, ctx);
      };
      setVoice(1);
      const dt = 128 / ctx.sampleRate;
      u.set = (k, v) => {
        if (k === 'voice') setVoice(Math.max(0, Math.min(2, v | 0)));
        else if (k === 'sens') ramp(sens.gain, MEOW_SENS(v), ctx);
        else if (k === 'time') { const a = Math.exp(-dt / ((v / 1000) / 2.2)); ramp(slowIn.gain, 1 - a, ctx); ramp(slowFb.gain, a, ctx); }
        else if (k === 'bend') ramp(bend.gain, (v / 10) * 0.012, ctx);
        else ramp(out.gain, MEOW_OUT * dB(v), ctx);
      };
      return u;
    },
  };

  const EQB = [['b100', '100', 100, 'lowshelf'], ['b400', '400', 400, 'peaking'], ['b1k', '1k', 1000, 'peaking'], ['b2k5', '2.5k', 2500, 'peaking'], ['b6k', '6k', 6000, 'highshelf']];
  FX.eq = {
    name: 'EQ', sub: 'Cân bằng 5 băng tần', color: '#e9e7e2', ink: '#151515',
    params: [...EQB.map(([id, label]) => knob(id, label, 0, { min: -12, max: 12, unit: 'dB' })), knob('level', 'Level', 0, { min: -12, max: 12, unit: 'dB' })],
    create(ctx) {
      const u = shell(ctx), f = {};
      const nodes = EQB.map(([id, , fr, ty]) => (f[id] = bq(ctx, ty, fr, 1)));
      const out = gain(ctx);
      chain(u.send, ...nodes, out, u.ret);
      u.set = (k, v) => (k === 'level' ? ramp(out.gain, dB(v), ctx) : f[k] && ramp(f[k].gain, v, ctx));
      return u;
    },
  };

  FX.phaser = {
    name: 'Phaser', sub: 'Xoáy pha, cuộn sóng', color: '#f07b1d', ink: '#1a1208',
    params: [
      sw('stages', 'Tầng', ['4 tầng', '8 tầng'], 0),
      knob('rate', 'Rate', 0.5, { min: 0.05, max: 5, unit: 'Hz', curve: 'log' }),
      knob('depth', 'Depth', 7), knob('fb', 'Reso', 4),
    ],
    // Second-order all-pass filters swept exponentially by one LFO; mixed with the dry signal they cut moving notches.
    create(ctx) {
      const u = shell(ctx), aps = [0, 1, 2, 3].map(() => bq(ctx, 'allpass', 0, 0.7));
      const lfo = ctx.createOscillator(), dep = gain(ctx), sweep = ctx.createWaveShaper();
      sweep.curve = curve(x => 700 * Math.pow(2, 2.4 * x), 1, 2048);
      chain(lfo, dep, sweep);
      aps.forEach(a => sweep.connect(a.frequency));
      lfo.start();
      const dry = gain(ctx, 0.62), wet = gain(ctx, 0.62);
      chain(u.send, dry, u.ret);
      chain(u.send, aps[0], aps[1]);
      chain(aps[2], aps[3], wet, u.ret);
      let st = -1;
      const wire = s => {
        if (s === st) return;
        st = s;
        aps[1].disconnect();
        aps[1].connect(s ? aps[2] : wet);
      };
      wire(0);
      u.set = (k, v) => {
        if (k === 'stages') wire(v ? 1 : 0);
        else if (k === 'rate') ramp(lfo.frequency, v, ctx);
        else if (k === 'depth') ramp(dep.gain, v / 10, ctx);
        else aps.forEach(a => ramp(a.Q, 0.5 + v * 0.25, ctx));
      };
      return u;
    },
  };

  FX.chorus = {
    name: 'Chorus', sub: 'Dày, lung linh, stereo', color: '#46b7d8', ink: '#0d1b21',
    params: [knob('rate', 'Rate', 0.8, { min: 0.1, max: 5, unit: 'Hz', curve: 'log' }), knob('depth', 'Depth', 5), knob('mix', 'Mix', 50, { min: 0, max: 100, unit: '%' })],
    create(ctx) {
      const u = shell(ctx), m = mono(ctx), tone = bq(ctx, 'lowpass', 6500, 0.6);
      const dl = ctx.createDelay(0.05), dr = ctx.createDelay(0.05);
      dl.delayTime.value = 0.011; dr.delayTime.value = 0.014;
      const lfo = ctx.createOscillator(), mL = gain(ctx, 0.002), mR = gain(ctx, -0.002);
      lfo.connect(mL).connect(dl.delayTime);
      lfo.connect(mR).connect(dr.delayTime);
      lfo.start();
      const wl = gain(ctx), wr = gain(ctx), dry = gain(ctx), mg = ctx.createChannelMerger(2);
      u.send.connect(m);
      m.connect(dry); dry.connect(mg, 0, 0); dry.connect(mg, 0, 1);
      m.connect(tone); tone.connect(dl); tone.connect(dr);
      dl.connect(wl).connect(mg, 0, 0);
      dr.connect(wr).connect(mg, 0, 1);
      mg.connect(u.ret);
      u.set = (k, v) => {
        if (k === 'rate') ramp(lfo.frequency, v, ctx);
        else if (k === 'depth') { const d = (v / 10) * 0.004; ramp(mL.gain, d, ctx); ramp(mR.gain, -d, ctx); }
        else { const w = v / 100; ramp(wl.gain, w, ctx); ramp(wr.gain, w, ctx); ramp(dry.gain, 1 - w * 0.5, ctx); }
      };
      return u;
    },
  };

  FX.trem = {
    name: 'Tremolo', sub: 'Rung âm lượng', color: '#7d5ba6', ink: '#ffffff',
    params: [sw('wave', 'Sóng', ['Sine', 'Square'], 0), knob('rate', 'Rate', 4.5, { min: 0.5, max: 12, unit: 'Hz', curve: 'log' }), knob('depth', 'Depth', 6)],
    create(ctx) {
      const u = shell(ctx), vca = gain(ctx), lfo = ctx.createOscillator(), smooth = bq(ctx, 'lowpass', 40, 0.5), dep = gain(ctx, 0);
      chain(u.send, vca, u.ret);
      chain(lfo, smooth, dep, vca.gain);
      lfo.start();
      u.set = (k, v) => {
        if (k === 'wave') lfo.type = v ? 'square' : 'sine';
        else if (k === 'rate') ramp(lfo.frequency, v, ctx);
        else { const d = v / 10; ramp(vca.gain, 1 - d / 2, ctx); ramp(dep.gain, d / 2, ctx); }
      };
      return u;
    },
  };

  FX.delay = {
    name: 'Delay', sub: 'Tiếng lặp, có đuôi', color: '#15a08a', ink: '#ffffff', trails: true,
    params: [
      sw('mode', 'Kiểu', ['Mono', 'Ping-pong'], 0),
      knob('time', 'Time', 380, { min: 40, max: 1200, unit: 'ms', curve: 'log' }),
      knob('feedback', 'Repeat', 35, { min: 0, max: 95, unit: '%' }),
      knob('tone', 'Tone', 6),
      knob('mix', 'Mix', 30, { min: 0, max: 100, unit: '%' }),
    ],
    create(ctx) {
      const u = shell(ctx, true), m = mono(ctx);
      const da = ctx.createDelay(2), db = ctx.createDelay(2);
      const ta = bq(ctx, 'lowpass', 4000, 0.5), tb = bq(ctx, 'lowpass', 4000, 0.5);
      const ha = bq(ctx, 'highpass', 90, 0.5), hb = bq(ctx, 'highpass', 90, 0.5);
      const fa = gain(ctx), fb = gain(ctx), wa = gain(ctx), wb = gain(ctx), dry = gain(ctx), mg = ctx.createChannelMerger(2);
      u.send.connect(m);
      m.connect(dry); dry.connect(mg, 0, 0); dry.connect(mg, 0, 1);
      m.connect(da);
      chain(da, ta, ha, fa);
      chain(db, tb, hb, fb, da);
      da.connect(wa); db.connect(wb);
      mg.connect(u.ret);
      let mode = -1;
      const wire = md => {
        if (md === mode) return;
        mode = md;
        fa.disconnect(); wa.disconnect(); wb.disconnect();
        if (md === 0) { fa.connect(da); wa.connect(mg, 0, 0); wa.connect(mg, 0, 1); }
        else { fa.connect(db); wa.connect(mg, 0, 0); wb.connect(mg, 0, 1); }
      };
      wire(0);
      u.set = (k, v) => {
        if (k === 'mode') wire(v ? 1 : 0);
        else if (k === 'time') { ramp(da.delayTime, v / 1000, ctx, 0.06); ramp(db.delayTime, v / 1000, ctx, 0.06); }
        else if (k === 'feedback') { ramp(fa.gain, v / 100, ctx); ramp(fb.gain, v / 100, ctx); }
        else if (k === 'tone') { const f = 1200 * Math.pow(10, v / 10); ramp(ta.frequency, f, ctx); ramp(tb.frequency, f, ctx); }
        else { ramp(wa.gain, v / 100, ctx); ramp(wb.gain, v / 100, ctx); }
      };
      return u;
    },
  };

  // Algorithmic impulse response: filtered noise with an exponential tail, darker over time.
  function makeIR(ctx, type, decay, tone) {
    const sr = ctx.sampleRate, len = Math.max(64, Math.floor(sr * Math.min(decay * 1.1 + 0.05, 9)));
    const buf = ctx.createBuffer(2, len, sr);
    const f0 = 1500 + tone * 1100 + (type === 2 ? 2500 : 0), f1 = type === 2 ? f0 * 0.6 : f0 * 0.25;
    const attack = [0.004, 0.025, 0.001][type] * sr, k = Math.pow(10, -3 / (decay * sr));
    for (let c = 0; c < 2; c++) {
      const d = buf.getChannelData(c);
      let lp = 0, a = 0, env = 1;
      for (let i = 0; i < len; i++) {
        if ((i & 63) === 0) a = 1 - Math.exp((-2 * Math.PI * f0 * Math.pow(f1 / f0, i / len)) / sr);
        lp += a * (Math.random() * 2 - 1 - lp);
        d[i] = lp * env * (i < attack ? i / attack : 1);
        env *= k;
      }
      if (type !== 2) {
        const taps = type === 0 ? [0.007, 0.011, 0.017, 0.023, 0.031, 0.041] : [0.019, 0.029, 0.043, 0.061, 0.077];
        taps.forEach((t, j) => {
          const i = Math.floor((t + (c ? 0.0021 * (j % 3) : 0)) * sr);
          if (i < len) d[i] += (j % 2 ? -1 : 1) * 0.5 * Math.pow(0.8, j);
        });
      }
    }
    return buf;
  }

  FX.reverb = {
    name: 'Reverb', sub: 'Không gian, độ vang', color: '#3346b8', ink: '#ffffff', trails: true,
    params: [
      sw('type', 'Kiểu', ['Room', 'Hall', 'Plate'], 1),
      knob('decay', 'Decay', 2.2, { min: 0.3, max: 8, unit: 's', curve: 'log' }),
      knob('pre', 'Pre-delay', 20, { min: 0, max: 120, unit: 'ms' }),
      knob('tone', 'Tone', 6),
      knob('mix', 'Mix', 25, { min: 0, max: 100, unit: '%' }),
    ],
    create(ctx) {
      const u = shell(ctx, true), dry = gain(ctx), hp = bq(ctx, 'highpass', 140, 0.6), pre = ctx.createDelay(0.5), wet = gain(ctx);
      chain(u.send, dry, u.ret);
      chain(u.send, hp, pre);
      wet.connect(u.ret);
      let cur = null, ty = 1, dec = 2.2, tn = 6, timer = 0, queued = false;
      const build = () => {
        const conv = ctx.createConvolver(), g = gain(ctx, 0);
        conv.buffer = makeIR(ctx, ty, dec, tn);
        chain(pre, conv, g, wet);
        ramp(g.gain, 1, ctx, 0.04);
        if (cur) {
          const old = cur;
          ramp(old.g.gain, 0, ctx, 0.04);
          setTimeout(() => { try { pre.disconnect(old.conv); old.conv.disconnect(); old.g.disconnect(); } catch (e) { /* already gone */ } }, 400);
        }
        cur = { conv, g };
      };
      // First build right after the current batch of settings; later changes are debounced while a knob moves.
      const later = () => {
        if (!cur) { if (!queued) { queued = true; Promise.resolve().then(() => { queued = false; build(); }); } return; }
        clearTimeout(timer);
        timer = setTimeout(build, 120);
      };
      u.set = (k, v) => {
        if (k === 'type') { ty = Math.max(0, Math.min(2, v | 0)); later(); }
        else if (k === 'decay') { dec = v; later(); }
        else if (k === 'tone') { tn = v; later(); }
        else if (k === 'pre') ramp(pre.delayTime, v / 1000, ctx);
        else ramp(wet.gain, (v / 100) * 2.2, ctx);
      };
      return u;
    },
  };

  PB.FX = FX;
  PB.ORDER = ['gate', 'comp', 'wah', 'od', 'dist', 'amp', 'cab', 'meow', 'eq', 'phaser', 'chorus', 'trem', 'delay', 'reverb'];
  // Parameter order of the REAPER plugins (reaper/model.js): the order the pedals were added in, so slider and
  // parameter numbers in saved projects stay put. A new pedal goes at the end here, wherever it sits in ORDER.
  PB.SLOTS = ['gate', 'comp', 'wah', 'od', 'dist', 'amp', 'cab', 'eq', 'phaser', 'chorus', 'trem', 'delay', 'reverb', 'meow'];
  PB.softClip = () => curve(x => (Math.abs(x) <= 0.8 ? x : Math.sign(x) * (0.8 + 0.19 * Math.tanh((Math.abs(x) - 0.8) / 0.19))), 4, 4096);
})();
