package com.carbonwise.provider.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-GCM encryption for optional admin-stored provider credentials.
 * Refuses to persist secrets when PROVIDER_ENCRYPTION_KEY is absent or weak.
 */
@Component
public class CredentialEncryptor {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKey key;

    public CredentialEncryptor(@Value("${providers.encryption-key:}") String rawKey) {
        if (rawKey != null && rawKey.trim().length() >= 32) {
            try {
                byte[] hash = MessageDigest.getInstance("SHA-256")
                        .digest(rawKey.trim().getBytes(StandardCharsets.UTF_8));
                this.key = new SecretKeySpec(hash, "AES");
            } catch (Exception ex) {
                throw new IllegalStateException("Failed to initialize provider credential encryptor.", ex);
            }
        } else {
            this.key = null;
        }
    }

    public boolean isConfigured() {
        return key != null;
    }

    public String encrypt(String plaintext) {
        if (key == null) {
            throw new IllegalStateException(
                    "PROVIDER_ENCRYPTION_KEY (>= 32 chars) is not configured. Set credentials via environment variables or configure PROVIDER_ENCRYPTION_KEY first.");
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            ByteBuffer buffer = ByteBuffer.allocate(iv.length + ciphertext.length);
            buffer.put(iv);
            buffer.put(ciphertext);
            return Base64.getEncoder().encodeToString(buffer.array());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to encrypt provider credential.", ex);
        }
    }

    public String decrypt(String encoded) {
        if (key == null || encoded == null || encoded.isBlank()) {
            return null;
        }
        try {
            byte[] raw = Base64.getDecoder().decode(encoded);
            if (raw.length <= IV_LENGTH) return null;
            byte[] iv = new byte[IV_LENGTH];
            byte[] ciphertext = new byte[raw.length - IV_LENGTH];
            System.arraycopy(raw, 0, iv, 0, IV_LENGTH);
            System.arraycopy(raw, IV_LENGTH, ciphertext, 0, ciphertext.length);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to decrypt stored provider credential.", ex);
        }
    }
}
