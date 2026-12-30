package bot;

import java.io.IOException;
import java.nio.file.*;
import java.util.Comparator;
import java.util.concurrent.CompletableFuture;

/** One queued item. Each track owns its own folder, so deleting it never affects another. */
final class Track {
    final String title, url, thumbnail;
    final int duration;
    final long requesterId;
    final Path folder;
    volatile boolean discarded;
    CompletableFuture<Path> file;

    Track(String title, String url, String thumbnail, int duration, long requesterId, Path folder) {
        this.title = title;
        this.url = url;
        this.thumbnail = thumbnail;
        this.duration = duration;
        this.requesterId = requesterId;
        this.folder = folder;
    }

    /** Deletes the audio once any running download has finished. */
    void discard() {
        discarded = true;
        if (file == null) delete(folder);
        else file.whenComplete((p, e) -> delete(folder));
    }

    static void delete(Path root) {
        if (!Files.exists(root)) return;
        try (var paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            System.err.println("Could not delete " + root + ": " + e.getMessage());
        }
    }

    static String time(double seconds) {
        int s = (int) seconds;
        if (s >= 3600) return "%d:%02d:%02d".formatted(s / 3600, s % 3600 / 60, s % 60);
        return "%d:%02d".formatted(s / 60, s % 60);
    }
}
