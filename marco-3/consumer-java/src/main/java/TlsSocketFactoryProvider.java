import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Properties;

/**
 * Builds the SSL socket factory used for mutual TLS: the consumer certificate and private key
 * (PKCS12 keystore) prove who the consumer is, and the CA certificate validates the broker.
 * The paths and the keystore password come from consumer.properties (not versioned).
 */
public final class TlsSocketFactoryProvider {

    private static final String PROPERTIES_FILE = "consumer.properties";
    private static final String KEY_KEYSTORE_PATH = "tls.keystore.path";
    private static final String KEY_KEYSTORE_PASSWORD = "tls.keystore.password";
    private static final String KEY_CA_PATH = "tls.ca.path";

    private TlsSocketFactoryProvider() {
    }

    /**
     * @throws IllegalStateException with a readable message when the configuration or the
     *                               certificate files are missing or invalid
     */
    public static SSLSocketFactory create() {
        Properties properties = loadProperties();
        Path keystorePath = requireExistingFile(properties, KEY_KEYSTORE_PATH);
        char[] keystorePassword = requireValue(properties, KEY_KEYSTORE_PASSWORD).toCharArray();
        Path caPath = requireExistingFile(properties, KEY_CA_PATH);

        try {
            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            try (InputStream input = Files.newInputStream(keystorePath)) {
                keyStore.load(input, keystorePassword);
            }
            KeyManagerFactory keyManagerFactory =
                    KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keyManagerFactory.init(keyStore, keystorePassword);

            KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
            trustStore.load(null, null);
            CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509");
            try (InputStream input = Files.newInputStream(caPath)) {
                Certificate ca = certificateFactory.generateCertificate(input);
                trustStore.setCertificateEntry("ca", ca);
            }
            TrustManagerFactory trustManagerFactory =
                    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trustManagerFactory.init(trustStore);

            SSLContext context = SSLContext.getInstance("TLSv1.2");
            context.init(keyManagerFactory.getKeyManagers(), trustManagerFactory.getTrustManagers(), null);
            return context.getSocketFactory();

        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException(
                    "Could not load the TLS material (check the keystore password and the certificate files): "
                            + e.getMessage(), e);
        }
    }

    private static Properties loadProperties() {
        Path file = Paths.get(PROPERTIES_FILE);
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("Configuration file not found: " + file.toAbsolutePath()
                    + ". Copy consumer.example.properties to " + PROPERTIES_FILE + " and adjust it.");
        }
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + file.toAbsolutePath() + ": " + e.getMessage(), e);
        }
        return properties;
    }

    private static String requireValue(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalStateException("Missing property '" + key + "' in " + PROPERTIES_FILE);
        }
        return value.trim();
    }

    private static Path requireExistingFile(Properties properties, String key) {
        Path path = Paths.get(requireValue(properties, key));
        if (!Files.isRegularFile(path)) {
            throw new IllegalStateException("File not found for '" + key + "': " + path.toAbsolutePath()
                    + ". Run generate-certs.cmd (or generate-certs.sh) first.");
        }
        return path;
    }
}