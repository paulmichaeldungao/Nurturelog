package com.paulmichaeldungao.nurturelog;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/** Before a late-feed alarm rings, read Mom's live session from the cloud.
 *  Feeding now  -> stay quiet and look again in 30 min.
 *  Feed logged / time moved -> stay quiet and set the alarm for the new time.
 *  No answer within ~8 s (offline) -> ring anyway, so a late feed is never missed. */
public class FeedCheck {
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("nl_cloud", Context.MODE_PRIVATE); }

    static boolean hasCloud(Context c) {
        SharedPreferences p = prefs(c);
        return !p.getString("refresh", "").isEmpty() && !p.getString("key", "").isEmpty() && !p.getString("docUrl", "").isEmpty();
    }

    static String read(HttpURLConnection con) throws Exception {
        InputStream in = con.getResponseCode() < 400 ? con.getInputStream() : con.getErrorStream();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096]; int n;
        while (in != null && (n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toString("UTF-8");
    }

    static HttpURLConnection open(String url, String referer) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(3000); con.setReadTimeout(3000);
        if (referer != null && !referer.isEmpty()) con.setRequestProperty("Referer", referer);
        return con;
    }

    static String idToken(Context c) throws Exception {
        SharedPreferences p = prefs(c);
        HttpURLConnection con = open("https://securetoken.googleapis.com/v1/token?key=" + p.getString("key", ""), p.getString("referer", ""));
        con.setRequestMethod("POST"); con.setDoOutput(true);
        con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        byte[] body = ("grant_type=refresh_token&refresh_token=" + URLEncoder.encode(p.getString("refresh", ""), "UTF-8")).getBytes("UTF-8");
        OutputStream o = con.getOutputStream(); o.write(body); o.close();
        if (con.getResponseCode() != 200) throw new Exception("token " + con.getResponseCode());
        JSONObject j = new JSONObject(read(con));
        String nr = j.optString("refresh_token", "");
        if (!nr.isEmpty()) p.edit().putString("refresh", nr).apply();
        return j.getString("id_token");
    }

    static JSONObject field(JSONObject fields, String name) {
        JSONObject f = fields == null ? null : fields.optJSONObject(name);
        if (f == null) return null;
        JSONObject m = f.optJSONObject("mapValue");
        return m == null ? null : m.optJSONObject("fields");
    }

    static double num(JSONObject fields, String name) {
        JSONObject f = fields == null ? null : fields.optJSONObject(name);
        if (f == null) return 0;
        if (f.has("integerValue")) return Double.parseDouble(f.optString("integerValue", "0"));
        return f.optDouble("doubleValue", 0);
    }

    static boolean bool(JSONObject fields, String name) {
        JSONObject f = fields == null ? null : fields.optJSONObject(name);
        return f != null && f.optBoolean("booleanValue", false);
    }

    /** true = ring now. */
    static boolean shouldRing(Context c, String key) {
        long oldT;
        try { oldT = Long.parseLong(key.substring(5)); } catch (Exception e) { return true; }
        long now = System.currentTimeMillis();
        try {
            String tok = idToken(c);
            HttpURLConnection con = open(prefs(c).getString("docUrl", ""), prefs(c).getString("referer", ""));
            con.setRequestProperty("Authorization", "Bearer " + tok);
            if (con.getResponseCode() != 200) return true;
            JSONObject doc = new JSONObject(read(con)).optJSONObject("fields");
            JSONObject session = field(doc, "activeSession"), next = field(doc, "nextFeedState");
            long updated = (long) num(doc, "updatedAt");
            long newT = (long) num(next, "targetTimestampMs");
            long grace = prefs(c).getLong("graceMs", 15 * 60000L);
            boolean feeding = bool(session, "hasStarted") && now - updated < 3 * 3600000L;
            if (feeding) {
                if (now - oldT < 4 * 3600000L) reschedule(c, oldT, now + 30 * 60000L);
                return false;
            }
            if (newT > 0 && Math.abs(newT - oldT) > 60000L) {
                // a feed was logged or the time was changed: wait for the new time
                if (newT + grace > now + 5000) reschedule(c, newT, newT + grace);
                return false;
            }
            return true;
        } catch (Throwable t) {
            return true; // offline: better a ring than a missed feed
        }
    }

    static void reschedule(Context c, long target, long at) {
        SharedPreferences a = c.getSharedPreferences("nl_alarm", Context.MODE_PRIVATE);
        Intent i = new Intent(c, AlarmReceiver.class);
        i.setAction("com.paulmichaeldungao.nurturelog.ALARM_1");
        i.putExtra("id", 1);
        i.putExtra("title", "Feeding time — feed is late");
        i.putExtra("body", "The feed hasn’t started yet.");
        i.putExtra("key", "feed|" + target);
        i.putExtra("sound", prefs(c).getString("sound", "raj"));
        i.putExtra("round", 1);
        PendingIntent fire = PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, AlarmService.alarmScreen(c, 5001)), fire);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire);
        }
    }
}
