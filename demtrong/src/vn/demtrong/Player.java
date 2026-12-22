package vn.demtrong;

import android.content.Context;
import android.content.Intent;
import android.content.res.AssetManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;

/** Đưa âm thanh của Engine ra loa; sống suốt đời tiến trình để vẫn chạy khi chuyển sang app khác. */
final class Player {
    interface Ready {
        void ready(Player p);
    }

    private static final int BLOCK = 480;                // 10 ms
    private static Player instance;
    private static boolean loading;
    private static Ready waiting;

    final Style.Library library;
    final Engine engine;
    private final Context app;
    private final AudioManager audio;
    private final AudioTrack track;
    private final AudioFocusRequest focus;
    private final AudioTimestamp stamp = new AudioTimestamp();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object wake = new Object();
    private long written;
    private boolean serviceOn;

    /** Nạp bộ tiếng trống ở luồng nền, gọi lại trên luồng chính. */
    static void load(Context c, Ready cb) {
        if (instance != null) {
            cb.ready(instance);
            return;
        }
        waiting = cb;
        if (loading) return;
        loading = true;
        Context app = c.getApplicationContext();
        Handler h = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                long t = System.nanoTime();
                Player p = new Player(app);
                Log.i("DemTrong", "Nạp xong sau " + (System.nanoTime() - t) / 1000000 + " ms");
                h.post(() -> {
                    instance = p;
                    if (waiting != null) waiting.ready(p);
                    waiting = null;
                });
            } catch (IOException e) {
                throw new IllegalStateException(e);      // thiếu file trong APK: lỗi đóng gói
            }
        }, "load").start();
    }

    static void forget(Ready cb) {
        if (waiting == cb) waiting = null;
    }

    static Player get() {
        return instance;
    }

    private Player(Context app) throws IOException {
        this.app = app;
        AssetManager am = app.getAssets();
        Kit kit;
        try (InputStream i = am.open("kit.txt"); InputStream d = am.open("kit.pcm")) {
            kit = new Kit(i, d);
        }
        try (InputStream i = am.open("styles.txt")) {
            library = Style.parse(i, kit);
        }
        engine = new Engine(kit, library.fills, library.styles.get(0), System.nanoTime());

        audio = app.getSystemService(AudioManager.class);
        AudioAttributes attrs = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(change -> {
                    if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop();
                }, main).build();
        AudioFormat format = new AudioFormat.Builder().setSampleRate(Engine.SR)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build();
        int min = AudioTrack.getMinBufferSize(Engine.SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        track = new AudioTrack.Builder().setAudioAttributes(attrs).setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(min, Engine.SR / 10 * 4)).build();
        Thread t = new Thread(this::run, "drums");
        t.start();
    }

    private void run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        short[] buf = new short[BLOCK * 2];
        int quiet = 30;                                  // mới mở app: nghỉ ngay, chưa mở đường ra loa
        while (true) {
            synchronized (wake) {
                if (engine.silent()) {
                    if (++quiet > 30) {                  // 0,3 giây im lặng: nghỉ để đỡ tốn pin
                        if (track.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
                            track.pause();
                            Log.i("DemTrong", "Nghỉ; số lần hụt âm thanh: " + track.getUnderrunCount());
                            main.post(this::finished);
                        }
                        try {
                            wake.wait();
                        } catch (InterruptedException e) {
                            return;
                        }
                        quiet = 0;
                        continue;
                    }
                } else quiet = 0;
            }
            if (track.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) track.play();
            engine.render(buf, BLOCK);
            if (track.write(buf, 0, buf.length) < 0) Log.e("DemTrong", "Không ghi được ra loa");
            synchronized (stamp) {
                written += BLOCK;
            }
        }
    }

    /** Gọi sau khi đã ra lệnh start cho engine. */
    void started() {
        audio.requestAudioFocus(focus);
        if (!serviceOn) {
            serviceOn = true;
            app.startForegroundService(new Intent(app, PlayService.class));
        }
        synchronized (wake) {
            wake.notifyAll();
        }
    }

    /** Chạm vào trống trên màn hình; không giành quyền phát của app khác. */
    void tap(int inst) {
        engine.tap(inst);
        synchronized (wake) {
            wake.notifyAll();
        }
    }

    void stop() {
        engine.stop();
    }

    private void finished() {
        if (engine.phase() != Engine.IDLE) return;
        audio.abandonAudioFocusRequest(focus);
        if (serviceOn) {
            serviceOn = false;
            app.stopService(new Intent(app, PlayService.class));
        }
    }

    /** Khung âm thanh đang thật sự vang ra loa (tính cả độ trễ của tai nghe Bluetooth nếu máy báo). */
    long heard() {
        long done;
        synchronized (stamp) {
            done = written;
        }
        long now = System.nanoTime();
        if (track.getTimestamp(stamp) && now - stamp.nanoTime < 2000000000L) {
            return Math.min(done, stamp.framePosition + (now - stamp.nanoTime) * Engine.SR / 1000000000L);
        }
        return Math.min(done, track.getPlaybackHeadPosition() & 0xffffffffL);
    }
}
