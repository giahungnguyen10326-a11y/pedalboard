package android.graphics;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.*;
import java.util.ArrayDeque;

public class Canvas {
    private Graphics2D g;
    private final ArrayDeque<Graphics2D> stack = new ArrayDeque<>();

    public Canvas(Bitmap b) {
        g = b.img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    public int save() {
        stack.push(g);
        g = (Graphics2D) g.create();
        return stack.size();
    }

    public void restore() { g = stack.pop(); }
    public void translate(float x, float y) { g.translate(x, y); }
    public void scale(float x, float y) { g.scale(x, y); }
    public void scale(float x, float y, float px, float py) { g.translate(px, py); g.scale(x, y); g.translate(-px, -py); }
    public void rotate(float d) { g.rotate(Math.toRadians(d)); }
    public void rotate(float d, float x, float y) { g.rotate(Math.toRadians(d), x, y); }
    public boolean clipPath(Path p) { g.clip(p.p); return true; }

    private void draw(Shape s, Paint p, boolean stroke) {
        if (stroke) s = new BasicStroke(p.width, p.cap == Paint.Cap.ROUND ? BasicStroke.CAP_ROUND : BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND).createStrokedShape(s);
        Composite old = g.getComposite();
        if (p.shader != null) {
            g.setPaint(p.shader.awt);
            g.setComposite(p.mode == BlendMode.PLUS ? new Plus(p.getAlpha() / 255f) : AlphaComposite.SrcOver.derive(p.getAlpha() / 255f));
        } else {
            g.setPaint(new Color(p.color, true));
            if (p.mode == BlendMode.PLUS) g.setComposite(new Plus(1));
        }
        g.fill(s);
        g.setComposite(old);
    }

    public void drawPath(Path q, Paint p) { draw(q.p, p, p.style == Paint.Style.STROKE); }
    public void drawCircle(float x, float y, float r, Paint p) { drawOval(x - r, y - r, x + r, y + r, p); }
    public void drawOval(float l, float t, float r, float b, Paint p) { draw(new Ellipse2D.Float(l, t, r - l, b - t), p, p.style == Paint.Style.STROKE); }
    public void drawRect(float l, float t, float r, float b, Paint p) { draw(new Rectangle2D.Float(l, t, r - l, b - t), p, p.style == Paint.Style.STROKE); }
    public void drawRoundRect(float l, float t, float r, float b, float rx, float ry, Paint p) { draw(new RoundRectangle2D.Float(l, t, r - l, b - t, rx * 2, ry * 2), p, p.style == Paint.Style.STROKE); }
    public void drawLine(float x, float y, float u, float v, Paint p) { draw(new Line2D.Float(x, y, u, v), p, true); }
    public void drawArc(float l, float t, float r, float b, float start, float sweep, boolean pie, Paint p) { draw(new Arc2D.Float(l, t, r - l, b - t, -start, -sweep, pie ? Arc2D.PIE : Arc2D.OPEN), p, p.style == Paint.Style.STROKE); }

    public void drawText(String s, float x, float y, Paint p) {
        if (p.align == Paint.Align.CENTER) x -= p.measureText(s) / 2;
        draw(p.font().createGlyphVector(g.getFontRenderContext(), s).getOutline(x, y), p, false);
    }

    public void drawBitmap(Bitmap b, float x, float y, Paint p) { image(b, AffineTransform.getTranslateInstance(x, y), p); }

    public void drawBitmap(Bitmap b, Rect src, RectF d, Paint p) {
        AffineTransform t = AffineTransform.getTranslateInstance(d.left, d.top);
        t.scale((d.right - d.left) / b.getWidth(), (d.bottom - d.top) / b.getHeight());
        image(b, t, p);
    }

    private void image(Bitmap b, AffineTransform t, Paint p) {
        Composite old = g.getComposite();
        float a = p == null ? 1 : p.getAlpha() / 255f;
        g.setComposite(p != null && p.mode == BlendMode.PLUS ? new Plus(a) : AlphaComposite.SrcOver.derive(a));
        g.drawImage(b.img, t, null);
        g.setComposite(old);
    }

    private static final class Plus implements Composite, CompositeContext {
        final float a;

        Plus(float a) { this.a = a; }

        public CompositeContext createContext(ColorModel s, ColorModel d, RenderingHints h) { sm = s; return this; }

        ColorModel sm;

        public void dispose() { }

        public void compose(Raster src, Raster in, WritableRaster out) {
            int w = Math.min(src.getWidth(), in.getWidth()), h = Math.min(src.getHeight(), in.getHeight());
            Object e = null;
            int[] d = new int[4];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                e = src.getDataElements(x + src.getMinX(), y + src.getMinY(), e);
                int c = sm.getRGB(e);
                float k = (c >>> 24) / 255f * a;
                in.getPixel(x + in.getMinX(), y + in.getMinY(), d);
                d[0] = Math.min(255, (int) (d[0] + (c >> 16 & 255) * k));
                d[1] = Math.min(255, (int) (d[1] + (c >> 8 & 255) * k));
                d[2] = Math.min(255, (int) (d[2] + (c & 255) * k));
                d[3] = Math.min(255, (int) (d[3] + 255 * k));
                out.setPixel(x + out.getMinX(), y + out.getMinY(), d);
            }
        }
    }
}
