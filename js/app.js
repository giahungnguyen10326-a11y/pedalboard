/* UI: pedalboard rendering, knobs, presets, tuner, meters, recording. */
{
  const { FX, PRESETS, ORDER } = PB;
  const $ = s => document.querySelector(s);
  const esc = s => String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
  const IO = {
    input: { id: 'input', label: 'Input', min: -12, max: 24, def: 0, unit: 'dB' },
    master: { id: 'master', label: 'Master', min: -40, max: 6, def: -6, unit: 'dB' },
  };
  const K_STATE = 'pb.state.v1', K_USER = 'pb.user.v1';
  const store = {
    get(k) { try { return JSON.parse(localStorage.getItem(k)); } catch (e) { return null; } },
    set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch (e) { /* storage unavailable */ } },
  };

  /* ---------- parameters ---------- */
  const pdef = (fx, pid) => (fx === '_io' ? IO[pid] : FX[fx].params.find(p => p.id === pid));
  const toN = (p, v) => (p.curve === 'log' ? Math.log(v / p.min) / Math.log(p.max / p.min) : (v - p.min) / (p.max - p.min));
  const fromN = (p, n) => {
    n = Math.min(1, Math.max(0, n));
    return p.curve === 'log' ? p.min * Math.pow(p.max / p.min, n) : p.min + n * (p.max - p.min);
  };
  const tidy = (p, v) => (p.curve === 'log' ? +v.toPrecision(3) : Math.round(v * 100) / 100);
  function fmt(p, v) {
    if (p.unit === 'ms') return v >= 1000 ? (v / 1000).toFixed(2) + ' s' : Math.round(v) + ' ms';
    if (p.unit === 's') return v.toFixed(1) + ' s';
    if (p.unit === 'Hz') return (v < 1 ? v.toFixed(2) : v.toFixed(1)) + ' Hz';
    if (p.unit === 'dB') return (v > 0.04 ? '+' : '') + v.toFixed(Math.abs(v) < 10 ? 1 : 0) + ' dB';
    if (p.unit === '%') return Math.round(v) + '%';
    return v.toFixed(1);
  }

  /* ---------- state ---------- */
  function blank() {
    const fx = {};
    for (const id of ORDER) {
      const p = {};
      FX[id].params.forEach(q => (p[q.id] = q.def));
      fx[id] = { on: false, p };
    }
    return fx;
  }
  function fixOrder(o) {
    const r = Array.isArray(o) ? o.filter((x, i) => ORDER.includes(x) && o.indexOf(x) === i) : [];
    // A pedal the saved order lacks (one added later) goes in at its default place, after the pedal before it.
    ORDER.forEach((x, i) => {
      if (r.includes(x)) return;
      const prev = ORDER.slice(0, i).reverse().find(p => r.includes(p));
      r.splice(prev ? r.indexOf(prev) + 1 : 0, 0, x);
    });
    return r;
  }
  function build(pr) {
    const fx = blank();
    for (const [id, v] of Object.entries((pr && pr.fx) || {})) {
      if (!fx[id] || !v) continue;
      fx[id].on = !!v.on;
      for (const [k, x] of Object.entries(v.p || {})) {
        const d = pdef(id, k);
        if (d && typeof x === 'number' && isFinite(x)) fx[id].p[k] = d.type === 'switch' ? Math.max(0, Math.min(d.options.length - 1, x | 0)) : Math.max(d.min, Math.min(d.max, x));
      }
    }
    return { order: fixOrder(pr && pr.order), fx };
  }
  const num = (x, d, lo, hi) => (typeof x === 'number' && isFinite(x) ? Math.max(lo, Math.min(hi, x)) : d);

  let state = null;
  let user = store.get(K_USER);
  if (!user || typeof user !== 'object' || Array.isArray(user)) user = {};
  const eng = new PB.Engine(() => state);
  let pendingFile = null;
  let saveT = 0;
  const save = () => { clearTimeout(saveT); saveT = setTimeout(() => store.set(K_STATE, state), 250); };

  /* ---------- rendering ---------- */
  function knobHTML(fx, p, v) {
    const t = fmt(p, v);
    return `<div class="knob" tabindex="0" role="slider" data-fx="${fx}" data-p="${p.id}" aria-label="${esc(p.label)}" aria-valuemin="${p.min}" aria-valuemax="${p.max}" aria-valuenow="${v}" aria-valuetext="${t}" style="--n:${toN(p, v).toFixed(4)}"><div class="ring"><div class="cap"></div></div><output>${t}</output><span>${p.label}</span></div>`;
  }
  // Artwork on a pedal's face, beside the footswitch (FX[id].art). The cat sleeps while its pedal is off.
  const ART = {
    cat: `<div class="art cat" aria-hidden="true"><svg viewBox="0 0 64 56">
<path class="ear" d="M10 25 14 3 29 15Z M54 25 50 3 35 15Z"/><path class="ear-in" d="M14.5 19 16.5 9 24 15Z M49.5 19 47.5 9 40 15Z"/>
<ellipse class="head" cx="32" cy="32" rx="23" ry="19"/>
<g class="shut"><path d="M18.5 30.5q4.5 3.5 9 0M36.5 30.5q4.5 3.5 9 0"/></g>
<g class="open"><ellipse cx="23" cy="30" rx="4.4" ry="5.2"/><ellipse cx="41" cy="30" rx="4.4" ry="5.2"/><path class="pupil" d="M23 25.6v8.8M41 25.6v8.8"/><circle class="glint" cx="24.6" cy="28" r="1.1"/><circle class="glint" cx="42.6" cy="28" r="1.1"/></g>
<path class="nose" d="M29.4 36.6h5.2l-2.6 2.8Z"/><path class="line" d="M32 39.4q-1.6 3.2-4.6 1.8M32 39.4q1.6 3.2 4.6 1.8"/>
<path class="line whisk" d="M20 37.5 3 34M20 40 2 40.5M20.5 42.5 4 47M44 37.5 61 34M44 40 62 40.5M43.5 42.5 60 47"/>
</svg></div>`,
  };
  const switchHTML = (fx, p, v) =>
    `<div class="sw" role="group" aria-label="${p.label}" data-fx="${fx}" data-p="${p.id}">${p.options
      .map((o, i) => `<button type="button" data-v="${i}" aria-pressed="${i === v}">${o}</button>`).join('')}</div>`;
  function pedalHTML(id) {
    const d = FX[id], st = state.fx[id];
    const ks = d.params.filter(p => p.type !== 'switch'), ss = d.params.filter(p => p.type === 'switch');
    const cols = d.kind === 'amp' ? 6 : ks.length === 4 ? 2 : Math.min(3, ks.length);
    return `<article class="pedal ${d.kind || ''}${st.on ? ' on' : ''}" data-fx="${id}" style="--c:${d.color};--k:${d.ink}">
<header draggable="true" title="Kéo để đổi vị trí trong chuỗi"><span class="led"></span><h3>${d.name}</h3><small>${d.sub}</small></header>
<div class="panel">${ss.map(p => switchHTML(id, p, st.p[p.id])).join('')}<div class="knobs" style="--cols:${cols}">${ks.map(p => knobHTML(id, p, st.p[p.id])).join('')}</div></div>
<div class="base">${d.kind ? '<div class="grille" aria-hidden="true"></div>' : ''}${ART[d.art] || ''}<button type="button" class="foot" aria-pressed="${st.on}" aria-label="Bật hoặc tắt ${d.name}"></button></div>
</article>`;
  }
  const board = $('#board');
  const pedalEl = id => board.querySelector(`.pedal[data-fx="${id}"]`);
  function renderBoard() { board.innerHTML = state.order.map(pedalHTML).join(''); }
  function renderIO() {
    $('#ioIn').innerHTML = knobHTML('_io', IO.input, state.io.input);
    $('#ioOut').innerHTML = knobHTML('_io', IO.master, state.io.master);
  }
  function renderSource() {
    document.querySelectorAll('#src button').forEach(b => b.setAttribute('aria-pressed', String(b.dataset.src === state.source)));
    $('#liveOpts').hidden = state.source !== 'live';
    $('#fileOpts').hidden = state.source !== 'file';
    $('#channel').value = state.channel;
  }
  function renderPresets() {
    const sel = $('#preset');
    const groups = new Map();
    PRESETS.forEach((p, i) => {
      const g = p.group || 'Có sẵn';
      if (!groups.has(g)) groups.set(g, []);
      groups.get(g).push(`<option value="b:${i}">${esc(p.name)}</option>`);
    });
    const b = [...groups].map(([g, opts]) => `<optgroup label="${esc(g)}">${opts.join('')}</optgroup>`).join('');
    const names = Object.keys(user);
    const u = names.map(n => `<option value="u:${esc(n)}">${esc(n)}</option>`).join('');
    sel.innerHTML = `${b}${u ? `<optgroup label="Của bạn">${u}</optgroup>` : ''}`;
    sel.value = state.preset;
    if (sel.value !== state.preset) sel.selectedIndex = -1;
    $('#delPreset').hidden = !state.preset.startsWith('u:');
    $('#dirty').hidden = !state.dirty;
    $('#revert').hidden = !state.dirty || !state.preset;
  }
  function markDirty() {
    if (state.dirty) return;
    state.dirty = true;
    $('#dirty').hidden = false;
    $('#revert').hidden = !state.preset;
  }

  /* ---------- changing things ---------- */
  function paintKnob(fx, pid, v) {
    const k = document.querySelector(`.knob[data-fx="${fx}"][data-p="${pid}"]`);
    if (!k) return;
    const p = pdef(fx, pid), t = fmt(p, v);
    k.style.setProperty('--n', toN(p, v).toFixed(4));
    k.querySelector('output').textContent = t;
    k.setAttribute('aria-valuenow', v);
    k.setAttribute('aria-valuetext', t);
  }
  function setParam(fx, pid, v) {
    if (fx === '_io') { state.io[pid] = v; eng.setIO(pid, v); }
    else { state.fx[fx].p[pid] = v; eng.setParam(fx, pid, v); markDirty(); }
    paintKnob(fx, pid, v);
    save();
  }
  const setNorm = (k, n) => { const p = pdef(k.dataset.fx, k.dataset.p); setParam(k.dataset.fx, k.dataset.p, tidy(p, fromN(p, n))); };
  const curN = k => parseFloat(k.style.getPropertyValue('--n')) || 0;
  function toggle(id) {
    const on = !state.fx[id].on;
    state.fx[id].on = on;
    eng.setOn(id, on);
    const el = pedalEl(id);
    el.classList.toggle('on', on);
    el.querySelector('.foot').setAttribute('aria-pressed', String(on));
    markDirty();
    save();
  }
  function setSwitch(fx, pid, v) {
    state.fx[fx].p[pid] = v;
    eng.setParam(fx, pid, v);
    document.querySelectorAll(`.sw[data-fx="${fx}"][data-p="${pid}"] button`).forEach(b => b.setAttribute('aria-pressed', String(+b.dataset.v === v)));
    markDirty();
    save();
  }
  function loadPreset(key) {
    const pr = key.startsWith('u:') ? user[key.slice(2)] : PRESETS[+key.slice(2)];
    if (!pr) return;
    Object.assign(state, build(pr), { preset: key, dirty: false });
    renderBoard();
    eng.applyAll();
    eng.setOrder();
    renderPresets();
    save();
  }

  /* ---------- knob gestures ---------- */
  let drag = null;
  document.addEventListener('pointerdown', e => {
    const k = e.target.closest('.knob');
    if (!k || e.button > 0) return;
    e.preventDefault();
    k.focus();
    k.setPointerCapture(e.pointerId);
    drag = { k, x: e.clientX, y: e.clientY, n: curN(k), id: e.pointerId };
  });
  document.addEventListener('pointermove', e => {
    if (!drag || e.pointerId !== drag.id) return;
    const d = drag.y - e.clientY + (e.clientX - drag.x);
    setNorm(drag.k, drag.n + d * (e.shiftKey ? 0.0012 : 0.005));
  });
  const endDrag = () => (drag = null);
  document.addEventListener('pointerup', endDrag);
  document.addEventListener('pointercancel', endDrag);
  document.addEventListener('dblclick', e => {
    const k = e.target.closest('.knob');
    if (k) setParam(k.dataset.fx, k.dataset.p, pdef(k.dataset.fx, k.dataset.p).def);
  });
  document.addEventListener('wheel', e => {
    const k = e.target.closest('.knob');
    if (!k || document.activeElement !== k) return;
    e.preventDefault();
    setNorm(k, curN(k) - Math.sign(e.deltaY) * (e.shiftKey ? 0.005 : 0.025));
  }, { passive: false });
  document.addEventListener('keydown', e => {
    const k = e.target.closest && e.target.closest('.knob');
    if (!k) return;
    const step = e.shiftKey ? 0.1 : 0.02, n = curN(k);
    const m = { ArrowUp: n + step, ArrowRight: n + step, ArrowDown: n - step, ArrowLeft: n - step, PageUp: n + 0.1, PageDown: n - 0.1, Home: 0, End: 1 };
    if (e.key in m) { e.preventDefault(); setNorm(k, m[e.key]); }
  });
  document.addEventListener('click', e => {
    const f = e.target.closest('.foot');
    if (f) { toggle(f.closest('.pedal').dataset.fx); return; }
    const b = e.target.closest('.sw button');
    if (b) { const s = b.parentElement; setSwitch(s.dataset.fx, s.dataset.p, +b.dataset.v); }
  });

  /* ---------- reorder by dragging the name plate ---------- */
  let dragId = null;
  const clearDrop = () => board.querySelectorAll('.drop-l,.drop-r').forEach(p => p.classList.remove('drop-l', 'drop-r'));
  const dragEnd = () => { clearDrop(); board.querySelectorAll('.lift').forEach(p => p.classList.remove('lift')); dragId = null; };
  board.addEventListener('dragstart', e => {
    const h = e.target.closest && e.target.closest('.pedal header');
    if (!h) return;
    const p = h.parentElement;
    dragId = p.dataset.fx;
    e.dataTransfer.effectAllowed = 'move';
    e.dataTransfer.setData('text/plain', dragId);
    e.dataTransfer.setDragImage(p, 40, 24);
    requestAnimationFrame(() => p.classList.add('lift'));
  });
  board.addEventListener('dragover', e => {
    if (!dragId) return;
    const p = e.target.closest('.pedal');
    e.preventDefault();
    if (!p || p.dataset.fx === dragId) { clearDrop(); return; }
    const r = p.getBoundingClientRect(), cls = e.clientX < r.left + r.width / 2 ? 'drop-l' : 'drop-r';
    if (!p.classList.contains(cls)) { clearDrop(); p.classList.add(cls); }
  });
  board.addEventListener('drop', e => {
    e.preventDefault();
    const p = board.querySelector('.drop-l,.drop-r');
    if (p && dragId) {
      const o = state.order.filter(x => x !== dragId);
      o.splice(o.indexOf(p.dataset.fx) + (p.classList.contains('drop-l') ? 0 : 1), 0, dragId);
      state.order = o;
      eng.setOrder();
      renderBoard();
      markDirty();
      save();
    }
    dragEnd();
  });
  board.addEventListener('dragend', dragEnd);

  /* ---------- presets ---------- */
  $('#preset').addEventListener('change', e => loadPreset(e.target.value));
  $('#revert').addEventListener('click', () => state.preset && loadPreset(state.preset));
  $('#savePreset').addEventListener('click', () => {
    $('#saveForm').hidden = false;
    const cur = state.preset.startsWith('u:') ? state.preset.slice(2) : '';
    $('#presetName').value = cur;
    $('#presetName').focus();
  });
  $('#cancelSave').addEventListener('click', () => ($('#saveForm').hidden = true));
  $('#saveForm').addEventListener('submit', e => {
    e.preventDefault();
    const name = $('#presetName').value.trim().slice(0, 40);
    if (!name) { $('#presetName').focus(); return; }
    user[name] = { order: state.order.slice(), fx: JSON.parse(JSON.stringify(state.fx)) };
    store.set(K_USER, user);
    state.preset = 'u:' + name;
    state.dirty = false;
    $('#saveForm').hidden = true;
    renderPresets();
    save();
    status(`Đã lưu preset “${name}” trong trình duyệt này.`);
  });
  $('#delPreset').addEventListener('click', () => {
    if (!state.preset.startsWith('u:')) return;
    const name = state.preset.slice(2);
    delete user[name];
    store.set(K_USER, user);
    state.preset = '';
    state.dirty = true;
    renderPresets();
    save();
    status(`Đã xoá preset “${name}”. Âm thanh hiện tại vẫn giữ nguyên.`);
  });

  /* ---------- source, power ---------- */
  function status(msg, err = false) { const s = $('#status'); s.textContent = msg; s.classList.toggle('err', err); }
  function explain(e) {
    const n = e && e.name;
    if (n === 'NotAllowedError' || n === 'SecurityError') return 'Trình duyệt chưa cho dùng micro / sound card. Bấm biểu tượng bên trái thanh địa chỉ, cho phép Micro, rồi bấm Bật lại. Nếu trang đang chạy trong khung xem trước, hãy mở file index.html trên máy.';
    if (n === 'NotFoundError' || n === 'OverconstrainedError') return 'Không tìm thấy thiết bị thu âm. Cắm sound card rồi thử lại.';
    if (n === 'NotReadableError' || n === 'AbortError') return 'Sound card đang bị ứng dụng khác giữ (DAW, Zoom…). Đóng ứng dụng đó rồi thử lại.';
    if (n === 'InsecureError') return 'Chế độ Guitar cần mở trang từ máy (file index.html) hoặc qua http://localhost.';
    if (n === 'NoAudio') return 'Trình duyệt này thiếu Web Audio. Hãy dùng Chrome, Edge hoặc Firefox bản mới.';
    if (n === 'EncodingError') return 'Không đọc được file âm thanh này. Thử file WAV hoặc MP3.';
    return 'Lỗi: ' + ((e && e.message) || e);
  }
  function runningMsg() {
    const lat = eng.latencyMs();
    const l = lat ? ` · độ trễ đầu ra khoảng ${lat} ms` : '';
    if (state.source === 'live') {
      const inf = eng.inputInfo, nm = inf && inf.label ? ` từ ${inf.label}` : '';
      return `Đang thu guitar${nm}${l}. Đeo tai nghe để tránh hú.`;
    }
    if (state.source === 'file') return eng.fileBuf ? `Đang phát lặp file qua pedalboard${l}.` : 'Chọn một file âm thanh, tốt nhất là bản thu DI chưa qua effect.';
    return `Đang phát riff mẫu (E minor, 100 BPM) qua pedalboard${l}.`;
  }
  async function switchSource() {
    if (!eng.on) return;
    try {
      if (state.source === 'file' && pendingFile) { await eng.loadFile(pendingFile); pendingFile = null; }
      await eng.setSource(state.source);
      if (state.source === 'live') await listDevices();
      status(runningMsg());
    } catch (e) {
      status(explain(e), true);
    }
  }
  async function listDevices() {
    const md = navigator.mediaDevices;
    if (!md || !md.enumerateDevices) return;
    const list = (await md.enumerateDevices()).filter(d => d.kind === 'audioinput' && d.deviceId !== 'default' && d.deviceId !== 'communications');
    const sel = $('#device');
    sel.innerHTML = '<option value="">Thiết bị mặc định</option>' + list.map((d, i) => `<option value="${esc(d.deviceId)}">${esc(d.label || 'Thiết bị ' + (i + 1))}</option>`).join('');
    sel.value = state.deviceId;
    if (sel.value !== state.deviceId) sel.value = '';
  }
  if (navigator.mediaDevices && navigator.mediaDevices.addEventListener) navigator.mediaDevices.addEventListener('devicechange', () => listDevices().catch(() => {}));

  $('#src').addEventListener('click', e => {
    const b = e.target.closest('button');
    if (!b || b.dataset.src === state.source) return;
    state.source = b.dataset.src;
    if (reampId) { reampId = 0; renderTakes(); }
    renderSource();
    save();
    if (eng.on) switchSource();
  });
  $('#device').addEventListener('change', e => { state.deviceId = e.target.value; save(); if (eng.on && state.source === 'live') switchSource(); });
  $('#channel').addEventListener('change', e => { state.channel = e.target.value; save(); eng.route(); });
  $('#file').addEventListener('change', e => {
    const f = e.target.files && e.target.files[0];
    if (!f) return;
    $('#fname').textContent = f.name;
    pendingFile = f;
    if (reampId) { reampId = 0; renderTakes(); }
    if (eng.on && state.source === 'file') switchSource();
  });

  function paintPower() {
    $('#power').setAttribute('aria-pressed', String(eng.on));
    $('#powerTxt').textContent = eng.on ? 'Tắt âm thanh' : 'Bật âm thanh';
  }
  let looping = false;
  async function powerOn() {
    try {
      status('Đang khởi động…');
      await eng.start();
      paintPower();
      await switchSource();
      if (!looping) { looping = true; requestAnimationFrame(frame); }
      return true;
    } catch (e) {
      status(explain(e), true);
      return false;
    }
  }
  $('#power').addEventListener('click', async () => {
    if (!eng.on) { await powerOn(); return; }
    if (eng.recording) await finishRec();
    await eng.stop();
    paintPower();
    resetMeters();
    status('Đã tắt âm thanh.');
  });

  /* ---------- meters and tuner ---------- */
  const NOTES = ['C', 'C#', 'D', 'D#', 'E', 'F', 'F#', 'G', 'G#', 'A', 'A#', 'B'];
  const meters = { in: { el: $('#mIn'), v: 0 }, out: { el: $('#mOut'), v: 0 } };
  function paintMeter(m, peak) {
    m.v = Math.max(peak, m.v * 0.88);
    const d = 20 * Math.log10(m.v + 1e-9), pct = Math.max(0, Math.min(100, ((d + 54) / 54) * 100));
    m.el.firstElementChild.style.width = 100 - pct + '%';
    if (peak >= 0.98) {
      m.el.classList.add('clip');
      clearTimeout(m.t);
      m.t = setTimeout(() => m.el.classList.remove('clip'), 900);
    }
  }
  function resetMeters() {
    for (const m of Object.values(meters)) { m.v = 0; m.el.firstElementChild.style.width = '100%'; }
    tunerIdle();
  }
  let miss = 0, lastNote = null, smooth = 0, tick = 0;
  const tunerEl = $('#tuner');
  function tunerIdle() {
    $('#note').textContent = '–';
    $('#freq').textContent = 'Tuner · — Hz';
    $('#cents').textContent = '';
    $('#needle').style.left = '50%';
    tunerEl.classList.remove('ok', 'live');
    lastNote = null;
  }
  function tuner() {
    const f = eng.pitch();
    if (!f || f < 30 || f > 1500) { if (++miss > 10) tunerIdle(); return; }
    miss = 0;
    const m = 69 + 12 * Math.log2(f / 440), r = Math.round(m), c = (m - r) * 100;
    smooth = r === lastNote ? smooth * 0.6 + c * 0.4 : c;
    lastNote = r;
    const name = NOTES[((r % 12) + 12) % 12], oct = Math.floor(r / 12) - 1;
    $('#note').innerHTML = `${name}<sub>${oct}</sub>`;
    $('#freq').textContent = f.toFixed(1) + ' Hz';
    $('#cents').textContent = (smooth > 0 ? '+' : '') + Math.round(smooth) + ' cent';
    $('#needle').style.left = 50 + Math.max(-50, Math.min(50, smooth)) + '%';
    tunerEl.classList.add('live');
    tunerEl.classList.toggle('ok', Math.abs(smooth) < 4);
  }
  function frame() {
    if (!eng.on) { looping = false; return; }
    const lv = eng.levels();
    paintMeter(meters.in, lv.in);
    paintMeter(meters.out, lv.out);
    if (++tick % 4 === 0) tuner();
    if (eng.recording) {
      $('#recTime').textContent = clock(eng.recSeconds);
      if (eng.recSeconds >= MAXREC) finishRec();
    }
    requestAnimationFrame(frame);
  }
  $('#tmute').addEventListener('change', e => eng.setMute(e.target.checked));

  /* ---------- recording ---------- */
  // Takes live in memory as WAV blobs; a take with DI can be played back through the pedals (re-amp).
  const MAXREC = 20 * 60;
  const clock = s => Math.floor(s / 60) + ':' + String(Math.floor(s % 60)).padStart(2, '0');
  const takes = [];
  let takeNo = 0, busyRec = false, reampId = 0;
  function presetName() {
    const p = state.preset;
    const n = p.startsWith('u:') ? p.slice(2) : p ? (PRESETS[+p.slice(2)] || {}).name : '';
    return n ? n + (state.dirty ? ' (đã chỉnh)' : '') : 'Tự chỉnh';
  }
  function fileStamp(d) {
    const p = n => String(n).padStart(2, '0');
    return `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}${p(d.getSeconds())}`;
  }
  function paintRec() {
    const on = eng.recording;
    $('#rec').setAttribute('aria-pressed', String(on));
    $('#recTxt').textContent = on ? 'Dừng ghi' : 'Ghi âm';
    $('#recbar').classList.toggle('live', on);
    $('#recDI').disabled = on;
  }
  function renderTakes() {
    $('#takes').innerHTML = takes.map(k => `<li class="take${k.id === reampId ? ' playing' : ''}" data-id="${k.id}">
<div class="tk-head"><b>${k.name}</b><span>${clock(k.secs)} · ${esc(k.preset)} · ${k.at}</span></div>
<audio controls preload="metadata" src="${k.wet}"></audio>
<div class="row"><a class="btn sm" href="${k.wet}" download="${k.base}.wav">Tải WAV</a>${k.di
      ? `<a class="btn sm" href="${k.di}" download="${k.base}-DI.wav">Tải DI</a><button type="button" class="btn sm" data-act="reamp">${k.id === reampId ? 'Đang phát DI' : 'Phát DI qua pedal'}</button>`
      : ''}<button type="button" class="btn sm" data-act="del">Xoá</button></div></li>`).join('');
  }
  async function startRec() {
    if (busyRec || eng.recording) return;
    busyRec = true;
    try {
      if (!eng.on && !(await powerOn())) return;
      eng.startRec($('#recDI').checked);
      $('#recTime').textContent = '0:00';
      paintRec();
      status('Đang ghi âm. Bấm Dừng ghi hoặc phím R để kết thúc.');
    } catch (e) {
      status('Không ghi âm được: ' + ((e && e.message) || e), true);
    } finally {
      busyRec = false;
    }
  }
  async function finishRec() {
    if (busyRec || !eng.recording) return;
    busyRec = true;
    $('#recTxt').textContent = 'Đang lưu…';
    const t = await eng.stopRec();
    busyRec = false;
    paintRec();
    if (!t || t.frames < t.sr * 0.3) { status('Bản ghi quá ngắn nên không được lưu.'); return; }
    const d = new Date(), id = ++takeNo;
    takes.unshift({
      id, name: 'Bản ghi ' + id, secs: t.frames / t.sr, preset: presetName(),
      at: d.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' }), base: 'pedalboard-' + fileStamp(d),
      wet: URL.createObjectURL(PB.wavBlob(t.wet, 2, t.sr)),
      di: t.di ? URL.createObjectURL(PB.wavBlob(t.di, 1, t.sr)) : null,
      raw: t.di ? t : null,
    });
    renderTakes();
    status(`Đã lưu Bản ghi ${id} (${clock(t.frames / t.sr)}). Nghe lại hoặc tải file WAV ngay bên dưới.`);
  }
  $('#rec').addEventListener('click', () => (eng.recording ? finishRec() : startRec()));
  document.addEventListener('keydown', e => {
    if ((e.key !== 'r' && e.key !== 'R') || e.ctrlKey || e.metaKey || e.altKey || e.repeat) return;
    if (e.target.closest && e.target.closest('input, textarea, select, [contenteditable]')) return;
    e.preventDefault();
    if (eng.recording) finishRec(); else startRec();
  });
  $('#takes').addEventListener('click', async e => {
    const b = e.target.closest('button[data-act]');
    if (!b) return;
    const id = +b.closest('.take').dataset.id, k = takes.find(x => x.id === id);
    if (!k) return;
    if (b.dataset.act === 'del') {
      URL.revokeObjectURL(k.wet);
      if (k.di) URL.revokeObjectURL(k.di);
      takes.splice(takes.indexOf(k), 1);
      if (reampId === id) reampId = 0;
      renderTakes();
      return;
    }
    state.source = 'file';
    renderSource();
    save();
    if (!eng.on && !(await powerOn())) return;
    eng.useBuffer(eng.diBuffer(k.raw));
    pendingFile = null;
    reampId = id;
    $('#fname').textContent = 'DI của ' + k.name;
    await switchSource();
    renderTakes();
    status(`Đang phát lặp DI của ${k.name} qua pedalboard. Đổi preset hay chỉnh núm, rồi ghi bản mới nếu ưng.`);
  });

  /* ---------- start ---------- */
  function init(data) {
    const saved = data && data.fx ? data : store.get(K_STATE);
    const base = saved && saved.fx ? saved : null;
    const io = (base && base.io) || {};
    state = Object.assign(build(base || PRESETS[0]), {
      io: { input: num(io.input, IO.input.def, IO.input.min, IO.input.max), master: num(io.master, IO.master.def, IO.master.min, IO.master.max) },
      source: base && ['live', 'file', 'demo'].includes(base.source) ? base.source : 'demo',
      channel: base && ['L', 'R', 'LR'].includes(base.channel) ? base.channel : 'L',
      deviceId: (base && typeof base.deviceId === 'string' && base.deviceId) || '',
      preset: base && typeof base.preset === 'string' ? base.preset : 'b:0',
      dirty: !!(base && base.dirty),
    });
    if (state.source === 'file') state.source = 'demo'; // a chosen file is not kept across visits
    renderBoard();
    renderIO();
    renderSource();
    renderPresets();
    eng.applyAll();
    eng.setOrder();
  }
  const hot = window.claude && window.claude.hot;
  if (hot && hot.snapshot) hot.snapshot(() => state);
  if (hot && hot.ready) hot.ready(init); else init((hot && hot.data) || {});
  window.PB.app = { get state() { return state; }, eng };
}
