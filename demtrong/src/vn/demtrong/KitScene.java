package vn.demtrong;

import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Sân khấu có dàn trống chuyển động. Nhận trước các cú đánh (giờ tính theo đồng hồ âm thanh) để dùi kịp vung,
 * rồi cho trống nảy, chũm choẹ lắc đúng lúc tiếng vang ra loa. Không phụ thuộc View nên xem trước được trên máy tính.
 */
final class KitScene {
    private static final int KICK = 0, SNARE = 1, XSTICK = 2, TOMH = 3, TOML = 4, HHC = 5, HHO = 6, HHP = 7, RIDE = 8, CRASH = 9,
            CONGA = 10, CONGAM = 11, TUMBA = 12, BONGOH = 13, BONGOL = 14, SHAKER = 15, CLAVES = 16, GUIROL = 17, GUIROS = 18,
            COWBELL = 19, TAMB = 20;
    private static final String[] NAMES = {"kick", "snare", "xstick", "tomh", "toml", "hhc", "hho", "hhp", "ride", "crash",
            "conga", "congam", "tumba", "bongoh", "bongol", "shaker", "claves", "guirol", "guiros", "cowbell", "tamb"};
    private static final float[] POWER = {0, .38f, .68f, 1};
    /** Món nào chỉ hiện khi điệu có dùng. */
    private static final int[] HANGING = {SHAKER, CLAVES, GUIROL};

    /** Lò xo tắt dần; x là độ lệch hiện tại. */
    private static final class Spring {
        final float w, damp;
        float x, v;

        Spring(float hz, float ratio) {
            w = (float) (2 * Math.PI * hz);
            damp = 2 * ratio * w;
        }

        /** Giật một cái sao cho độ lệch lớn nhất xấp xỉ amount. */
        void hit(float amount) {
            v += amount * w;
        }

        boolean step(float dt) {
            for (float left = dt; left > 0; left -= .006f) {
                float h = Math.min(left, .006f);
                v += (-w * w * x - damp * v) * h;
                x += v * h;
            }
            return Math.abs(x) > .02f || Math.abs(v) > .02f * w;
        }
    }

    private static final class Planned {
        double sec;
        int kind, level;
    }

    /** Một cây dùi: vị trí đầu dùi, hướng về tay cầm, chiều dài nhìn thấy và độ nhấc. */
    private static final class Hand {
        final ArrayDeque<Planned> queue = new ArrayDeque<>();
        final float[] pose = new float[5], from = new float[5], goal = new float[5];
        Planned active;
        double start, last = -9;
        double lastPlanned = -9;
        boolean home = true;
    }

    private static final class Spark {
        float x, y, vx, vy, life, max, size;
    }

    private final int[] kindOf;
    private final int[] instOf = new int[NAMES.length];
    private final boolean calm;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF box = new RectF();
    private final Random rnd = new Random(7);

    /** Mọi ảnh đã vẽ sẵn cho một cỡ khung; dựng mất vài trăm ms nên làm ở luồng nền. */
    static final class Stage {
        final int w, h;
        final float dp, lip, scale, floorY;
        final KitArt art;
        final Bitmap backdrop, beam, rug;

        /** @param inset phần trên cùng bị thanh trạng thái và nút chế độ che */
        Stage(int w, int h, float dp, float inset, Typeface script) {
            this.w = w;
            this.h = h;
            this.dp = dp;
            lip = 30 * dp;
            float valance = inset + 14 * dp;
            floorY = h - lip - 9 * dp;
            scale = Math.max(.1f, Math.min((w - 8 * dp) / 372f, (floorY - valance + 4 * dp) / (KitArt.FLOOR - 24)));
            backdrop = KitArt.backdrop(w, h, dp, valance, floorY - 46 * scale);
            art = new KitArt(scale, script);
            beam = beam();
            rug = KitArt.rug((int) (w * .98f), (int) Math.ceil(30 * scale));
        }
    }

    private KitArt art;
    private Bitmap backdrop, beam, rug;
    private int w, h;
    private float dp = 1, lip, scale, floorY;

    private final Spring[] spring = new Spring[NAMES.length];
    private final float[] flash = new float[NAMES.length];       // sáng lên khi bị đánh, tắt dần
    private final float[] ring = new float[NAMES.length];        // vòng sóng lan trên mặt trống, 0..1, 1 là hết
    private final Spring crashTilt = new Spring(2.1f, .09f), rideTilt = new Spring(2.7f, .1f);
    private final ArrayDeque<Planned> plan = new ArrayDeque<>();
    private final Hand[] hands = {new Hand(), new Hand()};
    private int lastDrumHand;
    private double lastDrum = -9;
    private final List<Spark> sparks = new ArrayList<>();
    private final boolean[] used = new boolean[NAMES.length];
    private final float[] shown = new float[NAMES.length];
    private float camera, hatOpen = .6f, hatGoal = .6f, mood, moodGoal, pulse;
    private boolean latin, placed;
    private double clock = -1, offset;
    private int beats = 4, beat = -1;
    private boolean fill;
    private final float[] bulbs = new float[16];

    /** @param calm người dùng tắt hiệu ứng chuyển động: chỉ còn đèn sáng */
    KitScene(List<String> names, boolean calm) {
        this.calm = calm;
        kindOf = new int[names.size()];
        for (int k = 0; k < NAMES.length; k++) {
            instOf[k] = names.indexOf(NAMES[k]);
            if (instOf[k] < 0) throw new IllegalArgumentException("bộ trống thiếu " + NAMES[k]);
            kindOf[instOf[k]] = k;
            ring[k] = 1;
            boolean hang = k == SHAKER || k == CLAVES || k == GUIROL || k == COWBELL;
            spring[k] = k == KICK ? new Spring(8, .26f) : k == HHC ? new Spring(8, .16f) : hang ? new Spring(2.6f, .16f)
                    : k == TAMB ? new Spring(9, .14f) : new Spring(9, .24f);
        }
        for (int i = 0; i < 2; i++) {
            homePose(i, hands[i].pose);
            homePose(i, hands[i].from);
            homePose(i, hands[i].goal);
        }
    }

    // ---------------- Dữ liệu vào ----------------

    void use(Stage s) {
        w = s.w;
        h = s.h;
        dp = s.dp;
        lip = s.lip;
        scale = s.scale;
        floorY = s.floorY;
        art = s.art;
        backdrop = s.backdrop;
        beam = s.beam;
        rug = s.rug;
    }

    /** Cú đánh sẽ vang ở giây {@code sec} của đồng hồ âm thanh. Phải gọi theo thứ tự thời gian lên lịch. */
    void schedule(double sec, int inst, int level) {
        Planned p = new Planned();
        p.sec = sec;
        p.kind = kindOf[inst];
        p.level = Math.max(1, Math.min(3, level));
        plan.add(p);
        int hand = chooseHand(p);
        if (hand >= 0) {
            hands[hand].queue.add(p);
            hands[hand].lastPlanned = sec;
        }
    }

    void clearSchedule() {
        plan.clear();
        for (Hand t : hands) {
            t.queue.clear();
            t.lastPlanned = -9;
            if (t.active != null) {
                t.active = null;
                t.last = clock - .5;
            }
        }
        lastDrum = -9;
    }

    /** Nhạc cụ nào điệu này dùng tới; bộ gõ Latin chỉ bày ra khi cần. */
    void setUsed(boolean[] byInst) {
        latin = false;
        for (int k = 0; k < NAMES.length; k++) {
            used[k] = byInst[instOf[k]];
            if (k >= CONGA && k <= GUIROS && used[k]) latin = true;
        }
        used[GUIROL] |= used[GUIROS];
        if (!placed) {
            placed = true;
            camera = latin ? 1 : 0;
            for (int k = 0; k < NAMES.length; k++) shown[k] = used[k] ? 1 : 0;
        }
    }

    void setBeat(int beats, int beat, boolean fill) {
        this.beats = Math.max(1, Math.min(bulbs.length, beats));
        this.beat = beat;
        this.fill = fill;
    }

    /** Độ sáng của sân khấu, 0 là lúc nghỉ, 1 là điệp khúc. */
    void setMood(float m) {
        moodGoal = m;
    }

    /** Chạm vào món nào; trả về nhạc cụ trong bộ trống, -1 nếu chạm ra ngoài. */
    int touch(float px, float py) {
        if (art == null) return -1;
        float x = (px - originX()) / zoom(), y = (py - floorY) / zoom() + KitArt.FLOOR;
        int k = -1;
        if (near(x, y, KitArt.CRASH_X, KitArt.CRASH_Y, KitArt.CRASH_RX, 17)) k = CRASH;
        else if (near(x, y, KitArt.HAT_X, KitArt.HAT_Y, KitArt.HAT_RX + 4, 19)) k = HHC;
        else if (near(x, y, KitArt.RIDE_X, KitArt.RIDE_Y, KitArt.RIDE_RX, 18)) k = RIDE;
        else if (shown[COWBELL] > .5f && near(x, y, KitArt.BELL_X, KitArt.BELL_Y, 17, 16)) k = COWBELL;
        else if (inDrum(x, y, KitArt.SNARE_X, KitArt.SNARE_Y, KitArt.SNARE_RX, 32)) k = SNARE;
        else if (inDrum(x, y, KitArt.TOML_X, KitArt.TOML_Y, KitArt.TOML_RX, 72)) k = TOML;
        else if (inDrum(x, y, KitArt.TOMH_X, KitArt.TOMH_Y, KitArt.TOMH_RX, 34)) k = TOMH;
        else if (near(x, y, KitArt.KICK_X, KitArt.KICK_Y, KitArt.KICK_R + 8, KitArt.KICK_R + 8)) k = KICK;
        else if (camera > .5f) {
            if (inDrum(x, y, KitArt.BONGOH_X, KitArt.BONGOH_Y, KitArt.BONGOH_RX + 2, 24)) k = BONGOH;
            else if (inDrum(x, y, KitArt.BONGOL_X, KitArt.BONGOL_Y, KitArt.BONGOL_RX + 2, 24)) k = BONGOL;
            else if (inDrum(x, y, KitArt.CONGA_X, KitArt.CONGA_Y, KitArt.CONGA_RX + 4, 90)) k = CONGA;
            else if (inDrum(x, y, KitArt.TUMBA_X, KitArt.TUMBA_Y, KitArt.TUMBA_RX + 4, 96)) k = TUMBA;
            else for (int i = 0; i < HANGING.length; i++) {
                if (shown[HANGING[i]] > .5f && near(x, y, hangX(i), KitArt.RACK_Y + 26, 15, 28)) k = HANGING[i];
            }
        }
        return k < 0 ? -1 : instOf[k];
    }

    private static boolean near(float x, float y, float cx, float cy, float rx, float ry) {
        float a = (x - cx) / rx, b = (y - cy) / ry;
        return a * a + b * b <= 1;
    }

    private static boolean inDrum(float x, float y, float cx, float cy, float rx, float depth) {
        return Math.abs(x - cx) <= rx + 2 && y > cy - 14 && y < cy + depth;
    }

    /** Người dùng vừa chạm vào trống. */
    void tapped(int inst) {
        strike(kindOf[inst], 3);
    }

    // ---------------- Dùi ----------------

    private static boolean isDrum(int k) {
        return k == SNARE || k == TOMH || k == TOML;
    }

    /** Tay 0 là tay phải người đánh (bên trái khán giả): giữ nhịp trên hi-hat, ride. Dồn trống thì hai tay thay nhau. */
    private int chooseHand(Planned p) {
        int k = p.kind, hand;
        if (k == KICK || k == HHP || k >= CONGA && k != COWBELL) return -1;
        if (isDrum(k)) {
            hand = p.sec - lastDrum < .3 && p.sec > lastDrum + .01 ? 1 - lastDrumHand : k == SNARE ? 1 : 0;
        } else hand = k == XSTICK ? 1 : 0;
        if (p.sec - hands[hand].lastPlanned < .07) hand = 1 - hand;
        if (p.sec - hands[hand].lastPlanned < .07) return -1;
        if (isDrum(k)) {
            lastDrum = p.sec;
            lastDrumHand = hand;
        }
        return hand;
    }

    /** Lúc nghỉ, hai dùi gác chéo trên mặt snare. */
    private static void homePose(int hand, float[] o) {
        o[0] = KitArt.SNARE_X + (hand == 0 ? 27 : -27);
        o[1] = KitArt.SNARE_Y + (hand == 0 ? 3 : 2);
        o[2] = hand == 0 ? -169 : -12;
        o[3] = .82f;
        o[4] = 0;
    }

    private static void strikePose(int hand, int kind, float[] o) {
        float x, y;
        switch (kind) {
            case SNARE: x = KitArt.SNARE_X + (hand == 0 ? 6 : -4); y = KitArt.SNARE_Y - 1; break;
            case XSTICK: x = KitArt.SNARE_X + 16; y = KitArt.SNARE_Y + 1; break;
            case TOMH: x = KitArt.TOMH_X + (hand == 0 ? -7 : 7); y = KitArt.TOMH_Y; break;
            case TOML: x = KitArt.TOML_X + (hand == 0 ? 2 : 14); y = KitArt.TOML_Y - 1; break;
            case RIDE: x = KitArt.RIDE_X + 26; y = KitArt.RIDE_Y - 4; break;
            case CRASH: x = KitArt.CRASH_X - 34; y = KitArt.CRASH_Y - 3; break;
            case COWBELL: x = KitArt.BELL_X + 2; y = KitArt.BELL_Y - 7; break;
            default: x = KitArt.HAT_X - 18; y = KitArt.HAT_Y - 5;
        }
        o[0] = x;
        o[1] = y;
        float bx = (hand == 0 ? 214 : 262) - x, by = 8 - y;           // vai người đánh, khuất sau dàn trống
        if (kind == CRASH) by = -6;
        o[2] = (float) Math.toDegrees(Math.atan2(by, bx));
        o[3] = .66f + .28f * Math.abs((float) Math.cos(Math.toRadians(o[2])));
        o[4] = 0;
    }

    private void moveHand(int i, double now) {
        Hand t = hands[i];
        float[] p = t.pose;
        if (t.active == null && !t.queue.isEmpty()) {
            t.active = t.queue.poll();
            t.start = now;
            t.home = false;
            System.arraycopy(p, 0, t.from, 0, 5);
            strikePose(i, t.active.kind, t.goal);
        }
        if (t.active != null) {
            double at = t.active.sec + offset;
            float span = (float) (at - t.start), s = span <= .001f ? 1 : clamp((float) (now - t.start) / span);
            // nếu báo trước quá lâu thì đứng chờ, chỉ vung trong 0,2 giây cuối
            if (span > .2f) s = clamp(1 - (float) (at - now) / .2f);
            blend(t.from, t.goal, smooth(clamp(s / .72f)), p);
            float peak = (t.active.kind == XSTICK ? 13 : 12 + 24 * POWER[t.active.level]) * Math.min(1, Math.min(span, .2f) / .12f);
            p[4] = s < .5f ? mix(t.from[4], peak, smooth(s * 2)) : peak * (1 - (s * 2 - 1) * (s * 2 - 1));
            if (now >= at) {
                System.arraycopy(t.goal, 0, p, 0, 5);
                t.last = now;
                t.active = null;
            }
            return;
        }
        float since = (float) (now - t.last);
        if (since < .9f) p[4] = 11 * (1 - (float) Math.exp(-since / .05f));
        else if (!t.home) {
            t.home = true;
            t.start = now;
            System.arraycopy(p, 0, t.from, 0, 5);
            homePose(i, t.goal);
        } else {
            float s = smooth(clamp((float) (now - t.start) / .45f));
            blend(t.from, t.goal, s, p);
            p[4] = mix(t.from[4], 0, s) + 10 * (float) Math.sin(Math.PI * s) * (t.from[4] > 1 ? 1 : 0);
        }
    }

    private static void blend(float[] a, float[] b, float t, float[] o) {
        for (int i = 0; i < 4; i++) {
            float d = b[i] - a[i];
            if (i == 2) {
                while (d > 180) d -= 360;
                while (d < -180) d += 360;
            }
            o[i] = a[i] + d * t;
        }
    }

    // ---------------- Cú đánh ----------------

    private void strike(int k, int level) {
        float p = POWER[level];
        int f = k == CONGAM ? CONGA : k == XSTICK ? SNARE : k == GUIROS ? GUIROL : k == HHO || k == HHP ? HHC : k;
        flash[f] = Math.max(flash[f], k == XSTICK || k == HHC ? p * .5f : p);
        if (k != XSTICK) ring[f] = 0;
        float side = spring[f].x > 0 ? -1 : 1;
        switch (k) {
            case KICK:
                pulse = Math.max(pulse, p);
                spring[KICK].hit(3.6f * p);
                break;
            case HHC:
                hatGoal = 0;
                spring[HHC].hit(2.2f * p);
                break;
            case HHO:
                hatGoal = 1;
                spring[HHC].hit(5.5f * p);
                break;
            case HHP:
                hatGoal = 0;
                spring[HHC].hit(1.5f * p);
                break;
            case RIDE:
                rideTilt.hit(6 * p);
                break;
            case CRASH:
                crashTilt.hit(-17 * p);
                pulse = Math.max(pulse, p);
                burst(KitArt.CRASH_X - 20, KitArt.CRASH_Y - 2, (int) (16 * p), 1);
                break;
            case XSTICK:
                spring[SNARE].hit(.8f * p);
                break;
            case SHAKER:
                spring[k].hit(side * 13 * p);
                break;
            case CLAVES:
            case GUIROL:
            case GUIROS:
            case COWBELL:
                spring[f].hit(side * 9 * p);
                break;
            case TAMB:
                spring[k].hit(3.4f * p);
                break;
            default:
                spring[f].hit(4.4f * p);
                if (k == SNARE && level == 3) burst(KitArt.SNARE_X, KitArt.SNARE_Y - 3, 5, .6f);
        }
    }

    private void burst(float x, float y, int n, float force) {
        if (calm) return;
        for (int i = 0; i < n && sparks.size() < 70; i++) {
            Spark s = new Spark();
            double a = -Math.PI * (.1 + .8 * rnd.nextDouble());
            float v = (45 + 95 * rnd.nextFloat()) * force;
            s.x = x + (rnd.nextFloat() - .5f) * 34;
            s.y = y;
            s.vx = (float) Math.cos(a) * v;
            s.vy = (float) Math.sin(a) * v;
            s.life = s.max = .35f + .5f * rnd.nextFloat();
            s.size = 1.6f + 2.4f * rnd.nextFloat();
            sparks.add(s);
        }
    }

    // ---------------- Mỗi khung hình ----------------

    /**
     * @param now   giây theo đồng hồ hệ thống
     * @param heard giây theo đồng hồ âm thanh: tiếng đang vang ra loa
     * @return true nếu còn chuyển động, cần vẽ tiếp
     */
    boolean draw(Canvas c, double now, double heard) {
        if (art == null) return false;
        boolean moving = step(now, heard);

        c.drawBitmap(backdrop, 0, 0, null);
        beams(c);
        c.save();
        c.translate(originX(), floorY);
        c.scale(zoom(), zoom());
        c.translate(0, -KitArt.FLOOR);
        kit(c);
        c.restore();
        footlights(c);
        return moving;
    }

    private boolean step(double now, double heard) {
        float dt = clock < 0 ? 0 : (float) Math.min(.05, Math.max(0, now - clock));
        clock = now;
        // đồng hồ loa nhích theo từng gói nên hơi giật: bám từ từ, lệch xa mới nhảy hẳn
        double o = now - heard;
        offset = Math.abs(o - offset) > .04 ? o : offset + (o - offset) * .08;

        boolean moving = !plan.isEmpty();
        for (Iterator<Planned> it = plan.iterator(); it.hasNext(); ) {
            Planned p = it.next();
            double left = p.sec + offset - now;
            if (left <= 0) {
                it.remove();
                if (left > -.25) strike(p.kind, p.level);
            } else if (p.kind == HHP && left < .13) hatGoal = 1;
        }
        for (int i = 0; i < 2; i++) {
            moveHand(i, now);
            moving |= hands[i].active != null || now - hands[i].last < 1.6;
        }
        for (int k = 0; k < NAMES.length; k++) {
            moving |= spring[k].step(dt);
            flash[k] *= (float) Math.exp(-dt / (k == CRASH ? .4f : k == RIDE ? .22f : .12f));
            if (flash[k] < .01f) flash[k] = 0;
            ring[k] = Math.min(1, ring[k] + dt / .32f);
            float goal = used[k] ? 1 : 0;
            shown[k] = toward(shown[k], goal, dt / .3f);
            moving |= flash[k] > 0 || ring[k] < 1 || shown[k] != goal;
        }
        moving |= crashTilt.step(dt) | rideTilt.step(dt);
        hatOpen += (hatGoal - hatOpen) * (1 - (float) Math.exp(-dt / .03f));
        pulse *= (float) Math.exp(-dt / .16f);
        camera = toward(camera, latin ? 1 : 0, dt / .45f);
        mood += (moodGoal - mood) * (1 - (float) Math.exp(-dt / .35f));
        moving |= pulse > .01f || camera != (latin ? 1 : 0) || Math.abs(mood - moodGoal) > .01f || Math.abs(hatGoal - hatOpen) > .02f;
        for (int i = 0; i < bulbs.length; i++) {
            bulbs[i] = i == beat ? 1 : bulbs[i] * (float) Math.exp(-dt / .1f);
            if (bulbs[i] < .01f) bulbs[i] = 0;
            moving |= bulbs[i] > 0;
        }
        for (Iterator<Spark> it = sparks.iterator(); it.hasNext(); ) {
            Spark s = it.next();
            s.life -= dt;
            s.vy += 230 * dt;
            s.x += s.vx * dt;
            s.y += s.vy * dt;
            if (s.life <= 0) it.remove();
        }
        return moving || !sparks.isEmpty();
    }

    /** Pixel trên mỗi đơn vị vẽ; lùi máy ra khi có thêm bộ gõ Latin. */
    private float zoom() {
        return mix(scale, Math.min(scale, (w - 8 * dp) / 476f), smooth(camera));
    }

    private float originX() {
        return w / 2f - zoom() * mix(211, 161, smooth(camera));
    }

    private float hangX(int i) {
        int n = 0, at = 0;
        for (int j = 0; j < HANGING.length; j++) {
            if (!used[HANGING[j]]) continue;
            if (j < i) at++;
            n++;
        }
        return n < 2 ? -18 : -52 + 68f * at / (n - 1);
    }

    private void beams(Canvas c) {
        float energy = .34f + .4f * mood + (calm ? 0 : .22f * pulse);
        light.setBlendMode(BlendMode.PLUS);
        float[][] b = {{.06f, .34f, .8f}, {.5f, .5f, 1}, {.94f, .66f, .8f}};
        for (float[] q : b) {
            float x0 = w * q[0], x1 = w * q[1], len = floorY + 6 * dp;
            c.save();
            c.translate(x0, -8 * dp);
            c.rotate((float) Math.toDegrees(-Math.atan2(x1 - x0, len)));
            box.set(-w * .36f, 0, w * .36f, len * 1.02f);
            light.setAlpha(Math.round(255 * clamp(energy * q[2])));
            c.drawBitmap(beam, null, box, light);
            c.restore();
        }
        float pool = zoom() * 150 * (1 + .04f * pulse);
        light.setAlpha(Math.round(150 * clamp(energy)));
        box.set(w / 2f - pool * 1.35f, floorY - pool * .32f, w / 2f + pool * 1.35f, floorY + pool * .3f);
        c.drawBitmap(art.glow.bmp, null, box, light);
    }

    private static Bitmap beam() {
        int bw = 180, bh = 260;
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 1; i <= 26; i++) {                               // chồng nhiều tam giác mờ cho mép tan dần
            float u = i / 26f;
            Path q = new Path();
            q.moveTo(bw / 2f - 7 * u, 0);
            q.lineTo(bw / 2f + 7 * u, 0);
            q.lineTo(bw / 2f + 88 * u, bh);
            q.lineTo(bw / 2f - 88 * u, bh);
            q.close();
            p.setShader(new LinearGradient(0, 0, 0, bh, new int[]{0x0cffe2b0, 0x06ffcf90, 0x02ffc070}, new float[]{0, .55f, 1}, Shader.TileMode.CLAMP));
            c.drawPath(q, p);
        }
        return b;
    }

    private void put(Canvas c, KitArt.Sprite s, float alpha) {
        image.setAlpha(Math.round(255 * clamp(alpha)));
        c.drawBitmap(s.bmp, null, s.box, image);
    }

    private void kit(Canvas c) {
        float lat = smooth(camera), left = mix(20, -80, lat);
        image.setAlpha(255);
        box.set(left, KitArt.FLOOR - 15, 402, KitArt.FLOOR + 14);
        c.drawBitmap(rug, null, box, image);

        put(c, art.stands, 1);
        cymbal(c, art.ride, KitArt.RIDE_X, KitArt.RIDE_Y, rideTilt.x);
        shine(c, RIDE, KitArt.RIDE_X + 20, KitArt.RIDE_Y - 2, 46, 15);
        cymbal(c, art.crash, KitArt.CRASH_X, KitArt.CRASH_Y, crashTilt.x);
        shine(c, CRASH, KitArt.CRASH_X, KitArt.CRASH_Y, 74, 34);
        drum(c, art.tomh, TOMH, KitArt.TOMH_X, KitArt.TOMH_Y, KitArt.TOMH_RX, KitArt.TOMH_RY, 1);
        if (lat > 0) {
            c.save();
            c.translate(-60 * (1 - lat), 0);
            put(c, art.latinStands, lat);
            KitArt.Sprite[] hanging = {art.shaker, art.claves, art.guiro};
            for (int i = 0; i < hanging.length; i++) hang(c, hanging[i], HANGING[i], hangX(i), lat);
            drum(c, art.bongol, BONGOL, KitArt.BONGOL_X, KitArt.BONGOL_Y, KitArt.BONGOL_RX, KitArt.BONGOL_RY, lat);
            drum(c, art.bongoh, BONGOH, KitArt.BONGOH_X, KitArt.BONGOH_Y, KitArt.BONGOH_RX, KitArt.BONGOH_RY, lat);
            drum(c, art.tumba, TUMBA, KitArt.TUMBA_X, KitArt.TUMBA_Y, KitArt.TUMBA_RX, KitArt.TUMBA_RY, lat);
            drum(c, art.conga, CONGA, KitArt.CONGA_X, KitArt.CONGA_Y, KitArt.CONGA_RX, KitArt.CONGA_RY, lat);
            c.restore();
        }
        kick(c);
        if (shown[COWBELL] > 0) {
            c.save();
            c.rotate(spring[COWBELL].x, KitArt.BELL_X + 12, KitArt.BELL_Y + 22);
            put(c, art.cowbell, shown[COWBELL]);
            c.restore();
            shine(c, COWBELL, KitArt.BELL_X, KitArt.BELL_Y, 24, 20);
        }
        drum(c, art.toml, TOML, KitArt.TOML_X, KitArt.TOML_Y, KitArt.TOML_RX, KitArt.TOML_RY, 1);
        drum(c, art.snare, SNARE, KitArt.SNARE_X, KitArt.SNARE_Y, KitArt.SNARE_RX, KitArt.SNARE_RY, 1);
        hat(c);
        for (int i = 0; i < 2; i++) stick(c, hands[i].pose);

        light.setBlendMode(BlendMode.PLUS);
        for (Spark s : sparks) {
            light.setAlpha(Math.round(255 * clamp(s.life / s.max)));
            box.set(s.x - s.size, s.y - s.size, s.x + s.size, s.y + s.size);
            c.drawBitmap(art.glow.bmp, null, box, light);
        }
    }

    private void cymbal(Canvas c, KitArt.Sprite s, float x, float y, float tilt) {
        if (calm) tilt = 0;
        c.save();
        c.translate(x, y);
        c.rotate(tilt);
        c.scale(1, 1 + Math.abs(tilt) * .022f);                       // nghiêng về phía khán giả thì lộ mặt nhiều hơn
        c.translate(-x, -y);
        put(c, s, 1);
        c.restore();
    }

    private void shine(Canvas c, int k, float x, float y, float rx, float ry) {
        if (flash[k] <= 0) return;
        light.setBlendMode(BlendMode.PLUS);
        light.setAlpha(Math.round(190 * flash[k]));
        box.set(x - rx, y - ry, x + rx, y + ry);
        c.drawBitmap(art.glow.bmp, null, box, light);
    }

    private void drum(Canvas c, KitArt.Sprite s, int k, float x, float y, float rx, float ry, float alpha) {
        float d = calm ? 0 : spring[k].x;
        c.save();
        c.translate(0, d);
        put(c, s, alpha);
        light.setBlendMode(BlendMode.PLUS);
        if (flash[k] > 0) {
            light.setAlpha(Math.round(170 * flash[k]));
            box.set(x - rx * 1.25f, y - ry * 1.5f, x + rx * 1.25f, y + ry * 1.5f);
            c.drawBitmap(art.glow.bmp, null, box, light);
        }
        if (ring[k] < 1) {
            float r = .15f + .8f * ring[k];
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.6f * (1 - ring[k]) + .4f);
            paint.setColor(Math.round(200 * (1 - ring[k])) << 24 | 0xc9862a);
            c.drawOval(x - rx * r, y - ry * r, x + rx * r, y + ry * r, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        c.restore();
    }

    private void kick(Canvas c) {
        float d = calm ? 0 : spring[KICK].x, x = KitArt.KICK_X, y = KitArt.KICK_Y;
        c.save();
        c.scale(1 + d * .006f, 1 + d * .006f, x, KitArt.FLOOR);
        put(c, art.kick, 1);
        c.save();
        c.scale(1 + d * .017f, 1 + d * .017f, x, y);                  // mặt trống phồng ra
        put(c, art.logo, 1);
        c.restore();
        if (flash[KICK] > 0) {
            float r = KitArt.KICK_R * 1.15f;
            light.setBlendMode(BlendMode.PLUS);
            light.setAlpha(Math.round(120 * flash[KICK]));
            box.set(x - r, y - r, x + r, y + r);
            c.drawBitmap(art.glow.bmp, null, box, light);
        }
        if (ring[KICK] < 1) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3 * (1 - ring[KICK]) + .5f);
            paint.setColor(Math.round(150 * (1 - ring[KICK])) << 24 | 0xd9a441);
            c.drawCircle(x, y, KitArt.KICK_R * (.2f + .74f * ring[KICK]), paint);
            paint.setStyle(Paint.Style.FILL);
        }
        c.restore();
    }

    private void hat(Canvas c) {
        float t = calm ? 0 : spring[HHC].x;
        put(c, art.hatLow, 1);
        c.save();
        c.translate(0, -1 - 6 * hatOpen);
        c.rotate(t * (.35f + .65f * hatOpen), KitArt.HAT_X, KitArt.HAT_Y);
        put(c, art.hatTop, 1);
        c.restore();
        shine(c, HHC, KitArt.HAT_X - 8, KitArt.HAT_Y - 2, 36, 14);
        if (shown[TAMB] > 0) {
            c.save();
            c.translate(0, calm ? 0 : spring[TAMB].x);
            put(c, art.tamb, shown[TAMB]);
            c.restore();
            shine(c, TAMB, KitArt.HAT_X, 84, 26, 13);
        }
    }

    private void hang(Canvas c, KitArt.Sprite s, int k, float x, float alpha) {
        if (shown[k] <= 0) return;
        c.save();
        c.translate(x, KitArt.RACK_Y);
        c.rotate(calm ? 0 : spring[k].x);
        put(c, s, shown[k] * alpha);
        shine(c, k, 0, 27, 22, 24);
        c.restore();
    }

    private void stick(Canvas c, float[] p) {
        float len = 78 * p[3], a = p[2], lift = calm ? 0 : p[4];
        double r = Math.toRadians(a);
        float hx = p[0] + len * (float) Math.cos(r), hy = p[1] + len * (float) Math.sin(r) - lift * .3f;
        a += (Math.cos(r) >= 0 ? 1 : -1) * lift * .75f;
        c.save();
        c.translate(hx, hy);
        c.rotate(a);
        c.translate(-len, 0);
        c.scale(p[3], 1.3f);
        put(c, art.stick, 1);
        c.restore();
    }

    /** Mép sân khấu và hàng đèn chân: mỗi bóng là một phách. */
    private void footlights(Canvas c) {
        float top = h - lip, y = h - lip * .5f;
        paint.setShader(null);
        paint.setColor(0xff1b0b0a);
        c.drawRect(0, top, w, h, paint);
        paint.setColor(0xff8a5a2a);
        c.drawRect(0, top, w, top + 1.6f * dp, paint);
        paint.setColor(0xff3a1c10);
        c.drawRect(0, top + 1.6f * dp, w, top + 4 * dp, paint);
        float gap = Math.min(46 * dp, (w - 40 * dp) / beats), x = w / 2f - gap * (beats - 1) / 2;
        for (int i = 0; i < beats; i++, x += gap) {
            float on = Math.max(bulbs[i], fill && beat >= 0 ? .28f : 0), r = (i == 0 ? 7.5f : 5.8f) * dp;
            paint.setColor(0xff5a3a18);
            c.drawCircle(x, y, r + 1.8f * dp, paint);
            paint.setColor(KitArt.mix(0xff33201a, 0xffffe9b8, on));
            c.drawCircle(x, y, r, paint);
            paint.setColor(KitArt.mix(0xff6b4a35, 0xffffffff, on));
            c.drawCircle(x - r * .3f, y - r * .35f, r * .28f, paint);
            if (on > 0) {
                float g = r * (2.6f + 1.6f * on);
                light.setBlendMode(BlendMode.PLUS);
                light.setAlpha(Math.round(235 * on));
                box.set(x - g, y - g, x + g, y + g);
                c.drawBitmap(art.glow.bmp, null, box, light);
            }
        }
    }

    // ---------------- Số học ----------------

    private static float clamp(float v) {
        return Math.max(0, Math.min(1, v));
    }

    private static float smooth(float t) {
        return t * t * (3 - 2 * t);
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float toward(float v, float goal, float step) {
        return v < goal ? Math.min(goal, v + step) : Math.max(goal, v - step);
    }
}
