package com.donut4u.hearing;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/** Checks activation codes. Only the maker of the app can create a valid code. */
final class Crypto {
    static final String PUBKEY = "BAnB6dthsZvSk+cLupI5JXXqhpF0nldfU5QC3gQ+eMYE0+Cj0rZ+1zAJVrtWXoum+Ix112f6KVDe7GBqg16ZMZA=";
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final String HEADER_HEX = "3059301306072a8648ce3d020106082a8648ce3d030107034200";

    /** An 8 letter and number ID made from this phone. */
    static String deviceId(String androidId) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(
                    ("donut4u-hearing|" + androidId).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(ALPHABET.charAt(h[i] & 31));
            return sb.toString();
        } catch (Exception e) {
            return "ERROR000";
        }
    }

    static boolean verify(String code, String device) {
        return verifyMessage(code.replaceAll("\\s+", ""), "donut4u-hearing|" + device);
    }

    /** A trial code looks like T20261213.signature. Returns its last day, or null. */
    static String trialExpiry(String code, String device) {
        code = code.replaceAll("\\s+", "");
        if (!code.startsWith("T") || code.indexOf('.') != 9) return null;
        String expiry = code.substring(1, 9);
        if (!expiry.matches("\\d{8}")) return null;
        return verifyMessage(code.substring(10), "donut4u-hearing|" + device + "|trial|" + expiry)
                ? expiry : null;
    }

    static boolean verifyMessage(String signature, String message) {
        try {
            byte[] sig = Base64.getUrlDecoder().decode(signature);
            if (sig.length != 64) return false;
            byte[] header = new byte[HEADER_HEX.length() / 2];
            for (int i = 0; i < header.length; i++) {
                header[i] = (byte) Integer.parseInt(HEADER_HEX.substring(2 * i, 2 * i + 2), 16);
            }
            byte[] point = Base64.getDecoder().decode(PUBKEY);
            byte[] spki = new byte[header.length + point.length];
            System.arraycopy(header, 0, spki, 0, header.length);
            System.arraycopy(point, 0, spki, header.length, point.length);
            PublicKey key = KeyFactory.getInstance("EC")
                    .generatePublic(new X509EncodedKeySpec(spki));
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(key);
            s.update(message.getBytes(StandardCharsets.UTF_8));
            return s.verify(toDer(sig));
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] toDer(byte[] sig) {
        byte[] r = integer(sig, 0), s = integer(sig, 32);
        byte[] out = new byte[2 + r.length + s.length];
        out[0] = 0x30;
        out[1] = (byte) (r.length + s.length);
        System.arraycopy(r, 0, out, 2, r.length);
        System.arraycopy(s, 0, out, 2 + r.length, s.length);
        return out;
    }

    private static byte[] integer(byte[] b, int off) {
        int start = off;
        while (start < off + 31 && b[start] == 0) start++;
        int len = off + 32 - start;
        boolean pad = (b[start] & 0x80) != 0;
        byte[] o = new byte[2 + len + (pad ? 1 : 0)];
        o[0] = 2;
        o[1] = (byte) (len + (pad ? 1 : 0));
        System.arraycopy(b, start, o, pad ? 3 : 2, len);
        return o;
    }
}
