package bot;

import net.dv8tion.jda.api.audio.AudioSendHandler;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Queue and playback for one server. ffmpeg decodes to 48 kHz stereo PCM for JDA. */
final class Player implements AudioSendHandler {
    private static final int FRAME_BYTES = 3840; // 20 ms

    private static final class Stream {
        final Process process;
        final BlockingQueue<byte[]> frames = new ArrayBlockingQueue<>(100);
        volatile boolean done, closed;

        Stream(Process process) { this.process = process; }

        void close() {
            closed = true;
            try {
                // Windows can't delete a file that ffmpeg still has open.
                process.destroyForcibly().waitFor(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            frames.clear();
        }
    }

    private final Deque<Track> queue = new ArrayDeque<>();
    private final Consumer<String> notify;
    private Track current;
    private volatile Stream stream;
    private volatile double position; // seconds into the original audio
    volatile boolean paused, loop;
    volatile int volume = 100;
    volatile double speed = 1.0, pitch = 1.0;
    private byte[] next;

    Player(Consumer<String> notify) { this.notify = notify; }

    synchronized Track current() { return current; }
    synchronized List<Track> upcoming() { return List.copyOf(queue); }
    double position() { return position; }

    /** Returns 0 if it starts now, the queue position if queued, or -1 if the queue is full. */
    synchronized int add(Track t) {
        if (current != null && queue.size() >= Config.MAX_QUEUE) return -1;
        t.file = t.file != null ? t.file : Media.download(t);
        if (current == null) {
            start(t);
            return 0;
        }
        queue.add(t);
        return queue.size();
    }

    private void start(Track t) {
        current = t;
        position = 0;
        paused = false;
        t.file.whenComplete((path, error) -> {
            synchronized (this) {
                if (current != t) return;
                if (error == null) {
                    open(path, 0);
                } else {
                    Throwable cause = error.getCause() != null ? error.getCause() : error;
                    notify.accept("Couldn't download **" + t.title + "**: " + cause.getMessage());
                    advance();
                }
            }
        });
    }

    synchronized void advance() {
        closeStream();
        loop = false;
        if (current != null) current.discard();
        current = null;
        Track t = queue.poll();
        if (t != null) start(t);
    }

    synchronized void stop() {
        queue.forEach(Track::discard);
        queue.clear();
        advance();
        paused = false;
    }

    synchronized void seek(double seconds) {
        if (stream == null || current == null) return;
        open(current.file.join(), Math.max(0, seconds));
    }

    /** Restarts ffmpeg at the same spot so a new speed or pitch takes effect. */
    synchronized void refilter() { seek(position); }

    private void open(Path file, double from) {
        closeStream();
        double tempo = Math.sqrt(speed / pitch); // applied twice to stay inside atempo's range
        // ffmpeg needs dots as decimal separators, whatever the system locale.
        String filter = String.format(Locale.ROOT, "aresample=48000,asetrate=%d,aresample=48000,atempo=%.5f,atempo=%.5f",
                Math.round(48000 * pitch), tempo, tempo);
        try {
            Stream s = new Stream(new ProcessBuilder("ffmpeg", "-nostdin", "-loglevel", "error",
                    "-protocol_whitelist", "file,pipe", "-ss", String.valueOf(from),
                    "-i", file.toAbsolutePath().toString(), "-vn", "-af", filter,
                    "-f", "s16be", "-ar", "48000", "-ac", "2", "pipe:1")
                    .redirectError(ProcessBuilder.Redirect.INHERIT).start());
            position = from;
            stream = s;
            Thread.ofVirtual().start(() -> pump(s));
        } catch (IOException e) {
            notify.accept("ffmpeg failed to start: " + e.getMessage());
            advance();
        }
    }

    private void pump(Stream s) {
        try (var in = s.process.getInputStream()) {
            while (!s.closed) {
                byte[] frame = in.readNBytes(FRAME_BYTES);
                if (frame.length == 0) break;
                if (frame.length < FRAME_BYTES) frame = Arrays.copyOf(frame, FRAME_BYTES);
                while (!s.closed && !s.frames.offer(frame, 100, TimeUnit.MILLISECONDS)) { }
            }
        } catch (IOException | InterruptedException ignored) {
            // stream was closed
        }
        s.done = true;
    }

    private void closeStream() {
        if (stream != null) stream.close();
        stream = null;
    }

    private synchronized void finished(Stream s) {
        if (s != stream) return;
        if (loop) open(current.file.join(), 0);
        else advance();
    }

    @Override
    public boolean canProvide() {
        Stream s = stream;
        if (s == null || paused) return false;
        next = s.frames.poll();
        if (next == null && s.done && s.frames.isEmpty()) finished(s);
        return next != null;
    }

    @Override
    public ByteBuffer provide20MsAudio() {
        ByteBuffer buffer = ByteBuffer.wrap(next);
        if (volume != 100) {
            for (int i = 0; i < next.length; i += 2) {
                int sample = buffer.getShort(i) * volume / 100;
                buffer.putShort(i, (short) Math.clamp(sample, Short.MIN_VALUE, Short.MAX_VALUE));
            }
        }
        position += 0.02 * speed;
        return buffer;
    }
}
