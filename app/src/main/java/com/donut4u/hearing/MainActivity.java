package com.donut4u.hearing;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.Toast;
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
    private boolean licensed;
    private int trialDays;
    private boolean showBuy;
    private boolean tried;
    private boolean checking;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (meter != null) {
                boolean on = AmpService.running;
                if (on != shown) {
                    shown = on;
                    updateButton();
                }
                meter.setProgress(on ? AmpService.level : 0);
                if (!on && !AmpService.problem.isEmpty()) {
                    status.setText(problemText(AmpService.problem));
                }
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
        licensed = License.licensed(this);
        int auto = License.autoTrialDays(this);
        int byCode = License.trialDays(this);
        trialDays = Math.max(byCode, Math.max(auto, 0));
        boolean unknown = auto < 0 && byCode <= 0;
        if (!licensed && unknown && !tried) {
            tried = true;
            checking = true;
            new Thread(() -> {
                License.syncTrial(this);
                runOnUiThread(() -> {
                    checking = false;
                    if (!isFinishing()) build();
                });
            }).start();
        }
        if (!licensed && (trialDays <= 0 || showBuy)) {
            buildLock(trialDays <= 0, unknown);
            return;
        }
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

        if (!licensed) {
            TextView trial = text(col, t("Free trial: " + trialDays + " day(s) left",
                    "Libreng trial: " + trialDays + " araw na lang"), 16);
            trial.setTextColor(Color.rgb(230, 81, 0));
            Button buy = new Button(this);
            buy.setAllCaps(false);
            buy.setText(t("Buy / Activate", "Bilhin / I-activate"));
            buy.setOnClickListener(v -> {
                showBuy = true;
                build();
            });
            col.addView(buy);
        }

        Button how = new Button(this);
        how.setAllCaps(false);
        how.setText(t("How to use", "Paano gamitin"));
        how.setOnClickListener(v -> showHow());
        col.addView(how);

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

    private void showHow() {
        new AlertDialog.Builder(this)
                .setTitle(t("How to use", "Paano gamitin"))
                .setMessage(t(
                        "1. Connect your Bluetooth earbuds.\n"
                                + "2. Press START and allow the microphone.\n"
                                + "3. Put the phone close to the person talking, about 1 meter or less.\n"
                                + "4. Tap Mild, Medium or Strong. Then raise Volume slowly.\n"
                                + "5. Set the earbuds' own volume to about half.\n"
                                + "6. Press STOP when you are done. The app does not know when earbuds "
                                + "are taken out of your ears, so use STOP or the timer.",
                        "1. Ikonekta ang Bluetooth earbuds.\n"
                                + "2. Pindutin ang SIMULAN at payagan ang mikropono.\n"
                                + "3. Ilapit ang phone sa taong nagsasalita, mga 1 metro o mas malapit.\n"
                                + "4. Pumili ng Bahagya, Katamtaman o Malakas. Dahan-dahang itaas ang Lakas.\n"
                                + "5. Ilagay ang lakas ng earbuds sa kalahati.\n"
                                + "6. Pindutin ang TIGIL kapag tapos na. Hindi alam ng app kung tinanggal "
                                + "ang earbuds, kaya gamitin ang TIGIL o ang timer."))
                .setPositiveButton("OK", null)
                .show();
    }

    private void buildLock(boolean expired, boolean unknown) {
        meter = null;
        power = null;
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(20), dp(20), dp(20));
        scroll.addView(col);
        setContentView(scroll);

        TextView title = text(col, "donut4u Hearing", 26);
        title.setTextColor(Color.rgb(21, 101, 192));
        if (!expired) {
            Button back = new Button(this);
            back.setAllCaps(false);
            back.setText(t("Back", "Bumalik"));
            back.setOnClickListener(v -> {
                showBuy = false;
                build();
            });
            col.addView(back);
        }
        text(col, !expired ? t("Buy the app", "Bilhin ang app")
                : unknown ? (checking ? t("Starting your free 7-day trial...",
                        "Sinisimulan ang libreng 7-araw na trial...")
                        : t("Connect to the internet to start your free trial",
                        "Kumonekta sa internet para masimulan ang libreng trial"))
                : t("Your free trial is finished", "Tapos na ang libreng trial"), 22);
        if (expired && unknown && !checking) {
            Button retry = new Button(this);
            retry.setAllCaps(false);
            retry.setText(t("Try again", "Subukan ulit"));
            retry.setOnClickListener(v -> {
                tried = false;
                build();
            });
            col.addView(retry);
        }
        text(col, t("One payment of PHP " + License.PRICE + ". No monthly fee. Works without internet.",
                "Isang bayad lang na PHP " + License.PRICE + ". Walang buwanang bayad. "
                        + "Gumagana kahit walang internet."), 17);

        TextView tryFirst = text(col, t("The free trial needs internet the first time. No internet? Do step 2 only. "
                        + "Send us your Device ID and we will send you a free 7-day trial code.",
                "Kailangan ng internet sa unang beses ng libreng trial. Walang internet? "
                        + "Hakbang 2 lang. Ipadala sa amin ang Device ID at padadalhan ka namin "
                        + "ng libreng 7-araw na trial code."), 17);
        tryFirst.setTextColor(Color.rgb(230, 81, 0));
        text(col, t("1. Pay with GCash", "1. Magbayad sa GCash"), 20);
        text(col, t("Take a screenshot of this screen. In GCash tap Pay QR, then Upload QR, "
                        + "and choose the screenshot. Amount: PHP " + License.PRICE,
                "Mag-screenshot ng screen na ito. Sa GCash, pindutin ang Pay QR, tapos "
                        + "Upload QR, at piliin ang screenshot. Halaga: PHP " + License.PRICE), 16);
        ImageView qr = new ImageView(this);
        qr.setImageResource(R.drawable.gcash_qr);
        qr.setAdjustViewBounds(true);
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(dp(260), dp(260));
        qp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(qr, qp);
        text(col, "GCash: RO****O C.", 16);

        text(col, t("2. Send us your Device ID", "2. Ipadala sa amin ang Device ID"), 20);
        text(col, t("Message us on Facebook with this Device ID (and your payment screenshot if you paid):",
                "I-message kami sa Facebook ang Device ID na ito (at ang screenshot ng bayad kung nagbayad):"), 16);
        TextView id = text(col, License.shown(this), 30);
        id.setTextColor(Color.rgb(21, 101, 192));
        Button copy = new Button(this);
        copy.setAllCaps(false);
        copy.setText(t("Copy Device ID", "Kopyahin ang Device ID"));
        copy.setOnClickListener(v -> {
            ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(
                    ClipData.newPlainText("Device ID", License.shown(this)));
            Toast.makeText(this, t("Copied", "Nakopya"), Toast.LENGTH_SHORT).show();
        });
        col.addView(copy);
        Button fb = new Button(this);
        fb.setAllCaps(false);
        fb.setText(t("Message us on Facebook", "Mag-message sa Facebook"));
        fb.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(License.FB_URL)));
            } catch (Exception e) {
                Toast.makeText(this, License.FB_URL, Toast.LENGTH_LONG).show();
            }
        });
        col.addView(fb);

        text(col, t("3. Paste the code (trial or paid)", "3. I-paste ang code (trial o bayad)"), 20);
        text(col, t("We will send you the code. Copy it and paste it here. Do not type it.",
                "Ipapadala namin ang code. I-copy at i-paste dito. Huwag i-type."), 16);
        EditText code = new EditText(this);
        code.setHint(t("Paste the code here", "I-paste dito ang code"));
        code.setMinLines(3);
        code.setGravity(Gravity.TOP);
        col.addView(code);
        status = text(col, "", 17);
        status.setTextColor(Color.rgb(183, 28, 28));
        Button activate = new Button(this);
        activate.setAllCaps(false);
        activate.setText(t("Activate", "I-activate"));
        activate.setOnClickListener(v -> {
            int result = License.activate(this, code.getText().toString());
            if (result == License.PAID || result == License.TRIAL) {
                showBuy = false;
                Toast.makeText(this, result == License.PAID
                                ? t("Activated. Thank you!", "Na-activate na. Salamat!")
                                : t("Free trial started. Enjoy!", "Nagsimula na ang libreng trial."),
                        Toast.LENGTH_LONG).show();
                build();
            } else if (result == License.ENDED) {
                status.setText(t("This trial code has ended. Please buy the app.",
                        "Tapos na ang trial code na ito. Pakibili ang app."));
            } else {
                status.setText(t("This code does not match this phone. Check the code and "
                                + "Device ID.", "Hindi tugma ang code sa phone na ito. "
                                + "Suriin ang code at Device ID."));
            }
        });
        col.addView(activate);

        Button language = new Button(this);
        language.setText(t("Tagalog", "English"));
        language.setAllCaps(false);
        language.setOnClickListener(v -> {
            tagalog = !tagalog;
            prefs.edit().putBoolean("tagalog", tagalog).apply();
            build();
        });
        col.addView(language);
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
        if (!licensed && trialDays <= 0) {
            build();
            return;
        }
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
