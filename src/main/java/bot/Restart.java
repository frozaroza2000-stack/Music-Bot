package bot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Planned restart every 2 days. The first start time is carried over so uptime keeps counting. */
final class Restart {
    static final int EXIT_CODE = 75; // tells manage.py to start the bot again
    private static final Path STATE = Path.of("restart.state");
    static final long SINCE = load();

    private static long load() {
        long now = System.currentTimeMillis();
        try {
            if (!Files.exists(STATE)) return now;
            String[] saved = Files.readString(STATE).trim().split(",");
            Files.delete(STATE);
            // An old file means the bot was off for a while, so start counting again.
            return now - Long.parseLong(saved[1]) < 600_000 ? Long.parseLong(saved[0]) : now;
        } catch (IOException | RuntimeException e) {
            return now;
        }
    }

    static void save() throws IOException {
        Files.writeString(STATE, SINCE + "," + System.currentTimeMillis());
    }
}
