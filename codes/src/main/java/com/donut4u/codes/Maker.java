package com.donut4u.codes;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/** Makes activation codes with the secret key. */
final class Maker {
    private static final String ALPHABET_OK = "[A-HJ-NP-Z2-9]{8}";

    static PrivateKey parse(String pem) throws Exception {
        String b64 = pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s+", "");
        return KeyFactory.getInstance("EC")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(b64)));
    }

    /** Turns "k7q2 m9xp" or "K7Q2-M9XP" into "K7Q2M9XP", or null if it is not a Device ID. */
    static String cleanDevice(String text) {
        String d = text.toUpperCase().replaceAll("[\\s-]", "");
        return d.matches(ALPHABET_OK) ? d : null;
    }

    private static String sign(PrivateKey key, String message) throws Exception {
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(key);
        s.update(message.getBytes(StandardCharsets.UTF_8));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(fromDer(s.sign()));
    }

    /** A paid code. */
    static String make(PrivateKey key, String device) throws Exception {
        String code = sign(key, "donut4u-hearing|" + device);
        if (!Crypto.verify(code, device)) throw new IllegalStateException("wrong key");
        return code;
    }

    /** A free trial code that works until the end of the given day, like 20261213. */
    static String makeTrial(PrivateKey key, String device, String expiry) throws Exception {
        String code = "T" + expiry + "." + sign(key, "donut4u-hearing|" + device + "|trial|" + expiry);
        if (!expiry.equals(Crypto.trialExpiry(code, device))) {
            throw new IllegalStateException("wrong key");
        }
        return code;
    }

    private static byte[] fromDer(byte[] der) {
        int i = (der[1] & 0x80) != 0 ? 2 + (der[1] & 0x7f) : 2;
        byte[] raw = new byte[64];
        for (int part = 0; part < 2; part++) {
            if (der[i++] != 2) throw new IllegalStateException("bad signature");
            int len = der[i++] & 0xff;
            int start = i, end = i + len;
            while (end - start > 32 && der[start] == 0) start++;
            System.arraycopy(der, start, raw, part * 32 + 32 - (end - start), end - start);
            i = i + len;
        }
        return raw;
    }
}
