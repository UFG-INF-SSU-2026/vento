import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Properties;

/**
 * Decrypts the message content (AES-256-GCM).
 * Message layout: iv (12 bytes) + ciphertext + authentication tag (16 bytes).
 * A message that was altered or forged fails the authentication and is rejected.
 * The key (64 hex characters) is read from the file set in consumer.properties.
 */
public final class PayloadDecryptor {

    private static final String PROPERTIES_FILE = "consumer.properties";
    private static final String KEY_PATH_PROPERTY = "crypto.key.path";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final int TAG_LENGTH_BYTES = TAG_LENGTH_BITS / 8;
    private static final int KEY_LENGTH_BYTES = 32;

    private final SecretKeySpec key;

    private PayloadDecryptor(SecretKeySpec key) {
        this.key = key;
    }

    /**
     * Loads the key or stops the program with a readable message.
     */
    public static PayloadDecryptor loadOrExit() {
        try {
            return load();
        } catch (IllegalStateException e) {
            System.err.println("[ERROR] Payload decryption setup failed: " + e.getMessage());
            System.exit(1);
            return null;
        }
    }

    private static PayloadDecryptor load() {
        Path propertiesFile = Paths.get(PROPERTIES_FILE);
        if (!Files.isRegularFile(propertiesFile)) {
            throw new IllegalStateException("Configuration file not found: " + propertiesFile.toAbsolutePath());
        }

        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(propertiesFile)) {
            properties.load(input);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + propertiesFile.toAbsolutePath() + ": " + e.getMessage(), e);
        }

        String keyPathValue = properties.getProperty(KEY_PATH_PROPERTY);
        if (keyPathValue == null || keyPathValue.trim().isEmpty()) {
            throw new IllegalStateException("Missing property '" + KEY_PATH_PROPERTY + "' in " + PROPERTIES_FILE);
        }
        Path keyPath = Paths.get(keyPathValue.trim());
        if (!Files.isRegularFile(keyPath)) {
            throw new IllegalStateException("Key file not found: " + keyPath.toAbsolutePath()
                    + ". Run generate-certs.cmd (or generate-certs.sh) first.");
        }

        try {
            String hex = new String(Files.readAllBytes(keyPath), StandardCharsets.UTF_8).trim();
            byte[] keyBytes = HexFormat.of().parseHex(hex);
            if (keyBytes.length != KEY_LENGTH_BYTES) {
                throw new IllegalStateException("The key must have " + KEY_LENGTH_BYTES + " bytes ("
                        + (KEY_LENGTH_BYTES * 2) + " hex characters), found " + keyBytes.length + " bytes");
            }
            return new PayloadDecryptor(new SecretKeySpec(keyBytes, "AES"));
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
}