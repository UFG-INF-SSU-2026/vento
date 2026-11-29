package com.despensa.consumer.security;

import org.springframework.security.crypto.factory.PasswordEncoderFactories;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Arrays;

/**
 * Produces a value for {@code api.app.password.hash} or {@code api.admin.password.hash} (a bcrypt hash with its {@code {bcrypt}} prefix).
 *
 * <p>Run it from the consumer-java folder:
 * {@code mvn -q compile exec:java "-Dexec.mainClass=com.despensa.consumer.security.HashPasswordTool"}
 */
public final class HashPasswordTool {

    private static final int MIN_LENGTH = 10;
    // bcrypt only uses the first 72 bytes of the password
    private static final int MAX_LENGTH = 72;

    private HashPasswordTool() {
    }

    public static void main(String[] args) throws IOException {
        char[] password = readPassword();
        if (password.length < MIN_LENGTH || password.length > MAX_LENGTH) {
            System.err.println("The password must have between " + MIN_LENGTH + " and " + MAX_LENGTH + " characters.");
            System.exit(1);
        }
        System.out.println("hash (use it as api.app.password.hash or api.admin.password.hash): "
                + PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(new String(password)));
        Arrays.fill(password, '\0');
    }

    private static char[] readPassword() throws IOException {
        Console console = System.console();
        if (console != null) return console.readPassword("New password: ");
        System.err.print("New password (typed text is visible): ");
        String line = new BufferedReader(new InputStreamReader(System.in)).readLine();
        return line == null ? new char[0] : line.toCharArray();
    }
}
