/* Built-in presets. Only what differs from each pedal's defaults is listed;
   pedals not named here are off. `group` sets the heading in the preset menu.
   Saved state refers to presets by index (b:N), so add new ones at the end. */
(() => {
  const PB = (window.PB = window.PB || {});
  PB.PRESETS = [
    {
      name: 'Clean trong', group: 'Clean',
      fx: {
        comp: { on: 1, p: { sustain: 4, attack: 12, level: 0 } },
        amp: { on: 1, p: { channel: 0, gain: 3, bass: 5.5, mid: 5, treble: 6.5, presence: 6, master: 6 } },
        cab: { on: 1, p: { type: 1, mic: 6, body: 5 } },
        chorus: { on: 1, p: { rate: 0.7, depth: 5, mix: 40 } },
        delay: { on: 1, p: { mode: 1, time: 420, feedback: 25, tone: 6, mix: 18 } },
        reverb: { on: 1, p: { type: 1, decay: 2.6, pre: 25, tone: 6, mix: 25 } },
      },
    },
    {
      name: 'Crunch blues', group: 'Crunch & rock',
      fx: {
        od: { on: 1, p: { drive: 3, tone: 5.5, level: 7 } },
        amp: { on: 1, p: { channel: 1, gain: 4.5, bass: 5, mid: 6, treble: 5.5, presence: 5, master: 6 } },
        cab: { on: 1, p: { type: 1, mic: 5, body: 5 } },
        reverb: { on: 1, p: { type: 0, decay: 1.4, mix: 20 } },
      },
    },
    {
      name: 'Rock rhythm', group: 'Crunch & rock',
      fx: {
        gate: { on: 1, p: { threshold: -62 } },
        dist: { on: 1, p: { mode: 0, gain: 5, tone: 6, level: 5 } },
        amp: { on: 1, p: { channel: 1, gain: 5, bass: 6, mid: 5.5, treble: 6, presence: 6, master: 6 } },
        cab: { on: 1, p: { type: 2, mic: 5, body: 6 } },
        reverb: { on: 1, p: { type: 0, decay: 1.2, mix: 12 } },
      },
    },
    {
      name: 'Lead solo', group: 'Lead',
      fx: {
        gate: { on: 1, p: { threshold: -64 } },
        od: { on: 1, p: { drive: 1, tone: 6, level: 9 } },
        amp: { on: 1, p: { channel: 2, gain: 6.5, bass: 5, mid: 6.5, treble: 6, presence: 6, master: 6 } },
        cab: { on: 1, p: { type: 2, mic: 6, body: 5 } },
        delay: { on: 1, p: { mode: 1, time: 450, feedback: 35, tone: 5, mix: 25 } },
        reverb: { on: 1, p: { type: 1, decay: 2.5, mix: 22 } },
      },
    },
    {
      name: 'Metal', group: 'High gain',
      fx: {
        gate: { on: 1, p: { threshold: -52, release: 80 } },
        od: { on: 1, p: { drive: 0, tone: 7, level: 10 } },
        amp: { on: 1, p: { channel: 2, gain: 8, bass: 6.5, mid: 3.5, treble: 6.5, presence: 7, master: 6 } },
        cab: { on: 1, p: { type: 2, mic: 5, body: 7 } },
        eq: { on: 1, p: { b100: 2, b400: -3, b1k: 0, b2k5: 2, b6k: -2 } },
      },
    },
    {
      name: 'Ambient', group: 'Không gian',
      fx: {
        comp: { on: 1, p: { sustain: 5 } },
        amp: { on: 1, p: { channel: 0, gain: 2.5, treble: 6 } },
        cab: { on: 1, p: { type: 1 } },
        chorus: { on: 1, p: { rate: 0.3, depth: 7, mix: 50 } },
        delay: { on: 1, p: { mode: 1, time: 620, feedback: 55, tone: 4, mix: 35 } },
        reverb: { on: 1, p: { type: 1, decay: 6.5, pre: 60, tone: 5, mix: 45 } },
      },
    },
    {
      name: 'Funk wah', group: 'Clean',
      fx: {
        comp: { on: 1, p: { sustain: 6, attack: 3, level: 3 } },
        wah: { on: 1, p: { mode: 0, sens: 6, pos: 1, reso: 6 } },
        amp: { on: 1, p: { channel: 0, gain: 3, mid: 6, treble: 6 } },
        cab: { on: 1, p: { type: 0 } },
        reverb: { on: 1, p: { type: 0, decay: 0.8, mix: 12 } },
      },
    },
    {
      name: 'Fuzz 60s', group: 'Fuzz & cổ điển',
      fx: {
        dist: { on: 1, p: { mode: 1, gain: 7, tone: 5, level: 6.5 } },
        amp: { on: 1, p: { channel: 0, gain: 4, bass: 6, treble: 5 } },
        cab: { on: 1, p: { type: 1 } },
        trem: { on: 1, p: { wave: 0, rate: 5, depth: 5 } },
        reverb: { on: 1, p: { type: 2, decay: 1.8, mix: 25 } },
      },
    },
    {
      name: 'Phaser 70s', group: 'Fuzz & cổ điển',
      order: ['gate', 'comp', 'phaser', 'wah', 'od', 'dist', 'amp', 'cab', 'eq', 'chorus', 'trem', 'delay', 'reverb'],
      fx: {
        phaser: { on: 1, p: { stages: 0, rate: 0.4, depth: 7, fb: 4 } },
        amp: { on: 1, p: { channel: 1, gain: 5.5, bass: 5.5, mid: 6, treble: 6 } },
        cab: { on: 1, p: { type: 2 } },
        reverb: { on: 1, p: { type: 0, decay: 1.2, mix: 15 } },
      },
    },
    /* ---- added: more styles ---- */
    {
      name: 'Jazz ấm', group: 'Clean',
      fx: {
        amp: { on: 1, p: { channel: 0, gain: 3.5, bass: 6.5, mid: 5.5, treble: 3.5, presence: 3.5, master: 6 } },
        cab: { on: 1, p: { type: 1, mic: 3, body: 6.5 } },
        reverb: { on: 1, p: { type: 0, decay: 1.6, pre: 15, tone: 4, mix: 18 } },
      },
    },
    {
      name: 'Country slapback', group: 'Clean',
      fx: {
        comp: { on: 1, p: { sustain: 6, attack: 2, level: 2 } },
        amp: { on: 1, p: { channel: 0, gain: 3.5, bass: 4.5, mid: 5, treble: 7, presence: 6.5, master: 6 } },
        cab: { on: 1, p: { type: 0, mic: 7, body: 4.5 } },
        delay: { on: 1, p: { mode: 0, time: 110, feedback: 8, tone: 6.5, mix: 28 } },
        reverb: { on: 1, p: { type: 0, decay: 1, mix: 10 } },
      },
    },
    {
      name: 'Surf rung', group: 'Clean',
      fx: {
        amp: { on: 1, p: { channel: 0, gain: 4, bass: 4.5, mid: 5, treble: 7.5, presence: 6.5, master: 6.5 } },
        cab: { on: 1, p: { type: 1, mic: 6.5, body: 5 } },
        trem: { on: 1, p: { wave: 0, rate: 6.5, depth: 5 } },
        reverb: { on: 1, p: { type: 2, decay: 2.8, pre: 5, tone: 7, mix: 42 } },
      },
    },
    {
      name: 'Pop clean sáng', group: 'Clean',
      fx: {
        comp: { on: 1, p: { sustain: 5, attack: 6, level: 1 } },
        amp: { on: 1, p: { channel: 0, gain: 3, bass: 4.5, mid: 4.5, treble: 6.5, presence: 6.5, master: 6 } },
        cab: { on: 1, p: { type: 1, mic: 7, body: 4.5 } },
        eq: { on: 1, p: { b100: -3, b400: -2, b1k: 0, b2k5: 1.5, b6k: 3 } },
        chorus: { on: 1, p: { rate: 1, depth: 3, mix: 30 } },
        reverb: { on: 1, p: { type: 2, decay: 1.8, pre: 20, mix: 20 } },
      },
    },
    {
      name: 'Classic rock 70s', group: 'Crunch & rock',
      fx: {
        od: { on: 1, p: { drive: 5, tone: 5.5, level: 6.5 } },
        amp: { on: 1, p: { channel: 1, gain: 6.5, bass: 5, mid: 6.5, treble: 6, presence: 5.5, master: 6 } },
        cab: { on: 1, p: { type: 2, mic: 5, body: 5.5 } },
        reverb: { on: 1, p: { type: 1, decay: 1.6, mix: 14 } },
      },
    },
    {
      name: 'Grunge 90s', group: 'Crunch & rock',
      fx: {
        gate: { on: 1, p: { threshold: -60 } },
        dist: { on: 1, p: { mode: 0, gain: 7.5, tone: 4.5, level: 5 } },
        amp: { on: 1, p: { channel: 1, gain: 6, bass: 6.5, mid: 4, treble: 5.5, presence: 5, master: 6 } },
        cab: { on: 1, p: { type: 2, mic: 4.5, body: 6.5 } },
        chorus: { on: 0, p: { rate: 0.6, depth: 4, mix: 35 } },
        reverb: { on: 1, p: { type: 0, decay: 1, mix: 10 } },
      },
    },
    {
      name: 'Pop punk', group: 'Crunch & rock',
      fx: {
        gate: { on: 1, p: { threshold: -58, release: 100 } },
        dist: { on: 1, p: { mode: 0, gain: 5.5, tone: 6.5, level: 5 } },
        amp: { on: 1, p: { channel: 2, gain: 5, bass: 6, mid: 6, treble: 6.5, presence: 6, master: 6 } },
        cab: { on: 1, p: { type: 2, mic: 5.5, body: 6 } },
      },
    },
    {
      name: 'Lead blues hát', group: 'Lead',
      fx: {
        comp: { on: 1, p: { sustain: 4, attack: 15, level: 0 } },
        od: { on: 1, p: { drive: 6, tone: 5, level: 7 } },
        amp: { on: 1, p: { channel: 1, gain: 6, bass: 5, mid: 7, treble: 5, presence: 5, master: 6 } },
        cab: { on: 1, p: { type: 1, mic: 4.5, body: 5.5 } },
        delay: { on: 1, p: { mode: 0, time: 380, feedback: 22, tone: 4.5, mix: 16 } },
        reverb: { on: 1, p: { type: 2, decay: 2, mix: 20 } },
      },
    },
    {
      name: 'Lead ballad', group: 'Lead',
      fx: {
        gate: { on: 1, p: { threshold: -66 } },
        comp: { on: 1, p: { sustain: 6, attack: 20, level: 0 } },
        od: { on: 1, p: { drive: 2, tone: 5, level: 8 } },
        amp: { on: 1, p: { channel: 2, gain: 5.5, bass: 5, mid: 6.5, treble: 5, presence: 5, master: 6 } },
        cab: { on: 1, p: { type: 2, mic: 4.5, body: 5 } },
        chorus: { on: 1, p: { rate: 0.5, depth: 3, mix: 20 } },
        delay: { on: 1, p: { mode: 1, time: 520, feedback: 40, tone: 4.5, mix: 28 } },
        reverb: { on: 1, p: { type: 1, decay: 3.5, pre: 30, mix: 30 } },
      },
    },
    {
      name: 'Wah cố định', group: 'Lead',
      fx: {
        gate: { on: 1, p: { threshold: -64 } },
        wah: { on: 1, p: { mode: 1, pos: 6, reso: 6.5 } },
        dist: { on: 1, p: { mode: 0, gain: 5, tone: 5, level: 5.5 } },
        amp: { on: 1, p: { channel: 2, gain: 5.5, bass: 5, mid: 6, treble: 5, presence: 5, master: 6 } },
        cab: { on: 1, p: { type: 2 } },
        reverb: { on: 1, p: { type: 1, decay: 2, mix: 18 } },
      },
    },
    {
      name: 'Thrash 80s', group: 'High gain',
      fx: {
        gate: { on: 1, p: { threshold: -50, release: 60 } },
        od: { on: 1, p: { drive: 0, tone: 6.5, level: 10 } },
        amp: { on: 1, p: { channel: 2, gain: 7.5, bass: 6, mid: 3, treble: 7, presence: 7, master: 6 } },
        cab: { on: 1, p: { type: 2, mic: 5.5, body: 6.5 } },
        eq: { on: 1, p: { b100: 1, b400: -5, b1k: 0, b2k5: 3, b6k: -1 } },
      },
    },
    {
      name: 'Modern djent', group: 'High gain',
      fx: {
        gate: { on: 1, p: { threshold: -48, release: 40 } },
        comp: { on: 1, p: { sustain: 3, attack: 1, level: 0 } },
        od: { on: 1, p: { drive: 0, tone: 7.5, level: 10 } },
        amp: { on: 1, p: { channel: 2, gain: 7, bass: 5.5, mid: 5, treble: 6.5, presence: 7.5, master: 6 } },
        cab: { on: 1, p: { type: 2, mic: 6, body: 6 } },
        eq: { on: 1, p: { b100: -2, b400: -3, b1k: 1, b2k5: 2.5, b6k: -3 } },
      },
    },
    {
      name: 'Doom / stoner', group: 'High gain',
      fx: {
        gate: { on: 1, p: { threshold: -60, release: 200 } },
        dist: { on: 1, p: { mode: 1, gain: 8, tone: 3.5, level: 6 } },
        amp: { on: 1, p: { channel: 1, gain: 7, bass: 7.5, mid: 5.5, treble: 4, presence: 4, master: 6 } },
        cab: { on: 1, p: { type: 2, mic: 3.5, body: 8 } },
        reverb: { on: 1, p: { type: 0, decay: 1.4, mix: 12 } },
      },
    },
    {
      name: 'Delay chấm dôi', group: 'Không gian',
      fx: {
        comp: { on: 1, p: { sustain: 4, attack: 10 } },
        amp: { on: 1, p: { channel: 1, gain: 3.5, bass: 4.5, mid: 5.5, treble: 6.5, presence: 6.5, master: 6 } },
        cab: { on: 1, p: { type: 1, mic: 6.5 } },
        delay: { on: 1, p: { mode: 0, time: 375, feedback: 38, tone: 6.5, mix: 42 } },
        reverb: { on: 1, p: { type: 1, decay: 2.6, mix: 22 } },
      },
    },
    {
      name: 'Shoegaze', group: 'Không gian',
      fx: {
        dist: { on: 1, p: { mode: 1, gain: 6.5, tone: 4, level: 5.5 } },
        amp: { on: 1, p: { channel: 0, gain: 4.5, bass: 5.5, treble: 4.5 } },
        cab: { on: 1, p: { type: 2, mic: 4, body: 6 } },
        chorus: { on: 1, p: { rate: 0.4, depth: 8, mix: 55 } },
        delay: { on: 1, p: { mode: 1, time: 480, feedback: 50, tone: 3.5, mix: 35 } },
        reverb: { on: 1, p: { type: 1, decay: 7, pre: 40, tone: 4, mix: 55 } },
      },
    },
    {
      name: 'Pad vô tận', group: 'Không gian',
      fx: {
        comp: { on: 1, p: { sustain: 7, attack: 30, level: 0 } },
        amp: { on: 1, p: { channel: 0, gain: 2.5, bass: 5, treble: 4.5, presence: 4 } },
        cab: { on: 1, p: { type: 1, mic: 4 } },
        chorus: { on: 1, p: { rate: 0.2, depth: 6, mix: 45 } },
        delay: { on: 1, p: { mode: 1, time: 900, feedback: 70, tone: 3, mix: 40 } },
        reverb: { on: 1, p: { type: 1, decay: 8, pre: 80, tone: 4, mix: 65 } },
      },
    },
    {
      name: 'Tremolo 60s', group: 'Fuzz & cổ điển',
      fx: {
        amp: { on: 1, p: { channel: 0, gain: 4.5, bass: 5, mid: 5.5, treble: 6, master: 6.5 } },
        cab: { on: 1, p: { type: 1, mic: 5.5 } },
        trem: { on: 1, p: { wave: 0, rate: 4, depth: 7 } },
        reverb: { on: 1, p: { type: 2, decay: 2.2, mix: 30 } },
      },
    },
    {
      name: 'Rung vuông', group: 'Fuzz & cổ điển',
      fx: {
        od: { on: 1, p: { drive: 4, tone: 5.5, level: 6 } },
        amp: { on: 1, p: { channel: 1, gain: 4.5 } },
        cab: { on: 1, p: { type: 1 } },
        trem: { on: 1, p: { wave: 1, rate: 7, depth: 8 } },
        delay: { on: 1, p: { mode: 1, time: 280, feedback: 20, mix: 18 } },
      },
    },
    {
      name: 'Radio cũ (lo-fi)', group: 'Fuzz & cổ điển',
      fx: {
        od: { on: 1, p: { drive: 3, tone: 4, level: 6 } },
        amp: { on: 1, p: { channel: 0, gain: 4 } },
        cab: { on: 1, p: { type: 0, mic: 3, body: 3 } },
        eq: { on: 1, p: { b100: -12, b400: 2, b1k: 7, b2k5: 3, b6k: -12, level: 3 } },
        reverb: { on: 1, p: { type: 0, decay: 0.6, mix: 10 } },
      },
    },
    {
      // Comp (-20 dB, 4:1, 15 ms) -> TS boost (drive 0) -> amp gain 4 -> dotted-eighth delay at 120 BPM -> hall 2.2 s.
      name: 'Lead solo cơ bản', group: 'Lead',
      fx: {
        comp: { on: 1, p: { sustain: 2, attack: 15, level: 0 } },
        od: { on: 1, p: { drive: 0, tone: 5.5, level: 8.5 } },
        amp: { on: 1, p: { channel: 2, gain: 4, bass: 5, mid: 5, treble: 5, presence: 5, master: 7 } },
        cab: { on: 1, p: { type: 2, mic: 3, body: 5 } },
        delay: { on: 1, p: { mode: 0, time: 375, feedback: 35, tone: 5.2, mix: 25 } },
        reverb: { on: 1, p: { type: 1, decay: 2.2, pre: 25, tone: 5, mix: 20 } },
      },
    },
    /* ---- the Mèo (cat) pedal: each picked note mews ---- */
    {
      name: 'Mèo con', group: 'Tiếng mèo',
      fx: {
        comp: { on: 1, p: { sustain: 5, attack: 6, level: 1 } },
        amp: { on: 1, p: { channel: 0, gain: 3.5, bass: 4.5, mid: 5.5, treble: 6.5, presence: 6, master: 6 } },
        cab: { on: 1, p: { type: 1, mic: 6, body: 4.5 } },
        meow: { on: 1, p: { voice: 0, sens: 7, time: 320, bend: 5, level: -2 } },
        reverb: { on: 1, p: { type: 0, decay: 1.2, pre: 10, mix: 18 } },
      },
    },
    {
      name: 'Mèo nhà đòi ăn', group: 'Tiếng mèo',
      fx: {
        od: { on: 1, p: { drive: 3, tone: 5.5, level: 7 } },
        amp: { on: 1, p: { channel: 1, gain: 5, bass: 5, mid: 6, treble: 5.5, presence: 5, master: 6 } },
        cab: { on: 1, p: { type: 1, mic: 5, body: 5 } },
        meow: { on: 1, p: { voice: 1, sens: 6, time: 520, bend: 4, level: -1 } },
        delay: { on: 1, p: { mode: 0, time: 300, feedback: 18, tone: 5, mix: 14 } },
        reverb: { on: 1, p: { type: 0, decay: 1.4, mix: 16 } },
      },
    },
    {
      name: 'Mèo hoang gào đêm', group: 'Tiếng mèo',
      fx: {
        gate: { on: 1, p: { threshold: -64 } },
        od: { on: 1, p: { drive: 1, tone: 6, level: 9 } },
        amp: { on: 1, p: { channel: 2, gain: 6.5, bass: 5, mid: 6.5, treble: 5.5, presence: 5.5, master: 6 } },
        cab: { on: 1, p: { type: 2, mic: 5, body: 5 } },
        meow: { on: 1, p: { voice: 2, sens: 6, time: 1100, bend: 6, level: 1 } },
        delay: { on: 1, p: { mode: 1, time: 480, feedback: 40, tone: 4.5, mix: 26 } },
        reverb: { on: 1, p: { type: 1, decay: 3.2, pre: 30, mix: 30 } },
      },
    },
    {
      name: 'Mèo cãi nhau', group: 'Tiếng mèo',
      fx: {
        gate: { on: 1, p: { threshold: -60 } },
        dist: { on: 1, p: { mode: 1, gain: 7, tone: 5.5, level: 6 } },
        amp: { on: 1, p: { channel: 1, gain: 5, bass: 5.5, mid: 6, treble: 5.5, master: 6 } },
        cab: { on: 1, p: { type: 2, mic: 5.5, body: 5.5 } },
        meow: { on: 1, p: { voice: 1, sens: 9, time: 200, bend: 9, level: 1 } },
        reverb: { on: 1, p: { type: 2, decay: 1.2, mix: 15 } },
      },
    },
  ];
})();
