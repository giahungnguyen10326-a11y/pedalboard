package vn.demtrong;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** Đưa {@link KitScene} lên màn hình: lấy các cú đánh từ Engine, vẽ từng khung, nhận chạm vào trống. */
final class KitView extends View {
    final KitScene scene;
    private final Player player;
    private final float dp;
    private final Engine.Hit hit = new Engine.Hit();
    private int seen, inset = -1, build;
    private double heard;
    private boolean ready;

    KitView(Context c, Player p) {
        super(c);
        player = p;
        dp = c.getResources().getDisplayMetrics().density;
        scene = new KitScene(p.engine.kitNames(), !ValueAnimator.areAnimatorsEnabled());
        setContentDescription("Dàn trống. Chạm vào từng trống để đánh thử.");
    }

    void setInset(int px) {
        if (inset == px) return;
        inset = px;
        rebuild(getWidth(), getHeight());
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        rebuild(w, h);
    }

    private void rebuild(int w, int h) {
        if (w == 0 || h == 0 || inset < 0) return;
        int mine = ++build, top = inset;
        new Thread(() -> {
            KitScene.Stage s = new KitScene.Stage(w, h, dp, top, Typeface.create("cursive", Typeface.BOLD));
            post(() -> {
                if (mine != build) return;
                scene.use(s);
                if (!ready) {
                    ready = true;
                    setAlpha(0);
                    animate().alpha(1).setDuration(300);
                }
                invalidate();
            });
        }, "stage").start();
    }

    /** Gọi mỗi khung hình khi trống đang chạy. */
    void play(long heardFrame) {
        heard = heardFrame / (double) Engine.SR;
        int n = player.engine.hitCount();
        for (seen = Math.max(seen, n - 100); seen < n; seen++) {
            if (player.engine.hit(seen, hit)) scene.schedule(hit.frame / (double) Engine.SR, hit.inst, hit.level);
        }
        invalidate();
    }

    /** Vừa dừng: bỏ các cú đánh chưa kịp vang. */
    void halt() {
        seen = player.engine.hitCount();
        scene.clearSchedule();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (scene.draw(c, System.nanoTime() / 1e9, heard)) postInvalidateOnAnimation();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
            int i = e.getActionIndex(), inst = scene.touch(e.getX(i), e.getY(i));
            if (inst >= 0) {
                player.tap(inst);
                scene.tapped(inst);
                invalidate();
            }
        }
        return true;
    }
}
