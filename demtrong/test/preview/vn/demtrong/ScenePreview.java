package vn.demtrong;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;

import java.awt.Font;
import java.io.File;
import java.io.FileInputStream;

import javax.imageio.ImageIO;

/**
 * Vẽ sân khấu ra file PNG trên máy tính, đánh bằng bộ máy trống thật.
 * Tham số: thư mục assets, file phông chữ viết tay, thư mục ra, tên điệu, giây bắt đầu, số khung, cách nhau mấy ms.
 */
final class ScenePreview {
    public static void main(String[] a) throws Exception {
        Kit kit = new Kit(new FileInputStream(a[0] + "/kit.txt"), new FileInputStream(a[0] + "/kit.pcm"));
        Style.Library lib = Style.parse(new FileInputStream(a[0] + "/styles.txt"), kit);
        Typeface.script = Font.createFont(Font.TRUETYPE_FONT, new File(a[1]));
        KitScene scene = new KitScene(kit.names, false);
        int w = 1080, h = 985, frames = Integer.parseInt(a[5]);
        float dp = 2.8125f;
        long t0 = System.nanoTime();
        scene.use(new KitScene.Stage(w, h, dp, 88 * dp, Typeface.create("cursive", Typeface.BOLD)));
        System.out.println("dựng hình " + (System.nanoTime() - t0) / 1000000 + " ms");
        Style s = lib.find(a[3]);
        scene.setUsed(s.uses(lib.fills));
        Engine e = new Engine(kit, lib.fills, s, 5);
        e.setStyle(s, s.bpm);
        double from = Double.parseDouble(a[4]), gap = Double.parseDouble(a[6]) / 1000;
        if (from > 0) e.start(Style.CHORUS);
        short[] buf = new short[960];
        long done = 0;
        int seen = 0;
        Engine.Hit hit = new Engine.Hit();
        Engine.Beat b = new Engine.Beat();
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        int shot = 0;
        for (int f = 0; shot < frames; f++) {
            double now = f / 100.0;
            while (done < now * Engine.SR + 4800) {
                e.render(buf, 480);
                done += 480;
            }
            for (; seen < e.hitCount(); seen++) if (e.hit(seen, hit)) scene.schedule(hit.frame / (double) Engine.SR, hit.inst, hit.level);
            boolean have = e.beatAt((long) (now * Engine.SR), b);
            scene.setBeat(s.beats, have && b.beats > 0 ? b.beat : -1, have && b.fill);
            scene.setMood(from > 0 ? 1 : 0);
            boolean take = now >= from + shot * gap;
            scene.draw(new Canvas(take ? bmp : Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)), now, now);
            if (take) ImageIO.write(bmp.img, "png", new File(a[2], String.format("f%03d.png", shot++)));
        }
    }
}
