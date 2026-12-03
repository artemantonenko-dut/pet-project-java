package ua.edu.planday;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AppSettings {
    private static final Map<String, String> values = readFile();

    private AppSettings() {
    }

    public static String get(String name, String defaultValue) {
        String value = values.get(name);
        if (value == null || value.isBlank()) {
            value = System.getenv(name);
        }
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        return value;
    }

    private static Map<String, String> readFile() {
        Map<String, String> result = new HashMap<>();
        Path file = Path.of(".env");
        if (!Files.exists(file)) {
            return result;
        }
        try {
            List<String> lines = Files.readAllLines(file);
            for (String line : lines) {
                String value = line.trim();
                if (value.isBlank() || value.startsWith("#") || !value.contains("=")) {
                    continue;
                }
                String[] parts = value.split("=", 2);
                result.put(parts[0].trim(), removeQuotes(parts[1].trim()));
            }
        } catch (IOException exception) {
            System.out.println("Не вдалося прочитати файл .env.");
        }
        return result;
    }

    private static String removeQuotes(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }
}
