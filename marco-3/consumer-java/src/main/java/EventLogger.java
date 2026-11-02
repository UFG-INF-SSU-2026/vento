import java.io.FileWriter;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Persists raw events to a JSON Lines file.
 */
public class EventLogger {

    private final Path logDir = resolveLogDir();
    private final Path logFile = logDir.resolve("events.jsonl");

    public void init() throws IOException {
        Files.createDirectories(logDir);
    }

    public Path getLogFile() {
        return logFile;
    }

    public void persist(String rawEvent) {
        try (FileWriter writer = new FileWriter(logFile.toFile(), true)) {
            writer.write(rawEvent + System.lineSeparator());
        } catch (IOException e) {
            System.err.println("[ERROR] Could not write to log file: " + e.getMessage());
        }
    }

    private static Path resolveLogDir() {
        try {
            Path codeLocation = Paths.get(
                    Consumer.class.getProtectionDomain().getCodeSource().getLocation().toURI()
            );
            Path baseDir = Files.isDirectory(codeLocation) ? codeLocation : codeLocation.getParent();
            return baseDir.resolve("../../..").normalize().resolve("logs");
        } catch (URISyntaxException e) {
            System.err.println("[WARN] Could not resolve code location, falling back to working directory.");
            return Paths.get("logs");
        }
    }
}