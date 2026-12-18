/* Audio engine: input source -> input gain -> pedal chain -> master -> safety clip -> speakers. */
(() => {
  const PB = (window.PB = window.PB || {});
  const dB = d => Math.pow(10, d / 20);

  class Engine {
    constructor(getState) {
      this.S = getState;
      this.ctx = null; this.units = {}; this.on = false;
      this.player = null; this.live = null; this.split = null; this.stream = null;
      this.fileBuf = null; this.demoBuf = null; this.rec = null; this.muteOn = false;
    }

    async boot() {
      const AC = window.AudioContext || window.webkitAudioContext;
      if (!AC) throw Object.assign(new Error('no-audio'), { name: 'NoAudio' });
      const ctx = (this.ctx = new AC({ latencyHint: 'interactive' }));
      const g = v => { const n = ctx.createGain(); n.gain.value = v; return n; };
      this.bus = g(1);
      this.bus.channelCount = 1; this.bus.channelCountMode = 'explicit'; this.bus.channelInterpretation = 'speakers';
      this.inGain = g(1);
      this.inAn = ctx.createAnalyser(); this.inAn.fftSize = 2048;
      this.chainIn = g(1); this.master = g(1); this.muter = g(this.muteOn ? 0 : 1);
      this.safePre = g(0.25); this.safe = ctx.createWaveShaper(); this.safe.curve = PB.softClip();
      this.outAn = ctx.createAnalyser(); this.outAn.fftSize = 1024;
      this.bus.connect(this.inGain);
      this.inGain.connect(this.inAn);
      this.inGain.connect(this.chainIn);
      this.master.connect(this.muter);
      this.muter.connect(this.safePre);
      this.safePre.connect(this.safe);
      this.safe.connect(this.outAn);
      this.outAn.connect(ctx.destination);
      for (const id of PB.ORDER) this.units[id] = PB.FX[id].create(ctx);
      // Pedals that listen to the guitar itself (the cat hears each pick) get the chain's input on the side.
      for (const u of Object.values(this.units)) if (u.side) this.inGain.connect(u.side);
      this.bufIn = new Float32Array(this.inAn.fftSize);
      this.bufOut = new Float32Array(this.outAn.fftSize);
      this.applyAll();
      this.setOrder();
    }

    async start() {
      if (!this.ctx) await this.boot();
      if (this.ctx.state !== 'running') await this.ctx.resume();
      this.on = true;
    }
    async stop() {
      this.stopSource();
      this.on = false;
      if (this.ctx && this.ctx.state === 'running') await this.ctx.suspend();
    }

    applyAll() {
      if (!this.ctx) return;
      const s = this.S();
      for (const [id, f] of Object.entries(s.fx)) {
        const u = this.units[id];
        if (!u) continue;
        for (const [k, v] of Object.entries(f.p)) u.set(k, v);
        u.setOn(!!f.on);
      }
      this.setIO('input', s.io.input);
      this.setIO('master', s.io.master);
    }
    setParam(id, k, v) { if (this.units[id]) this.units[id].set(k, v); }
    setOn(id, on) { if (this.units[id]) this.units[id].setOn(on); }
    setIO(k, v) {
      if (!this.ctx) return;
      (k === 'input' ? this.inGain : this.master).gain.setTargetAtTime(dB(v), this.ctx.currentTime, 0.02);
    }
    setMute(m) {
      this.muteOn = m;
      if (this.ctx) this.muter.gain.setTargetAtTime(m ? 0 : 1, this.ctx.currentTime, 0.01);
    }
    setOrder() {
      if (!this.ctx) return;
      this.chainIn.disconnect();
      for (const u of Object.values(this.units)) u.output.disconnect();
      let prev = this.chainIn;
      for (const id of this.S().order) {
        const u = this.units[id];
        if (!u) continue;
        prev.connect(u.input);
        prev = u.output;
      }
      prev.connect(this.master);
    }

    stopSource() {
      if (this.player) { try { this.player.stop(); } catch (e) { /* not started */ } this.player.disconnect(); this.player = null; }
      if (this.live) { this.live.disconnect(); this.live = null; }
      if (this.split) { this.split.disconnect(); this.split = null; }
      if (this.stream) { this.stream.getTracks().forEach(t => t.stop()); this.stream = null; }
    }
    async setSource(kind) {
      this.stopSource();
      if (!this.on) return;
      if (kind === 'live') return this.startLive();
      if (kind === 'demo') { if (!this.demoBuf) this.demoBuf = PB.makeRiff(this.ctx); this.play(this.demoBuf); }
      if (kind === 'file' && this.fileBuf) this.play(this.fileBuf);
    }
    play(buf) {
      const s = this.ctx.createBufferSource();
      s.buffer = buf; s.loop = true;
      s.connect(this.bus);
      s.start();
      this.player = s;
    }
    async loadFile(file) {
      const ab = await file.arrayBuffer();
      this.fileBuf = await this.ctx.decodeAudioData(ab);
    }
    async startLive() {
      const md = navigator.mediaDevices;
      if (!md || !md.getUserMedia) throw Object.assign(new Error('insecure'), { name: 'InsecureError' });
      const s = this.S();
      const base = { echoCancellation: false, noiseSuppression: false, autoGainControl: false, channelCount: { ideal: 2 }, latency: { ideal: 0.003 } };
      let stream;
      try {
        stream = await md.getUserMedia({ audio: s.deviceId ? { ...base, deviceId: { exact: s.deviceId } } : base });
      } catch (e) {
        if (s.deviceId && (e.name === 'OverconstrainedError' || e.name === 'NotFoundError')) stream = await md.getUserMedia({ audio: base });
        else throw e;
      }
      if (!this.on) { stream.getTracks().forEach(t => t.stop()); return; }
      this.stream = stream;
      this.live = this.ctx.createMediaStreamSource(stream);
      this.route();
    }
    route() {
      if (!this.live) return;
      this.live.disconnect();
      if (this.split) { this.split.disconnect(); this.split = null; }
      const t = this.stream.getAudioTracks()[0];
      const st = (t && t.getSettings && t.getSettings()) || {};
      const ch = st.channelCount === 1 ? 'LR' : this.S().channel;
      if (ch === 'LR') this.live.connect(this.bus);
      else {
        this.split = this.ctx.createChannelSplitter(2);
        this.live.connect(this.split);
        this.split.connect(this.bus, ch === 'R' ? 1 : 0);
      }
    }
    get inputInfo() {
      const t = this.stream && this.stream.getAudioTracks()[0];
      return t ? Object.assign({ label: t.label }, t.getSettings ? t.getSettings() : {}) : null;
    }

    peakOf(an, buf) {
      an.getFloatTimeDomainData(buf);
      let m = 0;
      for (let i = 0; i < buf.length; i++) { const v = Math.abs(buf[i]); if (v > m) m = v; }
      return m;
    }
    levels() {
      if (!this.ctx) return { in: 0, out: 0 };
      return { in: this.peakOf(this.inAn, this.bufIn), out: this.peakOf(this.outAn, this.bufOut) };
    }
    pitch() {
      if (!this.ctx) return null;
      this.inAn.getFloatTimeDomainData(this.bufIn);
      return PB.detectPitch(this.bufIn, this.ctx.sampleRate);
    }
    latencyMs() {
      const c = this.ctx;
      return c ? Math.round(((c.baseLatency || 0) + (c.outputLatency || 0)) * 1000) : null;
    }

    /* Recording: a side tap captures, sample-aligned, what you hear (stereo, after the whole chain)
       and optionally the dry input (mono, before Input gain) for re-amping. Stored as 16-bit PCM. */
    startRec(withDI) {
      const ctx = this.ctx;
      if (!this.cap) {
        const up = ctx.createGain();
        up.channelCount = 2; up.channelCountMode = 'explicit'; up.channelInterpretation = 'speakers';
        const sp = ctx.createChannelSplitter(2), mg = ctx.createChannelMerger(3);
        const proc = ctx.createScriptProcessor(16384, 3, 1), sink = ctx.createGain();
        sink.gain.value = 0;
        this.outAn.connect(up); up.connect(sp);
        sp.connect(mg, 0, 0); sp.connect(mg, 1, 1);
        this.bus.connect(mg, 0, 2);
        proc.connect(sink); sink.connect(ctx.destination);
        this.cap = { mg, proc };
      }
      const s16 = x => (x <= -1 ? -32768 : x >= 1 ? 32767 : x < 0 ? x * 32768 : x * 32767);
      const t = (this.take = { wet: [], di: withDI ? [] : null, frames: 0, sr: ctx.sampleRate });
      this.cap.proc.onaudioprocess = e => {
        const ib = e.inputBuffer, n = ib.length, L = ib.getChannelData(0), R = ib.getChannelData(1);
        const w = new Int16Array(n * 2);
        for (let i = 0; i < n; i++) { w[2 * i] = s16(L[i]); w[2 * i + 1] = s16(R[i]); }
        t.wet.push(w);
        if (t.di) {
          const D = ib.getChannelData(2), d = new Int16Array(n);
          for (let i = 0; i < n; i++) d[i] = s16(D[i]);
          t.di.push(d);
        }
        t.frames += n;
      };
      this.cap.mg.connect(this.cap.proc);
    }
    get recording() { return !!this.take && !this.take.closing; }
    get recSeconds() { return this.take ? this.take.frames / this.take.sr : 0; }
    // Keeps capturing one more buffer so the last moments are not cut, then hands back the take.
    stopRec() {
      const t = this.take;
      if (!t) return Promise.resolve(null);
      t.closing = true;
      return new Promise(res => setTimeout(() => {
        try { this.cap.mg.disconnect(this.cap.proc); } catch (e) { /* already disconnected */ }
        this.cap.proc.onaudioprocess = null;
        this.take = null;
        res(t);
      }, 420));
    }
    // Mono AudioBuffer from a take's DI track, for playing it back through the pedals.
    diBuffer(t) {
      const b = this.ctx.createBuffer(1, Math.max(1, t.frames), t.sr), d = b.getChannelData(0);
      let o = 0;
      for (const c of t.di) for (let i = 0; i < c.length && o < d.length; i++) d[o++] = c[i] / 32768;
      return b;
    }
    useBuffer(buf) { this.fileBuf = buf; }
  }

  // 16-bit PCM WAV file from interleaved Int16 chunks.
  PB.wavBlob = (chunks, channels, sr) => {
    const bytes = chunks.reduce((a, c) => a + c.byteLength, 0), h = new DataView(new ArrayBuffer(44));
    const tag = (o, s) => { for (let i = 0; i < 4; i++) h.setUint8(o + i, s.charCodeAt(i)); };
    tag(0, 'RIFF'); h.setUint32(4, 36 + bytes, true); tag(8, 'WAVE');
    tag(12, 'fmt '); h.setUint32(16, 16, true); h.setUint16(20, 1, true); h.setUint16(22, channels, true);
    h.setUint32(24, sr, true); h.setUint32(28, sr * channels * 2, true); h.setUint16(32, channels * 2, true); h.setUint16(34, 16, true);
    tag(36, 'data'); h.setUint32(40, bytes, true);
    return new Blob([h.buffer, ...chunks], { type: 'audio/wav' });
  };

  PB.Engine = Engine;
})();
