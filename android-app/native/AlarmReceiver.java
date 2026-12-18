package com.paulmichaeldungao.nurturelog;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** The alarm time arrived: start the ringing service (it shows the alarm and opens NurtureLog). */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        Intent s = new Intent(ctx, AlarmService.class);
        s.setAction(AlarmService.ACTION_RING);
        s.putExtra("id", intent.getIntExtra("id", 1));
        s.putExtra("title", intent.getStringExtra("title"));
        s.putExtra("body", intent.getStringExtra("body"));
        s.putExtra("key", intent.getStringExtra("key"));
        s.putExtra("sound", intent.getStringExtra("sound"));
        s.putExtra("round", intent.getIntExtra("round", 1));
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(s);
            else ctx.startService(s);
        } catch (Exception e) {
            // Android refused to start the ringing service (rare): at least open NurtureLog's alert
            try { NativeAlarmPlugin.openApp(ctx, 7100).send(); } catch (Exception ignored) { }
        }
    }
}
