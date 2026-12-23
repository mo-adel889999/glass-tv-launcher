package com.mo.glasstv;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * API keys encrypted with AES-256-GCM under a non-exportable Android Keystore key.
 * Only ciphertext touches disk; the AES key never leaves the keystore.
 */
final class Secrets {
    private static final String ALIAS = "glasstv-secrets";

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return g.generateKey();
    }

    static synchronized void put(SharedPreferences sp, String name, String value) {
        if (value == null || value.isEmpty()) { sp.edit().remove("enc." + name).remove(name).apply(); return; }
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = c.getIV(), ct = c.doFinal(value.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ct, 0, out, iv.length, ct.length);
            sp.edit().putString("enc." + name, Base64.encodeToString(out, Base64.NO_WRAP)).remove(name).apply();
        } catch (Exception e) {
            // never fall back to plaintext
            sp.edit().remove("enc." + name).remove(name).apply();
        }
    }

    static synchronized String get(SharedPreferences sp, String name) {
        String plain = sp.getString(name, null);
        if (plain != null && !plain.isEmpty()) { put(sp, name, plain); return plain; } // migrate old plaintext
        String b = sp.getString("enc." + name, null);
        if (b == null) return "";
        try {
            byte[] in = Base64.decode(b, Base64.NO_WRAP);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, in, 0, 12));
            return new String(c.doFinal(in, 12, in.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) { return ""; }
    }

    static boolean has(SharedPreferences sp, String name) {
        return sp.contains("enc." + name) || !sp.getString(name, "").isEmpty();
    }
}
