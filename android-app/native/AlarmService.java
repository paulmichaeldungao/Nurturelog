package com.paulmichaeldungao.nurturelog;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

import androidx.core.app.NotificationCompat;

/** Rings like a real alarm: alarm volume turned to max, the phone's alarm sound on a loop, vibration,
 *  and a full-screen alert that opens NurtureLog. Stops when tapped, or by itself after 10 minutes. */
public class AlarmService extends Service {
    static final String ACTION_RING = "com.paulmichaeldungao.nurturelog.RING";
    static final String ACTION_STOP = "com.paulmichaeldungao.nurturelog.STOP";
    static final String CHANNEL = "nl_real_alarm";
    static volatile int ringingId = 0;
    static volatile String ringingTitle = "";

    private MediaPlayer player;
    private Vibrator vibrator;
    private PowerManager.WakeLock wake;
    private int oldVolume = -1;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) { stopRinging(); return START_NOT_STICKY; }

        int id = intent != null ? intent.getIntExtra("id", 1) : 1;
        String title = intent != null && intent.getStringExtra("title") != null ? intent.getStringExtra("title") : "NurtureLog alarm";
        String body = intent != null && intent.getStringExtra("body") != null ? intent.getStringExtra("body") : "";

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Late feed & vitamin alarms", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Rings like an alarm when a feed or vitamins run late");
            ch.setSound(null, null); // the service plays the alarm sound itself, on the alarm volume
            ch.enableVibration(false);
            ch.setBypassDnd(true);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }

        Intent stopI = new Intent(this, AlarmService.class);
        stopI.setAction(ACTION_STOP);
        PendingIntent stopP = PendingIntent.getService(this, 7001, stopI, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = NativeAlarmPlugin.openApp(this, 7002);

        Notification n = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(getResources().getIdentifier("ic_stat_nurture", "drawable", getPackageName()) != 0
                        ? getResources().getIdentifier("ic_stat_nurture", "drawable", getPackageName())
                        : android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(open)
                .setFullScreenIntent(open, true)
                .addAction(0, "Stop", stopP)
                .addAction(0, "Open NurtureLog", open)
                .build();

        if (Build.VERSION.SDK_INT >= 29) startForeground(4242, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(4242, n);

        ringingId = id;
        ringingTitle = title;
        startRinging();
        try { startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("fromAlarm", true)); } catch (Exception e) { /* the full-screen alert opens it instead */ }
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(this::stopRinging, 10 * 60 * 1000);
        return START_NOT_STICKY;
    }

    private void startRinging() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (wake == null) { wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NurtureLog:alarm"); }
            if (!wake.isHeld()) wake.acquire(11 * 60 * 1000L);
        } catch (Exception ignored) { }
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (oldVolume < 0) oldVolume = am.getStreamVolume(AudioManager.STREAM_ALARM);
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
        } catch (Exception ignored) { }
        try {
            if (player != null) { player.release(); player = null; }
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            player.setDataSource(this, uri);
            player.setLooping(true);
            player.prepare();
            player.start();
        } catch (Exception e) {
            try {
                int raw = getResources().getIdentifier("nurture_alarm", "raw", getPackageName());
                if (raw != 0) {
                    player = new MediaPlayer();
                    player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                    player.setDataSource(this, Uri.parse("android.resource://" + getPackageName() + "/" + raw));
                    player.setLooping(true);
                    player.prepare();
                    player.start();
                }
            } catch (Exception ignored) { }
        }
        try {
            vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            long[] pattern = {0, 800, 400, 800, 400, 1200, 800};
            if (vibrator != null) {
                if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0));
                else vibrator.vibrate(pattern, 0);
            }
        } catch (Exception ignored) { }
    }

    private void stopRinging() {
        handler.removeCallbacksAndMessages(null);
        try { if (player != null) { player.stop(); player.release(); } } catch (Exception ignored) { }
        player = null;
        try { if (vibrator != null) vibrator.cancel(); } catch (Exception ignored) { }
        try {
            if (oldVolume >= 0) {
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                am.setStreamVolume(AudioManager.STREAM_ALARM, oldVolume, 0);
            }
        } catch (Exception ignored) { }
        oldVolume = -1;
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Exception ignored) { }
        ringingId = 0;
        ringingTitle = "";
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (ringingId != 0) stopRinging();
        super.onDestroy();
    }
}
