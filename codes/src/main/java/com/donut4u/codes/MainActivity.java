package com.donut4u.codes;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.security.PrivateKey;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("codes", MODE_PRIVATE);
        if (prefs.getString("key", "").isEmpty()) setup(); else main("");
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout screen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(20), dp(20), dp(20));
        scroll.addView(col);
        setContentView(scroll);
        TextView title = text(col, "donut4u Codes", 26);
        title.setTextColor(Color.rgb(239, 108, 0));
        return col;
    }

    private TextView text(LinearLayout parent, String s, int size) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(size);
        tv.setPadding(0, dp(8), 0, dp(8));
        parent.addView(tv);
        return tv;
    }

    private Button button(LinearLayout parent, String s, Runnable onClick) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(v -> onClick.run());
        parent.addView(b);
        return b;
    }

    private void copy(String label, String value) {
        ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText(label, value));
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
    }

    /** First time: save the secret key on this phone. */
    private void setup() {
        LinearLayout col = screen();
        text(col, "Paste your secret key here, one time only. It starts with "
                + "-----BEGIN PRIVATE KEY-----", 17);
        EditText key = new EditText(this);
        key.setMinLines(6);
        key.setGravity(Gravity.TOP);
        key.setHint("Paste the secret key");
        col.addView(key);
        TextView status = text(col, "", 17);
        status.setTextColor(Color.rgb(183, 28, 28));
        button(col, "Save key", () -> {
            try {
                PrivateKey k = Maker.parse(key.getText().toString());
                Maker.make(k, "ABCD2345"); // fails if this is not the right key
                prefs.edit().putString("key", key.getText().toString().trim()).apply();
                main("");
            } catch (Exception e) {
                status.setText("This is not the right key. Copy all of it, including the "
                        + "BEGIN and END lines.");
            }
        });
        text(col, "Keep the key in a private note too. Anyone who has it can make codes.", 15)
                .setTextColor(Color.DKGRAY);
    }

    private void main(String message) {
        LinearLayout col = screen();
        String[] history = prefs.getString("history", "").isEmpty() ? new String[0]
                : prefs.getString("history", "").split("\n");
        text(col, "Codes made: " + history.length, 16);

        EditText device = new EditText(this);
        device.setHint("Customer's Device ID, like K7Q2-M9XP");
        device.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        col.addView(device);
        EditText name = new EditText(this);
        name.setHint("Customer name (optional)");
        col.addView(name);

        TextView result = text(col, message, 15);
        result.setTextIsSelectable(true);
        result.setTextColor(Color.rgb(27, 94, 32));
        TextView status = text(col, "", 17);
        status.setTextColor(Color.rgb(183, 28, 28));

        button(col, "Make 7-day FREE TRIAL code", () -> issue(device, name, status, true));
        button(col, "Make PAID code (after payment)", () -> issue(device, name, status, false));

        text(col, "Latest codes", 18);
        for (int i = history.length - 1; i >= 0 && i >= history.length - 30; i--) {
            text(col, history[i], 14);
        }
        button(col, "Change secret key", () -> new AlertDialog.Builder(this)
                .setTitle("Change the secret key?")
                .setMessage("Make sure you saved the key somewhere private first.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove it", (dlg, w) -> {
                    prefs.edit().remove("key").apply();
                    setup();
                }).show());
    }

    private void issue(EditText device, EditText name, TextView status, boolean trial) {
        String d = Maker.cleanDevice(device.getText().toString());
        if (d == null) {
            status.setText("The Device ID has 8 letters and numbers, like K7Q2-M9XP. "
                    + "There is no O, I, 0 or 1.");
            return;
        }
        try {
            PrivateKey key = Maker.parse(prefs.getString("key", ""));
            String expiry = null;
            String code;
            if (trial) {
                expiry = LocalDate.now().plusDays(7).format(DateTimeFormatter.BASIC_ISO_DATE);
                code = Maker.makeTrial(key, d, expiry);
            } else {
                code = Maker.make(key, d);
            }
            String line = new SimpleDateFormat("MMM d HH:mm", Locale.US).format(new Date())
                    + "  " + (trial ? "TRIAL" : "PAID") + "  " + d.substring(0, 4) + "-"
                    + d.substring(4) + "  " + name.getText().toString().trim().replace("\n", " ");
            String old = prefs.getString("history", "");
            prefs.edit().putString("history", old.isEmpty() ? line : old + "\n" + line).apply();
            showCode(d, code, expiry);
        } catch (Exception e) {
            status.setText("Could not make the code. Check the secret key.");
        }
    }

    private void showCode(String device, String code, String expiry) {
        LinearLayout col = screen();
        text(col, (expiry == null ? "PAID code for " : "FREE TRIAL code for ")
                + device.substring(0, 4) + "-" + device.substring(4), 18);
        TextView c = text(col, code, 16);
        c.setTextIsSelectable(true);
        c.setTextColor(Color.rgb(27, 94, 32));
        String until = expiry == null ? "" : expiry.substring(0, 4) + "-" + expiry.substring(4, 6)
                + "-" + expiry.substring(6);
        text(col, "Send this code to the customer. It works only on the phone with this "
                + "Device ID." + (expiry == null ? "" : " The trial ends on " + until + "."), 15);
        button(col, "Copy code only", () -> copy("Code", code));
        String message = expiry == null
                ? "Salamat sa pagbili ng donut4u Hearing! Ito ang activation code mo:\n\n" + code
                + "\n\nBuksan ang app > i-paste ang code > I-activate.\n\nThank you for buying "
                + "donut4u Hearing! Your activation code is above. Open the app > paste the code "
                + "> Activate."
                : "Salamat sa pagsubok ng donut4u Hearing! Ito ang libreng 7-araw na trial code "
                + "mo (hanggang " + until + "):\n\n" + code + "\n\nBuksan ang app > i-paste ang "
                + "code > I-activate.\n\nThank you for trying donut4u Hearing! Your free 7-day "
                + "trial code is above (valid until " + until + "). Open the app > paste the code "
                + "> Activate.";
        button(col, "Copy message for the customer", () -> copy("Message", message));
        button(col, "Done", () -> main(""));
    }
}
