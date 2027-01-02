package bot;

import javax.sound.midi.*;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.*;

/** Renders a MIDI file to audio with Java's built-in synthesizer and our soundfont. */
final class Midi {
    static final Path SOUNDFONT = Path.of("soundfonts", "GeneralUser-GS.sf2");
    private static final int RATE = 48000;

    static void render(Path midi, Path output, int maxSeconds) throws Exception {
        Sequence sequence = MidiSystem.getSequence(midi.toFile());
        long length = sequence.getMicrosecondLength();
        if (length <= 0) throw new IllegalArgumentException("That MIDI file is empty.");
        if (length > maxSeconds * 1_000_000L) throw new IllegalArgumentException("That's longer than the 3 hour limit.");

        Soundbank soundfont = MidiSystem.getSoundbank(SOUNDFONT.toFile());
        Synthesizer synth = MidiSystem.getSynthesizer();
        // AudioSynthesizer renders faster than real time. It is internal, so the jar's manifest opens it.
        Class<?> type = Class.forName("com.sun.media.sound.AudioSynthesizer");
        var format = new AudioFormat(RATE, 16, 2, true, false);
        Map<String, Object> options = new HashMap<>();
        options.put("load default soundbank", false);
        options.put("max polyphony", 256);
        var audio = (AudioInputStream) type.getMethod("openStream", AudioFormat.class, Map.class)
                .invoke(synth, format, options);
        try {
            synth.loadAllInstruments(soundfont);
            schedule(sequence, synth.getReceiver());
            encode(audio, output, (length / 1_000_000 + 4) * RATE * 4); // tail of 3 s or more for notes to fade
        } finally {
            synth.close();
        }
    }

    /** Sends every event with its time in microseconds, following tempo changes. */
    private static void schedule(Sequence sequence, Receiver receiver) {
        List<MidiEvent> events = new ArrayList<>();
        for (javax.sound.midi.Track track : sequence.getTracks()) {
            for (int i = 0; i < track.size(); i++) events.add(track.get(i));
        }
        events.sort(Comparator.comparingLong(MidiEvent::getTick));
        boolean ppq = sequence.getDivisionType() == Sequence.PPQ;
        double tempo = 500_000, time = 0; // microseconds per beat
        long lastTick = 0;
        for (MidiEvent event : events) {
            double perTick = ppq ? tempo / sequence.getResolution()
                    : 1_000_000.0 / (sequence.getDivisionType() * sequence.getResolution());
            time += (event.getTick() - lastTick) * perTick;
            lastTick = event.getTick();
            MidiMessage message = event.getMessage();
            if (message instanceof MetaMessage meta) {
                byte[] d = meta.getData();
                if (meta.getType() == 0x51 && d.length == 3) {
                    tempo = (d[0] & 0xff) << 16 | (d[1] & 0xff) << 8 | (d[2] & 0xff);
                }
            } else {
                receiver.send(message, (long) time);
            }
        }
    }

    /** Streams the samples into ffmpeg, so no huge WAV file lands on disk. */
    private static void encode(AudioInputStream audio, Path output, long bytes) throws IOException, InterruptedException {
        Process ffmpeg = new ProcessBuilder("ffmpeg", "-y", "-loglevel", "error", "-f", "s16le", "-ar", "48000",
                "-ac", "2", "-i", "pipe:0", "-c:a", "aac", "-b:a", "192k", output.toAbsolutePath().toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (OutputStream in = ffmpeg.getOutputStream()) {
            byte[] buffer = new byte[16384];
            while (bytes > 0) {
                int read = audio.read(buffer, 0, (int) Math.min(buffer.length, bytes));
                if (read < 0) break;
                in.write(buffer, 0, read);
                bytes -= read;
            }
        } catch (IOException e) {
            ffmpeg.destroyForcibly();
            throw e;
        }
        if (ffmpeg.waitFor() != 0) throw new IOException("ffmpeg could not encode the MIDI audio.");
    }
}
