package com.example.gisgallery.dem.stac.cdse.infrastructure;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * @author clpz299
 */
public class SecretCrypto {

    public static String decryptIfNeeded(String maybeEnc, String keyBase64) {
        if (maybeEnc == null) return null;
        String s = maybeEnc.trim();
        if (!s.startsWith("ENC(") || !s.endsWith(")")) {
            return s;
        }
        String payload = s.substring(4, s.length() - 1);
        if (keyBase64 == null || keyBase64.isBlank()) {
            throw new IllegalStateException("cdse.auth.crypto-key-base64 is required for ENC(...) password");
        }
        byte[] key = Base64.getDecoder().decode(keyBase64);
        if (key.length != 16 && key.length != 24 && key.length != 32) {
            throw new IllegalStateException("crypto key must be 16/24/32 bytes");
        }
        byte[] raw = Base64.getDecoder().decode(payload);
        if (raw.length < 12 + 16 + 1) {
            throw new IllegalStateException("ENC payload too short");
        }
        byte[] iv = new byte[12];
        System.arraycopy(raw, 0, iv, 0, 12);
        byte[] cipherText = new byte[raw.length - 12];
        System.arraycopy(raw, 12, cipherText, 0, cipherText.length);

        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            SecretKey sk = new SecretKeySpec(key, "AES");
            cipher.init(Cipher.DECRYPT_MODE, sk, new GCMParameterSpec(128, iv));
            byte[] plain = cipher.doFinal(cipherText);
            return new String(plain, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Decrypt ENC(...) failed: " + e.getMessage(), e);
        }
    }

    public static String encryptToEnc(String plain, String keyBase64) {
        if (plain == null) return null;
        if (keyBase64 == null || keyBase64.isBlank()) {
            throw new IllegalStateException("crypto key is required");
        }
        byte[] key = Base64.getDecoder().decode(keyBase64);
        if (key.length != 16 && key.length != 24 && key.length != 32) {
            throw new IllegalStateException("crypto key must be 16/24/32 bytes");
        }
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            SecretKey sk = new SecretKeySpec(key, "AES");
            cipher.init(Cipher.ENCRYPT_MODE, sk, new GCMParameterSpec(128, iv));
            byte[] cipherText = cipher.doFinal(plain.getBytes(java.nio.charset.StandardCharsets.UTF_8));

            byte[] raw = new byte[iv.length + cipherText.length];
            System.arraycopy(iv, 0, raw, 0, iv.length);
            System.arraycopy(cipherText, 0, raw, iv.length, cipherText.length);
            return "ENC(" + Base64.getEncoder().encodeToString(raw) + ")";
        } catch (Exception e) {
            throw new IllegalStateException("Encrypt failed: " + e.getMessage(), e);
        }
    }
}

