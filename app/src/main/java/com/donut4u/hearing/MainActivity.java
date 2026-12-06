package com.donut4u.hearing;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.function.IntConsumer;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private boolean tagalog;
    private Button power;
    private ProgressBar meter;
    private TextView status;
    private boolean shown;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            boolean on = AmpService.running;
            if (on != shown) {
                shown = on;
                updateButton();
            }
            meter.setProgress(on ? AmpService.level : 0);
            if (!on && !AmpService.problem.isEmpty()) {
                status.setText(problemText(AmpService.problem));
            }
            handler.postDelayed(this, 100);
        }
    };

    private String t(String en, String tl) {
        return tagalog ? tl : en;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("p", MODE_PRIVATE);
        tagalog = prefs.getBoolean("tagalog", false);
        AmpService.volume = prefs.getInt("volume", 30);
        AmpService.clarity = prefs.getInt("clarity", 30);
        AmpService.noise = prefs.getInt("noise", 50);
        AmpService.stopMinutes = prefs.getInt("timer", 0);
        build();
    }

    private void build() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(20), dp(20), dp(20));
        scroll.addView(col);
        setContentView(scroll);

        TextView title = text(col, "donut4u Hearing", 26);
        title.setTextColor(Color.rgb(21, 101, 192));
        text(col, t("Put on your earbuds. The phone listens and sends the sound to them.",
                "Isuot ang earbuds. Makikinig ang phone at ipapasa ang tunog sa earbuds."), 18);

        power = new Button(this);
        power.setTextSize(30);
        power.setTextColor(Color.WHITE);
        power.setAllCaps(false);
        power.setOnClickListener(v -> toggle());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(130));
        lp.setMargins(0, dp(16), 0, dp(16));
        col.addView(power, lp);

        text(col, t("Sound coming in", "Tunog na pumapasok"), 18);
        meter = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        meter.setMax(100);
        col.addView(meter, new LinearLayout.LayoutParams(-1, dp(24)));

        text(col, t("Quick settings (starting points)", "Mabilisang setting (panimulang gamit)"), 18);
        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        preset(presets, t("Mild", "Bahagya"), 25, 50, 40);
        preset(presets, t("Medium", "Katamtaman"), 40, 65, 50);
        preset(presets, t("Strong", "Malakas"), 55, 80, 55);
        col.addView(presets, new LinearLayout.LayoutParams(-1, -2));

        slider(col, t("Volume", "Lakas"), AmpService.volume, v -> {
            AmpService.volume = v;
            prefs.edit().putInt("volume", v).apply();
        });
        slider(col, t("Clearer voice", "Mas malinaw na boses"), AmpService.clarity, v -> {
            AmpService.clarity = v;
            prefs.edit().putInt("clarity", v).apply();
        });

        slider(col, t("Less background noise", "Bawas ingay sa paligid"), AmpService.noise, v -> {
            AmpService.noise = v;
            prefs.edit().putInt("noise", v).apply();
        });

        status = text(col, "", 18);
        status.setTextColor(Color.rgb(183, 28, 28));

        TextView warning = text(col, t(
                "Start with a low volume and raise it slowly. Very loud sound can hurt your ears. "
                        + "This is a sound amplifier. It is not a medical hearing aid.",
                "Magsimula sa mahinang lakas at dahan-dahang itaas. Ang sobrang lakas ay masama "
                        + "sa tainga. Ito ay pampalakas ng tunog. Hindi ito medikal na hearing aid."), 15);
        warning.setTextColor(Color.DKGRAY);

        Button timer = new Button(this);
        timer.setAllCaps(false);
        timer.setText(timerLabel());
        timer.setOnClickListener(v -> {
            int next = AmpService.stopMinutes == 0 ? 15 : AmpService.stopMinutes == 15 ? 30
                    : AmpService.stopMinutes == 30 ? 60 : 0;
            AmpService.stopMinutes = next;
            prefs.edit().putInt("timer", next).apply();
            timer.setText(timerLabel());
        });
        col.addView(timer);

        Button language = new Button(this);
        language.setText(t("Tagalog", "English"));
        language.setAllCaps(false);
        language.setOnClickListener(v -> {
            tagalog = !tagalog;
            prefs.edit().putBoolean("tagalog", tagalog).apply();
            build();
        });
        col.addView(language);

        shown = AmpService.running;
        updateButton();
    }

    /** A button that sets all three sliders at once. */
    private void preset(LinearLayout row, String label, int vol, int clar, int noise) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(v -> {
            AmpService.volume = vol;
            AmpService.clarity = clar;
            AmpService.noise = noise;
            prefs.edit().putInt("volume", vol).putInt("clarity", clar)
                    .putInt("noise", noise).apply();
            build();
        });
        row.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private String timerLabel() {
        int m = AmpService.stopMinutes;
        return t("Stop by itself after: ", "Titigil mag-isa pagkatapos ng: ")
                + (m == 0 ? t("never", "hindi") : m + " min");
    }

    private TextView text(LinearLayout parent, String s, int size) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(size);
        tv.setPadding(0, dp(8), 0, dp(8));
        parent.addView(tv);
        return tv;
    }

    private void slider(LinearLayout parent, String label, int start, IntConsumer onChange) {
        text(parent, label, 20);
        SeekBar bar = new SeekBar(this);
        bar.setMax(100);
        bar.setProgress(start);
        bar.setPadding(dp(8), dp(12), dp(8), dp(12));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int value, boolean fromUser) {
                onChange.accept(value);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) { }

            @Override
            public void onStopTrackingTouch(SeekBar s) { }
        });
        parent.addView(bar, new LinearLayout.LayoutParams(-1, dp(56)));
    }

    private void updateButton() {
        boolean on = AmpService.running;
        power.setText(on ? t("STOP", "TIGIL") : t("START", "SIMULAN"));
        power.setBackgroundColor(on ? Color.rgb(198, 40, 40) : Color.rgb(46, 125, 50));
        if (on) status.setText("");
    }

    private String problemText(String problem) {
        if (problem.equals("no_headphones")) {
            return t("Connect your earbuds first, then press START.",
                    "Ikonekta muna ang earbuds, saka pindutin ang SIMULAN.");
        }
        if (problem.equals("timer")) {
            return t("Stopped by the timer.", "Huminto dahil sa timer.");
        }
        if (problem.equals("removed")) {
            return t("Stopped because your earbuds sent a pause signal.",
                    "Huminto dahil nag-pause ang earbuds.");
        }
        return t("Something went wrong with the microphone. Close other apps that use "
                + "the microphone and try again.",
                "May problema sa mikropono. Isara ang ibang app na gumagamit ng "
                        + "mikropono at subukan ulit.");
    }

    private void toggle() {
        if (AmpService.running) {
            startService(new Intent(this, AmpService.class).setAction(AmpService.ACTION_STOP));
            return;
        }
        if (!AmpService.hasHeadphones(this)) {
            AmpService.problem = "no_headphones";
            status.setText(problemText("no_headphones"));
            return;
        }
        ArrayList<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), 1);
            return;
        }
        begin();
    }

    private void begin() {
        AmpService.problem = "";
        status.setText("");
        try {
            startForegroundService(new Intent(this, AmpService.class));
        } catch (Exception e) {
            AmpService.problem = "error";
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            begin();
        } else {
            status.setText(t("The app needs the microphone to work. Allow it, then press START.",
                    "Kailangan ng app ang mikropono. Payagan ito, saka pindutin ang SIMULAN."));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }
}
