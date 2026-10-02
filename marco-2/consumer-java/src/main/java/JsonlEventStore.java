import java.io.FileWriter;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;


final class JsonlEventStore {

    private final Path logDir;
    private final Path logFile;

    JsonlEventStore(Path logDir) {
        this.logDir = logDir;
        this.logFile = logDir.resolve("events.jsonl");
    }


    static Path defaultLogDir() {
        try {
            Path codeLocation = Paths.get(
                    JsonlEventStore.class.getProtectionDomain().getCodeSource().getLocation().toURI()
            );
            Path baseDir = Files.isDirectory(codeLocation) ? codeLocation : codeLocation.getParent();
            return baseDir.resolve("../../..").normalize().resolve("logs");
        } catch (URISyntaxException e) {
            System.err.println("[WARN] Could not resolve code location, falling back to working directory.");
            return Paths.get("logs");
        }
    }

    void init() throws IOException {
        Files.createDirectories(logDir);
    }

    Path file() {
        return logFile;
    }

    void append(String json) {
        try (FileWriter writer = new FileWriter(logFile.toFile(), true)) {
            writer.write(json + System.lineSeparator());
        } catch (IOException e) {
            System.err.println("[ERROR] Could not write to log file: " + e.getMessage());
        }
    }
}