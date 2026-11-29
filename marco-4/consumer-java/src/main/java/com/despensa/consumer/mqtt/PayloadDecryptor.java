package com.despensa.consumer.mqtt;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Decrypts (telemetry, acknowledgements) and encrypts (configuration) the message content (AES-256-GCM).
 * Message layout: iv (12 bytes) + ciphertext + authentication tag (16 bytes).
 * A message that was altered or forged fails the authentication and is rejected.
 * The key (64 hex characters) is read from the file set by {@code crypto.key.path}.
 */
@Component
public final class PayloadDecryptor {

    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final int TAG_LENGTH_BYTES = TAG_LENGTH_BITS / 8;
    private static final int KEY_LENGTH_BYTES = 32;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    /** @throws IllegalStateException with a readable message when the key file is missing or invalid */
    public PayloadDecryptor(@Value("${crypto.key.path}") String keyPathValue) {
        Path keyPath = Paths.get(keyPathValue.trim());
        if (!Files.isRegularFile(keyPath)) {
            throw new IllegalStateException("Payload key file not found: " + keyPath.toAbsolutePath()
                    + ". Run generate-certs.cmd (or generate-certs.sh) first.");
        }
        try {
            String hex = new String(Files.readAllBytes(keyPath), StandardCharsets.UTF_8).trim();
            byte[] keyBytes = HexFormat.of().parseHex(hex);
            if (keyBytes.length != KEY_LENGTH_BYTES) {
                throw new IllegalStateException("The key must have " + KEY_LENGTH_BYTES + " bytes ("
                        + (KEY_LENGTH_BYTES * 2) + " hex characters), found " + keyBytes.length + " bytes");
            }
            this.key = new SecretKeySpec(keyBytes, "AES");
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + keyPath.toAbsolutePath() + ": " + e.getMessage(), e);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("The key file is not valid hexadecimal: " + e.getMessage(), e);
        }
    }

    /**
     * @return the decrypted text (the JSON event)
     * @throws GeneralSecurityException if the message is malformed, altered or was not encrypted with this key
     */
    public String decrypt(byte[] payload) throws GeneralSecurityException {
        if (payload.length < IV_LENGTH + TAG_LENGTH_BYTES) {
            throw new GeneralSecurityException("message too short (" + payload.length + " bytes)");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, payload, 0, IV_LENGTH));
        byte[] plain = cipher.doFinal(payload, IV_LENGTH, payload.length - IV_LENGTH);
        return new String(plain, StandardCharsets.UTF_8);
    }

    /**
     * Encrypts a message to the device with the same layout the telemetry uses: iv (12 bytes, random for each
     * message) + ciphertext + authentication tag (16 bytes).
     */
    public byte[] encrypt(String text) throws GeneralSecurityException {
        byte[] iv = new byte[IV_LENGTH];
        RANDOM.nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
        byte[] encrypted = cipher.doFinal(text.getBytes(StandardCharsets.UTF_8));
        byte[] message = new byte[IV_LENGTH + encrypted.length];
        System.arraycopy(iv, 0, message, 0, IV_LENGTH);
        System.arraycopy(encrypted, 0, message, IV_LENGTH, encrypted.length);
        return message;
    }
}
