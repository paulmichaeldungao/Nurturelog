package com.paulmichaeldungao.nurturelog;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/** Real phone alarms for NurtureLog: they ring on the alarm volume, with the screen locked, like the Clock app. */
@CapacitorPlugin(name = "NativeAlarm")
public class NativeAlarmPlugin extends Plugin {

    static PendingIntent firePending(Context ctx, int id, String title, String body) { return firePending(ctx, id, title, body, "", "beep"); }

    static PendingIntent firePending(Context ctx, int id, String title, String body, String key, String sound) {
        Intent i = new Intent(ctx, AlarmReceiver.class);
        i.setAction("com.paulmichaeldungao.nurturelog.ALARM_" + id);
        i.putExtra("id", id);
        i.putExtra("title", title);
        i.putExtra("body", body);
        i.putExtra("key", key);
        i.putExtra("sound", sound);
        i.putExtra("round", 1);
        return PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static PendingIntent openApp(Context ctx, int req) {
        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        open.putExtra("fromAlarm", true);
        return PendingIntent.getActivity(ctx, req, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @PluginMethod
    public void schedule(PluginCall call) {
        Integer id = call.getInt("id");
        Long at = call.getLong("at");
        String title = call.getString("title", "NurtureLog");
        String body = call.getString("body", "");
        String key = call.getString("key", "");
        String sound = call.getString("sound", "beep");
        if (id == null || at == null) { call.reject("id and at are required"); return; }
        Context ctx = getContext();
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        PendingIntent fire = firePending(ctx, id, title, body, key, sound);
        boolean exact = true;
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) exact = false;
            if (exact) am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, AlarmService.alarmScreen(ctx, 5000 + id)), fire);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire);
        } catch (SecurityException e) {
            exact = false;
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire);
        }
        JSObject ret = new JSObject();
        ret.put("exact", exact);
        call.resolve(ret);
    }

    @PluginMethod
    public void cancel(PluginCall call) {
        Integer id = call.getInt("id");
        if (id == null) { call.reject("id is required"); return; }
        Context ctx = getContext();
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        am.cancel(firePending(ctx, id, "", ""));
        call.resolve();
    }

    @PluginMethod
    public void stop(PluginCall call) {
        Context ctx = getContext();
        Intent s = new Intent(ctx, AlarmService.class);
        s.setAction(AlarmService.ACTION_STOP);
        try { ctx.startService(s); } catch (Exception e) { /* not running */ }
        call.resolve();
    }

    @PluginMethod
    public void status(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("ringing", AlarmService.ringingId != 0);
        ret.put("id", AlarmService.ringingId);
        ret.put("title", AlarmService.ringingTitle);
        call.resolve(ret);
    }

    /** Raj's alarm line: the words (for the phone's voice) and, if available, his natural-voice recording. */
    @PluginMethod
    public void setAlarmVoice(PluginCall call) {
        Context ctx = getContext();
        String text = call.getString("text", "");
        String data = call.getString("data", null);
        ctx.getSharedPreferences("nl_alarm", Context.MODE_PRIVATE).edit().putString("voiceText", text).apply();
        java.io.File f = new java.io.File(ctx.getFilesDir(), "raj_alarm.mp3");
        try {
            if (data != null && !data.isEmpty()) {
                byte[] bytes = android.util.Base64.decode(data, android.util.Base64.DEFAULT);
                java.io.FileOutputStream out = new java.io.FileOutputStream(f);
                out.write(bytes);
                out.close();
            } else if (f.exists()) {
                f.delete();
            }
            JSObject r = new JSObject();
            r.put("natural", f.exists());
            call.resolve(r);
        } catch (Exception e) {
            call.reject("Couldn't save Raj's alarm voice");
        }
    }

    /** Lets a late-feed alarm check Mom's live feed in the cloud before it rings, even with the app closed. */
    @PluginMethod
    public void setCloud(PluginCall call) {
        android.content.SharedPreferences.Editor e = getContext().getSharedPreferences("nl_cloud", Context.MODE_PRIVATE).edit();
        String refresh = call.getString("refresh", "");
        if (refresh.isEmpty()) { e.clear().apply(); call.resolve(); return; }
        e.putString("refresh", refresh)
         .putString("key", call.getString("key", ""))
         .putString("docUrl", call.getString("docUrl", ""))
         .putString("referer", call.getString("referer", ""))
         .putString("sound", call.getString("sound", "raj"))
         .putLong("graceMs", call.getLong("graceMs", 15 * 60000L))
         .apply();
        call.resolve();
    }

    /** What happened at the last alarm (done / snooze / auto-snooze / missed), so the app stays in step. */
    @PluginMethod
    public void lastAction(PluginCall call) {
        android.content.SharedPreferences p = getContext().getSharedPreferences("nl_alarm", Context.MODE_PRIVATE);
        JSObject ret = new JSObject();
        ret.put("id", p.getInt("id", 0));
        ret.put("key", p.getString("key", ""));
        ret.put("action", p.getString("action", ""));
        ret.put("at", p.getLong("at", 0));
        ret.put("until", p.getLong("until", 0));
        call.resolve(ret);
    }

    @PluginMethod
    public void permissions(PluginCall call) {
        Context ctx = getContext();
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        JSObject ret = new JSObject();
        ret.put("exact", Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms());
        ret.put("fullScreen", Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent());
        ret.put("notifications", Build.VERSION.SDK_INT < 24 || nm.areNotificationsEnabled());
        call.resolve(ret);
    }

    @PluginMethod
    public void openSettings(PluginCall call) {
        String which = call.getString("which", "app");
        Context ctx = getContext();
        Intent i;
        if ("exact".equals(which) && Build.VERSION.SDK_INT >= 31) {
            i = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.getPackageName()));
        } else if ("fullScreen".equals(which) && Build.VERSION.SDK_INT >= 34) {
            i = new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + ctx.getPackageName()));
        } else if ("battery".equals(which)) {
            i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        } else {
            i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.getPackageName()));
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { ctx.startActivity(i); call.resolve(); } catch (Exception e) { call.reject("Couldn't open settings"); }
    }
}
