package android.graphics;

public class Paint {
    public enum Style { FILL, STROKE }
    public enum Cap { BUTT, ROUND }
    public enum Align { LEFT, CENTER }

    public static final int ANTI_ALIAS_FLAG = 1, FILTER_BITMAP_FLAG = 2;
    int color = 0xff000000;
    Style style = Style.FILL;
    float width = 1, size = 12;
    Cap cap = Cap.BUTT;
    Align align = Align.LEFT;
    Shader shader;
    BlendMode mode;
    Typeface face = Typeface.create("sans", 0);

    public Paint(int flags) { }

    public void setColor(int c) { color = c; }
    public int getAlpha() { return color >>> 24; }
    public void setAlpha(int a) { color = color & 0xffffff | a << 24; }
    public void setStyle(Style s) { style = s; }
    public void setStrokeWidth(float w) { width = w; }
    public void setStrokeCap(Cap c) { cap = c; }
    public Shader setShader(Shader s) { return shader = s; }
    public void setBlendMode(BlendMode m) { mode = m; }
    public void setTextSize(float s) { size = s; }
    public Typeface setTypeface(Typeface t) { return face = t == null ? Typeface.create("sans", 0) : t; }
    public void setTextAlign(Align a) { align = a; }

    java.awt.Font font() { return face.font.deriveFont(size); }

    public float measureText(String s) {
        return (float) font().getStringBounds(s, new java.awt.font.FontRenderContext(null, true, true)).getWidth();
    }
}
