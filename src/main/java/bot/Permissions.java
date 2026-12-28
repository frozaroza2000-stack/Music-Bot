package bot;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.*;

/** Owner plus a whitelist saved to whitelist.txt (one user ID per line). */
final class Permissions {
    private final Set<Long> ids = new TreeSet<>();

    Permissions() throws IOException {
        if (Files.exists(Config.WHITELIST)) {
            for (String line : Files.readAllLines(Config.WHITELIST)) {
                if (!line.isBlank()) ids.add(Long.parseLong(line.trim()));
            }
        }
    }

    boolean isOwner(long id) { return id == Config.OWNER_ID; }

    synchronized boolean isTrusted(long id) { return isOwner(id) || ids.contains(id); }

    synchronized boolean add(long id) { boolean changed = ids.add(id); save(); return changed; }

    synchronized boolean remove(long id) { boolean changed = ids.remove(id); save(); return changed; }

    synchronized List<Long> list() { return List.copyOf(ids); }

    private void save() {
        try {
            Files.write(Config.WHITELIST, ids.stream().map(String::valueOf).toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
