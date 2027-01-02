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
        volatile boolean done, closed, produced;
        double from;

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
    volatile boolean paused, loop, queueLoop;
    private volatile int playId;
    private final Set<Long> votes = new HashSet<>();
    volatile int volume = 100;
    volatile double speed = 1.0, pitch = 1.0;
    private byte[] next;

    volatile Runnable changed = () -> { }; // tells Bot to refresh the voice status

    Player(Consumer<String> notify) { this.notify = notify; }

    synchronized Track current() { return current; }
    synchronized List<Track> upcoming() { return List.copyOf(queue); }
    double position() { return position; }
    int playId() { return playId; }

    /** Records a vote and returns how many current listeners voted, or -1 if that audio is gone. */
    synchronized int vote(int id, long user, Set<Long> listeners) {
        if (id != playId || current == null) return -1;
        votes.add(user);
        return (int) votes.stream().filter(listeners::contains).count();
    }

    /** A passed vote removes the audio from both loops. */
    synchronized boolean voteSkip(int id) {
        if (id != playId || current == null) return false;
        advance(false);
        return true;
    }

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
        playId++;
        votes.clear();
        position = 0;
        paused = false;
        t.file.whenComplete((path, error) -> {
            synchronized (this) {
                if (current != t) return;
                if (error == null) {
                    open(path, 0);
                    changed.run();
                } else {
                    Throwable cause = error.getCause() != null ? error.getCause() : error;
                    notify.accept("Couldn't download **" + t.title + "**: " + cause.getMessage());
                    advance(false);
                }
            }
        });
    }

    /** Moves on. With keep and queue loop on, the finished audio goes to the back of the queue. */
    synchronized void advance(boolean keep) {
        closeStream();
        loop = false;
        Track old = current;
        current = null;
        if (old != null) {
            if (keep && queueLoop) queue.add(old);
            else old.discard();
        }
        Track t = queue.poll();
        if (t != null) start(t);
        else changed.run();
    }

    synchronized void stop() {
        queue.forEach(Track::discard);
        queue.clear();
        queueLoop = false;
        advance(false);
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
            s.from = from;
            stream = s;
            Thread.ofVirtual().start(() -> pump(s));
        } catch (IOException e) {
            notify.accept("ffmpeg failed to start: " + e.getMessage());
            advance(false);
        }
    }

    private void pump(Stream s) {
        try (var in = s.process.getInputStream()) {
            while (!s.closed) {
                byte[] frame = in.readNBytes(FRAME_BYTES);
                if (frame.length == 0) break;
                if (frame.length < FRAME_BYTES) frame = Arrays.copyOf(frame, FRAME_BYTES);
                s.produced = true;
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
        boolean broken = !s.produced && s.from == 0; // never loop a file that plays nothing
        if (loop && !broken) open(current.file.join(), 0);
        else advance(!broken);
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
