// Pedalboard: native CLAP plugin. The DSP is a line-by-line port of reaper/dsp.eel (the JSFX),
// which itself matches js/effects.js (the web app). Parameters and presets: params_gen.h (gen.js).
#include <clap/clap.h>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>
#include <algorithm>
#if defined(_M_X64) || defined(__x86_64__) || defined(_M_IX86) || defined(__i386__)
#include <xmmintrin.h>
#include <pmmintrin.h>
#define PB_SSE 1
#endif
#include "params_gen.h"

#define PB_VERSION "1.0.0"
static const double PI = 3.14159265358979323846;
static const double DN = 1e-20; // keeps feedback states away from denormals (FTZ/DAZ is set too)

/* ---------- parameter value <-> plain value ---------- */
// Log-scaled parameters are exposed to the host as 0..1 so its slider feels like the web app's knob.
static double toPlain(uint32_t i, double v) {
  const ParamDef &d = PDEF[i];
  if (d.kind == K_LOG) { v = std::min(1.0, std::max(0.0, v)); return d.min * std::pow(d.max / d.min, v); }
  if (d.kind == K_ENUM) return std::floor(std::min(d.max, std::max(d.min, v)) + 0.5);
  return std::min(d.max, std::max(d.min, v));
}
static double toClap(uint32_t i, double p) {
  const ParamDef &d = PDEF[i];
  if (d.kind == K_LOG) { p = std::min(d.max, std::max(d.min, p)); return std::log(p / d.min) / std::log(d.max / d.min); }
  return std::min(d.max, std::max(d.min, p));
}

/* ---------- DSP building blocks (see dsp.eel) ---------- */
enum { LP, HP, BP, PK, LS, HS, AP };
static inline double clampd(double x, double a, double b) { return x < a ? a : x > b ? b : x; }
static inline double th(double x) { return x >= 3 ? 1 : x <= -3 ? -1 : x * (27 + x * x) / (27 + 9 * x * x); }
static inline double db2(double d) { return std::pow(10.0, d / 20); }
static inline double sclip(double x) {
  x = clampd(x, -4, 4); double a = std::fabs(x);
  return a <= 0.8 ? x : (x > 0 ? 1 : -1) * (0.8 + 0.19 * th((a - 0.8) / 0.19));
}

struct Biquad {
  double b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0, z1 = 0, z2 = 0;
  void coef(int t, double f, double q, double g, double sr) {
    f = clampd(f, 0.05, sr * 0.49);
    double w = 2 * PI * f / sr, c = std::cos(w), s = std::sin(w), al, A, a0, sA;
    switch (t) {
      case LP: al = s / (2 * std::pow(10, q / 20)); b0 = (1 - c) / 2; b1 = 1 - c; b2 = b0; a0 = 1 + al; a1 = -2 * c; a2 = 1 - al; break;
      case HP: al = s / (2 * std::pow(10, q / 20)); b0 = (1 + c) / 2; b1 = -(1 + c); b2 = b0; a0 = 1 + al; a1 = -2 * c; a2 = 1 - al; break;
      case BP: al = s / (2 * q); b0 = al; b1 = 0; b2 = -al; a0 = 1 + al; a1 = -2 * c; a2 = 1 - al; break;
      case PK:
        A = std::pow(10, g / 40); al = s / (2 * q);
        b0 = 1 + al * A; b1 = -2 * c; b2 = 1 - al * A; a0 = 1 + al / A; a1 = -2 * c; a2 = 1 - al / A; break;
      case LS:
        A = std::pow(10, g / 40); sA = std::sqrt(A) * s * std::sqrt(2.0);
        b0 = A * ((A + 1) - (A - 1) * c + sA); b1 = 2 * A * ((A - 1) - (A + 1) * c); b2 = A * ((A + 1) - (A - 1) * c - sA);
        a0 = (A + 1) + (A - 1) * c + sA; a1 = -2 * ((A - 1) + (A + 1) * c); a2 = (A + 1) + (A - 1) * c - sA; break;
      case HS:
        A = std::pow(10, g / 40); sA = std::sqrt(A) * s * std::sqrt(2.0);
        b0 = A * ((A + 1) + (A - 1) * c + sA); b1 = -2 * A * ((A - 1) + (A + 1) * c); b2 = A * ((A + 1) + (A - 1) * c - sA);
        a0 = (A + 1) - (A - 1) * c + sA; a1 = 2 * ((A - 1) - (A + 1) * c); a2 = (A + 1) - (A - 1) * c - sA; break;
      default: al = s / (2 * q); b0 = 1 - al; b1 = -2 * c; b2 = 1 + al; a0 = 1 + al; a1 = -2 * c; a2 = 1 - al; break;
    }
    b0 /= a0; b1 /= a0; b2 /= a0; a1 /= a0; a2 /= a0;
  }
  inline double operator()(double x) { double y = b0 * x + z1; z1 = b1 * x - a1 * y + z2 + DN; z2 = b2 * x - a2 * y; return y; }
};

static const double TH02 = th(0.2), TH025 = th(0.25);
static inline double shp(int t, double v) {
  switch (t) {
    case 0: return th(v + 0.2) - TH02;                                        // overdrive
    case 1: return v / std::pow(1 + std::pow(std::fabs(v), 2.5), 0.4);         // distortion
    case 2: return v > 0 ? 1 - std::exp(-v) : -0.7 * (1 - std::exp(1.6 * v));  // fuzz
    case 3: return th(v + 0.25) - TH025;                                       // amp stage 1
    default: return th(v);                                                     // amp stage 2
  }
}

// 2x oversampled shaper: 4th-order Butterworth up and down at 0.42 x srate.
static double OC[10];
static void os_sec(double q, int n) {
  double w = 2 * PI * 0.42 / 2, c = std::cos(w), s = std::sin(w), al = s / (2 * q), a0 = 1 + al;
  OC[n * 5] = (1 - c) / 2 / a0; OC[n * 5 + 1] = (1 - c) / a0; OC[n * 5 + 2] = (1 - c) / 2 / a0; OC[n * 5 + 3] = -2 * c / a0; OC[n * 5 + 4] = (1 - al) / a0;
}
static struct OsInit { OsInit() { os_sec(0.5412, 0); os_sec(1.3066, 1); } } os_init_;

struct Os {
  double u0 = 0, u1 = 0, u2 = 0, u3 = 0, d0 = 0, d1 = 0, d2 = 0, d3 = 0;
  inline double operator()(double x, int t, double R) {
    const double oc0 = OC[0], oc1 = OC[1], oc2 = OC[2], oc3 = OC[3], oc4 = OC[4], oc5 = OC[5], oc6 = OC[6], oc7 = OC[7], oc8 = OC[8], oc9 = OC[9];
    double s = 2 * x, y;
    y = oc0 * s + u0; u0 = oc1 * s - oc3 * y + u1 + DN; u1 = oc2 * s - oc4 * y; s = y;
    y = oc5 * s + u2; u2 = oc6 * s - oc8 * y + u3; u3 = oc7 * s - oc9 * y;
    s = shp(t, clampd(y, -R, R));
    y = oc0 * s + d0; d0 = oc1 * s - oc3 * y + d1 + DN; d1 = oc2 * s - oc4 * y; s = y;
    y = oc5 * s + d2; d2 = oc6 * s - oc8 * y + d3; d3 = oc7 * s - oc9 * y;
    y = u0; u0 = u1 - oc3 * y + DN; u1 = -oc4 * y; s = y;
    y = oc5 * s + u2; u2 = oc6 * s - oc8 * y + u3; u3 = oc7 * s - oc9 * y;
    s = shp(t, clampd(y, -R, R));
    y = oc0 * s + d0; d0 = oc1 * s - oc3 * y + d1 + DN; d1 = oc2 * s - oc4 * y; s = y;
    y = oc5 * s + d2; d2 = oc6 * s - oc8 * y + d3; d3 = oc7 * s - oc9 * y;
    return y;
  }
};

struct DelayLine {
  std::vector<double> buf; int len = 0, p = 0;
  void init(int n) { len = n; buf.assign(n, 0.0); p = 0; }
  inline double read(double d) const {
    double r = p - clampd(d, 1, len - 2); if (r < 0) r += len;
    int i = (int)r; double f = r - i, a = buf[i]; i += 1; if (i >= len) i = 0;
    return a + (buf[i] - a) * f;
  }
  inline double read0(double d) const {
    double r = p - 1 - clampd(d, 0, len - 2); if (r < 0) r += len;
    int i = (int)r; double f = r - i, a = buf[i]; i += 1; if (i >= len) i = 0;
    return a + (buf[i] - a) * f;
  }
  inline void write(double x) { buf[p] = x; if (++p >= len) p = 0; }
};

static const double RT[3][8] = { { 11.3, 13.7, 17.1, 19.9, 23.3, 27.1, 31.7, 37.3 },
                                 { 37.1, 43.9, 51.7, 59.3, 67.1, 73.9, 83.3, 97.1 },
                                 { 17.3, 21.1, 24.7, 29.3, 33.1, 37.9, 41.3, 47.9 } };
static const double RDT[3][4] = { { 1.3, 2.1, 3.7, 5.3 }, { 3.1, 4.7, 7.3, 11.3 }, { 2.3, 3.9, 6.1, 8.9 } };
static const double RK[3] = { 0.1549, 0.2099, 0.1419 };
// Cat formants (mouth, F1, F2): u, o, a, e, i — copies MEOW_V in js/effects.js
static const double MEOW_V[5][3] = { { 0, 320, 750 }, { 0.12, 480, 950 }, { 0.3, 760, 1250 }, { 0.6, 500, 1900 }, { 1, 300, 2300 } };
static inline double meowF(double c, int k) {
  c = clampd(c, 0, 1);
  int i = c > 0.6 ? 3 : c > 0.3 ? 2 : c > 0.12 ? 1 : 0;
  const double *a = MEOW_V[i], *b = MEOW_V[i + 1];
  return a[k] * std::pow(b[k] / a[k], (c - a[0]) / (b[0] - a[0]));
}

/* ---------- the effect chain ---------- */
struct Dsp {
  double sr = 48000;
  double pv[pid::COUNT];   // plain parameter values
#define V(n) pv[pid::n]

  // smoothing constants and per-pedal on/off crossfades
  double kon, ksm, kdt;
  double s_gate = 0, s_comp = 0, s_wah = 0, s_od = 0, s_dist = 0, s_amp = 0, s_cab = 0, s_mw = 0, s_eq = 0, s_ph = 0, s_ch = 0, s_tr = 0, s_dl = 0, s_rv = 0;
  double ig = 1, og = 1, dts = 0, in_g = 1, out_g = 1;
  double pkIn = 0, pkOut = 0; // peaks for the GUI meters
  // coefficients from upd()
  double k_gate, k_comp, k_cslope, k_cmk, k_wbase, k_wsens, k_wq, k_odpre, k_odout, k_dpre, k_dout, k_ag1, k_ag2, k_atr, k_avol, k_cab, k_mrel, k_msize, k_msens, k_mbend, k_mout, k_eq;
  double k_phq, k_phinc, k_chd, k_chinc, k_chw, k_chdry, k_trd, k_trinc, k_dlt, k_dlfb, k_dlmix, k_rpre, k_rdamp, k_rout, k_rwet, RDG;
  int rl[8], rd[4]; double rg[8];

  Biquad gate_env, gate_sm, comp_env, wah_env, wah_bp;
  Biquad od_hp, od_hump, od_dc, od_tone; Os od_os;
  Biquad dist_hp, dist_dc, dist_tone, dist_fizz; Os dist_os;
  Biquad amp_hp, amp_br, amp_dc, amp_inter, amp_tight, amp_bass, amp_mid, amp_treb, amp_pres; Os amp_o1, amp_o2;
  Biquad cab_hp, cab_res, cab_sc, cab_pres, cab_l1, cab_l2;
  Biquad mw_env, mw_f1, mw_f2, mw_f3; double mw_slow = 0; int mw_cnt = 0;
  Biquad eq_f1, eq_f2, eq_f3, eq_f4, eq_f5;
  Biquad ph_a1, ph_a2, ph_a3, ph_a4; double ph_ph = 0; int ph_cnt = 0;
  Biquad ch_tone; double ch_ph = 0;
  Biquad tr_sm; double tr_ph = 0;
  Biquad dl_ta, dl_tb, dl_ha, dl_hb; double dl_tail = 0;
  Biquad rv_hp; double rv_tail = 0, rvo_l = 0, rvo_r = 0;
  int wah_cnt = 0;
  DelayLine dA, dB, chL, chR, mwDl, rvp;
  std::vector<double> rb[8], dbuf[4]; int RMAX = 0, DMAX = 0, rwp = 0, dwp = 0; double rs[8] = {};

  void activate(double rate) {
    sr = rate;
    kon = 1 - std::exp(-1 / (0.008 * sr));
    ksm = 1 - std::exp(-1 / (0.02 * sr));
    kdt = 1 - std::exp(-1 / (0.06 * sr));
    dA.init((int)std::ceil(sr * 2.05)); dB.init((int)std::ceil(sr * 2.05));
    chL.init((int)std::ceil(sr * 0.05)); chR.init((int)std::ceil(sr * 0.05));
    mwDl.init((int)std::ceil(sr * 0.05));
    rvp.init((int)std::ceil(sr * 0.13));
    RMAX = (int)std::ceil(sr * 0.11) + 4; DMAX = (int)std::ceil(sr * 0.013) + 4;
    for (auto &b : rb) b.assign(RMAX, 0.0);
    for (auto &b : dbuf) b.assign(DMAX, 0.0);
    upd();
    ig = in_g; og = out_g; dts = k_dlt;
  }

  void reset() {
    double keep[pid::COUNT]; std::memcpy(keep, pv, sizeof pv);
    Dsp *fresh = new Dsp(); std::memcpy(fresh->pv, keep, sizeof pv);
    fresh->activate(sr);
    *this = std::move(*fresh); delete fresh;
  }

  void upd() {
    in_g = db2(V(in_db)); out_g = db2(V(out_db));
    // Gate
    gate_env.coef(LP, 4 / (2 * PI * (V(gate_release) / 1000)), 0.5, 0, sr);
    gate_sm.coef(LP, 80, 0.5, 0, sr);
    k_gate = 1 / db2(V(gate_threshold));
    // Comp
    comp_env.coef(LP, 1 / (2 * PI * (V(comp_attack) / 1000) * 2), 0.5, 0, sr);
    k_comp = 1 / db2(-12 - V(comp_sustain) * 4);
    k_cslope = 1 / (2 + V(comp_sustain) * 1.2) - 1;
    k_cmk = db2(V(comp_level) + V(comp_sustain) * 1.2 + std::max(0.0, V(comp_sustain) - 5) * 1.2);
    // Wah
    wah_env.coef(LP, 9, 0.5, 0, sr);
    k_wbase = 350 * std::pow(2300.0 / 350, V(wah_pos) / 10);
    k_wsens = V(wah_mode) < 0.5 ? (V(wah_sens) / 10) * 16000 : 0;
    k_wq = 2 + V(wah_reso) * 0.9;
    // Overdrive
    od_hp.coef(HP, 160, 0.6, 0, sr); od_hump.coef(PK, 720, 0.8, 6, sr); od_dc.coef(HP, 25, 0.7, 0, sr);
    od_tone.coef(LP, 700 * std::pow(10, V(od_tone) / 10), 0.55, 0, sr);
    k_odpre = 2 * std::pow(60, V(od_drive) / 10); k_odout = db2((V(od_level) - 6) * 4 - 19);
    // Distortion / Fuzz
    dist_hp.coef(HP, V(dist_mode) > 0.5 ? 40 : 100, 0.7, 0, sr); dist_dc.coef(HP, 25, 0.7, 0, sr);
    dist_tone.coef(LP, 500 * std::pow(14, V(dist_tone) / 10), 0.6, 0, sr); dist_fizz.coef(LP, 7500, 0.7, 0, sr);
    k_dpre = V(dist_mode) > 0.5 ? 8 * std::pow(60, V(dist_gain) / 10) : 4 * std::pow(80, V(dist_gain) / 10);
    k_dout = db2((V(dist_level) - 5) * 3 - 23);
    // Amp
    int c = (int)std::floor(V(amp_channel) + 0.5);
    k_ag1 = c == 0 ? std::pow(7, V(amp_gain) / 10) : c == 1 ? 2 * std::pow(15, V(amp_gain) / 10) : 6 * std::pow(30, V(amp_gain) / 10);
    k_ag2 = c == 0 ? 0.6 : c == 1 ? 2 : 5;
    k_atr = c == 0 ? 0.63 : c == 1 ? 0.122 : 0.068;
    amp_hp.coef(HP, 70, 0.7, 0, sr); amp_br.coef(HS, 2500, 0, c == 0 ? 4 : c == 1 ? 2 : 0, sr);
    amp_dc.coef(HP, 30, 0.7, 0, sr); amp_inter.coef(LP, 7000, 0.6, 0, sr); amp_tight.coef(HP, c == 0 ? 60 : c == 1 ? 90 : 140, 0.6, 0, sr);
    amp_bass.coef(LS, 110, 0, (V(amp_bass) - 5) * 2.6, sr); amp_mid.coef(PK, 650, 0.7, (V(amp_mid) - 5) * 2.6, sr);
    amp_treb.coef(HS, 2600, 0, (V(amp_treble) - 5) * 2.6, sr); amp_pres.coef(HS, 4500, 0, (V(amp_presence) - 5) * 2, sr);
    k_avol = db2((V(amp_master) - 6) * 3);
    // Cab
    int t = (int)std::floor(V(cab_type) + 0.5);
    double cutoff = (t == 0 ? 6200 : t == 1 ? 5600 : 4800) * (0.65 + V(cab_mic) * 0.07);
    cab_hp.coef(HP, t == 0 ? 95 : t == 1 ? 80 : 68, 0.8, 0, sr);
    cab_res.coef(PK, t == 0 ? 135 : t == 1 ? 115 : 100, 1.4, V(cab_body) * 0.9, sr);
    cab_sc.coef(PK, 450, 1, t == 0 ? -2 : t == 1 ? -3 : -4.5, sr);
    cab_pres.coef(PK, 2000 + V(cab_mic) * 120, 1.3, 0.5 + V(cab_mic) * 0.6, sr);
    cab_l1.coef(LP, cutoff, 0.75, 0, sr); cab_l2.coef(LP, cutoff, 0.55, 0, sr);
    k_cab = db2(V(cab_level) - 2);
    // Mèo (cat voice)
    mw_env.coef(LP, 10, 0.5, 0, sr);
    k_mrel = 1 - std::exp(-1 / ((V(meow_time) / 1000 / 2.2) * sr));
    t = (int)std::floor(V(meow_voice) + 0.5);
    k_msize = t == 0 ? 1.35 : t == 1 ? 1.1 : 0.82;
    mw_f3.coef(BP, 2900 * k_msize, 5, 0, sr);
    k_msens = 4 * std::pow(30, V(meow_sens) / 10);
    k_mbend = (V(meow_bend) / 10) * 0.012 * sr;
    k_mout = 5.5 * db2(V(meow_level));
    // EQ
    eq_f1.coef(LS, 100, 1, V(eq_b100), sr); eq_f2.coef(PK, 400, 1, V(eq_b400), sr); eq_f3.coef(PK, 1000, 1, V(eq_b1k), sr);
    eq_f4.coef(PK, 2500, 1, V(eq_b2k5), sr); eq_f5.coef(HS, 6000, 1, V(eq_b6k), sr); k_eq = db2(V(eq_level));
    // Phaser
    k_phq = 0.5 + V(phaser_fb) * 0.25; k_phinc = 2 * PI * V(phaser_rate) / sr;
    // Chorus
    ch_tone.coef(LP, 6500, 0.6, 0, sr);
    k_chd = (V(chorus_depth) / 10) * 0.004; k_chinc = 2 * PI * V(chorus_rate) / sr; k_chw = V(chorus_mix) / 100; k_chdry = 1 - k_chw * 0.5;
    // Tremolo
    tr_sm.coef(LP, 40, 0.5, 0, sr); k_trd = V(trem_depth) / 10; k_trinc = 2 * PI * V(trem_rate) / sr;
    // Delay
    k_dlt = V(delay_time) / 1000 * sr; k_dlfb = V(delay_feedback) / 100; k_dlmix = V(delay_mix) / 100;
    double f = 1200 * std::pow(10, V(delay_tone) / 10);
    dl_ta.coef(LP, f, 0.5, 0, sr); dl_tb.coef(LP, f, 0.5, 0, sr); dl_ha.coef(HP, 90, 0.5, 0, sr); dl_hb.coef(HP, 90, 0.5, 0, sr);
    // Reverb (feedback delay network)
    t = (int)std::floor(V(reverb_type) + 0.5);
    rv_hp.coef(HP, 140, 0.6, 0, sr);
    k_rpre = std::max(1.0, V(reverb_pre) / 1000 * sr);
    for (int i = 0; i < 8; i++) rl[i] = (int)std::floor(RT[t][i] * sr / 1000);
    for (int i = 0; i < 4; i++) rd[i] = std::max(1, (int)std::floor(RDT[t][i] * sr / 1000));
    f = -3 / (sr * V(reverb_decay));
    for (int i = 0; i < 8; i++) rg[i] = std::pow(10, rl[i] * f);
    RDG = t == 0 ? 0.6 : t == 1 ? 0.65 : 0.72;
    double f0 = 1500 + V(reverb_tone) * 1100 + (t == 2 ? 2500 : 0);
    k_rdamp = 1 - std::exp(-2 * PI * std::min(f0 * (t == 2 ? 4 : 1.9), sr * 0.45) / sr);
    k_rout = 1 - std::exp(-2 * PI * std::min(f0, sr * 0.45) / sr);
    k_rwet = V(reverb_mix) / 100 * 2.2 * RK[t] * std::pow(V(reverb_decay) / 2.2, 0.2);
  }

  inline double phaser(double x) {
    s_ph += (V(phaser_on) - s_ph) * kon;
    if (s_ph > 0.0001) {
      if (ph_cnt <= 0) {
        double v = clampd(std::sin(ph_ph) * V(phaser_depth) / 10, -1, 1), f = 700 * std::pow(2, 2.4 * v);
        ph_a1.coef(AP, f, k_phq, 0, sr); ph_a2.b0 = ph_a1.b0; ph_a2.b1 = ph_a1.b1; ph_a2.b2 = ph_a1.b2; ph_a2.a1 = ph_a1.a1; ph_a2.a2 = ph_a1.a2;
        ph_a3.b0 = ph_a1.b0; ph_a3.b1 = ph_a1.b1; ph_a3.b2 = ph_a1.b2; ph_a3.a1 = ph_a1.a1; ph_a3.a2 = ph_a1.a2;
        ph_a4.b0 = ph_a1.b0; ph_a4.b1 = ph_a1.b1; ph_a4.b2 = ph_a1.b2; ph_a4.a1 = ph_a1.a1; ph_a4.a2 = ph_a1.a2;
        ph_cnt = 16;
      }
      ph_cnt -= 1;
      ph_ph += k_phinc; if (ph_ph >= 2 * PI) ph_ph -= 2 * PI;
      double w = ph_a2(ph_a1(x));
      if (V(phaser_stages) > 0.5) w = ph_a4(ph_a3(w));
      x = x * (1 - s_ph) + s_ph * (0.62 * x + 0.62 * w);
    }
    return x;
  }

  inline void sample(double inL, double inR, float &outL, float &outR) {
    double x = V(in_ch) == 1 ? inL : V(in_ch) == 2 ? inR : 0.5 * (inL + inR), y, e, t, g;
    ig += (in_g - ig) * ksm;
    x *= ig;
    const double xin = x;
    pkIn = std::max(pkIn, std::fabs(x));
    const bool hq = V(quality) > 0.5;

    // Gate
    s_gate += (V(gate_on) - s_gate) * kon;
    if (s_gate > 0.0001) {
      e = gate_env(std::fabs(x));
      t = (clampd(e * k_gate, -4, 4) - 0.5) / 0.5;
      t = t <= 0 ? 0 : t >= 1 ? 1 : t * t * (3 - 2 * t);
      t = gate_sm(t);
      x = x * (1 - s_gate) + s_gate * x * t;
    }
    // Comp
    s_comp += (V(comp_on) - s_comp) * kon;
    if (s_comp > 0.0001) {
      e = clampd(comp_env(std::fabs(x)) * k_comp, -64, 64);
      double d = 20 * std::log10(std::max(std::fabs(e), 0.000001));
      g = d <= -3 ? 1 : d >= 3 ? db2(k_cslope * d) : db2(k_cslope * (d + 3) * (d + 3) / 12);
      x = x * (1 - s_comp) + s_comp * x * g * k_cmk;
    }
    if (V(ph_pos) > 0.5) x = phaser(x);
    // Wah
    s_wah += (V(wah_on) - s_wah) * kon;
    if (s_wah > 0.0001) {
      e = wah_env(std::fabs(x));
      if (wah_cnt <= 0) { wah_bp.coef(BP, k_wbase + e * k_wsens, k_wq, 0, sr); wah_cnt = 8; }
      wah_cnt -= 1;
      x = x * (1 - s_wah) + s_wah * wah_bp(x) * 4;
    }
    // Overdrive
    s_od += (V(od_on) - s_od) * kon;
    if (s_od > 0.0001) {
      y = od_hump(od_hp(x)) * k_odpre;
      y = od_dc(hq ? od_os(y, 0, 60) : shp(0, clampd(y, -60, 60))) + 0.6 * x;
      y = od_tone(y) * k_odout;
      x = x * (1 - s_od) + s_od * y;
    }
    // Distortion / Fuzz
    s_dist += (V(dist_on) - s_dist) * kon;
    if (s_dist > 0.0001) {
      y = dist_hp(x) * k_dpre; int ty = V(dist_mode) > 0.5 ? 2 : 1;
      y = hq ? dist_os(y, ty, 120) : shp(ty, clampd(y, -120, 120));
      y = dist_fizz(dist_tone(dist_dc(y))) * k_dout;
      x = x * (1 - s_dist) + s_dist * y;
    }
    // Amp
    s_amp += (V(amp_on) - s_amp) * kon;
    if (s_amp > 0.0001) {
      y = amp_br(amp_hp(x)) * k_ag1;
      y = hq ? amp_o1(y, 3, 200) : shp(3, clampd(y, -200, 200));
      y = amp_tight(amp_inter(amp_dc(y))) * k_ag2;
      y = hq ? amp_o2(y, 4, 20) : th(clampd(y, -20, 20));
      y = amp_treb(amp_mid(amp_bass(y)));
      y = th(y * 0.9);
      y = amp_pres(y) * k_atr * k_avol;
      x = x * (1 - s_amp) + s_amp * y;
    }
    // Cab
    s_cab += (V(cab_on) - s_cab) * kon;
    if (s_cab > 0.0001) {
      y = cab_sc(cab_res(cab_hp(x)));
      y = cab_l2(cab_l1(cab_pres(y))) * k_cab;
      x = x * (1 - s_cab) + s_cab * y;
    }
    // Mèo (cat voice, hears the guitar at the chain input)
    s_mw += (V(meow_on) - s_mw) * kon;
    if (s_mw > 0.0001) {
      e = mw_env(std::fabs(xin));
      mw_slow += (e - mw_slow) * k_mrel + DN;
      double c = clampd((e - mw_slow) * k_msens, 0, 1);
      if (mw_cnt <= 0) {
        mw_f1.coef(BP, meowF(c, 1) * k_msize, 5, 0, sr);
        mw_f2.coef(BP, meowF(c, 2) * k_msize, 7, 0, sr);
        mw_cnt = 8;
      }
      mw_cnt -= 1;
      mwDl.write(x);
      double xd = mwDl.read0(c * k_mbend);
      double o = std::min(1.0, c / 0.3);
      g = 0.3 + 0.7 * o * o * (3 - 2 * o);
      y = (mw_f1(xd) + 0.7 * mw_f2(xd) + 0.25 * mw_f3(xd)) * g * k_mout;
      x = x * (1 - s_mw) + s_mw * y;
    }
    // EQ
    s_eq += (V(eq_on) - s_eq) * kon;
    if (s_eq > 0.0001) {
      y = eq_f5(eq_f4(eq_f3(eq_f2(eq_f1(x))))) * k_eq;
      x = x * (1 - s_eq) + s_eq * y;
    }
    if (V(ph_pos) <= 0.5) x = phaser(x);

    double L = x, R = x, m, v;
    // Chorus
    s_ch += (V(chorus_on) - s_ch) * kon;
    if (s_ch > 0.0001) {
      m = ch_tone(x);
      v = std::sin(ch_ph); ch_ph += k_chinc; if (ch_ph >= 2 * PI) ch_ph -= 2 * PI;
      double wl = chL.read((0.011 + v * k_chd) * sr); chL.write(m);
      double wr = chR.read((0.014 - v * k_chd) * sr); chR.write(m);
      L = x * (1 - s_ch) + s_ch * (x * k_chdry + wl * k_chw);
      R = x * (1 - s_ch) + s_ch * (x * k_chdry + wr * k_chw);
    }
    // Tremolo
    s_tr += (V(trem_on) - s_tr) * kon;
    if (s_tr > 0.0001) {
      v = std::sin(tr_ph); if (V(trem_wave) > 0.5) v = v >= 0 ? 1 : -1;
      tr_ph += k_trinc; if (tr_ph >= 2 * PI) tr_ph -= 2 * PI;
      g = tr_sm(v) * k_trd / 2 + 1 - k_trd / 2;
      g = 1 - s_tr + s_tr * g;
      L *= g; R *= g;
    }
    // Delay (tails ring out when switched off)
    s_dl += (V(delay_on) - s_dl) * kon;
    dts += (k_dlt - dts) * kdt;
    if (V(delay_on) > 0.5 || s_dl > 0.0001 || dl_tail > 0.00001) {
      m = 0.5 * (L + R) * s_dl;
      double oa = dA.read(dts), ob = dB.read(dts);
      if (V(delay_mode) < 0.5) {
        dA.write(m + dl_ha(dl_ta(oa)) * k_dlfb + DN); dB.write(0);
        L += oa * k_dlmix; R += oa * k_dlmix;
      } else {
        double fa = dl_ha(dl_ta(oa)) * k_dlfb;
        dA.write(m + dl_hb(dl_tb(ob)) * k_dlfb + DN); dB.write(fa + DN);
        L += oa * k_dlmix; R += ob * k_dlmix;
      }
      dl_tail = std::max(std::fabs(oa) + std::fabs(ob) + std::fabs(m), dl_tail * 0.9999);
    }
    // Reverb (tails ring out when switched off)
    s_rv += (V(reverb_on) - s_rv) * kon;
    if (V(reverb_on) > 0.5 || s_rv > 0.0001 || rv_tail > 0.00001) {
      m = rvp.read(k_rpre); rvp.write(rv_hp(0.5 * (L + R) * s_rv) + DN);
      for (int k = 0; k < 4; k++) {
        int ri = dwp - rd[k]; if (ri < 0) ri += DMAX;
        double z = dbuf[k][ri], w = m + RDG * z; m = z - RDG * w; dbuf[k][dwp] = w;
      }
      if (++dwp >= DMAX) dwp = 0;
      for (int k = 0; k < 8; k++) {
        int ri = rwp - rl[k]; if (ri < 0) ri += RMAX;
        rs[k] += k_rdamp * (rb[k][ri] - rs[k]) + (k == 0 ? DN : k == 1 ? -DN : 0);
      }
      double ha0 = rs[0] * rg[0] + rs[1] * rg[1], ha1 = rs[0] * rg[0] - rs[1] * rg[1], ha2 = rs[2] * rg[2] + rs[3] * rg[3], ha3 = rs[2] * rg[2] - rs[3] * rg[3];
      double ha4 = rs[4] * rg[4] + rs[5] * rg[5], ha5 = rs[4] * rg[4] - rs[5] * rg[5], ha6 = rs[6] * rg[6] + rs[7] * rg[7], ha7 = rs[6] * rg[6] - rs[7] * rg[7];
      double hb0 = ha0 + ha2, hb2 = ha0 - ha2, hb1 = ha1 + ha3, hb3 = ha1 - ha3;
      double hb4 = ha4 + ha6, hb6 = ha4 - ha6, hb5 = ha5 + ha7, hb7 = ha5 - ha7;
      const double h = 0.35355339;
      rb[0][rwp] = (hb0 + hb4) * h + m; rb[4][rwp] = (hb0 - hb4) * h - m;
      rb[1][rwp] = (hb1 + hb5) * h - m; rb[5][rwp] = (hb1 - hb5) * h + m;
      rb[2][rwp] = (hb2 + hb6) * h + m; rb[6][rwp] = (hb2 - hb6) * h - m;
      rb[3][rwp] = (hb3 + hb7) * h - m; rb[7][rwp] = (hb3 - hb7) * h + m;
      if (++rwp >= RMAX) rwp = 0;
      rvo_l += DN + k_rout * (rs[0] - rs[2] + rs[4] - rs[6] - rvo_l);
      rvo_r += DN + k_rout * (rs[1] - rs[3] + rs[5] - rs[7] - rvo_r);
      L += rvo_l * k_rwet; R += rvo_r * k_rwet;
      rv_tail = std::max(std::fabs(rvo_l) + std::fabs(rvo_r) + std::fabs(m), rv_tail * 0.9999);
    }
    // Master and safety clipper
    og += (out_g - og) * ksm;
    outL = (float)sclip(L * og);
    outR = (float)sclip(R * og);
    pkOut = std::max(pkOut, std::max(std::fabs((double)outL), std::fabs((double)outR)));
  }
#undef V
};

/* ---------- the CLAP plugin ---------- */
static const char *const FEATURES[] = { CLAP_PLUGIN_FEATURE_AUDIO_EFFECT, CLAP_PLUGIN_FEATURE_MULTI_EFFECTS,
                                        CLAP_PLUGIN_FEATURE_DISTORTION, CLAP_PLUGIN_FEATURE_STEREO, nullptr };
static const clap_plugin_descriptor_t DESC = {
  CLAP_VERSION_INIT, "com.o0987.pedalboard", "Pedalboard", "O0987", "", "", "", PB_VERSION,
  "Giả lập pedal guitar điện: gate, comp, wah, overdrive, distortion/fuzz, amp, cab, mèo, EQ, phaser, chorus, tremolo, delay, reverb.",
  FEATURES };

struct Plugin {
  clap_plugin_t plugin;
  const clap_host_t *host;
  Dsp *dsp = nullptr;                       // audio thread (or main thread while inactive)
  double cv[pid::COUNT];                    // CLAP values, audio side
  std::atomic<double> pub[pid::COUNT];      // CLAP values for the main thread (get_value, state)
  std::atomic<bool> stateDirty{ false };    // state was loaded: audio side reloads pub
  int curPreset = 1;
  const clap_host_params_t *hostParams = nullptr;
  struct Gui *gui = nullptr;
  std::atomic<float> meterIn{ 0 }, meterOut{ 0 };    // peaks since the GUI last looked

  // GUI -> audio thread: knob moves, with gesture begin/end so the host can record automation.
  enum { UI_BEGIN, UI_VALUE, UI_END };
  struct UiMsg { int type; uint32_t id; double v; };
  static const uint32_t UQ = 1024;
  UiMsg uq[UQ];
  std::atomic<uint32_t> uqHead{ 0 }, uqTail{ 0 };

  void uiPush(int type, uint32_t id, double v) {  // main thread
    if (id >= pid::COUNT) return;
    uint32_t h = uqHead.load(std::memory_order_relaxed), n = (h + 1) % UQ;
    if (n == uqTail.load(std::memory_order_acquire)) return; // full: drop
    uq[h] = { type, id, v };
    uqHead.store(n, std::memory_order_release);
    if (type == UI_VALUE) pub[id].store(v);
    if (hostParams && hostParams->request_flush) hostParams->request_flush(host);
  }
  bool drainUi(const clap_output_events_t *out) { // audio thread, or main thread in flush()
    bool any = false;
    uint32_t t = uqTail.load(std::memory_order_relaxed);
    while (t != uqHead.load(std::memory_order_acquire)) {
      const UiMsg m = uq[t];
      if (m.type == UI_VALUE) { setParam(m.id, m.v, out, 0); pushOut(out, m.id, m.v, 0); any = true; }
      else if (out) {
        clap_event_param_gesture_t ev = {};
        ev.header.size = sizeof ev; ev.header.time = 0; ev.header.space_id = CLAP_CORE_EVENT_SPACE_ID;
        ev.header.type = m.type == UI_BEGIN ? CLAP_EVENT_PARAM_GESTURE_BEGIN : CLAP_EVENT_PARAM_GESTURE_END;
        ev.param_id = m.id;
        out->try_push(out, &ev.header);
      }
      t = (t + 1) % UQ;
      uqTail.store(t, std::memory_order_release);
    }
    return any;
  }

  Plugin(const clap_host_t *h) : host(h) {
    for (uint32_t i = 0; i < pid::COUNT; i++) { cv[i] = toClap(i, PDEF[i].def); pub[i].store(cv[i]); }
    curPreset = (int)PDEF[pid::preset].def;
  }

  void setDspValues() { if (dsp) for (uint32_t i = 0; i < pid::COUNT; i++) dsp->pv[i] = toPlain(i, cv[i]); }

  void pushOut(const clap_output_events_t *out, uint32_t id, double v, uint32_t time) {
    if (!out) return;
    clap_event_param_value_t ev = {};
    ev.header.size = sizeof ev; ev.header.time = time; ev.header.space_id = CLAP_CORE_EVENT_SPACE_ID;
    ev.header.type = CLAP_EVENT_PARAM_VALUE; ev.header.flags = 0;
    ev.param_id = id; ev.cookie = nullptr; ev.note_id = -1; ev.port_index = -1; ev.channel = -1; ev.key = -1; ev.value = v;
    out->try_push(out, &ev.header);
  }

  bool matchesPreset(int p) const {
    for (int k = 0; k < NV; k++) {
      uint32_t i = FIRST_VAL + k; const ParamDef &d = PDEF[i];
      if (std::fabs(toPlain(i, cv[i]) - PRESET_TABLE[p - 1][k]) > 1e-6 * (d.max - d.min + 1)) return false;
    }
    return true;
  }

  // Same rules as the JSFX: choosing a preset loads its values; moving a knob away shows "custom".
  void setParam(uint32_t id, double v, const clap_output_events_t *out, uint32_t time) {
    if (id >= pid::COUNT) return;
    cv[id] = v; pub[id].store(v);
    if (id == pid::preset) {
      int p = (int)toPlain(id, v);
      if (p >= 1 && p != curPreset) {
        for (int k = 0; k < NV; k++) {
          uint32_t i = FIRST_VAL + k; double nv = toClap(i, PRESET_TABLE[p - 1][k]);
          if (nv != cv[i]) { cv[i] = nv; pub[i].store(nv); pushOut(out, i, nv, time); }
        }
      }
      curPreset = p;
    } else if (id >= (uint32_t)FIRST_VAL && curPreset >= 1 && !matchesPreset(curPreset)) {
      curPreset = 0; cv[pid::preset] = 0; pub[pid::preset].store(0); pushOut(out, pid::preset, 0, time);
    }
  }

  void handleEvent(const clap_event_header_t *h, const clap_output_events_t *out) {
    if (h->space_id != CLAP_CORE_EVENT_SPACE_ID || h->type != CLAP_EVENT_PARAM_VALUE) return;
    auto *ev = (const clap_event_param_value_t *)h;
    setParam(ev->param_id, ev->value, out, h->time);
  }

  void checkState() {
    if (stateDirty.exchange(false)) {
      for (uint32_t i = 0; i < pid::COUNT; i++) cv[i] = pub[i].load();
      curPreset = (int)toPlain(pid::preset, cv[pid::preset]);
      setDspValues(); if (dsp) dsp->upd();
    }
  }

  clap_process_status process(const clap_process_t *pr) {
#ifdef PB_SSE
    unsigned int csr = _mm_getcsr(); _mm_setcsr(csr | 0x8040); // flush-to-zero + denormals-are-zero
#endif
    checkState();
    if (drainUi(pr->out_events)) { setDspValues(); dsp->upd(); }
    const uint32_t n = pr->frames_count;
    const uint32_t nev = pr->in_events ? pr->in_events->size(pr->in_events) : 0;
    uint32_t ei = 0;
    float *iL = nullptr, *iR = nullptr, *oL = nullptr, *oR = nullptr;
    if (pr->audio_inputs_count > 0 && pr->audio_inputs[0].data32) {
      const clap_audio_buffer_t &b = pr->audio_inputs[0];
      iL = b.data32[0]; iR = b.channel_count > 1 ? b.data32[1] : b.data32[0];
    }
    if (pr->audio_outputs_count > 0 && pr->audio_outputs[0].data32) {
      const clap_audio_buffer_t &b = pr->audio_outputs[0];
      oL = b.data32[0]; oR = b.channel_count > 1 ? b.data32[1] : nullptr;
    }
    float dummy;
    for (uint32_t s = 0; s < n; s++) {
      bool changed = false;
      while (ei < nev) {
        const clap_event_header_t *h = pr->in_events->get(pr->in_events, ei);
        if (h->time > s) break;
        handleEvent(h, pr->out_events); ei++; changed = true;
      }
      if (changed) { setDspValues(); dsp->upd(); }
      double l = iL ? iL[s] : 0, r = iR ? iR[s] : 0;
      float a, b;
      dsp->sample(l, r, a, b);
      if (oL) oL[s] = a;
      if (oR) oR[s] = b; else dummy = b;
    }
    while (ei < nev) { handleEvent(pr->in_events->get(pr->in_events, ei++), pr->out_events); setDspValues(); dsp->upd(); }
    if ((float)dsp->pkIn > meterIn.load(std::memory_order_relaxed)) meterIn.store((float)dsp->pkIn, std::memory_order_relaxed);
    if ((float)dsp->pkOut > meterOut.load(std::memory_order_relaxed)) meterOut.store((float)dsp->pkOut, std::memory_order_relaxed);
    dsp->pkIn = dsp->pkOut = 0;
#ifdef PB_SSE
    _mm_setcsr(csr);
#endif
    (void)dummy;
    return CLAP_PROCESS_CONTINUE;
  }

  /* state: "PBD1", count, then the CLAP values by parameter key (so a reordered list still loads) */
  bool save(const clap_ostream_t *st) {
    std::string s = "PBD1\n";
    char line[256];
    for (uint32_t i = 0; i < pid::COUNT; i++) { std::snprintf(line, sizeof line, "%s=%.17g\n", PDEF[i].key, pub[i].load()); s += line; }
    const char *p = s.data(); int64_t left = (int64_t)s.size();
    while (left > 0) { int64_t w = st->write(st, p, (uint64_t)left); if (w <= 0) return false; p += w; left -= w; }
    return true;
  }
  bool load(const clap_istream_t *st) {
    std::string s; char buf[4096];
    for (;;) { int64_t r = st->read(st, buf, sizeof buf); if (r < 0) return false; if (r == 0) break; s.append(buf, (size_t)r); }
    if (s.compare(0, 5, "PBD1\n") != 0) return false;
    size_t pos = 5;
    while (pos < s.size()) {
      size_t e = s.find('\n', pos); if (e == std::string::npos) e = s.size();
      std::string ln = s.substr(pos, e - pos); pos = e + 1;
      size_t eq = ln.find('='); if (eq == std::string::npos) continue;
      std::string k = ln.substr(0, eq); double v = std::atof(ln.c_str() + eq + 1);
      for (uint32_t i = 0; i < pid::COUNT; i++) if (k == PDEF[i].key) { pub[i].store(v); break; }
    }
    stateDirty.store(true);
    if (!dsp) { for (uint32_t i = 0; i < pid::COUNT; i++) cv[i] = pub[i].load(); curPreset = (int)toPlain(pid::preset, cv[pid::preset]); stateDirty.store(false); }
    auto *hp = hostParams;
    if (hp && hp->rescan) hp->rescan(host, CLAP_PARAM_RESCAN_VALUES);
    if (dsp && hp && hp->request_flush) hp->request_flush(host);
    return true;
  }
};

static Plugin *self(const clap_plugin_t *p) { return (Plugin *)p->plugin_data; }

/* params extension */
static uint32_t params_count(const clap_plugin_t *) { return pid::COUNT; }
static bool params_info(const clap_plugin_t *, uint32_t index, clap_param_info_t *info) {
  if (index >= pid::COUNT) return false;
  const ParamDef &d = PDEF[index];
  std::memset(info, 0, sizeof *info);
  info->id = index;
  info->flags = CLAP_PARAM_IS_AUTOMATABLE | (d.kind == K_ENUM ? (CLAP_PARAM_IS_STEPPED | CLAP_PARAM_IS_ENUM) : 0);
  info->cookie = nullptr;
  std::snprintf(info->name, sizeof info->name, "%s", d.name);
  std::snprintf(info->module, sizeof info->module, "%s", d.module);
  info->min_value = d.kind == K_LOG ? 0 : d.min;
  info->max_value = d.kind == K_LOG ? 1 : d.max;
  info->default_value = toClap(index, d.def);
  return true;
}
static bool params_value(const clap_plugin_t *p, clap_id id, double *v) {
  if (id >= pid::COUNT) return false;
  *v = self(p)->pub[id].load(); return true;
}
static bool params_to_text(const clap_plugin_t *, clap_id id, double v, char *out, uint32_t size) {
  if (id >= pid::COUNT) return false;
  const ParamDef &d = PDEF[id]; double x = toPlain(id, v);
  if (d.kind == K_ENUM) std::snprintf(out, size, "%s", d.labels[(int)x - (int)d.min]);
  else std::snprintf(out, size, d.unit[0] ? "%.*f %s" : "%.*f", d.dec, x, d.unit);
  return true;
}
static bool params_from_text(const clap_plugin_t *, clap_id id, const char *text, double *v) {
  if (id >= pid::COUNT) return false;
  const ParamDef &d = PDEF[id];
  if (d.kind == K_ENUM)
    for (int k = 0; k <= (int)(d.max - d.min); k++) if (std::strcmp(text, d.labels[k]) == 0) { *v = d.min + k; return true; }
  char *end; double x = std::strtod(text, &end);
  if (end == text) return false;
  *v = toClap(id, x); return true;
}
static void params_flush(const clap_plugin_t *p, const clap_input_events_t *in, const clap_output_events_t *out) {
  Plugin *pl = self(p);
  pl->checkState();
  bool any = pl->drainUi(out);
  uint32_t n = in ? in->size(in) : 0;
  for (uint32_t i = 0; i < n; i++) pl->handleEvent(in->get(in, i), out);
  if ((n || any) && pl->dsp) { pl->setDspValues(); pl->dsp->upd(); }
}
static const clap_plugin_params_t PARAMS = { params_count, params_info, params_value, params_to_text, params_from_text, params_flush };

/* audio ports: one stereo in, one stereo out */
static uint32_t ports_count(const clap_plugin_t *, bool) { return 1; }
static bool ports_get(const clap_plugin_t *, uint32_t index, bool is_input, clap_audio_port_info_t *info) {
  if (index != 0) return false;
  std::memset(info, 0, sizeof *info);
  info->id = 0;
  std::snprintf(info->name, sizeof info->name, "%s", is_input ? "Guitar in" : "Out");
  info->flags = CLAP_AUDIO_PORT_IS_MAIN;
  info->channel_count = 2;
  info->port_type = CLAP_PORT_STEREO;
  info->in_place_pair = 0;
  return true;
}
static const clap_plugin_audio_ports_t PORTS = { ports_count, ports_get };

/* state */
static bool state_save(const clap_plugin_t *p, const clap_ostream_t *s) { return self(p)->save(s); }
static bool state_load(const clap_plugin_t *p, const clap_istream_t *s) { return self(p)->load(s); }
static const clap_plugin_state_t STATE = { state_save, state_load };

/* tail: reverb and delay ring out (the longest delay with full feedback is effectively endless) */
static uint32_t tail_get(const clap_plugin_t *) { return UINT32_MAX; }
static const clap_plugin_tail_t TAIL = { tail_get };

/* GUI (Direct2D, Windows) */
#ifdef _WIN32
#include "gui.h"
#endif

/* plugin */
static bool p_init(const clap_plugin_t *p) {
  Plugin *pl = self(p);
  pl->hostParams = (const clap_host_params_t *)pl->host->get_extension(pl->host, CLAP_EXT_PARAMS);
  return true;
}
static void p_destroy(const clap_plugin_t *p) {
  Plugin *pl = self(p);
#ifdef _WIN32
  gui_free(pl);
#endif
  delete pl->dsp; delete pl;
}
static bool p_activate(const clap_plugin_t *p, double sr, uint32_t, uint32_t) {
  Plugin *pl = self(p);
  pl->checkState();
  delete pl->dsp; pl->dsp = new Dsp();
  pl->setDspValues();
  pl->dsp->activate(sr);
  return true;
}
static void p_deactivate(const clap_plugin_t *p) { Plugin *pl = self(p); delete pl->dsp; pl->dsp = nullptr; }
static bool p_start(const clap_plugin_t *) { return true; }
static void p_stop(const clap_plugin_t *) {}
static void p_reset(const clap_plugin_t *p) { Plugin *pl = self(p); if (pl->dsp) pl->dsp->reset(); }
static clap_process_status p_process(const clap_plugin_t *p, const clap_process_t *pr) { return self(p)->process(pr); }
static const void *p_ext(const clap_plugin_t *, const char *id) {
  if (!std::strcmp(id, CLAP_EXT_PARAMS)) return &PARAMS;
  if (!std::strcmp(id, CLAP_EXT_AUDIO_PORTS)) return &PORTS;
  if (!std::strcmp(id, CLAP_EXT_STATE)) return &STATE;
  if (!std::strcmp(id, CLAP_EXT_TAIL)) return &TAIL;
#ifdef _WIN32
  if (!std::strcmp(id, CLAP_EXT_GUI)) return &GUI_EXT;
#endif
  return nullptr;
}
static void p_main(const clap_plugin_t *) {}

/* factory and entry */
static uint32_t f_count(const clap_plugin_factory_t *) { return 1; }
static const clap_plugin_descriptor_t *f_desc(const clap_plugin_factory_t *, uint32_t i) { return i == 0 ? &DESC : nullptr; }
static const clap_plugin_t *f_create(const clap_plugin_factory_t *, const clap_host_t *host, const char *id) {
  if (!clap_version_is_compatible(host->clap_version) || std::strcmp(id, DESC.id)) return nullptr;
  Plugin *pl = new Plugin(host);
  pl->plugin = { &DESC, pl, p_init, p_destroy, p_activate, p_deactivate, p_start, p_stop, p_reset, p_process, p_ext, p_main };
  return &pl->plugin;
}
static const clap_plugin_factory_t FACTORY = { f_count, f_desc, f_create };
static bool e_init(const char *) { return true; }
static void e_deinit() {}
static const void *e_factory(const char *id) { return !std::strcmp(id, CLAP_PLUGIN_FACTORY_ID) ? &FACTORY : nullptr; }

extern "C" CLAP_EXPORT const clap_plugin_entry_t clap_entry = { CLAP_VERSION_INIT, e_init, e_deinit, e_factory };
