package com.despensa.consumer.store;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Persists raw events to a JSON Lines file, kept as a safety copy next to the database.
 */
@Component
public class EventLogger {

    private final Path logDir;
    private final Path logFile;

    public EventLogger(@Value("${logs.dir:../logs}") String logDir) {
        this.logDir = Paths.get(logDir);
        this.logFile = this.logDir.resolve("events.jsonl");
    }

    @PostConstruct
    void init() throws IOException {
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
}
