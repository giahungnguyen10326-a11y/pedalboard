package vn.demtrong;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.Random;

/**
 * Hình vẽ tĩnh của sân khấu và từng món trong dàn trống. Mỗi món vẽ một lần thành ảnh rồi
 * {@link KitScene} chỉ việc di chuyển, nên màn hình chạy mượt. Toạ độ theo khung 400 đơn vị, nhìn từ khán giả.
 */
final class KitArt {
    static final class Sprite {
        Bitmap bmp;
        final RectF box = new RectF();
    }

    private interface Draw {
        void on(Canvas c);
    }

    static final int GOLD = 0xffe9b44c, IVORY = 0xfffbf1e2;
    private static final int[] SHELL = {0xff05343b, 0xff0d747b, 0xff6fded8, 0xff22a7a9, 0xff0f7a80, 0xff07444b, 0xff0c5f66};
    private static final float[] SHELL_AT = {0, .13f, .29f, .42f, .68f, .92f, 1};
    private static final int[] CHROME = {0xff56646c, 0xffdfe8ec, 0xffffffff, 0xff8b9aa3, 0xffc9d4d9, 0xff5d6b74, 0xff93a2aa};
    private static final float[] CHROME_AT = {0, .14f, .3f, .46f, .66f, .9f, 1};
    private static final int[] WOOD = {0xff5b2a10, 0xffa9622a, 0xffe9ad66, 0xffc07a38, 0xff8a4a1c, 0xff4c210c};
    private static final float[] WOOD_AT = {0, .16f, .34f, .5f, .8f, 1};

    // Vị trí từng món; KitScene dùng lại để đặt dùi, vệt sáng và vùng chạm
    static final float KICK_X = 200, KICK_Y = 180, KICK_R = 64;
    static final float SNARE_X = 296, SNARE_Y = 142, SNARE_RX = 38, SNARE_RY = 10.5f;
    static final float TOMH_X = 212, TOMH_Y = 82, TOMH_RX = 35, TOMH_RY = 10.5f;
    static final float TOML_X = 98, TOML_Y = 150, TOML_RX = 43, TOML_RY = 12;
    static final float HAT_X = 354, HAT_Y = 110, HAT_RX = 35, HAT_RY = 7;
    static final float RIDE_X = 92, RIDE_Y = 62, RIDE_RX = 58, RIDE_RY = 12.5f;
    static final float CRASH_X = 306, CRASH_Y = 46, CRASH_RX = 50, CRASH_RY = 11;
    static final float TUMBA_X = -40, TUMBA_Y = 152, TUMBA_RX = 23, TUMBA_RY = 7;
    static final float CONGA_X = 18, CONGA_Y = 160, CONGA_RX = 20, CONGA_RY = 6.2f;
    static final float BONGOL_X = -34, BONGOL_Y = 100, BONGOL_RX = 16, BONGOL_RY = 4.8f;
    static final float BONGOH_X = 0, BONGOH_Y = 100, BONGOH_RX = 13, BONGOH_RY = 4;
    static final float BELL_X = 151, BELL_Y = 104;
    static final float RACK_Y = 26, RACK_1 = -40, RACK_2 = 4;
    static final float FLOOR = 250;

    final Sprite stands, latinStands, ride, crash, hatTop, hatLow, tamb, toml, snare, tomh, kick,
            tumba, conga, bongol, bongoh, cowbell, shaker, claves, guiro, stick, glow, logo;
    private final float k;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    /**
     * @param pixelsPerUnit độ phân giải của ảnh
     * @param script        chữ viết tay cho mặt trống lớn
     */
    KitArt(float pixelsPerUnit, Typeface script) {
        k = pixelsPerUnit;
        stands = sprite(30, 20, 400, 262, this::stands);
        latinStands = sprite(-76, 16, 60, 262, this::latinStands);
        ride = sprite(RIDE_X - 62, RIDE_Y - 20, RIDE_X + 62, RIDE_Y + 18, c -> cymbal(c, RIDE_X, RIDE_Y, RIDE_RX, RIDE_RY, 1));
        crash = sprite(CRASH_X - 54, CRASH_Y - 18, CRASH_X + 54, CRASH_Y + 16, c -> cymbal(c, CRASH_X, CRASH_Y, CRASH_RX, CRASH_RY, 1));
        hatTop = sprite(HAT_X - 38, HAT_Y - 14, HAT_X + 38, HAT_Y + 12, c -> cymbal(c, HAT_X, HAT_Y, HAT_RX, HAT_RY, .9f));
        hatLow = sprite(HAT_X - 38, HAT_Y - 14, HAT_X + 38, HAT_Y + 16, this::hatLow);
        tamb = sprite(HAT_X - 22, 74, HAT_X + 22, 94, this::tambourine);
        toml = sprite(TOML_X - 50, TOML_Y - 16, TOML_X + 50, TOML_Y + 86, c -> drum(c, TOML_X, TOML_Y, TOML_RX, TOML_RY, 64, 5, 3));
        snare = sprite(SNARE_X - 45, SNARE_Y - 15, SNARE_X + 45, SNARE_Y + 42, c -> drum(c, SNARE_X, SNARE_Y, SNARE_RX, SNARE_RY, 25, 5, 11));
        tomh = sprite(TOMH_X - 41, TOMH_Y - 15, TOMH_X + 41, TOMH_Y + 58, c -> drum(c, TOMH_X, TOMH_Y, TOMH_RX, TOMH_RY, 38, 4, 7));
        kick = sprite(KICK_X - 76, KICK_Y - 76, KICK_X + 76, KICK_Y + 76, this::kick);
        tumba = sprite(TUMBA_X - 32, TUMBA_Y - 12, TUMBA_X + 32, TUMBA_Y + 108, c -> conga(c, TUMBA_X, TUMBA_Y, TUMBA_RX, TUMBA_RY, 94));
        conga = sprite(CONGA_X - 28, CONGA_Y - 11, CONGA_X + 28, CONGA_Y + 100, c -> conga(c, CONGA_X, CONGA_Y, CONGA_RX, CONGA_RY, 88));
        bongol = sprite(BONGOL_X - 21, BONGOL_Y - 8, BONGOL_X + 21, BONGOL_Y + 32, c -> bongo(c, BONGOL_X, BONGOL_Y, BONGOL_RX, BONGOL_RY));
        bongoh = sprite(BONGOH_X - 18, BONGOH_Y - 8, BONGOH_X + 18, BONGOH_Y + 32, c -> bongo(c, BONGOH_X, BONGOH_Y, BONGOH_RX, BONGOH_RY));
        cowbell = sprite(BELL_X - 18, BELL_Y - 12, BELL_X + 18, BELL_Y + 26, this::cowbell);
        shaker = sprite(-18, -4, 18, 46, this::shaker);
        claves = sprite(-20, -4, 20, 46, this::claves);
        guiro = sprite(-16, -4, 16, 54, this::guiro);
        stick = sprite(-2, -4, 80, 4, this::stick);
        logo = sprite(KICK_X - 58, KICK_Y - 40, KICK_X + 58, KICK_Y + 40, c -> logo(c, script));
        glow = sprite(-50, -50, 50, 50, c -> {
            p.setShader(new RadialGradient(0, 0, 50, new int[]{0xfffff0c8, 0x90ffd27a, 0x30ffb04a, 0}, new float[]{0, .22f, .55f, 1}, Shader.TileMode.CLAMP));
            c.drawCircle(0, 0, 50, p);
        });
    }

    private Sprite sprite(float l, float t, float r, float b, Draw d) {
        Sprite s = new Sprite();
        s.box.set(l, t, r, b);
        s.bmp = Bitmap.createBitmap((int) Math.ceil((r - l) * k), (int) Math.ceil((b - t) * k), Bitmap.Config.ARGB_8888);
        s.box.right = l + s.bmp.getWidth() / k;
        s.box.bottom = t + s.bmp.getHeight() / k;
        Canvas c = new Canvas(s.bmp);
        c.scale(k, k);
        c.translate(-l, -t);
        reset();
        d.on(c);
        return s;
    }

    // ---------------- Cọ vẽ ----------------

    private Paint reset() {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xff000000);
        p.setStrokeCap(Paint.Cap.BUTT);
        return p;
    }

    private Paint fill(int color) {
        reset().setColor(color);
        return p;
    }

    private Paint line(int color, float w) {
        fill(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w);
        return p;
    }

    private Paint across(float l, float r, int[] colors, float[] at) {
        reset().setShader(new LinearGradient(l, 0, r, 0, colors, at, Shader.TileMode.CLAMP));
        return p;
    }

    private Paint down(float t, float b, int... colors) {
        reset().setShader(new LinearGradient(0, t, 0, b, colors, null, Shader.TileMode.CLAMP));
        return p;
    }

    private static void oval(Canvas c, float x, float y, float rx, float ry, Paint p) {
        c.drawOval(x - rx, y - ry, x + rx, y + ry, p);
    }

    /** Mặt trước của một đai trụ: giữa hai cung elip cách nhau h. */
    private static Path band(float x, float y, float rx, float ry, float h) {
        Path q = new Path();
        q.moveTo(x - rx, y);
        q.lineTo(x - rx, y + h);
        q.arcTo(x - rx, y + h - ry, x + rx, y + h + ry, 180, -180, false);
        q.lineTo(x + rx, y);
        q.arcTo(x - rx, y - ry, x + rx, y + ry, 0, 180, false);
        q.close();
        return q;
    }

    private void tube(Canvas c, float x0, float y0, float x1, float y1, float w) {
        line(0xff2b343a, w + 1.1f).setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x0, y0, x1, y1, p);
        line(0xff9aa8b0, w).setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x0, y0, x1, y1, p);
        line(0xffeef4f6, w * .34f).setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x0 - w * .16f, y0, x1 - w * .16f, y1, p);
    }

    // ---------------- Trống ----------------

    private void drum(Canvas c, float x, float y, float rx, float ry, float depth, int lugs, long seed) {
        Path body = band(x, y, rx, ry, depth);
        c.drawPath(body, across(x - rx, x + rx, SHELL, SHELL_AT));
        sparkle(c, body, x - rx, y, x + rx, y + depth + ry, seed);
        c.save();
        c.clipPath(body);
        c.drawRect(x - rx, y, x + rx, y + depth + ry, down(y, y + depth + ry, 0x00000000, 0x00000000, 0x66001418));
        c.restore();

        // tai trống và ty căng mặt
        for (int i = 0; i < lugs; i++) {
            double a = Math.toRadians(-66 + 132.0 * i / (lugs - 1));
            float lx = x + rx * (float) Math.sin(a), low = ry * (float) Math.cos(a), w = 2.6f * (float) Math.cos(a) + .5f;
            float my = y + low + depth * .5f;
            line(0xff7d8b93, .9f);
            c.drawLine(lx, y + low + 3, lx, y + low + depth - 2, p);
            c.drawRoundRect(lx - w - .5f, my - 5.2f, lx + w + .5f, my + 5.2f, 1.6f, 1.6f, fill(0x70001418));
            c.drawRoundRect(lx - w, my - 5, lx + w, my + 4.4f, 1.5f, 1.5f, across(lx - w, lx + w, CHROME, CHROME_AT));
        }
        hoop(c, x, y + depth - 4.5f, rx + 1.6f, ry + .4f, 5.5f);
        head(c, x, y, rx, ry, 0xfffffaf0, 0xffe6d8bd);
        hoop(c, x, y - .5f, rx + 1.9f, ry + .5f, 6);
        // mép vành phía sau và bóng của vành đổ lên mặt trống
        line(0xffcfd9de, 1.5f);
        c.drawArc(x - rx - 1.2f, y - ry - .8f, x + rx + 1.2f, y + ry - .2f, 180, 180, false, p);
        line(0xff66747c, .5f);
        c.drawArc(x - rx, y - ry + .3f, x + rx, y + ry, 184, 172, false, p);
    }

    private void head(Canvas c, float x, float y, float rx, float ry, int light, int dark) {
        oval(c, x, y, rx + .6f, ry + .3f, fill(0xff4a3c33));
        c.save();
        c.translate(x, y + .5f);
        c.scale(1, ry / rx);
        reset().setShader(new RadialGradient(-rx * .2f, -rx * .1f, rx * 1.15f, new int[]{light, light, dark}, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(0, 0, rx, p);
        c.restore();
        oval(c, x, y + .6f, rx * .8f, ry * .78f, line(0x22604a30, .5f));
    }

    private void hoop(Canvas c, float x, float y, float rx, float ry, float h) {
        c.drawPath(band(x, y, rx, ry, h), across(x - rx, x + rx, CHROME, CHROME_AT));
        line(0xccffffff, .5f);
        c.drawArc(x - rx, y - ry, x + rx, y + ry, 8, 164, false, p);
        line(0x99303a40, .6f);
        c.drawArc(x - rx, y + h - ry, x + rx, y + h + ry, 4, 172, false, p);
    }

    /** Hạt kim tuyến của lớp vỏ; dày và sáng hơn ở chỗ bắt đèn. */
    private void sparkle(Canvas c, Path clip, float l, float t, float r, float b, long seed) {
        Random rnd = new Random(seed);
        c.save();
        c.clipPath(clip);
        int n = (int) ((r - l) * (b - t) * .42f);
        for (int i = 0; i < n; i++) {
            float u = rnd.nextFloat(), lit = (float) Math.exp(-Math.pow((u - .3f) / .2f, 2)) + .35f;
            int a = (int) (lit * (40 + rnd.nextInt(130)));
            boolean dark = rnd.nextInt(4) == 0;
            fill(Math.min(255, a) << 24 | (dark ? 0x00262b : rnd.nextInt(3) == 0 ? 0xffffff : 0x9ff5ee));
            c.drawCircle(l + u * (r - l), t + rnd.nextFloat() * (b - t), .22f + rnd.nextFloat() * .38f, p);
        }
        c.restore();
    }

    private void kick(Canvas c) {
        float x = KICK_X, y = KICK_Y, r = KICK_R;
        // vành gỗ sơn kim tuyến
        c.drawCircle(x, y, r + 8, fill(0xff042a30));
        reset().setShader(new LinearGradient(x - r, y - r, x + r, y + r, new int[]{0xff9af0ea, 0xff1c9da0, 0xff0b5f66, 0xff06393f}, new float[]{0, .3f, .65f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r + 7.3f, p);
        Path ring = new Path();
        ring.addOval(x - r - 7.3f, y - r - 7.3f, x + r + 7.3f, y + r + 7.3f, Path.Direction.CW);
        sparkle(c, ring, x - r - 8, y - r - 8, x + r + 8, y + r + 8, 21);
        c.drawCircle(x, y, r + 1.6f, across(x - r, x + r, CHROME, CHROME_AT));
        c.drawCircle(x, y, r + .4f, fill(0xff3b2d27));
        // mặt trống
        reset().setShader(new RadialGradient(x - 14, y - 20, r * 1.35f, new int[]{0xfffffbf2, 0xfffaf0df, 0xffd9c6a5}, new float[]{0, .55f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r - .4f, p);
        c.drawCircle(x, y, r - 6, line(0xff0f7a80, 1.1f));
        c.drawCircle(x, y, r - 8.6f, line(0xffcf9a3c, .7f));
        // móc giữ vành
        for (int i = 0; i < 8; i++) {
            c.save();
            c.rotate(22.5f + 45 * i, x, y);
            c.drawRoundRect(x - 3, y - r - 9, x + 3, y - r + 1.5f, 1.4f, 1.4f, fill(0xff27323a));
            c.drawRoundRect(x - 2.5f, y - r - 8.6f, x + 2.5f, y - r + .6f, 1.2f, 1.2f, across(x - 2.5f, x + 2.5f, CHROME, CHROME_AT));
            c.drawCircle(x, y - r - 4, 1.1f, fill(0xff5b6870));
            c.restore();
        }
    }

    private void logo(Canvas c, Typeface script) {
        String[] words = {"Đệm", "Trống"};
        for (int i = 0; i < 2; i++) {
            fill(0xff0b6a70).setTypeface(script);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(36);
            c.drawText(words[i], KICK_X + (i == 0 ? -10 : 6), KICK_Y + (i == 0 ? -8 : 28), p);
        }
        p.setTypeface(null);
        Path q = new Path();                              // nét gạch chân
        q.moveTo(KICK_X - 38, KICK_Y + 36);
        q.quadTo(KICK_X, KICK_Y + 30, KICK_X + 40, KICK_Y + 34);
        q.quadTo(KICK_X, KICK_Y + 32.5f, KICK_X - 38, KICK_Y + 36);
        q.close();
        c.drawPath(q, fill(0xffcf9a3c));
    }

    private void conga(Canvas c, float x, float y, float rx, float ry, float depth) {
        float belly = rx * 1.24f, foot = rx * .74f, by = y + depth;
        Path q = new Path();
        q.moveTo(x - rx, y);
        q.cubicTo(x - belly * 1.06f, y + depth * .28f, x - belly * .98f, y + depth * .55f, x - foot, by);
        q.arcTo(x - foot, by - ry * .7f, x + foot, by + ry * .7f, 180, -180, false);
        q.cubicTo(x + belly * .98f, y + depth * .55f, x + belly * 1.06f, y + depth * .28f, x + rx, y);
        q.close();
        c.drawPath(q, across(x - belly, x + belly, WOOD, WOOD_AT));
        c.save();
        c.clipPath(q);
        for (int i = -4; i <= 4; i++) {                   // khe giữa các thanh gỗ
            float u = i / 4.6f;
            Path s = new Path();
            s.moveTo(x + rx * u, y);
            s.cubicTo(x + belly * 1.06f * u, y + depth * .28f, x + belly * .98f * u, y + depth * .55f, x + foot * u, by + ry);
            c.drawPath(s, line(0x553a1606, .7f));
        }
        c.drawPath(band(x, y + depth * .56f, belly, ry, 4), across(x - belly, x + belly, new int[]{0xff7a4d12, 0xffffe5a0, 0xffd79f3c, 0xff6e430f}, null));
        c.drawRect(x - belly, y, x + belly, by + ry, down(y, by + ry, 0x00000000, 0x00000000, 0x88160600));
        c.restore();
        for (int i = -2; i <= 2; i++) {
            float lx = x + rx * (float) Math.sin(i * .6f);
            tube(c, lx, y + 5, lx + i * .7f, y + 20, 1.1f);
        }
        head(c, x, y, rx, ry, 0xfff7e6c6, 0xffcfae7c);
        hoop(c, x, y, rx + 1.4f, ry + .5f, 4);
    }

    private void bongo(Canvas c, float x, float y, float rx, float ry) {
        Path q = band(x, y, rx, ry, 21);
        c.drawPath(q, across(x - rx, x + rx, WOOD, WOOD_AT));
        c.save();
        c.clipPath(q);
        for (int i = -3; i <= 3; i++) {
            line(0x553a1606, .6f);
            c.drawLine(x + rx * i / 3.6f, y, x + rx * i / 3.6f, y + 28, p);
        }
        c.restore();
        hoop(c, x, y + 18, rx + .5f, ry, 2.4f);
        for (int i = -1; i <= 1; i++) tube(c, x + rx * .8f * i, y + 5, x + rx * .8f * i, y + 19, .9f);
        head(c, x, y, rx, ry, 0xfff7e6c6, 0xffcfae7c);
        hoop(c, x, y, rx + 1.1f, ry + .4f, 3);
    }

    // ---------------- Chũm chọe ----------------

    private void cymbal(Canvas c, float x, float y, float rx, float ry, float bell) {
        oval(c, x, y + 1.7f, rx, ry, fill(0xff4c2f0c));
        c.save();
        c.translate(x, y);
        c.scale(1, ry / rx);
        reset().setShader(new LinearGradient(-rx, -rx * .5f, rx, rx * .5f,
                new int[]{0xff9a6a1f, 0xffe5b551, 0xfffff0bd, 0xffd9a13b, 0xffa8741f, 0xfff0c869, 0xff8a5a17},
                new float[]{0, .16f, .32f, .47f, .66f, .84f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(0, 0, rx, p);
        for (float r = .28f; r < .98f; r += .052f) {      // rãnh tiện
            c.drawCircle(0, 0, rx * r, line(0x30492a05, .7f));
            c.drawCircle(0, 0, rx * r + .9f, line(0x26fff6d8, .6f));
        }
        for (int s = 0; s < 2; s++) {                     // hai nêm sáng đối nhau
            c.save();
            c.rotate(180 * s - 24);
            Path w = new Path();
            w.moveTo(0, 0);
            w.arcTo(-rx, -rx, rx, rx, -9, 18, false);
            w.close();
            c.drawPath(w, fill(0x4cfffbe6));
            c.restore();
        }
        c.drawCircle(0, 0, rx - .5f, line(0xb0fff1c4, .9f));
        c.restore();
        float br = rx * .19f * bell + 1.5f, bh = ry * .62f * bell;
        Path dome = new Path();
        dome.moveTo(x - br, y);
        dome.cubicTo(x - br * .8f, y - bh * 1.5f, x + br * .8f, y - bh * 1.5f, x + br, y);
        dome.arcTo(x - br, y - bh * .4f, x + br, y + bh * .4f, 0, 180, false);
        dome.close();
        c.drawPath(dome, across(x - br, x + br, new int[]{0xff94641b, 0xfffff2c6, 0xffdca53e, 0xff83540f}, new float[]{0, .34f, .62f, 1}));
        c.drawRoundRect(x - 2.6f, y - bh - 2.6f, x + 2.6f, y - bh + .4f, 1, 1, fill(0xff3a2a2c));
        c.drawRoundRect(x - 1.4f, y - bh - 6.4f, x + 1.4f, y - bh - 2.2f, .8f, .8f, across(x - 1.4f, x + 1.4f, CHROME, CHROME_AT));
    }

    private void hatLow(Canvas c) {
        float x = HAT_X, y = HAT_Y + 5;
        c.save();
        c.scale(1, -1, x, y);                             // lá dưới úp ngược
        cymbal(c, x, y, HAT_RX - .5f, HAT_RY, .5f);
        c.restore();
        oval(c, x, y - 1, HAT_RX - 1, HAT_RY - .6f, fill(0xb0482b08));
    }

    private void tambourine(Canvas c) {
        float x = HAT_X, y = 84;
        oval(c, x, y, 18, 5, line(0xff5a1026, 4.4f));
        oval(c, x, y - .8f, 18, 5, line(0xffb02a4c, 2.6f));
        for (int i = 0; i < 7; i++) {
            double a = Math.toRadians(12 + 26 * i);
            float jx = x + 18 * (float) Math.cos(a), jy = y + 5 * (float) Math.sin(a);
            oval(c, jx, jy, 2.7f, 1.7f, fill(0xff7a5210));
            oval(c, jx, jy - .7f, 2.7f, 1.6f, fill(0xffffe08a));
        }
    }

    // ---------------- Gõ phụ ----------------

    private void cowbell(Canvas c) {
        float x = BELL_X, y = BELL_Y;
        tube(c, x + 2, y + 6, x + 12, y + 22, 1.8f);
        Path q = new Path();
        q.moveTo(x - 7, y - 7);
        q.lineTo(x + 7, y - 7);
        q.lineTo(x + 12, y + 9);
        q.lineTo(x - 12, y + 9);
        q.close();
        c.drawPath(q, across(x - 12, x + 12, new int[]{0xff6b1230, 0xffe0557f, 0xffa82350, 0xff52091f}, new float[]{0, .3f, .6f, 1}));
        oval(c, x, y + 9, 12, 2.6f, fill(0xff2b0512));
        oval(c, x, y + 9, 12, 2.6f, line(0xffe48aa5, .7f));
        oval(c, x, y - 7, 7, 1.5f, fill(0xffcf4871));
    }

    private void cord(Canvas c, float to) {
        line(0xffd8b27a, 1.1f);
        c.drawLine(0, 0, 0, to, p);
        c.drawCircle(0, 0, 1.7f, fill(GOLD));
    }

    private void shaker(Canvas c) {
        cord(c, 14);
        c.save();
        c.rotate(-24, 0, 26);
        c.drawRoundRect(-9, 11, 9, 42, 4, 4, fill(0xff07343a));
        c.drawRoundRect(-8.4f, 11.6f, 8.4f, 41.4f, 3.6f, 3.6f, across(-9, 9, SHELL, SHELL_AT));
        Path q = new Path();
        q.moveTo(-8.4f, 16);
        q.lineTo(8.4f, 16);
        q.lineTo(8.4f, 37);
        q.lineTo(-8.4f, 37);
        q.close();
        sparkle(c, q, -8.4f, 16, 8.4f, 37, 5);
        c.drawRoundRect(-9, 11, 9, 16, 2.4f, 2.4f, across(-9, 9, CHROME, CHROME_AT));
        c.drawRoundRect(-9, 37, 9, 42, 2.4f, 2.4f, across(-9, 9, CHROME, CHROME_AT));
        c.restore();
    }

    private void claves(Canvas c) {
        cord(c, 20);
        for (int s = -1; s <= 1; s += 2) {
            c.save();
            c.rotate(34 * s, 0, 25);
            c.drawRoundRect(-3.6f, 6, 3.6f, 45, 3, 3, across(-3.6f, 3.6f, WOOD, WOOD_AT));
            c.drawRoundRect(-3.6f, 6, 3.6f, 9, 1.5f, 1.5f, fill(0x553a1606));
            c.restore();
        }
    }

    private void guiro(Canvas c) {
        cord(c, 8);
        Path q = new Path();
        q.moveTo(-4, 7);
        q.cubicTo(-9, 16, -13, 40, -8, 48);
        q.cubicTo(-4, 53, 4, 53, 8, 48);
        q.cubicTo(13, 40, 9, 16, 4, 7);
        q.close();
        c.drawPath(q, across(-12, 12, WOOD, WOOD_AT));
        c.save();
        c.clipPath(q);
        for (float y = 15; y < 44; y += 2.6f) {
            c.drawRect(-8, y, 9, y + 1.1f, fill(0x99401a06));
            c.drawRect(-8, y + 1.1f, 9, y + 1.6f, fill(0x55ffe2ae));
        }
        c.restore();
    }

    /** Dùi nằm ngang, đầu dùi ở gốc toạ độ, chuôi về bên phải. */
    private void stick(Canvas c) {
        Path q = new Path();
        q.moveTo(4, -.9f);
        q.lineTo(20, -1.9f);
        q.lineTo(74, -2.3f);
        q.quadTo(77, 0, 74, 2.3f);
        q.lineTo(20, 1.9f);
        q.lineTo(4, .9f);
        q.close();
        c.drawPath(q, line(0x882a1204, .9f));
        c.drawPath(q, down(-2.4f, 2.4f, 0xffffe9c0, 0xffe9bf7f, 0xffa56a30));
        oval(c, 2.6f, 0, 3.1f, 1.8f, fill(0xff8a5526));
        oval(c, 2.6f, -.2f, 2.7f, 1.4f, fill(0xfffff0d2));
    }

    // ---------------- Chân giá ----------------

    private void tripod(Canvas c, float x, float top, float spread) {
        float joint = FLOOR - 26;
        tube(c, x, joint, x - spread, FLOOR + 1, 2);
        tube(c, x, joint, x + spread, FLOOR + 1, 2);
        tube(c, x, top, x, FLOOR - 6, 2.6f);
        c.drawRoundRect(x - 2.8f, joint - 3, x + 2.8f, joint + 2, 1, 1, across(x - 3, x + 3, CHROME, CHROME_AT));
        c.drawCircle(x - spread, FLOOR + 1.5f, 2, fill(0xff1b1416));
        c.drawCircle(x + spread, FLOOR + 1.5f, 2, fill(0xff1b1416));
    }

    private void stands(Canvas c) {
        // giá ride và crash
        tripod(c, 142, 118, 20);
        tube(c, 142, 120, RIDE_X, RIDE_Y + 2, 2.2f);
        tripod(c, 262, 104, 18);
        tube(c, 262, 106, CRASH_X, CRASH_Y + 2, 2.2f);
        // giá hi-hat, có bàn đạp
        tripod(c, HAT_X, 78, 19);
        c.save();
        c.rotate(-9, HAT_X, FLOOR);
        c.drawRoundRect(HAT_X - 30, FLOOR - 1, HAT_X - 2, FLOOR + 3, 1.5f, 1.5f, across(HAT_X - 30, HAT_X, CHROME, CHROME_AT));
        c.restore();
        // chân snare
        tube(c, SNARE_X, SNARE_Y + 40, SNARE_X - 21, FLOOR + 3, 2.2f);
        tube(c, SNARE_X, SNARE_Y + 40, SNARE_X + 21, FLOOR + 3, 2.2f);
        tube(c, SNARE_X - 26, SNARE_Y + 33, SNARE_X + 3, SNARE_Y + 56, 2);
        tube(c, SNARE_X + 26, SNARE_Y + 33, SNARE_X - 3, SNARE_Y + 56, 2);
        tube(c, SNARE_X, SNARE_Y + 36, SNARE_X, FLOOR - 14, 2.8f);
        // chân floor tom
        for (int s = -1; s <= 1; s++) tube(c, TOML_X + s * 34, TOML_Y + 40, TOML_X + s * 36, FLOOR + 4 + (s == 0 ? 3 : 0), 2.2f);
        // cọc giữ tom và chân chống trống lớn
        tube(c, TOMH_X, TOMH_Y + 30, TOMH_X - 4, KICK_Y - 60, 3.4f);
        tube(c, KICK_X - 58, KICK_Y + 30, KICK_X - 76, FLOOR + 5, 2.4f);
        tube(c, KICK_X + 58, KICK_Y + 30, KICK_X + 76, FLOOR + 5, 2.4f);
    }

    private void latinStands(Canvas c) {
        tripod(c, -18, RACK_Y, 26);
        tube(c, -62, RACK_Y, 26, RACK_Y, 2.4f);
        tube(c, BONGOL_X, BONGOL_Y + 14, BONGOH_X, BONGOH_Y + 14, 3);
        c.drawCircle(-62, RACK_Y, 2.4f, fill(GOLD));
        c.drawCircle(26, RACK_Y, 2.4f, fill(GOLD));
    }

    // ---------------- Sân khấu ----------------

    /**
     * Màn nhung, diềm, sàn gỗ và thảm; vẽ theo pixel vì phụ thuộc kích thước khung.
     *
     * @param dp       pixel trên mỗi dp
     * @param valance  đáy diềm màn
     * @param floorTop chỗ màn chạm sàn
     */
    static Bitmap backdrop(int w, int h, float dp, float valance, float floorTop) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float step = Math.max(1, dp * .75f);
        for (float x = 0; x < w; x += step) {             // nếp nhung
            double u = x / dp;
            double v = .5 + .3 * Math.sin(u * .205 + .6 * Math.sin(u * .031)) + .16 * Math.sin(u * .43 + 1.7) + .06 * Math.sin(u * .97);
            p.setColor(mix(0xff26050f, 0xff8b1c40, (float) Math.max(0, Math.min(1, v * v * 1.15))));
            c.drawRect(x, 0, x + step + 1, floorTop, p);
        }
        p.setShader(new LinearGradient(0, 0, 0, floorTop, new int[]{0x99100208, 0x22100208, 0x00100208, 0xb3100208}, new float[]{0, .35f, .6f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, floorTop, p);
        p.setShader(new RadialGradient(w / 2f, floorTop * .55f, w * .72f, new int[]{0x00000000, 0x00000000, 0xa8090104}, new float[]{0, .5f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, floorTop, p);

        // sàn gỗ, các tấm ván tụ về phía sau
        p.setShader(new LinearGradient(0, floorTop, 0, h, new int[]{0xff2a120c, 0xff5b2f1a, 0xff3a1b0f}, new float[]{0, .55f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, floorTop, w, h, p);
        p.setShader(null);
        for (int i = -14; i <= 14; i++) {
            p.setColor(0x5c160804);
            p.setStrokeWidth(1.2f * dp);
            c.drawLine(w / 2f + i * w * .055f, floorTop, w / 2f + i * w * .1f, h, p);
        }
        p.setShader(new LinearGradient(0, floorTop, 0, floorTop + 14 * dp, new int[]{0xb3080104, 0x00080104}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, floorTop, w, floorTop + 14 * dp, p);
        p.setShader(null);

        // diềm màn: các múi võng xuống, viền tua vàng
        int n = 5;
        float mw = w / (float) n, sag = 17 * dp, top = valance - sag;
        for (int i = 0; i < n; i++) {
            float l = i * mw, r = l + mw;
            Path q = new Path();
            q.moveTo(l - 1, 0);
            q.lineTo(l - 1, top);
            q.cubicTo(l + mw * .2f, valance + sag * .32f, r - mw * .2f, valance + sag * .32f, r + 1, top);
            q.lineTo(r + 1, 0);
            q.close();
            p.setStyle(Paint.Style.STROKE);
            p.setColor(0x66080104);
            p.setStrokeWidth(9 * dp);
            c.save();
            c.translate(0, 4 * dp);
            c.drawPath(q, p);
            c.restore();
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(l, 0, r, 0, new int[]{0xff3a0818, 0xff7a1838, 0xff9b2148, 0xff6b1230, 0xff33060f}, new float[]{0, .25f, .48f, .75f, 1}, Shader.TileMode.CLAMP));
            c.drawPath(q, p);
            p.setShader(null);
            c.save();
            c.clipPath(q);
            for (int f = 1; f <= 4; f++) {                // nếp võng song song với mép
                float up = f * 15 * dp;
                Path s = new Path();
                s.moveTo(l, top - up);
                s.cubicTo(l + mw * .2f, valance + sag * .32f - up, r - mw * .2f, valance + sag * .32f - up, r, top - up);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(5 * dp);
                p.setColor(0x30150208);
                c.drawPath(s, p);
                c.translate(0, -4 * dp);
                p.setStrokeWidth(2 * dp);
                p.setColor(0x14ff9db8);
                c.drawPath(s, p);
                c.translate(0, 4 * dp);
            }
            c.restore();
            p.setStyle(Paint.Style.STROKE);
            int tassels = (int) (mw / (3.2f * dp));
            for (int t = 0; t <= tassels; t++) {
                float u = t / (float) tassels, v = 1 - u;
                float tx = l * v * v * v + 3 * v * v * u * (l + mw * .2f) + 3 * v * u * u * (r - mw * .2f) + r * u * u * u;
                float ty = top * (v * v * v + u * u * u) + (valance + sag * .32f) * 3 * v * u;
                p.setStrokeWidth(1.7f * dp);
                p.setColor(t % 2 == 0 ? 0xffd9a441 : 0xffa8741f);
                c.drawLine(tx, ty, tx, ty + 6.5f * dp, p);
            }
            Path edge = new Path();
            edge.moveTo(l, top);
            edge.cubicTo(l + mw * .2f, valance + sag * .32f, r - mw * .2f, valance + sag * .32f, r, top);
            p.setStrokeWidth(2.6f * dp);
            p.setColor(0xff8a5a17);
            c.drawPath(edge, p);
            p.setStrokeWidth(1.4f * dp);
            p.setColor(0xfff3cf7a);
            c.drawPath(edge, p);
            p.setStyle(Paint.Style.FILL);
        }
        return b;
    }

    /** Tấm thảm dưới dàn trống, nhìn nghiêng nên thành hình bầu dục dẹt. */
    static Bitmap rug(int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int[] colors = {0x77100406, 0xffb98235, 0xff4b1022, 0xffd9a441, 0xff0b4247, 0xff0e555a};
        float[] inset = {0, .03f, .055f, .13f, .145f, .4f};
        for (int i = 0; i < colors.length; i++) {
            float dx = w * inset[i] * .5f, dy = h * inset[i] * .9f;
            p.setColor(colors[i]);
            c.drawOval(dx, dy + (i == 0 ? h * .05f : 0), w - dx, h - dy - (i == 0 ? 0 : h * .05f), p);
        }
        return b;
    }

    static int mix(int a, int b, float t) {
        int o = 0;
        for (int s = 0; s < 32; s += 8) {
            int x = a >>> s & 255, y = b >>> s & 255;
            o |= Math.round(x + (y - x) * t) << s;
        }
        return o;
    }
}
