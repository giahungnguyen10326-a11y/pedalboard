package vn.demtrong;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Bộ tiếng trống: mọi mẫu nằm chung một mảng PCM 16 bit, stereo, 48 kHz (tạo bởi tools/make_kit.py). */
final class Kit {
    static final class Take {
        int pos, len, anchor;
    }

    /** Chênh lệch độ to giữa các lớp nhẹ/thường/mạnh, khớp với LAYER_DB trong make_kit.py. */
    private static final float[] LAYER_DB = {0, -11, -4, 0};

    final short[] pcm;
    final List<String> names = new ArrayList<>();
    private final List<List<List<Take>>> takes = new ArrayList<>();

    Kit(InputStream index, InputStream data) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(index, StandardCharsets.UTF_8));
        int end = 0;
        for (String line; (line = r.readLine()) != null; ) {
            String[] f = line.trim().split(" ");
            if (f.length != 5) continue;
            int i = names.indexOf(f[0]);
            if (i < 0) {
                i = names.size();
                names.add(f[0]);
                List<List<Take>> layers = new ArrayList<>();
                for (int k = 0; k < 4; k++) layers.add(new ArrayList<Take>());
                takes.add(layers);
            }
            Take t = new Take();
            t.pos = Integer.parseInt(f[2]);
            t.len = Integer.parseInt(f[3]);
            t.anchor = Integer.parseInt(f[4]);
            takes.get(i).get(Integer.parseInt(f[1])).add(t);
            end = Math.max(end, t.pos + t.len);
        }
        pcm = new short[end * 2];
        byte[] buf = new byte[1 << 16];
        int o = 0, have = 0;
        for (int n; o < pcm.length && (n = data.read(buf, have, buf.length - have)) > 0; ) {
            have += n;
            int whole = have & ~1;
            for (int k = 0; k < whole && o < pcm.length; k += 2) {
                pcm[o++] = (short) ((buf[k] & 0xff) | (buf[k + 1] << 8));
            }
            if (have > whole) buf[0] = buf[whole];
            have -= whole;
        }
        if (o < pcm.length) throw new IOException("kit.pcm thiếu dữ liệu: " + o + "/" + pcm.length);
    }

    /** Lớp gần nhất có mẫu; ưu tiên lớp mạnh hơn vì hạ âm lượng nghe tự nhiên hơn nâng lên. */
    int nearestLayer(int inst, int layer) {
        for (int l = layer; l <= 3; l++) if (!takes.get(inst).get(l).isEmpty()) return l;
        for (int l = layer; l >= 1; l--) if (!takes.get(inst).get(l).isEmpty()) return l;
        throw new IllegalStateException(names.get(inst));
    }

    List<Take> takes(int inst, int layer) {
        return takes.get(inst).get(layer);
    }

    static float layerGain(int wanted, int used) {
        return (float) Math.pow(10, (LAYER_DB[wanted] - LAYER_DB[used]) / 20);
    }
}
