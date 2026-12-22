package vn.demtrong;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Chạy trên máy tính: kiểm tra mọi điệu, mọi lệnh chuyển đoạn; ghi WAV nghe thử nếu cho thư mục đích. */
public final class EngineTest {
    static volatile int failures;
    static Kit kit;
    static Style.Library lib;

    static synchronized void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            System.out.println("LỖI: " + what);
        }
    }

    static final class Run {
        final Engine e;
        final List<Engine.Beat> beats = new ArrayList<>();
        final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        final short[] buf = new short[480];
        long frame, last = -1;
        int hits;
        int peak;
        boolean keep;

        Run(Style s, long seed) {
            e = new Engine(kit, lib.fills, s, seed);
        }

        void block() {
            e.render(buf, 240);
            frame += 240;
            Engine.Beat b = new Engine.Beat();
            if (e.beatAt(frame, b) && b.frame != last) {
                last = b.frame;
                beats.add(b);
            }
            for (Engine.Hit h = new Engine.Hit(); e.hit(hits, h); hits++) {
                check(h.frame >= frame - 240, "cú đánh báo sau khi đã vang");
                check(h.frame <= frame + 48000 / 4, "cú đánh báo quá sớm");
            }
            for (short v : buf) {
                peak = Math.max(peak, Math.abs(v));
                if (keep) {
                    pcm.write(v);
                    pcm.write(v >> 8);
                }
            }
        }

        void until(int phase, int section, int maxSeconds) {
            for (long end = frame + maxSeconds * 48000L; frame < end; ) {
                block();
                if (!beats.isEmpty()) {
                    Engine.Beat b = now();
                    if (b.phase == phase && (section < 0 || b.section == section)) return;
                }
            }
            check(false, "chờ mãi không đến phase " + phase + " đoạn " + section);
        }

        void seconds(double s) {
            for (long end = frame + (long) (s * 48000); frame < end; ) block();
        }

        Engine.Beat now() {
            return beats.get(beats.size() - 1);
        }

        void wav(Path p) throws IOException {
            ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            h.put("RIFF".getBytes()).putInt(36 + pcm.size()).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1)
                    .putShort((short) 2).putInt(48000).putInt(192000).putShort((short) 4).putShort((short) 16)
                    .put("data".getBytes()).putInt(pcm.size());
            try (OutputStream o = Files.newOutputStream(p)) {
                o.write(h.array());
                pcm.writeTo(o);
            }
        }
    }

    public static void main(String[] a) throws Exception {
        Path assets = Paths.get(a[0]);
        try (InputStream i = Files.newInputStream(assets.resolve("kit.txt"));
             InputStream d = Files.newInputStream(assets.resolve("kit.pcm"))) {
            kit = new Kit(i, d);
        }
        try (InputStream i = Files.newInputStream(assets.resolve("styles.txt"))) {
            lib = Style.parse(i, kit);
        }
        Set<String> names = new HashSet<>();
        for (Style s : lib.styles) {
            check(names.add(s.name), "trùng tên " + s.name);
            for (int i = 0; i < 3; i++) check(s.main[i] != null, s.name + " thiếu đoạn " + i);
            int small = 0, bigFit = 0;
            for (Style.Fill f : lib.fills) if (f.family.equals(s.family)) {
                if (f.beats == 1) small++;
                else if (f.beats <= s.beats && f.beats <= 2) bigFit++;
            }
            check(small >= 2 && bigFit >= 2, s.name + " thiếu câu dồn");
            check((s.res == 3) == s.family.equals("ba"), s.name + " sai họ câu dồn");
        }
        Path out = a.length > 1 ? Paths.get(a[1]) : null;
        lib.styles.parallelStream().forEach(s -> song(s, out));
        lib.styles.parallelStream().forEach(EngineTest::manual);
        stopAndEdit();
        speed();
        System.out.println(failures == 0 ? "ĐẠT: " + lib.styles.size() + " điệu, " + lib.fills.size() + " câu dồn" : failures + " lỗi");
        System.exit(failures == 0 ? 0 : 1);
    }

    /** Cả bài tự chạy: đủ số ô nhịp từng đoạn, đúng tempo, kết rồi im. */
    static void song(Style s, Path out) {
        Run r = new Run(s, s.name.hashCode());
        r.keep = out != null;
        List<Engine.Part> parts = Arrays.asList(new Engine.Part(0, 2), new Engine.Part(1, 8), new Engine.Part(2, 4), new Engine.Part(1, 4));
        r.e.startSong(parts, 0);
        r.until(Engine.TAIL, Engine.ENDING, 200);
        int[] bars = new int[4];
        int prevPart = 0;
        for (Engine.Beat b : r.beats) if (b.phase == Engine.PLAY) {
            check(b.part >= prevPart, s.name + ": lùi đoạn");
            prevPart = b.part;
            if (b.beat == 0) bars[b.part]++;
            check(b.section == parts.get(b.part).section, s.name + ": sai đoạn");
        }
        check(Arrays.equals(bars, new int[]{2, 8, 4, 4}), s.name + ": số ô nhịp " + Arrays.toString(bars));
        double want = 48000 * 60.0 / s.bpm;
        for (int i = 1; i < r.beats.size(); i++) {
            Engine.Beat p = r.beats.get(i - 1), b = r.beats.get(i);
            if (p.phase != Engine.PLAY || b.phase != Engine.PLAY || b.part == 3 && b.bar == 3) continue;
            check(Math.abs(b.frame - p.frame - want) <= 1.01, s.name + ": phách dài " + (b.frame - p.frame) + ", cần " + want);
        }
        r.until(Engine.IDLE, -1, 6);
        r.seconds(5);
        check(r.e.silent(), s.name + ": chưa im hẳn sau khi kết");
        check(r.hits == r.e.hitCount() && r.hits > 100, s.name + ": sót cú đánh");
        check(r.peak > 9000, s.name + ": quá nhỏ " + r.peak);
        System.out.printf("%-13s %s %3d BPM  dài %5.1fs  đỉnh %.2f%n", s.name, s.meter(), s.bpm, r.frame / 48000.0, r.peak / 32767.0);
        try {
            if (out != null) r.wav(out.resolve(s.name.replace('/', '-') + ".wav"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Bấm tay ở mọi thời điểm trong ô nhịp: luôn chuyển đúng đầu ô nhịp, có câu dồn trước đó, không quá 2 ô nhịp. */
    static void manual(Style s) {
        double bar = s.beats * 60.0 / s.bpm;
        for (int k = 0; k < 16; k++) {
            Run r = new Run(s, k);
            r.e.start(Engine.VERSE);
            r.until(Engine.PLAY, Engine.VERSE, 10);
            r.seconds(bar * (1 + k / 16.0) + 0.001);
            long asked = r.frame;
            r.e.go(Engine.CHORUS);
            check(r.e.pendingSection() == Engine.CHORUS, s.name + ": không ghi nhận lệnh");
            r.until(Engine.PLAY, Engine.CHORUS, 20);
            Engine.Beat b = r.now(), before = r.beats.get(r.beats.size() - 2);
            check(b.beat == 0 && b.bar == 0, s.name + ": chuyển giữa ô nhịp");
            check(before.fill && before.beat == s.beats - 1, s.name + ": thiếu câu dồn, k=" + k);
            check((b.frame - asked) / 48000.0 <= 2 * bar + 0.2, s.name + ": chờ quá lâu, k=" + k);
            check(r.e.pendingSection() == Engine.NONE, s.name + ": lệnh còn treo");

            r.e.drumFill();
            r.seconds(2 * bar);
            check(r.now().section == Engine.CHORUS, s.name + ": dồn trống làm đổi đoạn");
            boolean filled = false;
            for (Engine.Beat x : r.beats) filled |= x.section == Engine.CHORUS && x.fill;
            check(filled, s.name + ": bấm dồn mà không dồn");

            Style other = lib.styles.get((lib.styles.indexOf(s) + 7) % lib.styles.size());
            r.e.setStyle(other, other.bpm);
            r.seconds(2 * bar);
            check(r.now().beats == other.beats, s.name + " -> " + other.name + ": không đổi điệu");
            r.e.go(Engine.VERSE);
            r.e.go(Engine.CHORUS);
            check(r.e.pendingSection() == Engine.NONE, s.name + ": không huỷ được lệnh chờ");
            r.e.end();
            r.until(Engine.TAIL, Engine.ENDING, 20);
            r.until(Engine.IDLE, -1, 6);
        }
    }

    static void stopAndEdit() {
        Run r = new Run(lib.styles.get(0), 1);
        r.e.start(Engine.INTRO);
        r.seconds(1);
        r.e.stop();
        r.seconds(0.5);
        check(r.e.silent() && r.now().phase == Engine.IDLE, "bấm dừng mà chưa im");
        r.e.tap(0);
        check(!r.e.silent(), "chạm trống mà không kêu");
        r.seconds(5);
        check(r.e.silent(), "chạm trống xong không tắt");
        // Sửa bài khi đang chơi
        r.e.startSong(Arrays.asList(new Engine.Part(1, 8), new Engine.Part(2, 8)), 0);
        r.until(Engine.PLAY, Engine.VERSE, 10);
        r.e.goPart(1);
        r.e.updateSong(Arrays.asList(new Engine.Part(1, 2)));
        r.until(Engine.TAIL, Engine.ENDING, 30);
    }

    static void speed() {
        Run r = new Run(lib.find("Disco"), 1);
        r.e.start(Engine.CHORUS);
        long t = System.nanoTime();
        r.seconds(60);
        System.out.printf("Dựng 60 giây hết %.2f giây%n", (System.nanoTime() - t) / 1e9);
    }
}
