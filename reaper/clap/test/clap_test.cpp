// Minimal CLAP host for testing Pedalboard.clap without a DAW.
//   clap_test <plugin.clap> <in.wav> <out.wav> [block=128] [seconds_per_preset=4] [quality=1]
// Plays in.wav (looped) through the plugin in fixed blocks, steps the Preset parameter
// 1..NP every N seconds, writes a 32-bit float WAV, and reports speed vs. real time.
#include <clap/clap.h>
#define NOMINMAX
#include <windows.h>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

static std::vector<float> readWav(const char *path, int &sr, int &ch) {
  FILE *f = std::fopen(path, "rb"); if (!f) { std::printf("cannot open %s\n", path); std::exit(1); }
  std::vector<unsigned char> d; unsigned char b[65536]; size_t n;
  while ((n = std::fread(b, 1, sizeof b, f)) > 0) d.insert(d.end(), b, b + n);
  std::fclose(f);
  int fmt = 0, bits = 0; size_t p = 12; std::vector<float> out;
  while (p + 8 <= d.size()) {
    uint32_t sz; std::memcpy(&sz, &d[p + 4], 4);
    if (!std::memcmp(&d[p], "fmt ", 4)) {
      uint16_t v; std::memcpy(&v, &d[p + 8], 2); fmt = v; std::memcpy(&v, &d[p + 10], 2); ch = v;
      uint32_t r; std::memcpy(&r, &d[p + 12], 4); sr = (int)r; std::memcpy(&v, &d[p + 22], 2); bits = v;
      if (fmt == 0xFFFE) { std::memcpy(&v, &d[p + 32], 2); fmt = v; }
    } else if (!std::memcmp(&d[p], "data", 4)) {
      size_t bps = bits / 8, cnt = sz / bps;
      for (size_t i = 0; i < cnt && p + 8 + (i + 1) * bps <= d.size(); i++) {
        const unsigned char *q = &d[p + 8 + i * bps]; float x;
        if (fmt == 3 && bits == 32) std::memcpy(&x, q, 4);
        else if (bits == 16) { int16_t s; std::memcpy(&s, q, 2); x = s / 32768.f; }
        else if (bits == 24) { int32_t s = (q[0] << 8) | (q[1] << 16) | (q[2] << 24); x = (s >> 8) / 8388608.f; }
        else { int32_t s; std::memcpy(&s, q, 4); x = s / 2147483648.f; }
        out.push_back(x);
      }
    }
    p += 8 + sz + (sz & 1);
  }
  return out;
}

static void writeWav(const char *path, const std::vector<float> &x, int sr) {
  FILE *f = std::fopen(path, "wb");
  uint32_t data = (uint32_t)(x.size() * 4), riff = 36 + data, sr32 = sr, br = sr * 8, fs = 16;
  uint16_t fmt = 3, ch = 2, ba = 8, bits = 32;
  std::fwrite("RIFF", 1, 4, f); std::fwrite(&riff, 4, 1, f); std::fwrite("WAVEfmt ", 1, 8, f); std::fwrite(&fs, 4, 1, f);
  std::fwrite(&fmt, 2, 1, f); std::fwrite(&ch, 2, 1, f); std::fwrite(&sr32, 4, 1, f); std::fwrite(&br, 4, 1, f);
  std::fwrite(&ba, 2, 1, f); std::fwrite(&bits, 2, 1, f); std::fwrite("data", 1, 4, f); std::fwrite(&data, 4, 1, f);
  std::fwrite(x.data(), 4, x.size(), f); std::fclose(f);
}

/* event lists */
struct InEvents { std::vector<clap_event_param_value_t> ev; };
static uint32_t in_size(const clap_input_events_t *l) { return (uint32_t)((InEvents *)l->ctx)->ev.size(); }
static const clap_event_header_t *in_get(const clap_input_events_t *l, uint32_t i) { return &((InEvents *)l->ctx)->ev[i].header; }
static int g_out = 0;
static bool out_push(const clap_output_events_t *, const clap_event_header_t *) { g_out++; return true; }

static const void *h_ext(const clap_host_t *, const char *) { return nullptr; }
static void h_nop(const clap_host_t *) {}

static clap_event_param_value_t paramEv(uint32_t id, double v) {
  clap_event_param_value_t e = {};
  e.header.size = sizeof e; e.header.time = 0; e.header.space_id = CLAP_CORE_EVENT_SPACE_ID; e.header.type = CLAP_EVENT_PARAM_VALUE;
  e.param_id = id; e.note_id = -1; e.port_index = -1; e.channel = -1; e.key = -1; e.value = v;
  return e;
}

int main(int argc, char **argv) {
  if (argc < 4) { std::printf("usage: clap_test plugin.clap in.wav out.wav [block] [sec_per_preset] [quality]\n"); return 1; }
  int block = argc > 4 ? std::atoi(argv[4]) : 128;
  double spp = argc > 5 ? std::atof(argv[5]) : 4;
  int quality = argc > 6 ? std::atoi(argv[6]) : 1;
  HMODULE lib = LoadLibraryA(argv[1]); if (!lib) { std::printf("LoadLibrary failed\n"); return 1; }
  auto *entry = (const clap_plugin_entry_t *)GetProcAddress(lib, "clap_entry"); if (!entry) { std::printf("no clap_entry\n"); return 1; }
  entry->init(argv[1]);
  auto *fac = (const clap_plugin_factory_t *)entry->get_factory(CLAP_PLUGIN_FACTORY_ID);
  const clap_plugin_descriptor_t *desc = fac->get_plugin_descriptor(fac, 0);
  std::printf("plugin: %s (%s) %s\n", desc->name, desc->id, desc->version);
  clap_host_t host = { CLAP_VERSION_INIT, nullptr, "clap_test", "O0987", "", "1", h_ext, h_nop, h_nop, h_nop };
  const clap_plugin_t *pl = fac->create_plugin(fac, &host, desc->id);
  pl->init(pl);
  auto *params = (const clap_plugin_params_t *)pl->get_extension(pl, CLAP_EXT_PARAMS);
  uint32_t np = params->count(pl);
  clap_param_info_t pi; params->get_info(pl, 0, &pi);
  int presets = (int)pi.max_value;
  uint32_t qid = 0;
  for (uint32_t i = 0; i < np; i++) { clap_param_info_t q; params->get_info(pl, i, &q); if (!std::strcmp(q.name, "Chất lượng tầng méo")) qid = q.id; }
  std::printf("params: %u, presets: %d\n", np, presets);

  int sr = 48000, ch = 1;
  std::vector<float> in = readWav(argv[2], sr, ch);
  size_t frames = in.size() / ch, total = (size_t)(presets * spp * sr);
  pl->activate(pl, sr, 1, block); pl->start_processing(pl);

  std::vector<float> bl(block), br(block), ol(block), orr(block), out(total * 2);
  float *ip[2] = { bl.data(), br.data() }, *op[2] = { ol.data(), orr.data() };
  clap_audio_buffer_t ain = { ip, nullptr, 2, 0, 0 }, aout = { op, nullptr, 2, 0, 0 };
  InEvents ie; clap_input_events_t inl = { &ie, in_size, in_get }; clap_output_events_t outl = { nullptr, out_push };
  clap_process_t pr = {}; pr.audio_inputs = &ain; pr.audio_outputs = &aout; pr.audio_inputs_count = 1; pr.audio_outputs_count = 1;
  pr.in_events = &inl; pr.out_events = &outl;

  std::vector<double> segTime(presets + 1, 0.0);
  int cur = 0; double worst = 0;
  auto t0 = std::chrono::high_resolution_clock::now();
  for (size_t pos = 0; pos < total; pos += block) {
    uint32_t n = (uint32_t)std::min<size_t>(block, total - pos);
    ie.ev.clear();
    int want = 1 + (int)(pos / (spp * sr)); if (want > presets) want = presets;
    if (want != cur) { ie.ev.push_back(paramEv(0, want)); cur = want; if (qid) ie.ev.push_back(paramEv(qid, quality)); }
    for (uint32_t i = 0; i < n; i++) { size_t k = (pos + i) % frames; bl[i] = in[k * ch]; br[i] = in[k * ch + (ch > 1 ? 1 : 0)]; }
    pr.frames_count = n; pr.steady_time = (int64_t)pos;
    auto a = std::chrono::high_resolution_clock::now();
    pl->process(pl, &pr);
    double dt = std::chrono::duration<double>(std::chrono::high_resolution_clock::now() - a).count();
    segTime[cur] += dt; worst = std::max(worst, dt / (n / (double)sr));
    for (uint32_t i = 0; i < n; i++) { out[(pos + i) * 2] = ol[i]; out[(pos + i) * 2 + 1] = orr[i]; }
  }
  double el = std::chrono::duration<double>(std::chrono::high_resolution_clock::now() - t0).count();
  pl->stop_processing(pl); pl->deactivate(pl); pl->destroy(pl); entry->deinit();
  writeWav(argv[3], out, sr);

  double audio = total / (double)sr;
  std::printf("rendered %.1f s of audio in %.3f s: %.1f%% of real time (%.0fx faster than real time)\n", audio, el, 100 * el / audio, audio / el);
  std::printf("worst block: %.1f%% of its real-time budget (block %d = %.2f ms)\n", worst * 100, block, 1000.0 * block / sr);
  std::printf("output param events from the plugin: %d\n", g_out);
  for (int p = 1; p <= presets; p++) std::printf("  preset %2d: %.2f%% CPU\n", p, 100 * segTime[p] / spp);
  return 0;
}
