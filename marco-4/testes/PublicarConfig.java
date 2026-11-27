import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Ferramenta de teste (K1 e K2): gera uma configuração cifrada, no formato de docs/contract.md.
 * Não faz parte do sistema. Não valida as faixas, para permitir testar a rejeição no ESP32.
 *
 * Uso, dentro de marco-4:
 *   java testes/PublicarConfig.java configVersion thresholdWarning thresholdCritical windowMs
 * Gera certs/config.bin (pasta ignorada pelo Git), para publicar com o mosquitto_pub.
 */
public class PublicarConfig {

    private static final Path ARQUIVO_CHAVE = Path.of("certs", "payload.key");
    private static final Path ARQUIVO_SAIDA = Path.of("certs", "config.bin");
    private static final int TAMANHO_IV = 12;
    private static final int BITS_ETIQUETA = 128;

    public static void main(String[] argumentos) throws IOException, GeneralSecurityException {
        if (argumentos.length != 4) {
            System.err.println("Uso: java testes/PublicarConfig.java "
                    + "configVersion thresholdWarning thresholdCritical windowMs");
            System.exit(1);
        }
        if (!Files.isRegularFile(ARQUIVO_CHAVE)) {
            System.err.println("certs/payload.key não encontrado. Execute dentro da pasta marco-4.");
            System.exit(1);
        }

        String json = montarJson(
                Integer.parseInt(argumentos[0]),
                Integer.parseInt(argumentos[1]),
                Integer.parseInt(argumentos[2]),
                Integer.parseInt(argumentos[3]));

        String chaveHexadecimal = Files.readString(ARQUIVO_CHAVE).trim();
        byte[] chave = HexFormat.of().parseHex(chaveHexadecimal);
        Files.write(ARQUIVO_SAIDA, cifrar(json, chave));

        System.out.println(json);
        System.out.println("Gerado: " + ARQUIVO_SAIDA);
    }

    private static String montarJson(int configVersion, int thresholdWarning,
                                     int thresholdCritical, int windowMs) {
        return String.format(
                "{\"schemaVersion\":1,\"eventType\":\"dispositivo.config\",\"deviceId\":\"esp32-kelvin-01\","
                        + "\"configVersion\":%d,\"thresholdWarning\":%d,\"thresholdCritical\":%d,\"windowMs\":%d}",
                configVersion, thresholdWarning, thresholdCritical, windowMs);
    }

    /** Mesmo formato da telemetria: IV (12 bytes) + texto cifrado + etiqueta (16 bytes). */
    private static byte[] cifrar(String texto, byte[] chave) throws GeneralSecurityException {
        byte[] vetorInicial = new byte[TAMANHO_IV];
        new SecureRandom().nextBytes(vetorInicial);

        Cipher cifrador = Cipher.getInstance("AES/GCM/NoPadding");
        cifrador.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(chave, "AES"),
                new GCMParameterSpec(BITS_ETIQUETA, vetorInicial));
        byte[] cifrado = cifrador.doFinal(texto.getBytes(StandardCharsets.UTF_8));

        byte[] mensagem = new byte[TAMANHO_IV + cifrado.length];
        System.arraycopy(vetorInicial, 0, mensagem, 0, TAMANHO_IV);
        System.arraycopy(cifrado, 0, mensagem, TAMANHO_IV, cifrado.length);
        return mensagem;
    }
}