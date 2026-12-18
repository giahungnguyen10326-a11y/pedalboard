// Opens the plugin GUI in a host window, plays in.wav through the plugin in real time on a second
// thread (so the meters move), runs the steps given, and saves screenshots (BMP).
//   gui_test <plugin.clap> <in.wav> <out_prefix> [step ...]
// Steps (coordinates in pixels of the view):
//   x,y              click (and drag 40 px up, which turns a knob)
//   size:WxH         the host resizes the view (adjust_size + set_size), like a docker or a window drag
//   wheel:x,y,delta  mouse wheel; zoom:x,y,delta is the same with Ctrl held
//   dbl:x,y          double-click
//   drag:x,y,x2,y2   press, move, release
//   scale:S          host scale (set_scale) given before the view opens; default 1
// Each step is followed by a screenshot <out_prefix>_N.bmp; _0 is taken before any step.
#define NOMINMAX
#include <clap/clap.h>
#include <windows.h>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <string>
#include <thread>
#include <vector>

static std::vector<float> readWav16or24(const char *path, int &sr) {
  FILE *f = std::fopen(path, "rb"); std::vector<unsigned char> d; unsigned char b[65536]; size_t n;
  while (f && (n = std::fread(b, 1, sizeof b, f)) > 0) d.insert(d.end(), b, b + n);
  if (f) std::fclose(f);
  std::vector<float> out; int bits = 16, ch = 1, fmt = 1; size_t p = 12;
  while (p + 8 <= d.size()) {
    uint32_t sz; std::memcpy(&sz, &d[p + 4], 4);
    if (!std::memcmp(&d[p], "fmt ", 4)) { fmt = d[p + 8] | d[p + 9] << 8; ch = d[p + 10]; std::memcpy(&sr, &d[p + 12], 4); bits = d[p + 22]; }
    if (!std::memcmp(&d[p], "data", 4))
      for (size_t i = p + 8; i + bits / 8 <= p + 8 + sz && i + bits / 8 <= d.size(); i += bits / 8 * ch) {
        float x;
        if (fmt == 3) std::memcpy(&x, &d[i], 4);
        else if (bits == 24) x = ((int32_t)(d[i] << 8 | d[i + 1] << 16 | d[i + 2] << 24) >> 8) / 8388608.f;
        else x = (int16_t)(d[i] | d[i + 1] << 8) / 32768.f;
        out.push_back(x);
      }
    p += 8 + sz + (sz & 1);
  }
  return out;
}

static uint32_t in_size(const clap_input_events_t *) { return 0; }
static const clap_event_header_t *in_get(const clap_input_events_t *, uint32_t) { return nullptr; }
static std::atomic<int> g_out{ 0 };
static bool out_push(const clap_output_events_t *, const clap_event_header_t *) { g_out++; return true; }
static const void *h_ext(const clap_host_t *, const char *) { return nullptr; }
static void h_nop(const clap_host_t *) {}

static void saveBmp(HWND w, const std::string &path) {
  RECT rc; GetClientRect(w, &rc); int W = rc.right, H = rc.bottom;
  HDC wdc = GetDC(w), mdc = CreateCompatibleDC(wdc);
  HBITMAP bmp = CreateCompatibleBitmap(wdc, W, H); HGDIOBJ old = SelectObject(mdc, bmp);
  PrintWindow(w, mdc, PW_CLIENTONLY | PW_RENDERFULLCONTENT);
  BITMAPINFOHEADER bi = { sizeof bi, W, -H, 1, 24, BI_RGB };
  int stride = (W * 3 + 3) & ~3; std::vector<unsigned char> px(stride * H);
  GetDIBits(mdc, bmp, 0, H, px.data(), (BITMAPINFO *)&bi, DIB_RGB_COLORS);
  BITMAPFILEHEADER fh = { 0x4D42, (DWORD)(sizeof fh + sizeof bi + px.size()), 0, 0, sizeof fh + sizeof bi };
  FILE *f = std::fopen(path.c_str(), "wb"); std::fwrite(&fh, sizeof fh, 1, f); std::fwrite(&bi, sizeof bi, 1, f); std::fwrite(px.data(), 1, px.size(), f); std::fclose(f);
  SelectObject(mdc, old); DeleteObject(bmp); DeleteDC(mdc); ReleaseDC(w, wdc);
  std::printf("saved %s (%dx%d)\n", path.c_str(), W, H);
}

static void pump(int ms) {
  auto end = std::chrono::steady_clock::now() + std::chrono::milliseconds(ms);
  while (std::chrono::steady_clock::now() < end) {
    MSG m; while (PeekMessageW(&m, nullptr, 0, 0, PM_REMOVE)) { TranslateMessage(&m); DispatchMessageW(&m); }
    Sleep(5);
  }
}

int main(int argc, char **argv) {
  if (argc < 4) { std::printf("usage: gui_test plugin.clap in.wav out_prefix [x,y ...]\n"); return 1; }
  SetProcessDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
  HMODULE lib = LoadLibraryA(argv[1]);
  auto *entry = (const clap_plugin_entry_t *)GetProcAddress(lib, "clap_entry");
  entry->init(argv[1]);
  auto *fac = (const clap_plugin_factory_t *)entry->get_factory(CLAP_PLUGIN_FACTORY_ID);
  clap_host_t host = { CLAP_VERSION_INIT, nullptr, "gui_test", "O0987", "", "1", h_ext, h_nop, h_nop, h_nop };
  const clap_plugin_t *pl = fac->create_plugin(fac, &host, fac->get_plugin_descriptor(fac, 0)->id);
  pl->init(pl);
  auto *gui = (const clap_plugin_gui_t *)pl->get_extension(pl, CLAP_EXT_GUI);
  auto *params = (const clap_plugin_params_t *)pl->get_extension(pl, CLAP_EXT_PARAMS);
  if (!gui) { std::printf("no gui extension\n"); return 1; }

  int sr = 48000; std::vector<float> in = readWav16or24(argv[2], sr);
  pl->activate(pl, sr, 1, 256); pl->start_processing(pl);

  bool ok = gui->create(pl, CLAP_WINDOW_API_WIN32, false);
  double scale = 1.0;
  for (int k = 4; k < argc; k++) std::sscanf(argv[k], "scale:%lf", &scale);
  gui->set_scale(pl, scale);
  uint32_t w = 0, h = 0; gui->get_size(pl, &w, &h);
  std::printf("create=%d size=%ux%u\n", ok, w, h);
  WNDCLASSW wc = {}; wc.lpfnWndProc = DefWindowProcW; wc.hInstance = GetModuleHandle(nullptr); wc.lpszClassName = L"GuiTestHost";
  wc.hbrBackground = (HBRUSH)GetStockObject(BLACK_BRUSH); RegisterClassW(&wc);
  RECT r = { 0, 0, (LONG)w, (LONG)h }; AdjustWindowRect(&r, WS_OVERLAPPEDWINDOW, FALSE);
  // Practically invisible (alpha 1/255), click-through and never activated, so it does not get in the
  // way of whoever is using the desktop; PrintWindow still captures what the plugin drew.
  HWND top = CreateWindowExW(WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE, L"GuiTestHost", L"Pedalboard GUI test",
                             WS_POPUP, 0, 0, (int)w, (int)h, nullptr, nullptr, wc.hInstance, nullptr);
  SetLayeredWindowAttributes(top, 0, 1, LWA_ALPHA);
  ShowWindow(top, SW_SHOWNOACTIVATE);
  clap_window_t win = { CLAP_WINDOW_API_WIN32 }; win.win32 = top;
  std::printf("set_parent=%d show=%d\n", gui->set_parent(pl, &win), gui->show(pl));
  HWND child = GetWindow(top, GW_CHILD);

  std::atomic<bool> run{ true };
  std::thread audio([&]() {
    const int B = 256; std::vector<float> l(B), rr(B), ol(B), orr(B);
    float *ip[2] = { l.data(), rr.data() }, *op[2] = { ol.data(), orr.data() };
    clap_audio_buffer_t ai = { ip, nullptr, 2, 0, 0 }, ao = { op, nullptr, 2, 0, 0 };
    clap_input_events_t ie = { nullptr, in_size, in_get }; clap_output_events_t oe = { nullptr, out_push };
    clap_process_t pr = {}; pr.audio_inputs = &ai; pr.audio_outputs = &ao; pr.audio_inputs_count = 1; pr.audio_outputs_count = 1;
    pr.in_events = &ie; pr.out_events = &oe; pr.frames_count = B;
    size_t pos = 0; auto t = std::chrono::steady_clock::now();
    while (run) {
      for (int i = 0; i < B; i++) { l[i] = rr[i] = in[pos % in.size()]; pos++; }
      pl->process(pl, &pr);
      t += std::chrono::microseconds((long long)(1e6 * B / sr));
      std::this_thread::sleep_until(t);
    }
  });

  std::string pre = argv[3];
  pump(1500);
  saveBmp(child, pre + "_0.bmp");
  int shot = 0;
  for (int k = 4; k < argc; k++) {
    const char *a = argv[k];
    float x, y, x2, y2; int d; unsigned sw, sh;
    if (!std::strncmp(a, "scale:", 6)) continue;                                    // handled before the GUI opened
    if (std::sscanf(a, "size:%ux%u", &sw, &sh) == 2) {                             // the host resizes the view
      SetWindowPos(top, nullptr, 0, 0, (int)sw, (int)sh, SWP_NOZORDER | SWP_NOACTIVATE);
      bool adj = gui->adjust_size(pl, &sw, &sh), set = gui->set_size(pl, sw, sh);
      std::printf("size %s -> adjust=%d set=%d %ux%u\n", a + 5, adj, set, sw, sh);
    } else if (std::sscanf(a, "wheel:%f,%f,%d", &x, &y, &d) == 3 || std::sscanf(a, "zoom:%f,%f,%d", &x, &y, &d) == 3) {
      WPARAM keys = a[0] == 'z' ? MK_CONTROL : 0;
      SendMessageW(child, WM_MOUSEWHEEL, MAKEWPARAM(keys, (short)d), MAKELPARAM((int)x, (int)y));
      std::printf("%s\n", a);
    } else if (std::sscanf(a, "dbl:%f,%f", &x, &y) == 2) {
      SendMessageW(child, WM_LBUTTONDBLCLK, MK_LBUTTON, MAKELPARAM((int)x, (int)y));
      SendMessageW(child, WM_LBUTTONUP, 0, MAKELPARAM((int)x, (int)y));
      std::printf("%s\n", a);
    } else if (std::sscanf(a, "drag:%f,%f,%f,%f", &x, &y, &x2, &y2) == 4) {
      SendMessageW(child, WM_LBUTTONDOWN, MK_LBUTTON, MAKELPARAM((int)x, (int)y));
      SendMessageW(child, WM_MOUSEMOVE, MK_LBUTTON, MAKELPARAM((int)x2, (int)y2));
      SendMessageW(child, WM_LBUTTONUP, 0, MAKELPARAM((int)x2, (int)y2));
      std::printf("%s\n", a);
    } else if (std::sscanf(a, "%f,%f", &x, &y) == 2) {
      LPARAM lp = MAKELPARAM((int)x, (int)y);
      SendMessageW(child, WM_LBUTTONDOWN, MK_LBUTTON, lp);
      SendMessageW(child, WM_MOUSEMOVE, MK_LBUTTON, MAKELPARAM((int)x, (int)y - 40)); // turns a knob if it is one
      SendMessageW(child, WM_LBUTTONUP, 0, MAKELPARAM((int)x, (int)y - 40));
      double pv = 0; params->get_value(pl, 0, &pv); char txt[128]; params->value_to_text(pl, 0, pv, txt, sizeof txt);
      std::printf("click at %.0f,%.0f -> preset %s, out events so far %d\n", x, y, txt, g_out.load());
    } else continue;
    pump(700);
    gui->get_size(pl, &w, &h);
    std::printf("  view %ux%u\n", w, h);
    saveBmp(child, pre + "_" + std::to_string(++shot) + ".bmp");
  }
  run = false; audio.join();
  gui->destroy(pl); DestroyWindow(top);
  pl->stop_processing(pl); pl->deactivate(pl); pl->destroy(pl); entry->deinit();
  return 0;
}
