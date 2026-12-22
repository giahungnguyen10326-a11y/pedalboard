package vn.demtrong;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.os.IBinder;

/** Giữ cho trống chạy tiếp khi mở app khác xem lời bài hát hoặc khi tắt màn hình. */
public final class PlayService extends Service {
    private static final String CHANNEL = "playing", STOP = "stop";

    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            stopDrums();                                 // rút tai nghe thì dừng, không phát ra loa ngoài
        }
    };

    @Override
    public void onCreate() {
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Đang đệm trống", NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        registerReceiver(unplugged, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopDrums();
            return START_NOT_STICKY;
        }
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, PlayService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        startForeground(1, new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_note)
                .setContentTitle("Đang đệm trống").setContentIntent(open).setOngoing(true)
                .addAction(new Notification.Action.Builder((Icon) null, "Dừng", stop).build()).build());
        if (Player.get() == null) stopSelf();
        return START_NOT_STICKY;
    }

    private void stopDrums() {
        Player p = Player.get();
        if (p != null) p.stop();
        else stopSelf();
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(unplugged);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
