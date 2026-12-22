package android.graphics;

public class RadialGradient extends Shader {
    public RadialGradient(float x, float y, float r, int[] c, float[] p, TileMode t) {
        awt = new java.awt.RadialGradientPaint(x, y, r, stops(p, c.length), colors(c));
    }
}
