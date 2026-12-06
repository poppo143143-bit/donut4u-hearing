package com.donut4u.hearing;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** A free trial and full use both need a code made for this phone. */
final class License {
    static final int PRICE = 149;
    static final String FB_URL = "https://www.facebook.com/share/1FSpREHKfT/";
    static final int INVALID = 0, PAID = 1, TRIAL = 2, ENDED = 3;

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

    /** The clock cannot go backwards, so changing the phone date does not extend a trial. */
    private static long now(SharedPreferences p) {
        long now = System.currentTimeMillis();
        long seen = p.getLong("seen", 0);
        if (seen > now) return seen;
        p.edit().putLong("seen", now).apply();
        return now;
    }

    private static int daysLeft(SharedPreferences p, String expiry) {
        long end = LocalDate.parse(expiry, DateTimeFormatter.BASIC_ISO_DATE).plusDays(1)
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long left = end - now(p);
        return left <= 0 ? 0 : (int) Math.ceil(left / 86400000.0);
    }

    static boolean licensed(Context c) {
        String code = prefs(c).getString("code", "");
        return !code.isEmpty() && Crypto.verify(code, deviceId(c));
    }

    /** Days left of a trial, or 0 when there is no trial or it has ended. */
    static int trialDays(Context c) {
        SharedPreferences p = prefs(c);
        String expiry = Crypto.trialExpiry(p.getString("trial", ""), deviceId(c));
        return expiry == null ? 0 : daysLeft(p, expiry);
    }

    static boolean hadTrial(Context c) {
        return !prefs(c).getString("trial", "").isEmpty();
    }

    static int activate(Context c, String code) {
        code = code.replaceAll("\\s+", "");
        String device = deviceId(c);
        SharedPreferences p = prefs(c);
        if (Crypto.verify(code, device)) {
            p.edit().putString("code", code).apply();
            return PAID;
        }
        String expiry = Crypto.trialExpiry(code, device);
        if (expiry != null) {
            p.edit().putString("trial", code).apply();
            return daysLeft(p, expiry) > 0 ? TRIAL : ENDED;
        }
        return INVALID;
    }
}
