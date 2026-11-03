package com.despensa.consumer.mqtt;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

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

/**
 * Builds the SSL socket factory used for the mutual TLS with the broker: the consumer certificate and
 * private key (PKCS12 keystore) prove who the consumer is, and the CA certificate validates the broker.
 * The paths and the keystore password come from consumer.properties (not versioned).
 */
@Component
public final class TlsSocketFactoryProvider {

    private final String keystorePath;
    private final String keystorePassword;
    private final String caPath;

    public TlsSocketFactoryProvider(@Value("${tls.keystore.path}") String keystorePath,
                                    @Value("${tls.keystore.password}") String keystorePassword,
                                    @Value("${tls.ca.path}") String caPath) {
        this.keystorePath = keystorePath;
        this.keystorePassword = keystorePassword;
        this.caPath = caPath;
    }

    /**
     * @throws IllegalStateException with a readable message when the certificate files are missing or invalid
     */
    public SSLSocketFactory create() {
        Path keystore = requireExistingFile("tls.keystore.path", keystorePath);
        Path ca = requireExistingFile("tls.ca.path", caPath);
        char[] password = keystorePassword.toCharArray();

        try {
            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            try (InputStream input = Files.newInputStream(keystore)) {
                keyStore.load(input, password);
            }
            KeyManagerFactory keyManagerFactory =
                    KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keyManagerFactory.init(keyStore, password);

            KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
            trustStore.load(null, null);
            CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509");
            try (InputStream input = Files.newInputStream(ca)) {
                Certificate certificate = certificateFactory.generateCertificate(input);
                trustStore.setCertificateEntry("ca", certificate);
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

    private static Path requireExistingFile(String property, String value) {
        Path path = Paths.get(value.trim());
        if (!Files.isRegularFile(path)) {
            throw new IllegalStateException("File not found for '" + property + "': " + path.toAbsolutePath()
                    + ". Run generate-certs.cmd (or generate-certs.sh) first.");
        }
        return path;
    }
}
