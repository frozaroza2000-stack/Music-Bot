package bot;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Settings from environment variables, falling back to a .env file in the working folder. */
final class Config {
    private static final Map<String, String> FILE = load();

    static final long OWNER_ID = Long.parseLong(get("OWNER_ID", "1544014810126225522"));
    static final String PYTHON = get("PYTHON",
            System.getProperty("os.name").startsWith("Windows") ? "python" : "python3");
    static final Path DOWNLOADS = Path.of("downloads");
    static final Path WHITELIST = Path.of("whitelist.txt");
    static final int MAX_QUEUE = 20;
    static final int MAX_SECONDS = 3 * 60 * 60;

    /**
     * Largest file accepted right now: a fifth of the free space left after keeping 2 GB spare,
     * up to 1 GB. Returns 0 when the disk is too full to take anything useful.
     */
    static long maxFileBytes() {
        long mb = 1024 * 1024;
        long free = DOWNLOADS.toAbsolutePath().getParent().toFile().getUsableSpace();
        long limit = Math.min(1024 * mb, (free - 2048 * mb) / 5);
        return limit < 20 * mb ? 0 : limit;
    }

    static String get(String key, String fallback) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) value = FILE.get(key);
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static Map<String, String> load() {
        Map<String, String> map = new HashMap<>();
        try {
            if (Files.exists(Path.of(".env"))) {
                for (String line : Files.readAllLines(Path.of(".env"))) {
                    int eq = line.indexOf('=');
                    if (eq > 0 && !line.startsWith("#")) {
                        map.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read .env", e);
        }
        return map;
    }
}
