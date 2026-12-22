package android.graphics;

import java.awt.image.BufferedImage;

/** Bản giả lập tối thiểu trên Java2D, chỉ để xem trước hình vẽ trên máy tính; không đóng vào APK. */
public class Bitmap {
    public enum Config { ARGB_8888 }

    public final BufferedImage img;

    Bitmap(BufferedImage i) {
        img = i;
    }

    public static Bitmap createBitmap(int w, int h, Config c) {
        return new Bitmap(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB));
    }

    public int getWidth() {
        return img.getWidth();
    }

    public int getHeight() {
        return img.getHeight();
    }
}
