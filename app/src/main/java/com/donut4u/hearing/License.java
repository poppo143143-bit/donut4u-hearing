package com.donut4u.hearing;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** A free trial and full use both need a code made for this phone. */
final class License {
    static final int PRICE = 149;
    static final String DB = "https://donut4u-hearing-default-rtdb.asia-southeast1.firebasedatabase.app";
    static final int TRIAL_DAYS = 7;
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

    /** Days left of the automatic trial, or -1 when the trial has not started yet. */
    static int autoTrialDays(Context c) {
        SharedPreferences p = prefs(c);
        long start = p.getLong("t0", 0);
        if (start == 0) return -1;
        long left = TRIAL_DAYS * 86400000L - (now(p) - start);
        return left <= 0 ? 0 : (int) Math.ceil(left / 86400000.0);
    }

    /**
     * Starts the automatic trial, or finds out that this phone already used it, even after the
     * app was removed and installed again. The start time is saved once online and cannot be
     * written twice. Returns true when the start time is known.
     */
    static boolean syncTrial(Context c) {
        SharedPreferences p = prefs(c);
        if (p.getLong("t0", 0) > 0) return true;
        String url = DB + "/trials/" + deviceId(c) + ".json";
        String current = http("GET", url, null);
        if (current == null) return false;
        if (current.trim().equals("null")) {
            // The server writes its own clock, so changing the phone date does not help.
            if (http("PUT", url, "{\".sv\":\"timestamp\"}") == null) {
                http("PUT", url, String.valueOf(System.currentTimeMillis()));
            }
            current = http("GET", url, null);
            if (current == null) return false;
        }
        try {
            long start = Long.parseLong(current.trim());
            if (start <= 0) return false;
            p.edit().putLong("t0", start).apply();
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String http(String method, String address, String body) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(address).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestMethod(method);
            if (body != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            if (conn.getResponseCode() / 100 != 2) return null;
            try (InputStream in = conn.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[512];
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                return out.toString("UTF-8");
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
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
