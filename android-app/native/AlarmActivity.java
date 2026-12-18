package com.paulmichaeldungao.nurturelog;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Date;

/** The full-screen alarm, shown over the lock screen: the time, what it's for, and big Snooze / Done buttons. */
public class AlarmActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView clock;

    private int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    private Button bigButton(String label, int bg, int fg) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(22);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(fg);
        GradientDrawable d = new GradientDrawable();
        d.setColor(bg);
        d.setCornerRadius(dp(40));
        b.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(76));
        lp.setMargins(0, dp(10), 0, dp(10));
        b.setLayoutParams(lp);
        return b;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null) km.requestDismissKeyguard(this, null);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(Color.parseColor("#1b1d3a"));
        root.setPadding(dp(28), dp(70), dp(28), dp(40));

        TextView emoji = new TextView(this);
        emoji.setText("\uD83C\uDF7C");
        emoji.setTextSize(64);
        emoji.setGravity(Gravity.CENTER);
        root.addView(emoji);

        clock = new TextView(this);
        clock.setTextSize(64);
        clock.setTypeface(Typeface.DEFAULT_BOLD);
        clock.setTextColor(Color.WHITE);
        clock.setGravity(Gravity.CENTER);
        root.addView(clock);

        TextView title = new TextView(this);
        title.setText(AlarmService.ringingTitle.isEmpty() ? "Feeding time" : AlarmService.ringingTitle);
        title.setTextSize(28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.parseColor("#ffb3c8"));
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(12), 0, dp(6));
        root.addView(title);

        TextView body = new TextView(this);
        body.setText(AlarmService.ringingBody);
        body.setTextSize(18);
        body.setTextColor(Color.parseColor("#d6d9f5"));
        body.setGravity(Gravity.CENTER);
        root.addView(body);

        View spacer = new View(this);
        root.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1f));

        Button snooze = bigButton("Snooze " + AlarmService.SNOOZE_MIN + " min", Color.parseColor("#3a3e72"), Color.WHITE);
        snooze.setOnClickListener(v -> { send(AlarmService.ACTION_SNOOZE); finish(); });
        root.addView(snooze);

        Button done = bigButton("Done", Color.parseColor("#ff7aa2"), Color.parseColor("#1b1d3a"));
        done.setOnClickListener(v -> {
            send(AlarmService.ACTION_DONE);
            Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("fromAlarm", true);
            try { startActivity(open); } catch (Exception ignored) { }
            finish();
        });
        root.addView(done);

        setContentView(root);
        tick();
    }

    private void send(String action) {
        Intent i = new Intent(this, AlarmService.class);
        i.setAction(action);
        try { startService(i); } catch (Exception ignored) { }
    }

    private void tick() {
        clock.setText(DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date()));
        // close by itself once the alarm stops (Done/Snooze from the notification, or Mom already started)
        if (AlarmService.ringingId == 0 && System.currentTimeMillis() - AlarmService.ringingSince > 3000) { finish(); return; }
        handler.postDelayed(this::tick, 1000);
    }

    @Override
    public void onBackPressed() { /* use Snooze or Done */ }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
