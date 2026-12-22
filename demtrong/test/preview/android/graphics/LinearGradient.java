package android.graphics;

public class LinearGradient extends Shader {
    public LinearGradient(float x0, float y0, float x1, float y1, int[] c, float[] p, TileMode t) {
        awt = new java.awt.LinearGradientPaint(x0, y0, x1, y1, stops(p, c.length), colors(c));
    }
}
