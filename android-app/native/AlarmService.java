package com.paulmichaeldungao.nurturelog;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.io.File;
import android.os.Vibrator;

import androidx.core.app.NotificationCompat;

/** Rings like a real alarm clock: alarm volume at maximum, a loud beeping sound on a loop, strong vibration,
 *  and a full-screen alarm with Snooze and Done. Keeps ringing until you tap one of them; if nobody does,
 *  it snoozes itself after 10 minutes and rings again (up to 3 times), like the Clock app. */
public class AlarmService extends Service {
    static final String ACTION_RING = "com.paulmichaeldungao.nurturelog.RING";
    static final String ACTION_STOP = "com.paulmichaeldungao.nurturelog.STOP";
    static final String ACTION_DONE = "com.paulmichaeldungao.nurturelog.DONE";
    static final String ACTION_SNOOZE = "com.paulmichaeldungao.nurturelog.SNOOZE";
    static final String CHANNEL = "nl_real_alarm_v2";
    static final int SNOOZE_MIN = 10;
    static final int RING_MIN = 10;
    static final int MAX_ROUNDS = 3;

    static volatile int ringingId = 0;
    static volatile String ringingTitle = "";
    static volatile String ringingBody = "";
    static volatile long ringingSince = 0;

    private String key = "", title = "", body = "", sound = "beep";
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private AudioAttributes alarmAttrs;
    private int round = 1;
    private MediaPlayer player;
    private Vibrator vibrator;
    private PowerManager.WakeLock wake;
    private AudioFocusRequest focus;
    private int oldVolume = -1;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override public IBinder onBind(Intent intent) { return null; }

    static void saveAction(Context ctx, int id, String key, String action, long until) {
        SharedPreferences p = ctx.getSharedPreferences("nl_alarm", Context.MODE_PRIVATE);
        p.edit().putInt("id", id).putString("key", key == null ? "" : key).putString("action", action)
                .putLong("at", System.currentTimeMillis()).putLong("until", until).apply();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) { stopRinging(); return START_NOT_STICKY; }
        if (ACTION_DONE.equals(action)) { saveAction(this, ringingId, key, "done", 0); stopRinging(); return START_NOT_STICKY; }
        if (ACTION_SNOOZE.equals(action)) { snooze("snooze"); return START_NOT_STICKY; }

        int id = intent != null ? intent.getIntExtra("id", 1) : 1;
        title = intent != null && intent.getStringExtra("title") != null ? intent.getStringExtra("title") : "Feeding time";
        body = intent != null && intent.getStringExtra("body") != null ? intent.getStringExtra("body") : "";
        key = intent != null && intent.getStringExtra("key") != null ? intent.getStringExtra("key") : "";
        round = intent != null ? intent.getIntExtra("round", 1) : 1;
        sound = intent != null && intent.getStringExtra("sound") != null ? intent.getStringExtra("sound") : "beep";

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Feeding alarms", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Rings like an alarm clock when a feed is late");
            ch.setSound(null, null); // the service plays the alarm sound itself, on the alarm volume
            ch.enableVibration(false);
            ch.setBypassDnd(true);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }

        PendingIntent screen = alarmScreen(this, 7002);
        Notification n = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(icon())
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(screen)
                .setFullScreenIntent(screen, true)
                .addAction(0, "Snooze " + SNOOZE_MIN + " min", servicePending(this, ACTION_SNOOZE, 7003))
                .addAction(0, "Done", servicePending(this, ACTION_DONE, 7004))
                .build();

        if (Build.VERSION.SDK_INT >= 29) startForeground(4242, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(4242, n);

        ringingId = id;
        ringingTitle = title;
        ringingBody = body;
        ringingSince = System.currentTimeMillis();
        startRinging();
        try { startActivity(new Intent(this, AlarmActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)); } catch (Exception e) { /* the full-screen alert opens it instead */ }
        handler.removeCallbacksAndMessages(null);
        // like the Clock app: if nobody answers, snooze by itself and ring again
        handler.postDelayed(() -> { if (round < MAX_ROUNDS) snooze("auto"); else { saveAction(this, ringingId, key, "missed", 0); stopRinging(); } }, RING_MIN * 60 * 1000L);
        return START_NOT_STICKY;
    }

    static PendingIntent alarmScreen(Context ctx, int req) {
        Intent i = new Intent(ctx, AlarmActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static PendingIntent servicePending(Context ctx, String action, int req) {
        Intent i = new Intent(ctx, AlarmService.class);
        i.setAction(action);
        return PendingIntent.getService(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private int icon() {
        int r = getResources().getIdentifier("ic_stat_nurture", "drawable", getPackageName());
        return r != 0 ? r : android.R.drawable.ic_lock_idle_alarm;
    }

    private void snooze(String why) {
        long until = System.currentTimeMillis() + SNOOZE_MIN * 60 * 1000L;
        int id = ringingId == 0 ? 1 : ringingId;
        try {
            Intent i = new Intent(this, AlarmReceiver.class);
            i.setAction("com.paulmichaeldungao.nurturelog.ALARM_" + id);
            i.putExtra("id", id);
            i.putExtra("title", title);
            i.putExtra("body", body);
            i.putExtra("key", key);
            i.putExtra("round", "auto".equals(why) ? round + 1 : 1);
            i.putExtra("sound", sound);
            PendingIntent fire = PendingIntent.getBroadcast(this, id, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setAlarmClock(new AlarmManager.AlarmClockInfo(until, alarmScreen(this, 7005)), fire);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, fire);
        } catch (Exception ignored) { }
        saveAction(this, id, key, "auto".equals(why) ? "auto-snooze" : "snooze", until);
        stopRinging();
    }

    private void startRinging() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (wake == null) wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NurtureLog:alarm");
            if (!wake.isHeld()) wake.acquire((RING_MIN + 1) * 60 * 1000L);
        } catch (Exception ignored) { }
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        try {
            if (oldVolume < 0) oldVolume = am.getStreamVolume(AudioManager.STREAM_ALARM);
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
        } catch (Exception ignored) { }
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs).build();
                am.requestAudioFocus(focus);
            }
        } catch (Exception ignored) { }
        alarmAttrs = attrs;
        if ("raj".equals(sound)) {
            try {
                tts = new TextToSpeech(this, status -> {
                    ttsReady = status == TextToSpeech.SUCCESS;
                    if (ttsReady) {
                        tts.setAudioAttributes(alarmAttrs);
                        tts.setSpeechRate(1.05f);
                        tts.setPitch(1.05f);
                    }
                });
            } catch (Exception ignored) { }
            beepThen(this::voiceThenAgain);   // loud beeps first, then Raj, then again…
        } else {
            loopBeep();
        }
        try {
            vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            long[] pattern = {0, 1000, 300, 1000, 300, 1500, 600};
            if (vibrator != null) {
                if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0), attrs);
                else vibrator.vibrate(pattern, 0);
            }
        } catch (Exception ignored) { }
    }

    private Uri beepUri() {
        int raw = getResources().getIdentifier("nl_wake", "raw", getPackageName());
        return raw != 0 ? Uri.parse("android.resource://" + getPackageName() + "/" + raw) : RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
    }

    private void releasePlayer() { try { if (player != null) { player.stop(); player.release(); } } catch (Exception ignored) { } player = null; }

    private void loopBeep() {
        try {
            releasePlayer();
            player = new MediaPlayer();
            player.setAudioAttributes(alarmAttrs);
            player.setDataSource(this, beepUri());
            player.setLooping(true);
            player.prepare();
            player.start();
        } catch (Exception e) {
            try {
                player = new MediaPlayer();
                player.setAudioAttributes(alarmAttrs);
                player.setDataSource(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
                player.setLooping(true);
                player.prepare();
                player.start();
            } catch (Exception ignored) { }
        }
    }

    /** One burst of the loud beeps (about 2 seconds), then the next step. */
    private void beepThen(Runnable next) {
        if (ringingId == 0) return;
        try {
            releasePlayer();
            player = new MediaPlayer();
            player.setAudioAttributes(alarmAttrs);
            player.setDataSource(this, beepUri());
            player.setLooping(false);
            player.setOnCompletionListener(m -> handler.postDelayed(next, 250));
            player.prepare();
            player.start();
        } catch (Exception e) { loopBeep(); }
    }

    /** Raj shouts the reminder (his natural voice if it was saved, otherwise the phone's voice), then beeps again. */
    private void voiceThenAgain() {
        if (ringingId == 0) return;
        Runnable again = () -> beepThen(this::voiceThenAgain);
        File f = new File(getFilesDir(), "raj_alarm.mp3");
        if (f.exists() && f.length() > 1000) {
            try {
                releasePlayer();
                player = new MediaPlayer();
                player.setAudioAttributes(alarmAttrs);
                player.setDataSource(f.getPath());
                player.setOnCompletionListener(m -> handler.postDelayed(again, 300));
                player.prepare();
                player.start();
                return;
            } catch (Exception ignored) { }
        }
        String text = getSharedPreferences("nl_alarm", Context.MODE_PRIVATE).getString("voiceText", "Wake up! Tell Mommy it's feeding time!");
        if (tts != null && ttsReady) {
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { handler.postDelayed(again, 300); }
                @Override public void onError(String id) { handler.postDelayed(again, 300); }
            });
            Bundle b = new Bundle();
            b.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
            if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, b, "nl_alarm_voice") == TextToSpeech.SUCCESS) return;
        }
        handler.postDelayed(again, 300); // no voice available yet: keep beeping
    }

    private void stopRinging() {
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        try { if (tts != null) { tts.stop(); tts.shutdown(); } } catch (Exception ignored) { }
        tts = null; ttsReady = false;
        try { if (vibrator != null) vibrator.cancel(); } catch (Exception ignored) { }
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        try { if (oldVolume >= 0) am.setStreamVolume(AudioManager.STREAM_ALARM, oldVolume, 0); } catch (Exception ignored) { }
        try { if (focus != null && Build.VERSION.SDK_INT >= 26) am.abandonAudioFocusRequest(focus); } catch (Exception ignored) { }
        oldVolume = -1;
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Exception ignored) { }
        ringingId = 0;
        ringingTitle = "";
        ringingBody = "";
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (ringingId != 0) stopRinging();
        super.onDestroy();
    }
}
