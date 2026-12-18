// Pedalboard GUI for Windows: one child window drawn with Direct2D/DirectWrite. The layout follows the
// web app (js/app.js, css/style.css): a header with preset, input/master and meters, then one pedal per
// effect with its LED, switches and knobs. The look is a real board: each pedal is a 3D metal stompbox
// (lit top face, front lip, soft shadow, knurled knobs, chrome footswitch) sitting on aluminium rails;
// the preset shows on an LCD and the meters are LED bars.
// The window takes any size the host gives it (a floating FX window or REAPER's docker): the header
// blocks and the pedals reflow to the width, the zoom is chosen so the board fits, and when it cannot
// fit at a readable size the board scrolls. When space is short the footswitches are left out.
// Ctrl+wheel zooms by hand; double-click on an empty spot goes back to automatic zoom.
// Everything but the meters is drawn into a cached bitmap, so moving meters cost one bitmap copy.
// Included by pedalboard.cpp after the Plugin struct and the params functions.
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <windowsx.h>
#include <d2d1.h>
#include <dwrite.h>
#include <map>
#pragma comment(lib, "d2d1.lib")
#pragma comment(lib, "dwrite.lib")
#pragma comment(lib, "user32.lib")

namespace ui {
// The web app's palette (css/style.css)
const uint32_t BG = 0x121214, MOD = 0x202026, INK = 0xf1eee8, MUTE = 0xaaa59c, LINE = 0x34343b,
               RED = 0xff4a3d, CYAN = 0x41d1ef, YEL = 0xe8c23a, LCD = 0x8beeff;
const float W0 = 1400;                      // logical width of the default layout (the web app's)
const float MIN_W = 480;                    // narrowest logical width the layout reflows to
const float KW = 54, KH = 72;               // knob cell
const float CARD_HEAD = 46, SEG_H = 24, SEG_ROW = 30, GAP = 12, PAD = 24, TOP = 10;
const float FOOT = 48, LIP = 7;             // footswitch zone; front lip of the enclosure
const float WHEEL_STEP = 60;                // logical units scrolled per wheel notch
const wchar_t *DISPLAY = L"Bahnschrift", *BODY = L"Segoe UI";

static D2D1_COLOR_F col(uint32_t c, float a = 1) {
  return D2D1::ColorF(((c >> 16) & 255) / 255.f, ((c >> 8) & 255) / 255.f, (c & 255) / 255.f, a);
}
static uint32_t mix(uint32_t a, uint32_t b, float t) {
  uint32_t o = 0;
  for (int s = 0; s <= 16; s += 8) {
    float x = ((a >> s) & 255) * (1 - t) + ((b >> s) & 255) * t;
    o |= (uint32_t)(x + 0.5f) << s;
  }
  return o;
}
static uint32_t lighten(uint32_t c, float t) { return mix(c, 0xffffff, t); }
static uint32_t darken(uint32_t c, float t) { return mix(c, 0x000000, t); }
static float lum(uint32_t c) { return (0.2126f * ((c >> 16) & 255) + 0.7152f * ((c >> 8) & 255) + 0.0722f * (c & 255)) / 255; }
static std::wstring wide(const char *s) {
  int n = MultiByteToWideChar(CP_UTF8, 0, s, -1, nullptr, 0);
  std::wstring w(n > 0 ? n - 1 : 0, L'\0');
  if (n > 1) MultiByteToWideChar(CP_UTF8, 0, s, -1, &w[0], n);
  return w;
}
static std::wstring upper(std::wstring s) { CharUpperBuffW(&s[0], (DWORD)s.size()); return s; }
static D2D1_RECT_F R(float l, float t, float r, float b) { return D2D1::RectF(l, t, r, b); }
static D2D1_RECT_F inset(const D2D1_RECT_F &r, float d) { return R(r.left + d, r.top + d, r.right - d, r.bottom - d); }
static bool inside(const D2D1_RECT_F &r, float x, float y) { return x >= r.left && x < r.right && y >= r.top && y < r.bottom; }

enum { C_KNOB, C_SEG, C_TOGGLE, C_PREV, C_NEXT, C_MENU };
struct Ctl { int type; uint32_t id; D2D1_RECT_F r; int pedal; const char *const *labels; };
struct Card { int pedal; D2D1_RECT_F r; };
struct Stop { float pos; uint32_t c; float a = 1; };

// Header blocks: title, preset box, input panel, master panel, switches panel.
enum { B_BRAND, B_PRESET, B_IN, B_OUT, B_SW, B_COUNT };
struct Block { float minW, maxW, h; };
const Block BLOCKS[B_COUNT] = { { 360, 440, 60 }, { 440, 600, 66 }, { 400, 1e9f, 104 }, { 400, 1e9f, 104 }, { 340, 1e9f, 104 } };

// Layout variants, in order of preference: knobs in two rows when a pedal has many, or all on one row;
// with or without footswitches.
struct Variant { bool flat, foot; };
const Variant VARIANTS[3] = { { false, true }, { true, true }, { true, false } };

static const char *const SEG_IN_CH[] = { "Trộn L + R", "Trái (In 1)", "Phải (In 2)" };
static const char *const SEG_QUALITY[] = { "Tiết kiệm CPU", "Cao (oversampling 2x)" };
static const char *const SEG_PH_POS[] = { "Sau EQ", "Trước Wah / OD" };
} // namespace ui

static double g_zoom = 0;   // zoom chosen with Ctrl+wheel (0 = automatic), kept while REAPER runs

struct Gui {
  Plugin *pl;
  HWND hwnd = nullptr;
  double scale = 1, want = 1; bool scaleFromHost = false; // want: host or DPI scale; scale: what is drawn
  double zoom = g_zoom;
  int winW = 0, winH = 0; bool hostSized = false;          // window size in pixels; set by the host?
  float LW = ui::W0, H = 600, bandY = 206, scroll = 0;     // logical layout size, pedal board top, scroll
  ui::Variant var = ui::VARIANTS[0];
  D2D1_RECT_F blk[ui::B_COUNT] = {}; bool has[ui::B_COUNT] = {};
  std::vector<std::pair<float, float>> rowSpans;           // top and height of each row of pedals
  ID2D1Factory *fac = nullptr;
  IDWriteFactory *dw = nullptr;
  ID2D1StrokeStyle *roundCap = nullptr;
  ID2D1PathGeometry *hexGeo = nullptr;                     // unit hexagon (footswitch nut)
  ID2D1HwndRenderTarget *rt = nullptr;
  ID2D1BitmapRenderTarget *cache = nullptr;                // everything but the meters
  bool staticDirty = true;
  ID2D1RenderTarget *tg = nullptr;                         // where drawing goes: rt or cache
  ID2D1SolidColorBrush *br = nullptr;
  std::map<uint64_t, ID2D1LinearGradientBrush *> linB;
  std::map<uint64_t, ID2D1RadialGradientBrush *> radB;
  std::map<uint64_t, IDWriteTextFormat *> fmts;
  std::vector<ui::Ctl> ctls;
  std::vector<ui::Card> cards;
  double shown[pid::COUNT];
  float mIn = 0, mOut = 0;
  int drag = -1; float dragY = 0; double dragNorm = 0;
  bool sbDrag = false; float sbY0 = 0, sbScroll0 = 0;

  explicit Gui(Plugin *p) : pl(p) {
    D2D1CreateFactory(D2D1_FACTORY_TYPE_SINGLE_THREADED, &fac);
    DWriteCreateFactory(DWRITE_FACTORY_TYPE_SHARED, __uuidof(IDWriteFactory), (IUnknown **)&dw);
    if (fac) {
      fac->CreateStrokeStyle(D2D1::StrokeStyleProperties(D2D1_CAP_STYLE_ROUND, D2D1_CAP_STYLE_ROUND), nullptr, 0, &roundCap);
      ID2D1GeometrySink *sk = nullptr;
      if (SUCCEEDED(fac->CreatePathGeometry(&hexGeo)) && SUCCEEDED(hexGeo->Open(&sk))) {
        for (int k = 0; k < 6; k++) {
          float a = (k * 60 + 30) * 3.14159265f / 180;
          D2D1_POINT_2F pt = D2D1::Point2F(std::cos(a), std::sin(a));
          if (k == 0) sk->BeginFigure(pt, D2D1_FIGURE_BEGIN_FILLED); else sk->AddLine(pt);
        }
        sk->EndFigure(D2D1_FIGURE_END_CLOSED); sk->Close(); sk->Release();
      }
    }
    for (auto &v : shown) v = -1e9;
    layout(ui::W0, ui::VARIANTS[0]);
  }
  ~Gui() {
    closeWindow();
    for (auto &f : fmts) f.second->Release();
    if (hexGeo) hexGeo->Release();
    if (roundCap) roundCap->Release();
    if (dw) dw->Release();
    if (fac) fac->Release();
  }

  /* ---------- layout (logical units) ---------- */
  void addKnob(uint32_t id, float x, float y, int pedal) { ctls.push_back({ ui::C_KNOB, id, ui::R(x, y, x + ui::KW, y + ui::KH), pedal, nullptr }); }
  // Lays everything out for a logical width. The controls always come in the same order, so an index
  // into ctls (a knob being dragged) stays valid when the window is resized.
  void layout(float lw, ui::Variant v) {
    using namespace ui;
    LW = lw; var = v;
    ctls.clear(); cards.clear(); rowSpans.clear();
    const float cw = LW - 2 * PAD;
    auto span = [&](std::initializer_list<int> ids) { float s = -GAP; for (int b : ids) s += BLOCKS[b].minW + GAP; return s; };
    // header rows: everything on one row when wide (the title goes first), else title + preset, then panels
    std::vector<std::vector<int>> rows;
    if (span({ B_BRAND, B_PRESET, B_IN, B_OUT, B_SW }) <= cw) rows = { { B_BRAND, B_PRESET, B_IN, B_OUT, B_SW } };
    else if (span({ B_PRESET, B_IN, B_OUT, B_SW }) <= cw) rows = { { B_PRESET, B_IN, B_OUT, B_SW } };
    else {
      rows.push_back(span({ B_BRAND, B_PRESET }) <= cw ? std::vector<int>{ B_BRAND, B_PRESET } : std::vector<int>{ B_PRESET });
      if (span({ B_IN, B_OUT, B_SW }) <= cw) rows.push_back({ B_IN, B_OUT, B_SW });
      else if (span({ B_IN, B_OUT }) <= cw) { rows.push_back({ B_IN, B_OUT }); rows.push_back({ B_SW }); }
      else { rows.push_back({ B_IN }); rows.push_back({ B_OUT }); rows.push_back({ B_SW }); }
    }
    for (int b = 0; b < B_COUNT; b++) has[b] = false;
    float y = TOP;
    for (auto &row : rows) {
      std::vector<float> w;
      float extra = cw + GAP, rh = 0;
      for (int b : row) { w.push_back(std::min(BLOCKS[b].minW, cw)); extra -= w.back() + GAP; rh = std::max(rh, BLOCKS[b].h); }
      extra = std::max(0.f, extra);
      // spare width goes to the blocks that can grow, up to their maximum...
      for (int pass = 0; pass < B_COUNT && extra > 0.5f; pass++) {
        int n = 0;
        for (size_t i = 0; i < row.size(); i++) if (w[i] < BLOCKS[row[i]].maxW) n++;
        if (!n) break;
        float each = extra / n;
        for (size_t i = 0; i < row.size(); i++) { float g = std::min(each, BLOCKS[row[i]].maxW - w[i]); if (g > 0) { w[i] += g; extra -= g; } }
      }
      // ...and what is left goes after the title, so the preset box sits on the right
      float x = PAD;
      for (size_t i = 0; i < row.size(); i++) {
        int b = row[i]; float t = y + (rh - BLOCKS[b].h) / 2;
        blk[b] = R(x, t, x + w[i], t + BLOCKS[b].h); has[b] = true;
        x += w[i] + GAP + (b == B_BRAND ? extra : 0);
      }
      y += rh + GAP;
    }
    bandY = y;
    const D2D1_RECT_F &p = blk[B_PRESET], &a = blk[B_IN], &o = blk[B_OUT], &s = blk[B_SW];
    ctls.push_back({ C_PREV, pid::preset, R(p.left, p.top + 22, p.left + 44, p.bottom), -1, nullptr });
    ctls.push_back({ C_MENU, pid::preset, R(p.left + 44, p.top + 22, p.right - 44, p.bottom), -1, nullptr });
    ctls.push_back({ C_NEXT, pid::preset, R(p.right - 44, p.top + 22, p.right, p.bottom), -1, nullptr });
    addKnob(pid::in_db, a.left + 12, a.top + 10, -1);
    ctls.push_back({ C_SEG, pid::in_ch, R(a.left + 86, a.top + 56, a.right - 12, a.top + 80), -1, SEG_IN_CH });
    addKnob(pid::out_db, o.left + 12, o.top + 10, -1);
    ctls.push_back({ C_SEG, pid::quality, R(s.left + 12, s.top + 26, s.right - 12, s.top + 48), -1, SEG_QUALITY });
    ctls.push_back({ C_SEG, pid::ph_pos, R(s.left + 12, s.top + 70, s.right - 12, s.top + 92), -1, SEG_PH_POS });

    // pedals, flowing left to right; a row is stretched to the full width unless it is the last one
    // and would have to stretch a lot
    struct Item { std::vector<uint32_t> knobs, segs; int cols; float w, h; };
    std::vector<Item> items(NPEDALS);
    for (int pi = 0; pi < NPEDALS; pi++) {
      const PedalDef &pd = PEDALS[pi]; Item &it = items[pi];
      for (uint32_t i = pd.first; i < pd.first + pd.count; i++) (PDEF[i].kind == K_ENUM ? it.segs : it.knobs).push_back(i);
      int n = (int)it.knobs.size();
      it.cols = v.flat || n <= 4 ? std::max(n, 2) : (n + 1) / 2;
      int krows = (n + it.cols - 1) / it.cols;
      it.w = std::min(cw, std::max(150.f, 16 + it.cols * KW));
      it.h = CARD_HEAD + it.segs.size() * SEG_ROW + krows * KH + (v.foot ? 12 + FOOT : 10);
    }
    // as few rows as the width allows, with the pedals shared out so the rows come out about as long
    auto breakRows = [&](float limit) {
      std::vector<std::vector<int>> rs(1);
      float used = 0;
      for (int pi = 0; pi < NPEDALS; pi++) {
        if (!rs.back().empty() && used + items[pi].w > limit) { rs.emplace_back(); used = 0; }
        rs.back().push_back(pi); used += items[pi].w + GAP;
      }
      return rs;
    };
    const size_t nrows = breakRows(cw).size();
    float lo = 0, hi = cw;
    for (const Item &it : items) lo = std::max(lo, it.w);
    for (int i = 0; i < 20; i++) { float m = (lo + hi) / 2; (breakRows(m).size() <= nrows ? hi : lo) = m; }
    std::vector<std::vector<int>> crows = breakRows(hi);
    std::vector<float> rowW;
    for (const auto &row : crows) { float sum = -GAP; for (int pi : row) sum += items[pi].w + GAP; rowW.push_back(sum); }
    const float widest = *std::max_element(rowW.begin(), rowW.end());
    const float rowGap = v.foot ? GAP + 6 : GAP;   // the compact variant (short docker) packs tighter
    y = bandY + (v.foot ? 14 : 8);
    for (size_t r = 0; r < crows.size(); r++) {
      const auto &row = crows[r];
      float rh = 0;
      for (int pi : row) rh = std::max(rh, items[pi].h);
      float spare = cw - rowW[r];
      bool stretch = r + 1 < crows.size() || spare <= cw * 0.2f || (crows.size() > 1 && rowW[r] >= widest * 0.85f);
      float extra = stretch ? spare / row.size() : 0;
      float x = PAD;
      for (int pi : row) {
        const Item &it = items[pi]; const PedalDef &pd = PEDALS[pi];
        float w = it.w + extra, cx = x + w / 2, faceBottom = y + rh - LIP;
        cards.push_back({ pi, R(x, y, x + w, y + rh) });
        ctls.push_back({ C_TOGGLE, pd.on, R(x, y, x + w, y + CARD_HEAD - 4), pi, nullptr });
        ctls.push_back({ C_TOGGLE, pd.on, v.foot ? R(cx - 26, faceBottom - FOOT + 2, cx + 26, faceBottom) : R(0, 0, 0, 0), pi, nullptr });
        float cy = y + CARD_HEAD + 4 + (rh - it.h) / 2;   // a shorter pedal centres its controls
        for (uint32_t id : it.segs) { ctls.push_back({ C_SEG, id, R(x + 10, cy, x + w - 10, cy + SEG_H), pi, nullptr }); cy += SEG_ROW; }
        float kx0 = x + (w - it.cols * KW) / 2;
        for (size_t k = 0; k < it.knobs.size(); k++) addKnob(it.knobs[k], kx0 + (k % it.cols) * KW, cy + (k / it.cols) * KH, pi);
        x += w + GAP;
      }
      rowSpans.push_back({ y, rh });
      y += rh + rowGap;
    }
    H = y - rowGap + PAD;
  }

  /* ---------- size, zoom and scrolling ---------- */
  // Largest scale <= want at which the default layout (plus the host's FX window frame) fits the screen.
  double fitScale(HWND around) const {
    RECT wa;
    MONITORINFO mi = { sizeof mi };
    if (around && GetMonitorInfoW(MonitorFromWindow(around, MONITOR_DEFAULTTONEAREST), &mi)) wa = mi.rcWork;
    else SystemParametersInfoW(SPI_GETWORKAREA, 0, &wa, 0);
    double fw = (wa.right - wa.left) * 0.9 / ui::W0, fh = (wa.bottom - wa.top) * 0.88 / (double)H;
    return clampd(std::min(want, std::min(fw, fh)), 0.5, 4);
  }
  // The size the window asks for until the host sets one: the web app's layout, as large as fits.
  void defaultArea(HWND around) {
    layout(ui::W0, ui::VARIANTS[0]);
    double s = fitScale(around);
    winW = (int)std::ceil(ui::W0 * s); winH = (int)std::ceil(H * s);
    refit();
  }
  float lwAt(double s) const { return (float)std::max<double>(ui::MIN_W, winW / s); }
  double heightAt(double s, ui::Variant v) { layout(lwAt(s), v); return H * s; }
  // Largest scale in [lo, hi] at which the board fits the window without scrolling, or -1.
  double maxFit(double lo, double hi, ui::Variant v) {
    if (heightAt(lo, v) > winH + 0.5) return -1;
    double t = hi;
    while (t > lo && heightAt(t, v) > winH + 0.5) t -= 0.05;
    if (t <= lo) t = lo;
    double a = t, b = std::min(hi, t + 0.05);
    for (int i = 0; i < 14; i++) { double m = (a + b) / 2; (heightAt(m, v) <= winH + 0.5 ? a : b) = m; }
    return a;
  }
  // Picks the scale and the layout variant for the current window size.
  void fit() {
    using ui::VARIANTS;
    const double lo = std::min(4.0, std::max(0.75, 0.6 * want)), hi = std::max(lo, std::min(4.0, 2.0 * want));
    double s = lo; int pick = -1;
    if (zoom > 0) {
      s = zoom;
      for (int i = 0; i < 3 && pick < 0; i++) if (heightAt(s, VARIANTS[i]) <= winH + 0.5) pick = i;
    } else {
      double b[3];
      for (int i = 0; i < 3; i++) b[i] = maxFit(lo, hi, VARIANTS[i]);
      if (b[0] > 0 && !(b[1] > b[0] * 1.15)) pick = 0;   // the usual layout, unless flat knobs fit much larger
      else if (b[1] > 0) pick = 1;
      else if (b[2] > 0) pick = 2;                       // no footswitches, to fit a short docker
      if (pick >= 0) s = b[pick];
    }
    if (pick < 0) {                                      // nothing fits: the shortest layout, scrolling
      double best = 1e18;
      for (int i = 0; i < 3; i++) { double h = heightAt(s, VARIANTS[i]); if (h < best) { best = h; pick = i; } }
    }
    scale = s;
    layout(lwAt(s), VARIANTS[pick]);
    scroll = (float)clampd(scroll, 0, maxScroll());
  }
  void refit() { fit(); releaseCache(); redraw(); }
  // How far the board scrolls, in logical units; nothing when it overflows by a pixel or less (rounding).
  float maxScroll() const { return scale > 0 && H * scale > winH + 1.0 ? H - (float)(winH / scale) : 0; }
  void thumb(float &th, float &ty) const {
    float total = H * (float)scale, ms = maxScroll();
    th = std::max(28.f, winH * (winH / std::max(total, 1.f)));
    ty = ms > 0 ? (winH - th) * scroll / ms : 0;
  }
  void setArea(int w, int h) {
    winW = w; winH = h;
    if (hwnd) SetWindowPos(hwnd, nullptr, 0, 0, w, h, SWP_NOZORDER | SWP_NOMOVE | SWP_NOACTIVATE);
    refit();
  }
  void scrollBy(float d) { scroll = (float)clampd(scroll + d, 0, maxScroll()); redraw(); }
  void zoomBy(int delta) {
    g_zoom = zoom = clampd((zoom > 0 ? zoom : scale) * std::pow(1.1, delta / 120.0), 0.5, 4);
    refit();
  }

  /* ---------- parameter helpers ---------- */
  double val(uint32_t id) const { return pl->pub[id].load(); }
  double cmin(uint32_t id) const { return PDEF[id].kind == K_LOG ? 0 : PDEF[id].min; }
  double cmax(uint32_t id) const { return PDEF[id].kind == K_LOG ? 1 : PDEF[id].max; }
  double norm(uint32_t id) const { return (val(id) - cmin(id)) / (cmax(id) - cmin(id)); }
  double fromNorm(uint32_t id, double n) const { n = clampd(n, 0, 1); return cmin(id) + n * (cmax(id) - cmin(id)); }
  bool isOn(int pedal) const { return toPlain(PEDALS[pedal].on, val(PEDALS[pedal].on)) > 0.5; }
  void setOnce(uint32_t id, double v) {
    pl->uiPush(Plugin::UI_BEGIN, id, 0); pl->uiPush(Plugin::UI_VALUE, id, v); pl->uiPush(Plugin::UI_END, id, 0);
    redraw();
  }
  void redraw() { staticDirty = true; if (hwnd) InvalidateRect(hwnd, nullptr, FALSE); }   // the whole board
  void redrawLive() { if (hwnd) InvalidateRect(hwnd, nullptr, FALSE); }                   // meters only

  /* ---------- brushes ---------- */
  static uint64_t stopKey(std::initializer_list<ui::Stop> st) {
    uint64_t h = 1469598103934665603ull;
    auto eat = [&](const void *p, size_t n) { for (size_t i = 0; i < n; i++) { h ^= ((const unsigned char *)p)[i]; h *= 1099511628211ull; } };
    for (const ui::Stop &s : st) { eat(&s.pos, 4); eat(&s.c, 4); eat(&s.a, 4); }
    return h;
  }
  ID2D1GradientStopCollection *stops(std::initializer_list<ui::Stop> st) {
    D2D1_GRADIENT_STOP g[8]; UINT n = 0;
    for (const ui::Stop &s : st) if (n < 8) g[n++] = { s.pos, ui::col(s.c, s.a) };
    ID2D1GradientStopCollection *c = nullptr;
    rt->CreateGradientStopCollection(g, n, D2D1_GAMMA_2_2, D2D1_EXTEND_MODE_CLAMP, &c);
    return c;
  }
  ID2D1Brush *lin(std::initializer_list<ui::Stop> st, float x0, float y0, float x1, float y1) {
    uint64_t k = stopKey(st);
    ID2D1LinearGradientBrush *b = nullptr;
    auto it = linB.find(k);
    if (it != linB.end()) b = it->second;
    else if (ID2D1GradientStopCollection *c = stops(st)) {
      rt->CreateLinearGradientBrush(D2D1::LinearGradientBrushProperties(D2D1::Point2F(x0, y0), D2D1::Point2F(x1, y1)), c, &b);
      c->Release();
      if (b) linB[k] = b;
    }
    if (!b) return br;
    b->SetStartPoint(D2D1::Point2F(x0, y0)); b->SetEndPoint(D2D1::Point2F(x1, y1));
    return b;
  }
  // Radial gradient centred on (cx, cy); its origin moved by (ox, oy) puts the light off-centre.
  ID2D1Brush *rad(std::initializer_list<ui::Stop> st, float cx, float cy, float r, float ox = 0, float oy = 0) {
    uint64_t k = stopKey(st);
    ID2D1RadialGradientBrush *b = nullptr;
    auto it = radB.find(k);
    if (it != radB.end()) b = it->second;
    else if (ID2D1GradientStopCollection *c = stops(st)) {
      rt->CreateRadialGradientBrush(D2D1::RadialGradientBrushProperties(D2D1::Point2F(cx, cy), D2D1::Point2F(ox, oy), r, r), c, &b);
      c->Release();
      if (b) radB[k] = b;
    }
    if (!b) return br;
    b->SetCenter(D2D1::Point2F(cx, cy)); b->SetGradientOriginOffset(D2D1::Point2F(ox, oy)); b->SetRadiusX(r); b->SetRadiusY(r);
    return b;
  }
  ID2D1Brush *solid(uint32_t c, float a = 1) { br->SetColor(ui::col(c, a)); return br; }

  /* ---------- drawing helpers ---------- */
  IDWriteTextFormat *fmt(float size, DWRITE_FONT_WEIGHT wt, int align, bool display) {
    uint64_t key = ((uint64_t)(size * 10) << 20) | ((uint64_t)wt << 4) | (align << 1) | (display ? 1 : 0);
    auto it = fmts.find(key);
    if (it != fmts.end()) return it->second;
    IDWriteTextFormat *f = nullptr;
    dw->CreateTextFormat(display ? ui::DISPLAY : ui::BODY, nullptr, wt, DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_STRETCH_NORMAL, size, L"vi-vn", &f);
    f->SetTextAlignment(align == 0 ? DWRITE_TEXT_ALIGNMENT_LEADING : align == 1 ? DWRITE_TEXT_ALIGNMENT_CENTER : DWRITE_TEXT_ALIGNMENT_TRAILING);
    f->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);
    f->SetWordWrapping(DWRITE_WORD_WRAPPING_NO_WRAP);
    DWRITE_TRIMMING tr = { DWRITE_TRIMMING_GRANULARITY_CHARACTER, 0, 0 };
    f->SetTrimming(&tr, nullptr);
    fmts[key] = f;
    return f;
  }
  void textB(const std::wstring &s, D2D1_RECT_F r, float size, ID2D1Brush *b, DWRITE_FONT_WEIGHT wt = DWRITE_FONT_WEIGHT_NORMAL,
             int align = 0, bool display = false) {
    tg->DrawText(s.c_str(), (UINT32)s.size(), fmt(size, wt, align, display), r, b, D2D1_DRAW_TEXT_OPTIONS_CLIP);
  }
  void text(const std::wstring &s, D2D1_RECT_F r, float size, uint32_t c, float a = 1, DWRITE_FONT_WEIGHT wt = DWRITE_FONT_WEIGHT_NORMAL,
            int align = 0, bool display = false) {
    textB(s, r, size, solid(c, a), wt, align, display);
  }
  // Text printed on a surface: a faint shadow (or highlight, for dark ink) one unit below.
  void printed(const std::wstring &s, D2D1_RECT_F r, float size, uint32_t c, float a, DWRITE_FONT_WEIGHT wt, int align, bool display) {
    bool light = ui::lum(c) > 0.5f;
    text(s, ui::R(r.left, r.top + 1, r.right, r.bottom + 1), size, light ? 0x000000 : 0xffffff, light ? 0.45f * a : 0.22f * a, wt, align, display);
    text(s, r, size, c, a, wt, align, display);
  }
  void fillRR(D2D1_RECT_F r, float rad, ID2D1Brush *b) { tg->FillRoundedRectangle(D2D1::RoundedRect(r, rad, rad), b); }
  void strokeRR(D2D1_RECT_F r, float rad, ID2D1Brush *b, float w) { tg->DrawRoundedRectangle(D2D1::RoundedRect(r, rad, rad), b, w); }
  void fillRound(D2D1_RECT_F r, float rad, uint32_t c, float a = 1) { fillRR(r, rad, solid(c, a)); }
  void disc(float x, float y, float r, ID2D1Brush *b) { tg->FillEllipse(D2D1::Ellipse(D2D1::Point2F(x, y), r, r), b); }
  void circle(float x, float y, float r, uint32_t c, float a = 1) { disc(x, y, r, solid(c, a)); }
  void ring(float x, float y, float r, ID2D1Brush *b, float w) { tg->DrawEllipse(D2D1::Ellipse(D2D1::Point2F(x, y), r, r), b, w); }
  void line(D2D1_POINT_2F a, D2D1_POINT_2F b, ID2D1Brush *brush, float w) { tg->DrawLine(a, b, brush, w, roundCap); }
  static D2D1_POINT_2F polar(float cx, float cy, float r, float deg) {
    float a = deg * 3.14159265f / 180; return D2D1::Point2F(cx + r * std::sin(a), cy - r * std::cos(a));
  }
  void arc(float cx, float cy, float r, float a0, float a1, float w, uint32_t c, float a) {
    if (a1 - a0 < 0.5f) return;
    ID2D1PathGeometry *g = nullptr; ID2D1GeometrySink *sk = nullptr;
    if (FAILED(fac->CreatePathGeometry(&g))) return;
    g->Open(&sk);
    sk->BeginFigure(polar(cx, cy, r, a0), D2D1_FIGURE_BEGIN_HOLLOW);
    sk->AddArc(D2D1::ArcSegment(polar(cx, cy, r, a1), D2D1::SizeF(r, r), 0, D2D1_SWEEP_DIRECTION_CLOCKWISE,
                                a1 - a0 > 180 ? D2D1_ARC_SIZE_LARGE : D2D1_ARC_SIZE_SMALL));
    sk->EndFigure(D2D1_FIGURE_END_OPEN); sk->Close(); sk->Release();
    tg->DrawGeometry(g, solid(c, a), w, roundCap);
    g->Release();
  }
  // Soft shadow under a rounded shape: a few widening, fading layers.
  void shadow(D2D1_RECT_F r, float rad, float drop, float alpha) {
    for (int i = 3; i >= 1; i--) {
      float g = i * 1.6f;
      fillRound(ui::R(r.left - g + 1, r.top + drop * i / 3 + 1, r.right + g - 1, r.bottom + drop * i / 3 + g), rad + g, 0x000000, alpha);
    }
  }
  void screw(float x, float y, float ang) {
    disc(x, y + 0.6f, 3.6f, solid(0x000000, 0.45f));
    disc(x, y, 3.3f, rad({ { 0, 0xf0f1f3 }, { 0.6f, 0xa9acb3 }, { 1, 0x4c4f56 } }, x, y, 3.3f, -1.1f, -1.3f));
    D2D1_POINT_2F a = polar(x, y, 2.4f, ang), b = polar(x, y, 2.4f, ang + 180);
    line(a, b, solid(0x1a1b1f, 0.8f), 0.9f);
  }
  // Raised metal plate with bevelled edges and a screw in each corner.
  void plate(D2D1_RECT_F r, float radius, bool screws) {
    shadow(r, radius, 5, 0.16f);
    fillRR(r, radius, lin({ { 0, 0x30323a }, { 0.5f, 0x25262c }, { 1, 0x1c1d22 } }, 0, r.top, 0, r.bottom));
    strokeRR(ui::inset(r, 0.75f), radius - 0.5f,
             lin({ { 0, 0xffffff, 0.22f }, { 0.25f, 0xffffff, 0.04f }, { 0.8f, 0x000000, 0 }, { 1, 0x000000, 0.45f } }, 0, r.top, 0, r.bottom), 1.5f);
    if (screws) { screw(r.left + 8, r.top + 8, 30); screw(r.right - 8, r.top + 8, 75); screw(r.left + 8, r.bottom - 8, 120); screw(r.right - 8, r.bottom - 8, 10); }
  }
  // Recessed slot: dark well with a shadowed top edge and a lit bottom edge.
  void well(D2D1_RECT_F r, float radius, float darkness) {
    fillRR(r, radius, solid(0x000000, darkness));
    strokeRR(ui::inset(r, 0.5f), radius,
             lin({ { 0, 0x000000, 0.6f }, { 0.5f, 0x000000, 0 }, { 1, 0xffffff, 0.14f } }, 0, r.top, 0, r.bottom), 1);
  }
  // A raised button face.
  void raised(D2D1_RECT_F r, float radius, uint32_t c) {
    fillRR(ui::R(r.left, r.top + 1, r.right, r.bottom + 1.2f), radius, solid(0x000000, 0.4f));
    fillRR(r, radius, lin({ { 0, ui::lighten(c, 0.22f) }, { 1, ui::darken(c, 0.12f) } }, 0, r.top, 0, r.bottom));
    strokeRR(ui::inset(r, 0.5f), radius, lin({ { 0, 0xffffff, 0.45f }, { 0.5f, 0xffffff, 0 } }, 0, r.top, 0, r.bottom), 1);
  }
  std::wstring valueText(uint32_t id) { char b[128]; params_to_text(nullptr, id, val(id), b, sizeof b); return ui::wide(b); }

  /* ---------- controls ---------- */
  void drawKnob(const ui::Ctl &c, uint32_t ink, uint32_t accent, bool silver) {
    using namespace ui;
    float cx = (c.r.left + c.r.right) / 2, cy = c.r.top + 22, r = 16.5f;
    float a = (float)(-135 + 270 * clampd(norm(c.id), 0, 1));
    // printed scale
    arc(cx, cy, r + 5, -135, 135, 2.2f, ink, 0.2f);
    arc(cx, cy, r + 5, -135, a, 2.2f, accent, 0.95f);
    // shadow, skirt with knurled rim, cap, pointer, highlight
    disc(cx + 1, cy + 3, r + 3, rad({ { 0, 0x000000, 0.55f }, { 0.75f, 0x000000, 0.3f }, { 1, 0x000000, 0 } }, cx + 1, cy + 3, r + 3));
    disc(cx, cy, r, silver ? rad({ { 0, 0xf4f5f7 }, { 0.55f, 0xb4b7be }, { 1, 0x52555c } }, cx, cy, r, -5, -6)
                           : rad({ { 0, 0x5a5a63 }, { 0.6f, 0x2a2a30 }, { 1, 0x0c0c0f } }, cx, cy, r, -5, -6));
    ID2D1Brush *kn = solid(silver ? 0x2a2c31 : 0x000000, silver ? 0.35f : 0.55f);
    for (int k = 0; k < 30; k++) line(polar(cx, cy, r - 3.4f, a + k * 12.f), polar(cx, cy, r - 0.7f, a + k * 12.f), kn, 1);
    ring(cx, cy, r - 0.4f, solid(0x000000, 0.5f), 0.8f);
    float cr = r * 0.64f;
    disc(cx, cy + 0.8f, cr + 0.6f, solid(0x000000, 0.35f));
    disc(cx, cy, cr, silver ? rad({ { 0, 0xffffff }, { 0.5f, 0xd9dbe0 }, { 1, 0x9b9ea6 } }, cx, cy, cr, -3, -4)
                            : rad({ { 0, 0x4e4e57 }, { 0.55f, 0x2c2c32 }, { 1, 0x1a1a1e } }, cx, cy, cr, -3, -4));
    line(polar(cx, cy, cr * 0.3f, a), polar(cx, cy, r - 1.2f, a), solid(silver ? 0x17181b : 0xffffff, 0.95f), 2.4f);
    tg->FillEllipse(D2D1::Ellipse(D2D1::Point2F(cx - r * 0.33f, cy - r * 0.45f), 5.5f, 3.2f),
                    rad({ { 0, 0xffffff, silver ? 0.6f : 0.28f }, { 1, 0xffffff, 0 } }, cx - r * 0.33f, cy - r * 0.45f, 5.5f));
    bool active = drag >= 0 && ctls[drag].id == c.id;
    printed(valueText(c.id), R(c.r.left - 4, c.r.top + 42, c.r.right + 4, c.r.top + 57), 12, ink, 1, DWRITE_FONT_WEIGHT_BOLD, 1, false);
    printed(wide(PDEF[c.id].label), R(c.r.left - 4, c.r.top + 56, c.r.right + 4, c.r.top + 70), 11, ink, active ? 1 : 0.75f,
            DWRITE_FONT_WEIGHT_SEMI_BOLD, 1, false);
  }
  // Segmented switch: a recessed slot with the chosen position as a raised button.
  void drawSeg(const ui::Ctl &c, uint32_t ink, uint32_t bg, bool header) {
    const ParamDef &d = PDEF[c.id];
    int n = (int)(d.max - d.min) + 1, sel = (int)(toPlain(c.id, val(c.id)) - d.min);
    float h = c.r.bottom - c.r.top, rr = h / 2, w = (c.r.right - c.r.left) / n;
    well(c.r, rr, header ? 0.55f : 0.3f);
    for (int k = 0; k < n; k++) {
      D2D1_RECT_F s = ui::R(c.r.left + k * w + 2, c.r.top + 2, c.r.left + (k + 1) * w - 2, c.r.bottom - 2);
      if (k == sel) raised(s, (h - 4) / 2, header ? ui::INK : ink);
      const char *lab = c.labels ? c.labels[k] : d.labels[k];
      text(ui::wide(lab), s, 11.5f, k == sel ? (header ? ui::BG : bg) : (header ? ui::INK : ink), k == sel ? 1 : 0.75f,
           DWRITE_FONT_WEIGHT_SEMI_BOLD, 1);
    }
  }
  void led(float x, float y, bool on) {
    disc(x, y + 0.7f, 7.6f, solid(0x000000, 0.45f));
    disc(x, y, 7.2f, rad({ { 0, 0xf6f7f9 }, { 0.6f, 0xa2a5ac }, { 1, 0x4a4d54 } }, x, y, 7.2f, -2.5f, -3));   // chrome bezel
    if (on) {
      disc(x, y, 18, rad({ { 0, ui::RED, 0.5f }, { 0.4f, ui::RED, 0.18f }, { 1, ui::RED, 0 } }, x, y, 18));
      disc(x, y, 5.2f, rad({ { 0, 0xffe2df }, { 0.35f, 0xff5a4d }, { 1, 0xa3120b } }, x, y, 5.2f, -1.4f, -1.6f));
    } else {
      disc(x, y, 5.2f, rad({ { 0, 0x6b1f19 }, { 1, 0x220806 } }, x, y, 5.2f, -1.4f, -1.6f));
    }
    disc(x - 1.7f, y - 1.9f, 1.5f, solid(0xffffff, on ? 0.85f : 0.3f));
  }
  void footswitch(float cx, float cy, bool on) {
    using namespace ui;
    disc(cx + 1, cy + 4, 21, rad({ { 0, 0x000000, 0.5f }, { 0.7f, 0x000000, 0.25f }, { 1, 0x000000, 0 } }, cx + 1, cy + 4, 21));
    // hex nut, drawn from a unit hexagon
    if (hexGeo) {
      const float nr = 15.5f;
      D2D1_MATRIX_3X2_F old; tg->GetTransform(&old);
      tg->SetTransform(D2D1::Matrix3x2F::Scale(nr, nr) * D2D1::Matrix3x2F::Translation(cx, cy) * *D2D1::Matrix3x2F::ReinterpretBaseType(&old));
      tg->FillGeometry(hexGeo, lin({ { 0, 0xeef0f3 }, { 0.5f, 0xa3a6ad }, { 1, 0x55585f } }, -0.6f, -1, 0.6f, 1));
      tg->DrawGeometry(hexGeo, solid(0x000000, 0.55f), 1 / nr);
      tg->SetTransform(old);
    }
    disc(cx, cy, 11.8f, lin({ { 0, 0x3e4148 }, { 1, 0xd4d6db } }, 0, cy - 12, 0, cy + 12));          // washer, lit from above
    float d = on ? 0.8f : 0;                                                                           // pressed in when on
    disc(cx, cy + d + 0.8f, 9.8f, solid(0x000000, 0.4f));
    disc(cx, cy + d, 9.6f, rad({ { 0, 0xffffff }, { 0.4f, 0xe4e6ea }, { 1, 0x7a7d85 } }, cx, cy + d, 9.6f, -2.8f, -3.5f));
    ring(cx, cy + d, 9.6f, solid(0x000000, 0.35f), 0.8f);
    tg->FillEllipse(D2D1::Ellipse(D2D1::Point2F(cx - 3, cy + d - 4), 3.6f, 2.2f), solid(0xffffff, 0.7f));
  }

  void tri(D2D1_POINT_2F a, D2D1_POINT_2F b, D2D1_POINT_2F c, ID2D1Brush *brush) {
    ID2D1PathGeometry *g = nullptr; ID2D1GeometrySink *sk = nullptr;
    if (FAILED(fac->CreatePathGeometry(&g))) return;
    if (SUCCEEDED(g->Open(&sk))) {
      sk->BeginFigure(a, D2D1_FIGURE_BEGIN_FILLED);
      sk->AddLine(b); sk->AddLine(c);
      sk->EndFigure(D2D1_FIGURE_END_CLOSED); sk->Close(); sk->Release();
      tg->FillGeometry(g, brush);
    }
    g->Release();
  }
  void qcurve(D2D1_POINT_2F a, D2D1_POINT_2F cp, D2D1_POINT_2F b, ID2D1Brush *brush, float w) {
    ID2D1PathGeometry *g = nullptr; ID2D1GeometrySink *sk = nullptr;
    if (FAILED(fac->CreatePathGeometry(&g))) return;
    if (SUCCEEDED(g->Open(&sk))) {
      sk->BeginFigure(a, D2D1_FIGURE_BEGIN_HOLLOW);
      sk->AddQuadraticBezier(D2D1::QuadraticBezierSegment(cp, b));
      sk->EndFigure(D2D1_FIGURE_END_OPEN); sk->Close(); sk->Release();
      tg->DrawGeometry(g, brush, w, roundCap);
    }
    g->Release();
  }
  // Cat face for the Mèo pedal (matches the web SVG, viewBox 64x56): sleeps while off, glowing eyes when on.
  void drawCat(float cx, float cy, float h, uint32_t ink, bool on) {
    float sc = h / 56.f;
    D2D1_MATRIX_3X2_F old; tg->GetTransform(&old);
    tg->SetTransform(D2D1::Matrix3x2F::Translation(-32.f, -29.f) * D2D1::Matrix3x2F::Scale(sc, sc) *
                     D2D1::Matrix3x2F::Translation(cx, cy) * *D2D1::Matrix3x2F::ReinterpretBaseType(&old));
    auto P = [](float x, float y) { return D2D1::Point2F(x, y); };
    // soft shadow under ears and head
    tg->FillEllipse(D2D1::Ellipse(P(32, 34), 23, 19), solid(0x000000, 0.25f));
    // ears
    ID2D1Brush *dark = solid(ink);
    tri(P(10, 25), P(14, 3), P(29, 15), dark);
    tri(P(54, 25), P(50, 3), P(35, 15), dark);
    ID2D1Brush *pink = solid(0xff5c9a);
    tri(P(14.5f, 19), P(16.5f, 9), P(24, 15), pink);
    tri(P(49.5f, 19), P(47.5f, 9), P(40, 15), pink);
    // head
    tg->FillEllipse(D2D1::Ellipse(P(32, 32), 23, 19), solid(ink));
    // eyes
    if (on) {
      disc(23, 30, 8.5f, rad({ { 0, 0xd9ff52, 0.55f }, { 0.55f, 0xd9ff52, 0.2f }, { 1, 0xd9ff52, 0 } }, 23, 30, 8.5f));
      disc(41, 30, 8.5f, rad({ { 0, 0xd9ff52, 0.55f }, { 0.55f, 0xd9ff52, 0.2f }, { 1, 0xd9ff52, 0 } }, 41, 30, 8.5f));
      tg->FillEllipse(D2D1::Ellipse(P(23, 30), 4.4f, 5.2f), solid(0xd9ff52));
      tg->FillEllipse(D2D1::Ellipse(P(41, 30), 4.4f, 5.2f), solid(0xd9ff52));
      line(P(23, 25.6f), P(23, 34.4f), solid(0x1a0610), 2.6f);
      line(P(41, 25.6f), P(41, 34.4f), solid(0x1a0610), 2.6f);
      circle(24.6f, 28, 1.1f, 0xffffff);
      circle(42.6f, 28, 1.1f, 0xffffff);
    } else {
      ID2D1Brush *shut = solid(0xffd9e8);
      qcurve(P(18.5f, 30.5f), P(23, 34), P(27.5f, 30.5f), shut, 1.8f);
      qcurve(P(36.5f, 30.5f), P(41, 34), P(45.5f, 30.5f), shut, 1.8f);
    }
    // nose and mouth
    tri(P(29.4f, 36.6f), P(34.6f, 36.6f), P(32, 39.4f), solid(0xff5c9a));
    ID2D1Brush *ml = solid(0xffd9e8);
    qcurve(P(32, 39.4f), P(30.4f, 42.6f), P(27.4f, 41.2f), ml, 1.3f);
    qcurve(P(32, 39.4f), P(33.6f, 42.6f), P(36.6f, 41.2f), ml, 1.3f);
    // whiskers
    ID2D1Brush *wh = solid(ui::mix(ink, 0xffffff, 0.3f));
    line(P(20, 37.5f), P(3, 34), wh, 1.1f);
    line(P(20, 40), P(2, 40.5f), wh, 1.1f);
    line(P(20.5f, 42.5f), P(4, 47), wh, 1.1f);
    line(P(44, 37.5f), P(61, 34), wh, 1.1f);
    line(P(44, 40), P(62, 40.5f), wh, 1.1f);
    line(P(43.5f, 42.5f), P(60, 47), wh, 1.1f);
    tg->SetTransform(old);
  }

  /* ---------- the board ---------- */
  void drawPedal(const ui::Card &cd) {
    using namespace ui;
    const PedalDef &pd = PEDALS[cd.pedal];
    const D2D1_RECT_F r = cd.r;
    const uint32_t c = pd.color;
    const bool on = isOn(cd.pedal);
    const bool isMeow = !std::strcmp(pd.key, "meow");
    const D2D1_RECT_F face = R(r.left, r.top, r.right, r.bottom - LIP);
    shadow(r, 13, 7, 0.17f);
    // front lip, then the lit top face, bevelled
    fillRR(r, 12, lin({ { 0, darken(c, 0.38f) }, { 1, darken(c, 0.62f) } }, 0, r.bottom - 16, 0, r.bottom));
    fillRR(face, 12, lin({ { 0, lighten(c, 0.17f) }, { 0.35f, c }, { 1, darken(c, 0.16f) } }, 0, face.top, 0, face.bottom));
    fillRR(face, 12, lin({ { 0, 0xffffff, 0.1f }, { 0.55f, 0xffffff, 0 } }, face.left, face.top, face.left + (face.right - face.left) * 0.7f, face.bottom));
    strokeRR(inset(face, 0.75f), 11.5f,
             lin({ { 0, 0xffffff, 0.5f }, { 0.1f, 0xffffff, 0.1f }, { 0.85f, 0x000000, 0 }, { 1, 0x000000, 0.35f } }, 0, face.top, 0, face.bottom), 1.5f);
    strokeRR(r, 12, solid(0x000000, 0.55f), 1);
    // LED, name, subtitle
    led(r.left + 17, r.top + 17, on);
    printed(upper(wide(pd.name)), R(r.left + 31, r.top + 6, r.right - 10, r.top + 28), 16, pd.ink, 1, DWRITE_FONT_WEIGHT_BOLD, 0, true);
    printed(wide(pd.sub), R(r.left + 12, r.top + 26, r.right - 8, r.top + 42), 11, pd.ink, 0.78f, DWRITE_FONT_WEIGHT_NORMAL, 0, false);
    line(D2D1::Point2F(r.left + 10, r.top + CARD_HEAD - 2), D2D1::Point2F(r.right - 10, r.top + CARD_HEAD - 2), solid(pd.ink, 0.22f), 1);
    if (var.foot) {
      float fx = (r.left + r.right) / 2, fy = face.bottom - FOOT / 2;
      if (isMeow) drawCat((r.left + 12 + fx - 22) * 0.5f, fy, 40, pd.ink, on);
      footswitch(fx, fy, on);
    } else if (isMeow) {
      drawCat(r.right - 26, r.top + 21, 26, pd.ink, on);
    }
  }

  // Everything that only changes with the parameters, the layout or the scroll position.
  void drawStatic() {
    using namespace ui;
    tg->SetTransform(D2D1::Matrix3x2F::Translation(0, -scroll) * D2D1::Matrix3x2F::Scale((float)scale, (float)scale));
    tg->Clear(col(BG));
    const float bottom = std::max(H, scroll + (float)(winH / scale));
    // header backdrop and the board
    tg->FillRectangle(R(0, 0, LW, bandY), lin({ { 0, 0x1e1f24 }, { 1, 0x131316 } }, 0, 0, 0, bandY));
    tg->FillRectangle(R(0, bandY, LW, bottom), lin({ { 0, 0x18181c }, { 1, 0x0e0e11 } }, 0, bandY, 0, bandY + 600));
    line(D2D1::Point2F(0, bandY), D2D1::Point2F(LW, bandY), solid(0x000000, 0.8f), 1.5f);
    line(D2D1::Point2F(0, bandY + 1.5f), D2D1::Point2F(LW, bandY + 1.5f), solid(0xffffff, 0.05f), 1);
    // aluminium rails under each row of pedals
    for (auto &rs : rowSpans)
      for (float t : { 0.3f, 0.74f }) {
        float y = rs.first + rs.second * t - 9;
        tg->FillRectangle(R(0, y + 18, LW, y + 24), lin({ { 0, 0x000000, 0.45f }, { 1, 0x000000, 0 } }, 0, y + 18, 0, y + 24));
        tg->FillRectangle(R(0, y, LW, y + 18), lin({ { 0, 0x5a5d66 }, { 0.12f, 0x3d4047 }, { 0.6f, 0x2b2d33 }, { 1, 0x1c1d21 } }, 0, y, 0, y + 18));
        tg->FillRectangle(R(0, y, LW, y + 1.2f), solid(0xffffff, 0.2f));
      }
    // title
    if (has[B_BRAND]) {
      const D2D1_RECT_F &b = blk[B_BRAND];
      text(L"PEDALBOARD", R(b.left, b.top + 2, b.right, b.top + 42), 34, 0x000000, 0.7f, DWRITE_FONT_WEIGHT_BOLD, 0, true);
      textB(L"PEDALBOARD", R(b.left, b.top, b.right, b.top + 40), 34,
            lin({ { 0, 0xffffff }, { 0.5f, 0xd9dbe0 }, { 0.52f, 0xa9adb5 }, { 1, 0xe9eaee } }, 0, b.top + 8, 0, b.top + 32), DWRITE_FONT_WEIGHT_BOLD, 0, true);
      wchar_t sub[96];
      swprintf(sub, 96, L"Giả lập effect guitar điện · CLAP · %d pedal · %d preset", NPEDALS, NP);
      text(sub, R(b.left, b.top + 40, b.right, b.top + 60), 13, MUTE);
    }
    // preset: a bezel with two rubber buttons around an LCD
    const D2D1_RECT_F &p = blk[B_PRESET];
    const D2D1_RECT_F box = R(p.left, p.top + 22, p.right, p.bottom), lcd = R(box.left + 46, box.top + 5, box.right - 46, box.bottom - 5);
    int cur = (int)toPlain(pid::preset, val(pid::preset));
    text(L"PRESET", R(p.left + 4, p.top, p.left + 240, p.top + 20), 11, MUTE, 1, DWRITE_FONT_WEIGHT_BOLD);
    plate(box, 12, false);
    for (int side = 0; side < 2; side++) {
      D2D1_RECT_F bt = side ? R(box.right - 41, box.top + 5, box.right - 5, box.bottom - 5) : R(box.left + 5, box.top + 5, box.left + 41, box.bottom - 5);
      raised(bt, 8, 0x35363d);
      text(side ? L"\u25B6" : L"\u25C0", bt, 13, INK, 0.85f, DWRITE_FONT_WEIGHT_NORMAL, 1);
    }
    fillRR(lcd, 6, lin({ { 0, 0x03090c }, { 1, 0x0a1d24 } }, 0, lcd.top, 0, lcd.bottom));
    std::wstring pname = wide(L_preset[cur]);
    std::wstring pinfo = cur >= 1 ? wide(PRESET_GROUP[cur - 1]) + L"  ·  " + std::to_wstring(cur) + L"/" + std::to_wstring(NP) : L"đã chỉnh tay";
    D2D1_RECT_F nameR = R(lcd.left + 12, lcd.top, lcd.right - 150, lcd.bottom), infoR = R(lcd.right - 150, lcd.top, lcd.right - 10, lcd.bottom);
    for (float dx : { -0.9f, 0.9f }) text(pname, R(nameR.left + dx, nameR.top, nameR.right + dx, nameR.bottom), 18, LCD, 0.22f, DWRITE_FONT_WEIGHT_SEMI_BOLD);
    text(pname, nameR, 18, LCD, 1, DWRITE_FONT_WEIGHT_SEMI_BOLD);
    text(pinfo + L"  \u25BE", infoR, 12, 0x5fb3c6, 1, DWRITE_FONT_WEIGHT_NORMAL, 2);
    fillRR(R(lcd.left, lcd.top, lcd.right, (lcd.top + lcd.bottom) / 2), 6, solid(0xffffff, 0.04f));               // glass
    well(lcd, 6, 0);
    // input, master and switches panels
    for (int b : { B_IN, B_OUT, B_SW }) plate(blk[b], 12, true);
    const D2D1_RECT_F &a = blk[B_IN], &o = blk[B_OUT], &s = blk[B_SW];
    text(L"Mức vào", R(a.left + 86, a.top + 8, a.left + 276, a.top + 28), 13, INK, 1, DWRITE_FONT_WEIGHT_BOLD);
    text(L"nên nhảy quanh vạch vàng", R(a.left + 226, a.top + 8, a.right - 16, a.top + 28), 11, MUTE, 1, DWRITE_FONT_WEIGHT_NORMAL, 2);
    meterBase(meterRect(B_IN));
    text(L"Mức ra", R(o.left + 86, o.top + 8, o.left + 284, o.top + 28), 13, INK, 1, DWRITE_FONT_WEIGHT_BOLD);
    text(L"có bộ giới hạn an toàn ở cuối chuỗi", R(o.left + 164, o.top + 8, o.right - 16, o.top + 28), 11, MUTE, 1, DWRITE_FONT_WEIGHT_NORMAL, 2);
    meterBase(meterRect(B_OUT));
    text(L"Guitar ở cổng Instrument → Kênh vào: Phải (In 2)", R(o.left + 86, o.top + 56, o.right - 12, o.top + 80), 11.5f, MUTE);
    text(L"Chất lượng tầng méo", R(s.left + 16, s.top + 6, s.right - 16, s.top + 24), 12, INK, 1, DWRITE_FONT_WEIGHT_BOLD);
    text(L"Vị trí Phaser", R(s.left + 16, s.top + 50, s.right - 16, s.top + 68), 12, INK, 1, DWRITE_FONT_WEIGHT_BOLD);
    // pedals and their controls
    for (const Card &cd : cards) drawPedal(cd);
    for (const Ctl &c : ctls) {
      if (c.type != C_KNOB && c.type != C_SEG) continue;
      if (c.pedal < 0) {
        if (c.type == C_KNOB) drawKnob(c, INK, CYAN, true);
        else drawSeg(c, INK, BG, true);
      } else {
        const PedalDef &pd = PEDALS[c.pedal];
        if (c.type == C_KNOB) drawKnob(c, pd.ink, pd.ink, lum(pd.color) < 0.25f);
        else drawSeg(c, pd.ink, pd.color, false);
      }
    }
    // switched-off pedals are dimmed
    for (const Card &cd : cards) if (!isOn(cd.pedal)) fillRR(cd.r, 12, solid(0x000000, 0.3f));
  }

  /* ---------- meters: LED bars ---------- */
  D2D1_RECT_F meterRect(int b) const { const D2D1_RECT_F &r = blk[b]; return ui::R(r.left + 86, r.top + 32, r.right - 16, r.top + 42); }
  template <class F> void meterSegs(D2D1_RECT_F r, F f) {
    int n = std::max(8, (int)((r.right - r.left + 2) / 7));
    float w = (r.right - r.left - (n - 1) * 2) / n;
    for (int i = 0; i < n; i++) {
      float db = -54 + 54 * (i + 1.f) / n;
      f(ui::R(r.left + i * (w + 2), r.top, r.left + i * (w + 2) + w, r.bottom), (i + 0.5f) / n, db > -3 ? ui::RED : db > -12 ? ui::YEL : ui::CYAN);
    }
  }
  void meterBase(D2D1_RECT_F r) {
    well(ui::R(r.left - 3, r.top - 3, r.right + 3, r.bottom + 3), 4, 0.75f);
    meterSegs(r, [&](D2D1_RECT_F s, float, uint32_t c) { tg->FillRectangle(s, solid(c, 0.13f)); });
  }
  void meterLit(D2D1_RECT_F r, float lvl) {
    float db = 20 * std::log10(std::max(lvl, 1e-6f)), pos = (float)clampd((db + 54) / 54, 0, 1);
    meterSegs(r, [&](D2D1_RECT_F s, float f, uint32_t c) {
      if (f > pos) return;
      tg->FillRectangle(ui::R(s.left - 1, s.top - 1.5f, s.right + 1, s.bottom + 1.5f), solid(c, 0.25f));
      tg->FillRectangle(s, solid(c));
      tg->FillRectangle(ui::R(s.left, s.top, s.right, s.top + 2.5f), solid(0xffffff, 0.35f));
    });
  }

  void paint() {
    if (!rt) return;
    if (!cache) {
      if (SUCCEEDED(rt->CreateCompatibleRenderTarget(D2D1::SizeF((float)winW, (float)winH), &cache)))
        cache->SetTextAntialiasMode(D2D1_TEXT_ANTIALIAS_MODE_GRAYSCALE);
      else cache = nullptr;
      staticDirty = true;
    }
    if (cache && staticDirty) {
      tg = cache; cache->BeginDraw(); drawStatic();
      if (cache->EndDraw() == D2DERR_RECREATE_TARGET) { releaseTarget(); redraw(); return; }
      staticDirty = false;
    }
    tg = rt;
    rt->BeginDraw();
    if (cache) {
      ID2D1Bitmap *bm = nullptr;
      rt->SetTransform(D2D1::Matrix3x2F::Identity());
      if (SUCCEEDED(cache->GetBitmap(&bm))) { rt->DrawBitmap(bm); bm->Release(); }
    } else drawStatic();
    rt->SetTransform(D2D1::Matrix3x2F::Translation(0, -scroll) * D2D1::Matrix3x2F::Scale((float)scale, (float)scale));
    meterLit(meterRect(ui::B_IN), mIn);
    meterLit(meterRect(ui::B_OUT), mOut);
    if (maxScroll() > 0) {   // scroll bar, in pixels
      rt->SetTransform(D2D1::Matrix3x2F::Identity());
      float th, ty; thumb(th, ty);
      fillRound(ui::R(winW - 9.f, ty + 2, winW - 3.f, ty + th - 2), 3, ui::INK, sbDrag ? 0.55f : 0.3f);
    }
    if (rt->EndDraw() == D2DERR_RECREATE_TARGET) { releaseTarget(); redraw(); }
  }

  /* ---------- window ---------- */
  void releaseCache() { if (cache) cache->Release(); cache = nullptr; staticDirty = true; }
  void releaseTarget() {
    releaseCache();
    for (auto &b : linB) b.second->Release();
    for (auto &b : radB) b.second->Release();
    linB.clear(); radB.clear();
    if (br) br->Release(); br = nullptr;
    if (rt) rt->Release(); rt = nullptr;
    tg = nullptr;
  }
  void ensureTarget() {
    if (rt || !hwnd) return;
    RECT rc; GetClientRect(hwnd, &rc);
    D2D1_RENDER_TARGET_PROPERTIES rp = D2D1::RenderTargetProperties(D2D1_RENDER_TARGET_TYPE_DEFAULT, D2D1::PixelFormat(), 96, 96);
    if (FAILED(fac->CreateHwndRenderTarget(rp, D2D1::HwndRenderTargetProperties(hwnd, D2D1::SizeU(rc.right, rc.bottom)), &rt))) return;
    rt->CreateSolidColorBrush(ui::col(ui::INK), &br);
  }
  static HINSTANCE module() {
    HMODULE m = nullptr;
    GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT, (LPCWSTR)&Gui::module, &m);
    return m;
  }
  bool open(HWND parent) {
    if (!scaleFromHost) { UINT dpi = GetDpiForWindow(parent); if (dpi) want = dpi / 96.0; }
    if (!hostSized) defaultArea(parent); else fit();
    static const wchar_t *CLS = L"O0987PedalboardClapView";
    WNDCLASSEXW wc = {};
    if (!GetClassInfoExW(module(), CLS, &wc)) {
      wc.cbSize = sizeof wc; wc.style = CS_DBLCLKS; wc.lpfnWndProc = &Gui::proc; wc.hInstance = module();
      wc.hCursor = LoadCursor(nullptr, IDC_ARROW); wc.lpszClassName = CLS;
      RegisterClassExW(&wc);
    }
    hwnd = CreateWindowExW(0, CLS, L"Pedalboard", WS_CHILD | WS_VISIBLE | WS_CLIPSIBLINGS, 0, 0, winW, winH, parent, nullptr, module(), this);
    if (!hwnd) return false;
    SetTimer(hwnd, 1, 33, nullptr);
    return true;
  }
  void closeWindow() {
    releaseTarget();
    if (hwnd) { KillTimer(hwnd, 1); SetWindowLongPtrW(hwnd, GWLP_USERDATA, 0); DestroyWindow(hwnd); hwnd = nullptr; }
  }

  int hit(float x, float y) const { for (size_t i = 0; i < ctls.size(); i++) if (ui::inside(ctls[i].r, x, y)) return (int)i; return -1; }

  void presetMenu(const ui::Ctl &c) {
    int cur = (int)toPlain(pid::preset, val(pid::preset));
    HMENU m = CreatePopupMenu();
    std::vector<std::string> groups;
    for (int i = 0; i < NP; i++) if (std::find(groups.begin(), groups.end(), PRESET_GROUP[i]) == groups.end()) groups.push_back(PRESET_GROUP[i]);
    for (auto &g : groups) {
      HMENU sub = CreatePopupMenu();
      bool has = false;
      for (int i = 0; i < NP; i++) if (g == PRESET_GROUP[i]) {
        AppendMenuW(sub, MF_STRING | (cur == i + 1 ? MF_CHECKED : 0), 1000 + i + 1, ui::wide(L_preset[i + 1]).c_str());
        has = has || cur == i + 1;
      }
      AppendMenuW(m, MF_POPUP | (has ? MF_CHECKED : 0), (UINT_PTR)sub, ui::wide(g.c_str()).c_str());
    }
    POINT pt = { (LONG)(c.r.left * scale), (LONG)((c.r.bottom - scroll) * scale) };
    ClientToScreen(hwnd, &pt);
    int cmd = TrackPopupMenu(m, TPM_RETURNCMD | TPM_LEFTALIGN | TPM_TOPALIGN | TPM_NONOTIFY, pt.x, pt.y, 0, hwnd, nullptr);
    DestroyMenu(m);
    if (cmd > 1000) setOnce(pid::preset, cmd - 1000);
  }

  bool onScrollbar(int px) const { return maxScroll() > 0 && px >= winW - 16; }
  void mouseDown(float x, float y, bool dbl) {
    int i = hit(x, y);
    if (i < 0) {
      if (dbl && zoom > 0) { g_zoom = zoom = 0; refit(); }   // double-click on an empty spot: automatic zoom
      return;
    }
    const ui::Ctl &c = ctls[i];
    int cur = (int)toPlain(pid::preset, val(pid::preset));
    switch (c.type) {
      case ui::C_KNOB:
        if (dbl) { setOnce(c.id, toClap(c.id, PDEF[c.id].def)); return; }
        drag = i; dragY = y; dragNorm = norm(c.id);
        SetCapture(hwnd);
        pl->uiPush(Plugin::UI_BEGIN, c.id, 0);
        redraw();
        break;
      case ui::C_SEG: {
        const ParamDef &d = PDEF[c.id];
        int n = (int)(d.max - d.min) + 1, k = (int)((x - c.r.left) / ((c.r.right - c.r.left) / n));
        setOnce(c.id, d.min + std::max(0, std::min(n - 1, k)));
        break;
      }
      case ui::C_TOGGLE: setOnce(c.id, toPlain(c.id, val(c.id)) > 0.5 ? 0 : 1); break;
      case ui::C_PREV: setOnce(pid::preset, cur <= 1 ? NP : cur - 1); break;
      case ui::C_NEXT: setOnce(pid::preset, cur >= NP ? 1 : cur + 1); break;
      case ui::C_MENU: presetMenu(c); break;
    }
  }
  void mouseMove(float, float y, bool fine) {
    if (drag < 0) return;
    const ui::Ctl &c = ctls[drag];
    double n = clampd(dragNorm + (dragY - y) / (fine ? 900.0 : 180.0), 0, 1);
    if (fine) { dragNorm = n; dragY = y; }
    pl->uiPush(Plugin::UI_VALUE, c.id, fromNorm(c.id, n));
    redraw();
  }
  void mouseUp() {
    if (drag < 0) return;
    pl->uiPush(Plugin::UI_END, ctls[drag].id, 0);
    drag = -1; ReleaseCapture(); redraw();
  }
  // Wheel: Ctrl zooms, over a knob turns it, anywhere else scrolls.
  void wheel(float x, float y, int delta, bool fine, bool ctrl) {
    if (ctrl) { zoomBy(delta); return; }
    int i = hit(x, y);
    if (i < 0 || ctls[i].type != ui::C_KNOB) { scrollBy(-delta / 120.f * ui::WHEEL_STEP); return; }
    uint32_t id = ctls[i].id;
    setOnce(id, fromNorm(id, norm(id) + (delta / 120.0) * (fine ? 0.004 : 0.02)));
  }
  void tick() {
    float a = pl->meterIn.exchange(0), b = pl->meterOut.exchange(0);
    float ni = std::max(a, mIn * 0.86f), no = std::max(b, mOut * 0.86f);
    bool meters = std::fabs(ni - mIn) > 1e-5f || std::fabs(no - mOut) > 1e-5f, params = false;
    mIn = ni < 1e-5f ? 0 : ni; mOut = no < 1e-5f ? 0 : no;
    for (uint32_t i = 0; i < pid::COUNT; i++) { double v = val(i); if (v != shown[i]) { shown[i] = v; params = true; } }
    if (params) redraw();
    else if (meters) redrawLive();
  }

  static LRESULT CALLBACK proc(HWND h, UINT msg, WPARAM wp, LPARAM lp) {
    if (msg == WM_NCCREATE) SetWindowLongPtrW(h, GWLP_USERDATA, (LONG_PTR)((CREATESTRUCTW *)lp)->lpCreateParams);
    Gui *g = (Gui *)GetWindowLongPtrW(h, GWLP_USERDATA);
    if (!g) return DefWindowProcW(h, msg, wp, lp);
    const int px = GET_X_LPARAM(lp), py = GET_Y_LPARAM(lp);
    float s = (float)g->scale, x = px / s, y = py / s + g->scroll;
    switch (msg) {
      case WM_PAINT: { PAINTSTRUCT ps; BeginPaint(h, &ps); g->ensureTarget(); g->paint(); EndPaint(h, &ps); return 0; }
      case WM_ERASEBKGND: return 1;
      case WM_SIZE: {
        int w = LOWORD(lp), hh = HIWORD(lp);
        if (g->rt) g->rt->Resize(D2D1::SizeU(w, hh));
        g->releaseCache();
        if (w > 0 && hh > 0 && (w != g->winW || hh != g->winH)) { g->winW = w; g->winH = hh; g->refit(); }  // resized by the host directly
        return 0;
      }
      case WM_TIMER: g->tick(); return 0;
      case WM_LBUTTONDOWN:
        if (g->onScrollbar(px)) { g->sbDrag = true; g->sbY0 = (float)py; g->sbScroll0 = g->scroll; SetCapture(h); g->redrawLive(); return 0; }
        g->mouseDown(x, y, false); return 0;
      case WM_LBUTTONDBLCLK: if (!g->onScrollbar(px)) g->mouseDown(x, y, true); return 0;
      case WM_MOUSEMOVE:
        if (g->sbDrag) {
          float th, ty; g->thumb(th, ty);
          g->scroll = (float)clampd(g->sbScroll0 + (py - g->sbY0) * g->maxScroll() / std::max(1.f, g->winH - th), 0, g->maxScroll());
          g->redraw(); return 0;
        }
        g->mouseMove(x, y, (wp & MK_SHIFT) != 0); return 0;
      case WM_LBUTTONUP:
        if (g->sbDrag) { g->sbDrag = false; ReleaseCapture(); g->redrawLive(); return 0; }
        g->mouseUp(); return 0;
      case WM_CAPTURECHANGED:
        if ((HWND)lp != h) {
          if (g->sbDrag) { g->sbDrag = false; g->redrawLive(); }
          if (g->drag >= 0) { g->pl->uiPush(Plugin::UI_END, g->ctls[g->drag].id, 0); g->drag = -1; }
        }
        return 0;
      case WM_MOUSEWHEEL: {
        POINT pt = { GET_X_LPARAM(lp), GET_Y_LPARAM(lp) }; ScreenToClient(h, &pt);
        WORD keys = GET_KEYSTATE_WPARAM(wp);
        g->wheel(pt.x / s, pt.y / s + g->scroll, GET_WHEEL_DELTA_WPARAM(wp), (keys & MK_SHIFT) != 0, (keys & MK_CONTROL) != 0);
        return 0;
      }
      case WM_SETCURSOR: {
        POINT pt; GetCursorPos(&pt); ScreenToClient(h, &pt);
        int i = g->onScrollbar(pt.x) ? -1 : g->hit(pt.x / s, pt.y / s + g->scroll);
        SetCursor(LoadCursor(nullptr, i < 0 ? IDC_ARROW : g->ctls[i].type == ui::C_KNOB ? IDC_SIZENS : IDC_HAND));
        return TRUE;
      }
    }
    return DefWindowProcW(h, msg, wp, lp);
  }
};

static void gui_free(Plugin *pl) { delete pl->gui; pl->gui = nullptr; }

/* clap gui extension: embedded Win32 window only */
static bool g_supported(const clap_plugin_t *, const char *api, bool floating) { return !floating && !std::strcmp(api, CLAP_WINDOW_API_WIN32); }
static bool g_preferred(const clap_plugin_t *, const char **api, bool *floating) { *api = CLAP_WINDOW_API_WIN32; *floating = false; return true; }
static bool g_create(const clap_plugin_t *p, const char *api, bool floating) {
  if (!g_supported(p, api, floating)) return false;
  Plugin *pl = self(p);
  if (!pl->gui) {
    pl->gui = new Gui(pl);
    UINT dpi = GetDpiForSystem(); pl->gui->want = dpi ? dpi / 96.0 : 1;
    pl->gui->defaultArea(nullptr);
  }
  return true;
}
static void g_destroy(const clap_plugin_t *p) { gui_free(self(p)); }
static bool g_scale(const clap_plugin_t *p, double s) {
  Gui *g = self(p)->gui; if (!g || s <= 0) return false;
  g->want = s; g->scaleFromHost = true;
  if (g->hostSized) g->refit();
  else { g->defaultArea(g->hwnd ? GetParent(g->hwnd) : nullptr); g->setArea(g->winW, g->winH); }
  return true;
}
static bool g_size(const clap_plugin_t *p, uint32_t *w, uint32_t *h) {
  Gui *g = self(p)->gui; if (!g) return false;
  *w = (uint32_t)g->winW; *h = (uint32_t)g->winH; return true;
}
// Freely resizable: the board reflows and zooms to whatever size the host gives (a docker, too).
static bool g_can_resize(const clap_plugin_t *) { return true; }
static bool g_hints(const clap_plugin_t *p, clap_gui_resize_hints_t *hi) {
  if (!self(p)->gui) return false;
  hi->can_resize_horizontally = true; hi->can_resize_vertically = true; hi->preserve_aspect_ratio = false;
  hi->aspect_ratio_width = 0; hi->aspect_ratio_height = 0;
  return true;
}
static bool g_adjust(const clap_plugin_t *p, uint32_t *w, uint32_t *h) {
  if (!self(p)->gui) return false;
  *w = std::max<uint32_t>(*w, 240); *h = std::max<uint32_t>(*h, 120);
  return true;
}
static bool g_set_size(const clap_plugin_t *p, uint32_t w, uint32_t h) {
  Gui *g = self(p)->gui; if (!g) return false;
  g->hostSized = true;
  g->setArea((int)std::max<uint32_t>(w, 1), (int)std::max<uint32_t>(h, 1));
  return true;
}
static bool g_parent(const clap_plugin_t *p, const clap_window_t *win) {
  Plugin *pl = self(p); Gui *g = pl->gui;
  if (!g || !win) return false;
  int w0 = g->winW, h0 = g->winH;
  if (!g->open((HWND)win->win32)) return false;
  if (g->winW != w0 || g->winH != h0) {   // our own DPI guess changed the size: ask the host to follow
    auto *hg = (const clap_host_gui_t *)pl->host->get_extension(pl->host, CLAP_EXT_GUI);
    if (hg && hg->request_resize) hg->request_resize(pl->host, g->winW, g->winH);
  }
  return true;
}
static bool g_transient(const clap_plugin_t *, const clap_window_t *) { return false; }
static void g_title(const clap_plugin_t *, const char *) {}
static bool g_show(const clap_plugin_t *p) { Gui *g = self(p)->gui; if (g && g->hwnd) ShowWindow(g->hwnd, SW_SHOW); return g != nullptr; }
static bool g_hide(const clap_plugin_t *p) { Gui *g = self(p)->gui; if (g && g->hwnd) ShowWindow(g->hwnd, SW_HIDE); return g != nullptr; }
static const clap_plugin_gui_t GUI_EXT = { g_supported, g_preferred, g_create, g_destroy, g_scale, g_size, g_can_resize,
                                           g_hints, g_adjust, g_set_size, g_parent, g_transient, g_title, g_show, g_hide };
