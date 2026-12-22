package vn.demtrong;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public final class MainActivity extends Activity implements Player.Ready {
    private static final String[] SECTIONS = {"Dạo đầu", "Phiên khúc", "Điệp khúc", "Kết bài"};
    private static final int MIN_BPM = 40, MAX_BPM = 220;

    private Player player;
    private Song.Store store;
    private float dp;

    private Button manualTab, songTab, styleName, songName, play, end;
    private TextView styleInfo, bpm, status;
    private KitView kitView;
    private View manualArea, songArea;
    private LinearLayout partList;
    private final Button[] sectionButtons = new Button[4];   // 3 đoạn và nút dồn trống
    private final List<Button> partButtons = new ArrayList<>();
    private final Engine.Beat beat = new Engine.Beat();
    private final Runnable frame = this::onFrame;
    private boolean visible, wasIdle = true;
    private String shown = "";
    private int scrolledTo = Engine.NONE;
    private long[] taps = new long[0];

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        dp = getResources().getDisplayMetrics().density;
        TextView wait = text("Đang nạp tiếng trống…", 16, R.color.muted);
        wait.setGravity(Gravity.CENTER);
        setContentView(wait);
        Player.load(this, this);
    }

    @Override
    protected void onDestroy() {
        Player.forget(this);
        super.onDestroy();
    }

    @Override
    public void ready(Player p) {
        player = p;
        store = new Song.Store(this, p.library.styles.get(0));
        setContentView(build());
        if (p.engine.phase() == Engine.IDLE) applyStyle();
        showMode();
        tick();
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        tick();
    }

    @Override
    protected void onStop() {
        visible = false;
        super.onStop();
    }

    // ---------------- Dựng màn hình ----------------

    private View build() {
        LinearLayout root = column();
        LinearLayout panel = column();
        FrameLayout stage = new FrameLayout(this);
        root.setClipChildren(false);                     // quầng sáng đèn chân được tràn xuống dưới
        stage.setClipChildren(false);
        LinearLayout tabs = row();
        root.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets b = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            panel.setPadding(b.left + px(16), 0, b.right + px(16), b.bottom + px(12));
            FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(48));
            l.setMargins(b.left + px(16), b.top + px(4), b.right + px(16), 0);
            tabs.setLayoutParams(l);
            kitView.setInset(b.top + px(56));
            return WindowInsets.CONSUMED;
        });

        kitView = new KitView(this, player);
        stage.addView(kitView);
        stage.addView(tabs);
        root.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.42f));
        root.addView(panel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.58f));

        tabs.setBackground(shape(R.color.veil, 0, 15));
        tabs.setPadding(px(4), px(4), px(4), px(4));
        manualTab = button("Tự bấm", 16, v -> setMode(false));
        songTab = button("Theo bài", 16, v -> setMode(true));
        tabs.addView(manualTab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        tabs.addView(songTab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));

        status = text("", 16, R.color.muted);
        status.setGravity(Gravity.CENTER);
        panel.addView(status, wide(ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        LinearLayout styleBox = column();
        styleBox.setGravity(Gravity.CENTER_VERTICAL);
        styleBox.setBackground(ripple(shape(R.color.surface, R.color.line, 16)));
        styleBox.setPadding(px(16), 0, px(8), 0);
        styleBox.setOnClickListener(v -> pickStyle());
        styleName = button("", 21, null);
        styleName.setBackground(null);
        styleName.setClickable(false);
        styleName.setFocusable(false);
        styleName.setPadding(0, 0, 0, 0);
        styleName.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        styleName.setSingleLine();
        styleInfo = text("", 13, R.color.muted);
        styleInfo.setSingleLine();
        styleBox.addView(styleName, wide(ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        styleBox.addView(styleInfo);
        LinearLayout tempo = row();
        Button minus = outlined("−", 26, null), plus = outlined("+", 26, null);
        minus.setContentDescription("Chậm lại");
        plus.setContentDescription("Nhanh lên");
        repeat(minus, () -> setBpm(currentBpm() - 1));
        repeat(plus, () -> setBpm(currentBpm() + 1));
        bpm = text("", 32, R.color.text);
        bpm.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        bpm.setGravity(Gravity.CENTER);
        bpm.setIncludeFontPadding(false);
        bpm.setFontFeatureSettings("tnum");
        // Số tempo cũng là nút gõ nhịp
        LinearLayout tap = column();
        tap.setGravity(Gravity.CENTER);
        tap.setBackground(ripple(shape(R.color.surface, R.color.line, 16)));
        tap.setClickable(true);
        tap.setFocusable(true);
        tap.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) tapTempo();
            return false;
        });
        TextView tapHint = text("Gõ nhịp", 12, R.color.muted);
        tapHint.setGravity(Gravity.CENTER);
        tapHint.setIncludeFontPadding(false);
        tap.addView(bpm);
        tap.addView(tapHint);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, px(64), 1);
        sl.rightMargin = px(8);
        tempo.addView(styleBox, sl);
        tempo.addView(minus, new LinearLayout.LayoutParams(px(46), px(64)));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(px(74), px(64));
        tl.setMargins(px(6), 0, px(6), 0);
        tempo.addView(tap, tl);
        tempo.addView(plus, new LinearLayout.LayoutParams(px(46), px(64)));
        panel.addView(tempo, wide(ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        FrameLayout area = new FrameLayout(this);
        area.addView(manualArea = buildManual());
        area.addView(songArea = buildSong());
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        al.topMargin = px(12);
        panel.addView(area, al);

        LinearLayout bottom = row();
        end = button("Kết bài", 20, v -> player.engine.end());
        end.setBackground(ripple(shape(R.color.surface, R.color.accent, 16)));
        play = button("", 20, v -> {
            if (player.engine.phase() == Engine.IDLE || player.engine.phase() == Engine.TAIL) startFrom(-1);
            else player.stop();
        });
        bottom.addView(play, new LinearLayout.LayoutParams(0, px(64), 1));
        LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(0, px(64), 1.4f);
        el.leftMargin = px(10);
        bottom.addView(end, el);
        panel.addView(bottom, wide(ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        return root;
    }

    private View buildManual() {
        LinearLayout box = column();
        String[] names = {SECTIONS[0], SECTIONS[1], SECTIONS[2], "Dồn trống"};
        for (int r = 0; r < 2; r++) {
            LinearLayout line = row();
            line.setGravity(Gravity.FILL);
            for (int c = 0; c < 2; c++) {
                int i = r * 2 + c;
                Button b = button(names[i], 20, v -> {
                    if (i == 3) player.engine.drumFill();
                    else if (playing()) player.engine.go(i);
                    else startFrom(i);
                });
                sectionButtons[i] = b;
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
                if (c > 0) l.leftMargin = px(10);
                line.addView(b, l);
            }
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
            if (r > 0) l.topMargin = px(10);
            box.addView(line, l);
        }
        return box;
    }

    private View buildSong() {
        LinearLayout box = column();
        LinearLayout head = row();
        songName = button("", 18, v -> pickSong());
        songName.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        songName.setBackground(ripple(shape(0, 0, 12)));
        songName.setPadding(px(4), 0, px(4), 0);
        Button more = button("⋮", 22, this::songMenu);
        more.setBackground(ripple(shape(0, 0, 12)));
        more.setContentDescription("Tuỳ chọn bài");
        head.addView(songName, new LinearLayout.LayoutParams(0, px(44), 1));
        TextView unit = text("Số ô nhịp", 13, R.color.muted);
        unit.setGravity(Gravity.CENTER);
        head.addView(unit, new LinearLayout.LayoutParams(px(128), ViewGroup.LayoutParams.WRAP_CONTENT));
        head.addView(more, new LinearLayout.LayoutParams(px(36), px(44)));
        box.addView(head, wide(ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        ScrollView scroll = new ScrollView(this);
        partList = column();
        scroll.addView(partList);
        box.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return box;
    }

    private void showParts() {
        partList.removeAllViews();
        partButtons.clear();
        Song song = store.song();
        songName.setText(song.name + "  ▾");
        for (int i = 0; i < song.parts.size(); i++) {
            int index = i;
            Engine.Part p = song.parts.get(i);
            LinearLayout line = row();
            Button name = button(SECTIONS[p.section], 17, v -> {
                if (playing()) player.engine.goPart(index);
                else startFrom(index);
            });
            name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            name.setPadding(px(16), 0, px(8), 0);
            partButtons.add(name);
            TextView bars = text(String.valueOf(p.bars), 18, R.color.text);
            bars.setGravity(Gravity.CENTER);
            bars.setTypeface(Typeface.DEFAULT_BOLD);
            bars.setFontFeatureSettings("tnum");
            Button less = outlined("−", 20, null), more = outlined("+", 20, null), menu = button("⋮", 20, v -> partMenu(v, index));
            less.setContentDescription("Bớt ô nhịp");
            more.setContentDescription("Thêm ô nhịp");
            menu.setContentDescription("Tuỳ chọn đoạn");
            menu.setBackground(ripple(shape(0, 0, 12)));
            repeat(less, () -> setBars(p, p.bars - 1, bars));
            repeat(more, () -> setBars(p, p.bars + 1, bars));
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, px(48), 1);
            nl.rightMargin = px(8);
            line.addView(name, nl);
            line.addView(less, new LinearLayout.LayoutParams(px(44), px(44)));
            line.addView(bars, new LinearLayout.LayoutParams(px(40), ViewGroup.LayoutParams.WRAP_CONTENT));
            line.addView(more, new LinearLayout.LayoutParams(px(44), px(44)));
            line.addView(menu, new LinearLayout.LayoutParams(px(36), px(44)));
            partList.addView(line, wide(ViewGroup.LayoutParams.WRAP_CONTENT, i == 0 ? 4 : 6));
        }
        Button add = outlined("+ Thêm đoạn", 16, v -> addPart(v));
        partList.addView(add, wide(px(48), 6));
        TextView tail = text("Hết đoạn cuối, trống tự dồn và kết bài.", 13, R.color.muted);
        tail.setGravity(Gravity.CENTER);
        partList.addView(tail, wide(ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        shown = "";
    }

    // ---------------- Thao tác ----------------

    private boolean playing() {
        int p = player.engine.phase();
        return p == Engine.COUNT || p == Engine.PLAY;
    }

    /** from = -1: từ đầu; tự bấm thì là đoạn, theo bài thì là vị trí trong bài. */
    private void startFrom(int from) {
        if (store.songMode) player.engine.startSong(store.song().parts, Math.max(0, from));
        else player.engine.start(from < 0 ? Engine.VERSE : from);
        player.started();
        tick();
    }

    private void setMode(boolean song) {
        if (store.songMode == song) return;
        player.stop();
        store.songMode = song;
        store.save();
        applyStyle();
        showMode();
    }

    private void showMode() {
        boolean song = store.songMode;
        select(manualTab, !song);
        select(songTab, song);
        manualArea.setVisibility(song ? View.GONE : View.VISIBLE);
        songArea.setVisibility(song ? View.VISIBLE : View.GONE);
        showParts();
        showStyle();
    }

    private void select(Button b, boolean on) {
        b.setBackground(ripple(shape(on ? R.color.velvet : 0, 0, 12)));
        b.setTextColor(getColor(on ? R.color.accent : R.color.muted));
        b.setSelected(on);
    }

    private Style currentStyle() {
        return player.library.find(store.songMode ? store.song().style : store.style);
    }

    private int currentBpm() {
        return store.songMode ? store.song().bpm : store.bpm;
    }

    private void applyStyle() {
        player.engine.setStyle(currentStyle(), currentBpm());
    }

    private void showStyle() {
        Style s = currentStyle();
        styleName.setText(s.name + "  ▾");
        styleInfo.setText(s.group + " · " + s.meter());
        bpm.setText(String.valueOf(currentBpm()));
        bpm.setContentDescription("Tempo " + currentBpm());
        kitView.scene.setUsed(s.uses(player.library.fills));
        if (!playing()) kitView.scene.setBeat(s.beats, -1, false);
        kitView.invalidate();
    }

    private void setBpm(int v) {
        v = Math.max(MIN_BPM, Math.min(MAX_BPM, v));
        if (store.songMode) store.song().bpm = v;
        else store.bpm = v;
        player.engine.setBpm(v);
        bpm.setText(String.valueOf(v));
        bpm.setContentDescription("Tempo " + v);
        store.save();
    }

    /** Lấy trung bình tối đa 6 lần gõ gần nhất; ngừng quá 2 giây thì tính lại từ đầu. */
    private void tapTempo() {
        long now = SystemClock.uptimeMillis();
        boolean fresh = taps.length == 0 || now - taps[taps.length - 1] > 2000;
        int keep = fresh ? 0 : Math.min(5, taps.length);
        long[] t = new long[keep + 1];
        System.arraycopy(taps, taps.length - keep, t, 0, keep);
        t[keep] = now;
        taps = t;
        if (keep > 0) setBpm(Math.round(60000f * keep / Math.max(1, now - t[0])));
    }

    private void setBars(Engine.Part p, int bars, TextView label) {
        p.bars = Math.max(1, Math.min(Song.MAX_BARS, bars));
        label.setText(String.valueOf(p.bars));
        songEdited();
    }

    private void songEdited() {
        store.save();
        player.engine.updateSong(store.song().parts);
    }

    private void addPart(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        for (int i = 0; i < 3; i++) m.getMenu().add(0, i, i, SECTIONS[i]);
        m.setOnMenuItemClickListener(it -> {
            store.song().parts.add(new Engine.Part(it.getItemId(), it.getItemId() == Engine.VERSE ? 16 : it.getItemId() == Engine.CHORUS ? 8 : 4));
            songEdited();
            showParts();
            return true;
        });
        m.show();
    }

    private void partMenu(View anchor, int index) {
        List<Engine.Part> parts = store.song().parts;
        Engine.Part p = parts.get(index);
        PopupMenu m = new PopupMenu(this, anchor);
        for (int i = 0; i < 3; i++) if (i != p.section) m.getMenu().add(0, i, i, "Đổi thành " + SECTIONS[i]);
        if (index > 0) m.getMenu().add(0, 10, 10, "Chuyển lên");
        if (index < parts.size() - 1) m.getMenu().add(0, 11, 11, "Chuyển xuống");
        if (parts.size() > 1) m.getMenu().add(0, 12, 12, "Xoá đoạn này");
        m.setOnMenuItemClickListener(it -> {
            int id = it.getItemId();
            if (id < 3) p.section = id;
            else {
                parts.remove(index);
                if (id < 12) parts.add(id == 10 ? index - 1 : index + 1, p);
            }
            songEdited();
            showParts();
            return true;
        });
        m.show();
    }

    private void pickSong() {
        String[] names = new String[store.songs.size()];
        for (int i = 0; i < names.length; i++) {
            Song s = store.songs.get(i);
            names[i] = s.name + "  (" + s.style + ", " + s.bpm + ")";
        }
        new AlertDialog.Builder(this).setTitle("Chọn bài")
                .setSingleChoiceItems(names, store.current, (d, i) -> {
                    d.dismiss();
                    openSong(i);
                })
                .setPositiveButton("Bài mới", (d, i) -> askName("Bài mới", "Bài " + (store.songs.size() + 1), name -> {
                    store.songs.add(Song.create(name, currentStyle()));
                    openSong(store.songs.size() - 1);
                }))
                .setNegativeButton("Đóng", null).show();
    }

    private void openSong(int i) {
        if (i != store.current) player.stop();
        store.current = i;
        store.save();
        applyStyle();
        showMode();
    }

    private void songMenu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 0, 0, "Đổi tên bài");
        if (store.songs.size() > 1) m.getMenu().add(0, 1, 1, "Xoá bài");
        m.setOnMenuItemClickListener(it -> {
            Song song = store.song();
            if (it.getItemId() == 0) askName("Đổi tên bài", song.name, name -> {
                song.name = name;
                store.save();
                showParts();
            });
            else new AlertDialog.Builder(this).setMessage("Xoá bài “" + song.name + "”?")
                    .setPositiveButton("Xoá", (d, i) -> {
                        player.stop();
                        store.songs.remove(song);
                        store.current = Math.min(store.current, store.songs.size() - 1);
                        store.save();
                        applyStyle();
                        showMode();
                    }).setNegativeButton("Giữ lại", null).show();
            return true;
        });
        m.show();
    }

    private interface Named {
        void use(String name);
    }

    private void askName(String title, String initial, Named done) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setSingleLine();
        e.setText(initial);
        e.selectAll();
        FrameLayout f = new FrameLayout(this);
        f.setPadding(px(20), px(8), px(20), 0);
        f.addView(e);
        AlertDialog d = new AlertDialog.Builder(this).setTitle(title).setView(f)
                .setPositiveButton("Lưu", (x, i) -> {
                    String name = e.getText().toString().trim();
                    done.use(name.isEmpty() ? initial : name);
                }).setNegativeButton("Thôi", null).create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        e.requestFocus();
    }

    private void pickStyle() {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout list = column();
        list.setPadding(px(16), px(4), px(16), px(20));
        Style now = currentStyle();
        String group = "";
        LinearLayout line = null;
        for (Style s : player.library.styles) {
            if (!s.group.equals(group)) {
                group = s.group;
                TextView h = text(group, 14, R.color.muted);
                list.addView(h, wide(ViewGroup.LayoutParams.WRAP_CONTENT, 16));
                line = null;
            }
            if (line == null || line.getChildCount() == 2) {
                line = row();
                list.addView(line, wide(ViewGroup.LayoutParams.WRAP_CONTENT, 8));
            }
            Button b = outlined(s.name, 17, v -> {
                d.dismiss();
                if (store.songMode) store.song().style = s.name;
                else store.style = s.name;
                if (store.songMode) store.song().bpm = s.bpm;
                else store.bpm = s.bpm;
                store.save();
                applyStyle();
                showStyle();
            });
            if (s == now) {
                b.setBackground(ripple(shape(R.color.accent, 0, 14)));
                b.setTextColor(getColor(R.color.on_accent));
            }
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, px(52), 1);
            if (line.getChildCount() == 1) l.leftMargin = px(8);
            line.addView(b, l);
        }
        // hàng lẻ: chừa ô trống để nút không giãn hết chiều ngang
        for (int i = 0; i < list.getChildCount(); i++) {
            if (list.getChildAt(i) instanceof LinearLayout && ((LinearLayout) list.getChildAt(i)).getChildCount() == 1) {
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, 1, 1);
                l.leftMargin = px(8);
                ((LinearLayout) list.getChildAt(i)).addView(new View(this), l);
            }
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        d.setContentView(scroll);
        Window w = d.getWindow();
        GradientDrawable bg = shape(R.color.bg, 0, 20);
        w.setBackgroundDrawable(bg);
        w.setGravity(Gravity.BOTTOM);
        w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        d.show();
    }

    // ---------------- Cập nhật theo nhịp ----------------

    private void tick() {
        if (player == null || kitView == null) return;
        kitView.removeCallbacks(frame);
        if (visible) kitView.postOnAnimation(frame);
    }

    private void onFrame() {
        int phase = player.engine.phase();
        boolean on = phase == Engine.COUNT || phase == Engine.PLAY;
        long heard = player.heard();
        boolean have = player.engine.beatAt(heard, beat) && beat.phase != Engine.IDLE && phase != Engine.IDLE;
        int section = have && beat.phase == Engine.PLAY ? beat.section : Engine.NONE;
        int part = have && beat.phase == Engine.PLAY && store.songMode ? beat.part : Engine.NONE;
        int next = player.engine.pendingSection(), nextPart = player.engine.pendingPart();

        String line;
        if (!have) line = on ? "" : "Sẵn sàng";
        else if (beat.phase == Engine.COUNT) line = "Vào sau " + (beat.beats - beat.beat);
        else if (beat.phase == Engine.TAIL) line = "Kết bài";
        else {
            line = SECTIONS[beat.section] + " · ô nhịp " + (beat.bar + 1);
            if (store.songMode && beat.part < store.song().parts.size()) line += "/" + store.song().parts.get(beat.part).bars;
            if (next != Engine.NONE && phase == Engine.PLAY) line += "  →  " + SECTIONS[next];
        }
        kitView.scene.setBeat(have && beat.beats > 0 ? beat.beats : currentStyle().beats, have && on ? beat.beat : -1, have && beat.fill);
        kitView.scene.setMood(phase == Engine.IDLE ? 0 : section == Engine.CHORUS ? 1 : section == Engine.VERSE ? .55f : .35f);
        if (phase != Engine.IDLE) kitView.play(heard);
        else if (!wasIdle) kitView.halt();
        wasIdle = phase == Engine.IDLE;

        String key = on + "|" + section + "|" + part + "|" + next + "|" + nextPart + "|" + line + "|" + store.songMode + "|" + (have && beat.fill);
        if (!key.equals(shown)) {
            shown = key;
            status.setText(line);
            play.setText(on ? "Dừng" : "Bắt đầu");
            play.setBackground(ripple(on ? shape(R.color.surface, R.color.line, 16) : shape(R.color.accent, 0, 16)));
            play.setTextColor(getColor(on ? R.color.text : R.color.on_accent));
            end.setVisibility(on ? View.VISIBLE : View.GONE);
            for (int i = 0; i < 3; i++) mark(sectionButtons[i], i == section, i == next && phase == Engine.PLAY);
            sectionButtons[3].setBackground(ripple(shape(have && beat.fill ? R.color.teal_lit : R.color.teal, 0, 16)));
            sectionButtons[3].setEnabled(on);
            sectionButtons[3].setAlpha(on ? 1 : 0.45f);
            for (int i = 0; i < partButtons.size(); i++) mark(partButtons.get(i), i == part, i == nextPart && phase == Engine.PLAY);
            if (part != scrolledTo) {                    // đoạn đang chơi luôn nằm trong tầm mắt, thấy cả đoạn kế tiếp
                scrolledTo = part;
                if (part >= 0 && part < partButtons.size()) {
                    View row = (View) partButtons.get(part).getParent();
                    ((ScrollView) partList.getParent()).smoothScrollTo(0, Math.max(0, row.getTop() - px(4)));
                }
            }
            if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        if (visible && phase != Engine.IDLE) kitView.postOnAnimation(frame);
        else if (visible) kitView.postDelayed(frame, 100);
    }

    /** Đang chơi: sáng vàng như có đèn chiếu. Sắp chuyển tới: viền vàng. */
    private void mark(Button b, boolean on, boolean next) {
        b.setBackground(ripple(on ? shape(R.color.accent, 0, 16) : next ? shape(R.color.velvet, R.color.accent, 16) : shape(R.color.surface, R.color.line, 16)));
        b.setTextColor(getColor(on ? R.color.on_accent : R.color.text));
        b.setSelected(on);
    }

    // ---------------- Tiện ích dựng view ----------------

    private int px(float v) {
        return Math.round(v * dp);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams wide(int height, int top) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height);
        l.topMargin = px(top);
        return l;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(getColor(color));
        return t;
    }

    private Button button(String s, int sp, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(sp);
        b.setAllCaps(false);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(getColor(R.color.text));
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(px(6), 0, px(6), 0);
        b.setBackground(ripple(shape(R.color.surface, 0, 14)));
        if (click != null) b.setOnClickListener(click);
        return b;
    }

    private Button outlined(String s, int sp, View.OnClickListener click) {
        Button b = button(s, sp, click);
        b.setBackground(ripple(shape(R.color.surface, R.color.line, 14)));
        return b;
    }

    private GradientDrawable shape(int fill, int stroke, int radius) {
        GradientDrawable g = new GradientDrawable();
        int top = fill == R.color.surface ? R.color.surface_top : fill == R.color.accent ? R.color.accent_top
                : fill == R.color.teal ? R.color.teal_lit : fill;
        if (top == fill) g.setColor(fill == 0 ? 0 : getColor(fill));
        else {
            g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            g.setColors(new int[]{getColor(top), getColor(fill)});
        }
        if (stroke != 0) g.setStroke(px(stroke == R.color.accent ? 2 : 1), getColor(stroke));
        g.setCornerRadius(px(radius));
        return g;
    }

    private RippleDrawable ripple(GradientDrawable g) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xffffffff);
        mask.setCornerRadius(g.getCornerRadius());
        return new RippleDrawable(ColorStateList.valueOf(0x40ffe3b0), g, mask);
    }

    /** Bấm một lần tăng một nấc, giữ thì chạy liên tục. */
    private void repeat(Button b, Runnable step) {
        Runnable again = new Runnable() {
            @Override
            public void run() {
                if (!b.isPressed()) return;
                step.run();
                b.postDelayed(this, 70);
            }
        };
        b.setOnClickListener(v -> step.run());
        b.setOnLongClickListener(v -> {
            again.run();
            return true;
        });
    }
}
