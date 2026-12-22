package android.graphics;

import java.awt.Font;

public class Typeface {
    public static final int NORMAL = 0, BOLD = 1;
    public static Font script;
    Font font;

    public static Typeface create(String family, int style) {
        Typeface t = new Typeface();
        t.font = family.equals("cursive") && script != null ? script.deriveFont(style) : new Font("SansSerif", style, 12);
        return t;
    }
}
