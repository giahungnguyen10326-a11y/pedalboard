package vn.demtrong;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Người đánh trống: chạy theo đồng hồ mẫu âm thanh, tự dồn trống khi chuyển đoạn.
 * Không phụ thuộc Android nên chạy thử được trên máy tính (test/EngineTest.java).
 */
final class Engine {
    static final int SR = 48000;
    static final int INTRO = Style.INTRO, VERSE = Style.VERSE, CHORUS = Style.CHORUS, ENDING = 3;
    static final int IDLE = 0, COUNT = 1, PLAY = 2, TAIL = 3;
    static final int NONE = -1;

    /** Một đoạn của bài: loại đoạn và số ô nhịp. */
    static final class Part {
        int section, bars;

        Part(int section, int bars) {
            this.section = section;
            this.bars = bars;
        }
    }

    /** Ảnh chụp trạng thái tại một phách, để màn hình hiện đúng lúc tai nghe thấy. */
    static final class Beat {
        long frame;
        int phase, section, part, bar, beat, beats;
        boolean fill;
    }

    /** Một cú đánh đã lên lịch; frame là lúc vang ra loa, thường còn ở tương lai để màn hình kịp vung dùi. */
    static final class Hit {
        long frame;
        int inst, level;
    }

    private static final int LOOK = SR * 14 / 100;       // trễ cố định 140 ms: đủ cho mẫu lấy đà và cho dùi trên màn hình vung tới
    private static final float[] SECTION_GAIN = {0.72f, 0.82f, 1f, 1f};
    private static final float MASTER = 2.0f;

    private static final class Voice {
        boolean on;
        int inst, pos, len, delay, choke;                // choke: số khung nữa thì bị chặn tiếng, 0 = không
        float gain, fade, fadeStep;
        long age;

        void begin(int inst, int pos, int len, int delay, float gain, long now) {
            on = true;
            this.inst = inst;
            this.pos = pos;
            this.len = len;
            this.delay = delay;
            this.gain = gain;
            choke = 0;
            fade = 1;
            fadeStep = 0;
            age = now;
        }
    }

    private final Kit kit;
    private final List<Style.Fill> fills;
    private final Random rnd;
    private final Voice[] voices = new Voice[64];
    private final int[][] lastTake;
    private final int hhc, hho, hhp, crash, kick, xstick;
    private final Beat[] beats = new Beat[64];
    private int beatCount;
    private final Hit[] hits = new Hit[128];
    private int hitCount;
    private float[] mix = new float[0];

    private Style style, nextStyle;
    private double bpm, nextBpm;
    private int phase = IDLE, section, step, bar, part;
    private List<Part> song;                             // null = tự bấm chuyển đoạn
    private int target = NONE, targetPart = NONE;        // đoạn sẽ chuyển sang sau câu dồn
    private boolean deferred, asked;                     // có lệnh chờ; deferred = để đầu ô nhịp sau
    private Style.Fill fill;
    private int fillStart;
    private int lastFill = -1;
    private long frame;
    private double nextStep;
    private long tailEnd;

    Engine(Kit kit, List<Style.Fill> fills, Style first, long seed) {
        this.kit = kit;
        this.fills = fills;
        this.style = first;
        this.bpm = first.bpm;
        rnd = new Random(seed);
        for (int i = 0; i < voices.length; i++) voices[i] = new Voice();
        for (int i = 0; i < beats.length; i++) beats[i] = new Beat();
        for (int i = 0; i < hits.length; i++) hits[i] = new Hit();
        lastTake = new int[kit.names.size()][4];
        hhc = kit.names.indexOf("hhc");
        hho = kit.names.indexOf("hho");
        hhp = kit.names.indexOf("hhp");
        crash = kit.names.indexOf("crash");
        kick = kit.names.indexOf("kick");
        xstick = kit.names.indexOf("xstick");
    }

    // ---------------- Lệnh từ màn hình ----------------

    /** Đổi điệu và tempo; đang chơi thì chờ đến đầu ô nhịp sau. */
    synchronized void setStyle(Style s, int bpm) {
        nextStyle = s;
        nextBpm = bpm;
        if (phase != PLAY) takeStyle();
    }

    private void takeStyle() {
        if (nextStyle == null) return;
        style = nextStyle;
        bpm = nextBpm;
        nextStyle = null;
    }

    synchronized void setBpm(int v) {
        if (nextStyle != null) nextBpm = v;
        else bpm = v;
    }

    /** Bắt đầu từ một đoạn, có gõ dùi đếm vào một ô nhịp. */
    synchronized void start(int section) {
        song = null;
        begin(section, 0);
    }

    synchronized void startSong(List<Part> parts, int from) {
        song = new ArrayList<>(parts);
        begin(song.get(from).section, from);
    }

    private void begin(int section, int part) {
        for (Voice v : voices) if (v.on) fadeOut(v, 0.05f);
        takeStyle();
        this.section = section;
        this.part = part;
        phase = COUNT;
        step = 0;
        bar = 0;
        target = targetPart = NONE;
        fill = null;
        deferred = asked = false;
        nextStep = frame + SR / 10;
    }

    /** Sửa bố cục bài khi đang chơi: có hiệu lực từ ô nhịp sau. */
    synchronized void updateSong(List<Part> parts) {
        if (song == null) return;
        song = new ArrayList<>(parts);
        if (part >= song.size()) part = song.size() - 1;
        if (targetPart >= song.size()) target = targetPart = NONE;
    }

    /** Dồn trống rồi chuyển sang đoạn khác. Bấm lại đoạn đang chơi để huỷ lệnh chờ. */
    synchronized void go(int section) {
        if (phase == COUNT) this.section = section;
        if (phase != PLAY) return;
        if (section == this.section && song == null) {
            target = NONE;
            if (fill == null) asked = deferred = false;
            return;
        }
        request(section, NONE);
    }

    synchronized void goPart(int index) {
        if (song == null || index < 0 || index >= song.size()) return;
        if (phase == COUNT) {
            part = index;
            section = song.get(index).section;
        } else if (phase == PLAY) request(song.get(index).section, index);
    }

    synchronized void drumFill() {
        if (phase == PLAY && target == NONE && fill == null) {
            asked = true;
        }
    }

    synchronized void end() {
        if (phase == COUNT) stop();
        else if (phase == PLAY) request(ENDING, NONE);
    }

    private void request(int section, int part) {
        target = section;
        targetPart = part;
        if (fill == null) asked = true;                  // đang dồn sẵn rồi thì chỉ đổi đích
    }

    synchronized void stop() {
        for (Voice v : voices) if (v.on) fadeOut(v, 0.25f);
        phase = IDLE;
        target = targetPart = NONE;
        fill = null;
        mark(0, 0);
    }

    synchronized int phase() {
        return phase;
    }

    synchronized int pendingSection() {
        return target;
    }

    synchronized int pendingPart() {
        return targetPart;
    }

    /** Im lặng hoàn toàn: có thể tạm ngừng đường ra loa. */
    synchronized boolean silent() {
        if (phase != IDLE) return false;
        for (Voice v : voices) if (v.on) return false;
        return true;
    }

    /** Phách mới nhất đã vang lên tính đến khung âm thanh đã cho; false nếu chưa có. */
    synchronized boolean beatAt(long heard, Beat out) {
        for (int i = beatCount - 1; i >= 0 && i > beatCount - beats.length; i--) {
            Beat b = beats[i % beats.length];
            if (b.frame <= heard) {
                out.frame = b.frame;
                out.phase = b.phase;
                out.section = b.section;
                out.part = b.part;
                out.bar = b.bar;
                out.beat = b.beat;
                out.beats = b.beats;
                out.fill = b.fill;
                return true;
            }
        }
        return false;
    }

    List<String> kitNames() {
        return kit.names;
    }

    /** Tổng số cú đánh đã lên lịch từ đầu; dùng với {@link #hit}. */
    synchronized int hitCount() {
        return hitCount;
    }

    /** Cú đánh thứ index; false nếu đã quá cũ. */
    synchronized boolean hit(int index, Hit out) {
        if (index < 0 || index >= hitCount || hitCount - index > hits.length) return false;
        Hit h = hits[index % hits.length];
        out.frame = h.frame;
        out.inst = h.inst;
        out.level = h.level;
        return true;
    }

    /** Người dùng chạm vào trống trên màn hình: kêu ngay, không chờ nhịp. */
    synchronized void tap(int inst) {
        int level = kit.nearestLayer(inst, 3);
        Kit.Take t = kit.takes(inst, level).get(0);
        int skip = Math.max(0, t.anchor - SR / 500);
        Voice v = freeVoice();
        v.begin(inst, t.pos + skip, t.len - skip, 0, 0.9f, frame);
    }

    // ---------------- Dựng âm thanh ----------------

    /** Ghi {@code frames} khung stereo 16 bit vào {@code out}. */
    synchronized void render(short[] out, int frames) {
        if (mix.length < frames * 2) mix = new float[frames * 2];
        java.util.Arrays.fill(mix, 0, frames * 2, 0f);
        int done = 0;
        while (done < frames) {
            int n = frames - done;
            if (phase == COUNT || phase == PLAY) {
                long wait = (long) Math.ceil(nextStep) - frame;
                if (wait <= 0) {
                    playStep();
                    continue;
                }
                n = (int) Math.min(n, wait);
            } else if (phase == TAIL && frame >= tailEnd) {
                phase = IDLE;
                mark(0, 0);
            }
            mixVoices(done, n);
            done += n;
            frame += n;
        }
        for (int i = 0; i < frames * 2; i++) out[i] = (short) (soft(mix[i] * MASTER) * 32767f);
    }

    /** Thẳng đến 0,75 rồi cong dần tới 1, để tiếng snare và crash chồng nhau không bị vỡ. */
    static float soft(float x) {
        float a = Math.abs(x);
        if (a <= 0.75f) return x;
        float y = 0.75f + 0.25f * (float) Math.tanh((a - 0.75f) / 0.25f);
        return x < 0 ? -y : y;
    }

    private void mixVoices(int at, int n) {
        final short[] pcm = kit.pcm;
        for (Voice v : voices) {
            if (!v.on) continue;
            if (v.choke > 0) {
                v.choke = Math.max(0, v.choke - n);
                if (v.choke == 0) fadeOut(v, 0.06f);
            }
            int i = at, end = at + n;
            if (v.delay > 0) {
                int d = Math.min(v.delay, n);
                v.delay -= d;
                i += d;
            }
            int m = Math.min(end - i, v.len);
            float g = v.gain / 32768f;
            int p = v.pos * 2, o = i * 2;
            if (v.fadeStep == 0) {
                for (int k = 0; k < m; k++) {
                    mix[o++] += pcm[p++] * g;
                    mix[o++] += pcm[p++] * g;
                }
            } else {
                for (int k = 0; k < m; k++) {
                    v.fade -= v.fadeStep;
                    if (v.fade <= 0) {
                        v.on = false;
                        break;
                    }
                    mix[o++] += pcm[p++] * g * v.fade;
                    mix[o++] += pcm[p++] * g * v.fade;
                }
            }
            v.pos += m;
            v.len -= m;
            if (v.len <= 0) v.on = false;
        }
    }

    private static void fadeOut(Voice v, float seconds) {
        if (v.delay > 0) v.on = false;
        else if (v.fadeStep == 0) v.fadeStep = 1f / (seconds * SR);
    }

    // ---------------- Đánh từng ô ----------------

    private void playStep() {
        if (phase == COUNT) {
            countStep();
            return;
        }
        if (step == 0 && !barStart()) return;
        if (asked && !deferred) planAsked();

        int perBar = style.stepsPerBar();
        boolean filling = fill != null && step >= fillStart;
        if (step % style.res == 0) mark(step / style.res, bar);

        double dur = SR * 60.0 / bpm / style.res;
        double late = style.res == 4 && step % 2 == 1 ? style.swing / 100.0 * dur / 3 : 0;
        Style.Pattern p = filling ? fill.pattern : groove();
        int at = filling ? step - fillStart : step + (bar % 2) * perBar;
        for (int i = 0; i < p.hits.length; i++) {
            byte[] row = p.hits[i];
            if (row == null) continue;
            int v = row[at % row.length];
            if (v > 0) hit(i, v, late, SECTION_GAIN[section]);
        }

        // Bài chậm: câu dồn cuối cùng chậm dần lại trước nốt kết.
        if (filling && target == ENDING && bpm <= 105) {
            double x = (step - fillStart + 1.0) / (perBar - fillStart);
            dur *= 1 + 0.4 * x * x;
        }
        nextStep += dur;
        if (++step >= perBar) step = 0;
    }

    private Style.Pattern groove() {
        Style.Pattern var = style.variation[section];
        return var != null && bar % 4 == 3 ? var : style.main[section];
    }

    private void countStep() {
        int perBar = style.stepsPerBar();
        // Nhịp 6/8 đếm đủ 6 móc đơn, các nhịp khác đếm theo phách.
        int every = style.beats == 2 ? 1 : style.res;
        if (step % every == 0) {
            hit(xstick, step % style.res == 0 ? 3 : 2, 0, 0.9f);
            mark(step / every, 0);
        }
        nextStep += SR * 60.0 / bpm / style.res;
        if (++step >= perBar) {
            step = 0;
            bar = -1;
            phase = PLAY;
        }
    }

    /** Đầu ô nhịp: chuyển đoạn nếu đến lúc, rồi quyết định ô nhịp này có câu dồn không. */
    private boolean barStart() {
        boolean first = bar < 0, landed = fill != null;
        bar++;
        fill = null;
        takeStyle();
        if (landed && target != NONE) {
            if (target == ENDING) {
                finish();
                return false;
            }
            section = target;
            if (song != null) part = targetPart;
            target = targetPart = NONE;
            bar = 0;
            hit(crash, section == CHORUS ? 3 : 2, 0, SECTION_GAIN[section]);
        } else if (landed && section == CHORUS || first && section == CHORUS) {
            hit(crash, 2, 0, 0.8f);
        }

        boolean big = deferred || asked;
        deferred = asked = false;
        if (song != null && target == NONE && bar >= song.get(part).bars - 1) {
            boolean last = part + 1 >= song.size();
            target = last ? ENDING : song.get(part + 1).section;
            targetPart = last ? NONE : part + 1;
            big = true;
        }
        if (big || bar % 8 == 7) plan(big, style.beats);
        return true;
    }

    /** Lệnh vừa bấm: dồn ngay trong ô nhịp này nếu còn đủ phách, không thì để ô nhịp sau. */
    private void planAsked() {
        int left = style.beats - (step + style.res - 1) / style.res;
        fill = null;
        if (left >= 1 && plan(true, left)) asked = false;
        else deferred = true;
    }

    private boolean plan(boolean big, int maxBeats) {
        int most = Math.min(maxBeats, bpm >= 110 ? 4 : 2);
        if (style.beats == 2 && !big) most = 1;
        int count = 0, pick = -1;
        // Câu dài trước; không vừa thì lấy câu ngắn. Tránh lặp lại câu vừa đánh.
        for (int pass = big && most >= 2 ? 0 : 1; pass < 2 && pick < 0; pass++) {
            for (int i = 0; i < fills.size(); i++) {
                Style.Fill f = fills.get(i);
                if (!f.family.equals(style.family) || f.beats > most || (pass == 0) != (f.beats >= 2)) continue;
                if (i == lastFill) continue;
                if (rnd.nextInt(++count) == 0) pick = i;
            }
        }
        if (pick < 0) return false;
        lastFill = pick;
        fill = fills.get(pick);
        fillStart = (style.beats - fill.beats) * style.res;
        return true;
    }

    private void finish() {
        boolean soft = bpm <= 90;
        hit(kick, soft ? 2 : 3, 0, 1f);
        hit(crash, soft ? 2 : 3, 0, 1f);
        section = ENDING;
        target = targetPart = NONE;
        phase = TAIL;
        tailEnd = frame + LOOK + (long) (SR * 3.5);
        mark(0, 0);
    }

    private void hit(int inst, int level, double late, float gain) {
        int layer = kit.nearestLayer(inst, level);
        List<Kit.Take> takes = kit.takes(inst, layer);
        int k = rnd.nextInt(takes.size());
        if (k == lastTake[inst][layer] && takes.size() > 1) k = (k + 1) % takes.size();
        lastTake[inst][layer] = k;
        Kit.Take t = takes.get(k);

        double jitter = Math.max(-2, Math.min(2, rnd.nextGaussian())) * SR * 0.002;
        int delay = (int) Math.max(0, LOOK + late + jitter - t.anchor);
        if (inst == hhc || inst == hhp || inst == hho) {
            for (Voice v : voices) if (v.on && v.inst == hho && v.choke == 0) v.choke = delay + 1;
        }
        float g = gain * Kit.layerGain(level, layer) * (float) Math.pow(10, rnd.nextGaussian() * 0.05);
        freeVoice().begin(inst, t.pos, t.len, delay, g, frame);

        Hit h = hits[hitCount % hits.length];
        hitCount++;
        h.frame = frame + delay + t.anchor;
        h.inst = inst;
        h.level = level;
    }

    /** Một giọng đang rảnh, hết thì lấy lại giọng cũ nhất. */
    private Voice freeVoice() {
        Voice v = voices[0];
        for (Voice c : voices) {
            if (!c.on) return c;
            if (c.age < v.age) v = c;
        }
        return v;
    }

    private void mark(int beat, int bar) {
        Beat b = beats[beatCount % beats.length];
        beatCount++;
        b.frame = frame + (phase == IDLE ? 0 : LOOK);
        b.phase = phase;
        b.section = section;
        b.part = part;
        b.bar = bar;
        b.beat = beat;
        b.beats = phase == COUNT && style.beats == 2 ? 6 : style.beats;
        b.fill = fill != null && step >= fillStart;
    }
}
