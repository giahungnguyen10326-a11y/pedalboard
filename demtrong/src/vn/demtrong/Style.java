package vn.demtrong;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Một điệu trống. Cú pháp file xem đầu assets/styles.txt. */
final class Style {
    static final int INTRO = 0, VERSE = 1, CHORUS = 2;

    /** Các nốt của một hoặc hai ô nhịp: hits[nhạc cụ][ô] = 0..3, null nếu nhạc cụ không đánh. */
    static final class Pattern {
        byte[][] hits;
        int steps;
    }

    static final class Fill {
        String family;
        int beats;
        Pattern pattern;
    }

    static final class Library {
        final List<Style> styles = new ArrayList<>();
        final List<Fill> fills = new ArrayList<>();

        Style find(String name) {
            for (Style s : styles) if (s.name.equals(name)) return s;
            return styles.get(0);
        }
    }

    String name, group, family;
    int beats, res, bpm, swing;
    /** Mẫu chính của từng đoạn, và mẫu biến tấu ở ô nhịp thứ 4 (có thể null). */
    final Pattern[] main = new Pattern[3], variation = new Pattern[3];

    int stepsPerBar() {
        return beats * res;
    }

    String meter() {
        if (res == 4) return beats + "/4";
        return beats * 3 + "/8";
    }

    /** Đánh dấu các nhạc cụ điệu này dùng tới, kể cả trong câu dồn. */
    boolean[] uses(List<Fill> fills) {
        boolean[] used = new boolean[main[0].hits.length];
        List<Pattern> all = new ArrayList<>(java.util.Arrays.asList(main));
        all.addAll(java.util.Arrays.asList(variation));
        for (Fill f : fills) if (f.family.equals(family)) all.add(f.pattern);
        for (Pattern p : all) for (int i = 0; p != null && i < used.length; i++) used[i] |= p.hits[i] != null;
        return used;
    }

    static Library parse(InputStream in, Kit kit) throws IOException {
        Library lib = new Library();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        Style st = null;
        Fill fill = null;
        Pattern cur = null;
        int no = 0;
        for (String line; (line = r.readLine()) != null; ) {
            no++;
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            try {
                if (line.startsWith("=")) {
                    String[] f = line.substring(1).split("\\|");
                    st = new Style();
                    fill = null;
                    cur = null;
                    st.name = f[0].trim();
                    st.group = f[1].trim();
                    String[] m = f[2].trim().split("x");
                    st.beats = Integer.parseInt(m[0]);
                    st.res = Integer.parseInt(m[1]);
                    st.bpm = Integer.parseInt(f[3].trim());
                    st.family = f[4].trim();
                    st.swing = f.length > 5 ? Integer.parseInt(f[5].trim()) : 0;
                    lib.styles.add(st);
                } else if (line.startsWith("~")) {
                    String[] f = line.substring(1).trim().split("\\s+");
                    fill = new Fill();
                    fill.family = f[0];
                    fill.beats = Integer.parseInt(f[1]);
                    fill.pattern = cur = new Pattern();
                    cur.hits = new byte[kit.names.size()][];
                    lib.fills.add(fill);
                } else if (line.length() <= 2) {
                    int sec = "IAB".indexOf(line.charAt(0));
                    cur = new Pattern();
                    if (line.endsWith("2")) {
                        Pattern base = st.main[sec];
                        cur.hits = base.hits.clone();
                        cur.steps = base.steps;
                        st.variation[sec] = cur;
                    } else {
                        cur.hits = new byte[kit.names.size()][];
                        st.main[sec] = cur;
                    }
                } else {
                    String[] f = line.split("\\s+");
                    int inst = kit.names.indexOf(f[0]);
                    if (inst < 0) throw new IllegalArgumentException("không có nhạc cụ " + f[0]);
                    byte[] row = row(f[1]);
                    int bar = fill == null ? st.stepsPerBar() : fill.beats * (fill.family.equals("ba") ? 3 : 4);
                    if (row.length != bar && (fill != null || row.length != 2 * bar)) {
                        throw new IllegalArgumentException("dài " + row.length + " ô, cần " + bar);
                    }
                    cur.hits[inst] = row;
                    cur.steps = Math.max(cur.steps, row.length);
                }
            } catch (RuntimeException e) {
                throw new IOException("styles.txt dòng " + no + ": " + e.getMessage(), e);
            }
        }
        return lib;
    }

    private static byte[] row(String s) {
        s = s.replace("|", "");
        byte[] out = new byte[s.length()];
        for (int i = 0; i < out.length; i++) {
            int v = ".oxX".indexOf(s.charAt(i));
            if (v < 0) throw new IllegalArgumentException("ký tự lạ '" + s.charAt(i) + "'");
            out[i] = (byte) v;
        }
        return out;
    }
}
