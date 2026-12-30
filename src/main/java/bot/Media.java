package bot;

import net.dv8tion.jda.api.utils.data.DataObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.*;

/** The Java side of the bridge to python/media.py, plus ffprobe for uploads. */
final class Media {
    /** Looks up metadata. */
    static final ExecutorService LOOKUPS = Executors.newFixedThreadPool(4);
    /** Pre-downloads queued tracks, two at a time, in queue order. */
    private static final ExecutorService DOWNLOADS = Executors.newFixedThreadPool(2);

    static DataObject info(String query) {
        return python("info", query);
    }

    static CompletableFuture<Path> download(Track track) {
        return CompletableFuture.supplyAsync(() -> {
            if (track.discarded) throw new IllegalStateException("Removed before download");
            DataObject r = python("download", track.url, track.folder.toAbsolutePath().toString());
            return Path.of(r.getString("path"));
        }, DOWNLOADS);
    }

    /** Text goes through a file: quotes in Windows command arguments get mangled. */
    static String translate(String text, String target) throws IOException {
        Path file = Files.createTempFile("translate", ".txt");
        try {
            Files.writeString(file, text, StandardCharsets.UTF_8);
            return python("translate", file.toString(), target).getString("text");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    static DataObject system() {
        return python("system");
    }

    static int probeSeconds(Path file) {
        String out = run(60, "ffprobe", "-v", "error", "-protocol_whitelist", "file",
                "-show_entries", "format=duration", "-of", "csv=p=0", file.toAbsolutePath().toString());
        try {
            return (int) Math.ceil(Double.parseDouble(out.trim()));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("That file has no readable audio.");
        }
    }

    private static DataObject python(String... args) {
        String[] command = new String[args.length + 2];
        command[0] = Config.PYTHON;
        command[1] = "python/media.py";
        System.arraycopy(args, 0, command, 2, args.length);
        DataObject result = DataObject.fromJson(run(1800, command));
        if (!result.getBoolean("ok")) throw new IllegalArgumentException(result.getString("error"));
        return result;
    }

    private static String run(int timeoutSeconds, String... command) {
        Path out = null;
        try {
            out = Files.createTempFile("bot", ".out");
            var builder = new ProcessBuilder(command);
            builder.environment().put("BOT_MAX_BYTES", String.valueOf(Config.maxFileBytes()));
            Process p = builder
                    .redirectOutput(out.toFile())
                    .redirectError(ProcessBuilder.Redirect.INHERIT)
                    .start();
            if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
                throw new IllegalStateException("Timed out running " + command[0]);
            }
            return Files.readString(out, StandardCharsets.UTF_8);
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException("Could not run " + command[0] + ": " + e.getMessage());
        } finally {
            if (out != null) out.toFile().delete();
        }
    }
}
