package com.donut4u.hearing;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

/** Free trial, then one payment and an activation code. */
final class License {
    static final int PRICE = 149;
    static final int TRIAL_DAYS = 7;
    static final String FB_URL = "https://www.facebook.com/share/1FSpREHKfT/";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("license", Context.MODE_PRIVATE);
    }

    static String deviceId(Context c) {
        return Crypto.deviceId(Settings.Secure.getString(
                c.getContentResolver(), Settings.Secure.ANDROID_ID));
    }

    static String shown(Context c) {
        String d = deviceId(c);
        return d.substring(0, 4) + "-" + d.substring(4);
    }

    /** The clock cannot go backwards, so changing the phone date does not extend the trial. */
    private static long now(SharedPreferences p) {
        long now = System.currentTimeMillis();
        long seen = p.getLong("seen", 0);
        if (seen > now) return seen;
        p.edit().putLong("seen", now).apply();
        return now;
    }

    static int trialDays(Context c) {
        SharedPreferences p = prefs(c);
        long now = now(p);
        long start = p.getLong("t0", 0);
        if (start == 0) {
            start = now;
            p.edit().putLong("t0", start).apply();
        }
        long left = TRIAL_DAYS * 86400000L - (now - start);
        return left <= 0 ? 0 : (int) Math.ceil(left / 86400000.0);
    }

    static boolean licensed(Context c) {
        String code = prefs(c).getString("code", "");
        return !code.isEmpty() && Crypto.verify(code, deviceId(c));
    }

    static boolean activate(Context c, String code) {
        code = code.replaceAll("\\s+", "");
        if (!Crypto.verify(code, deviceId(c))) return false;
        prefs(c).edit().putString("code", code).apply();
        return true;
    }
}
