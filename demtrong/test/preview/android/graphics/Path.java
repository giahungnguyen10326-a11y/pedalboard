package android.graphics;

import java.awt.geom.*;

public class Path {
    public enum Direction { CW, CCW }

    final Path2D.Float p = new Path2D.Float();

    public void moveTo(float x, float y) { p.moveTo(x, y); }
    public void lineTo(float x, float y) { p.lineTo(x, y); }
    public void quadTo(float a, float b, float x, float y) { p.quadTo(a, b, x, y); }
    public void cubicTo(float a, float b, float c, float d, float x, float y) { p.curveTo(a, b, c, d, x, y); }
    public void close() { p.closePath(); }
    public void reset() { p.reset(); }

    public void addOval(float l, float t, float r, float b, Direction d) {
        p.append(new Ellipse2D.Float(l, t, r - l, b - t), false);
    }

    public void arcTo(float l, float t, float r, float b, float start, float sweep, boolean move) {
        p.append(new Arc2D.Float(l, t, r - l, b - t, -start, -sweep, Arc2D.OPEN), !move && p.getCurrentPoint() != null);
    }
}
