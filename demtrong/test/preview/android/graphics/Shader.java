package android.graphics;

public class Shader {
    public enum TileMode { CLAMP }

    java.awt.Paint awt;

    static float[] stops(float[] p, int n) {
        float[] f = new float[n];
        for (int i = 0; i < n; i++) {
            f[i] = p == null ? i / (n - 1f) : p[i];
            if (i > 0 && f[i] <= f[i - 1]) f[i] = Math.nextUp(f[i - 1]);
        }
        return f;
    }

    static java.awt.Color[] colors(int[] c) {
        java.awt.Color[] o = new java.awt.Color[c.length];
        for (int i = 0; i < o.length; i++) o[i] = new java.awt.Color(c[i], true);
        return o;
    }
}
