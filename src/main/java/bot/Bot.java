package bot;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.MessageContextInteractionEvent;
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback;
import net.dv8tion.jda.api.modals.Modal;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.middleman.AudioChannel;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.InteractionContextType;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.*;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

final class Bot extends ListenerAdapter {
    private final Permissions permissions;
    private final Map<Long, Player> players = new ConcurrentHashMap<>();
    private final Map<Long, Long> textChannels = new ConcurrentHashMap<>();

    private static final long IDLE_LIMIT = TimeUnit.MINUTES.toNanos(25);
    private final Map<Long, Long> lastActive = new ConcurrentHashMap<>();
    private final Map<Long, Panel> panels = new ConcurrentHashMap<>();
    private final ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor();

    /** The newest /controls message in a server, edited as playback changes. */
    private static final class Panel {
        final long channelId, messageId;
        MessageEmbed shown;

        Panel(long channelId, long messageId) {
            this.channelId = channelId;
            this.messageId = messageId;
        }
    }

    Bot(Permissions permissions) { this.permissions = permissions; }

    @Override
    public void onReady(net.dv8tion.jda.api.events.session.ReadyEvent event) {
        clearLeftovers(event.getJDA());
        ticker.scheduleWithFixedDelay(() -> restartIfDue(event.getJDA()), 1, 1, TimeUnit.MINUTES);
        ticker.scheduleWithFixedDelay(() -> {
            for (var entry : players.entrySet()) {
                try {
                    Guild guild = event.getJDA().getGuildById(entry.getKey());
                    if (guild != null) tick(guild, entry.getValue());
                } catch (Exception e) {
                    e.printStackTrace(); // an uncaught error would stop the timer for good
                }
            }
        }, 5, 5, TimeUnit.SECONDS);
    }

    private final Map<Long, String> statuses = new ConcurrentHashMap<>();

    private static final Path STATUS_FILE = Path.of("status.txt");
    private final Set<Long> showing = ConcurrentHashMap.newKeySet(); // channels with a song status

    /** Shows the song under the voice channel's name. Needs "Set Voice Channel Status". */
    private CompletableFuture<Void> setStatus(Guild guild, String text) {
        var connected = guild.getAudioManager().getConnectedChannel();
        if (!(connected instanceof VoiceChannel voice)) return CompletableFuture.completedFuture(null);
        String key = voice.getId() + text;
        if (key.equals(statuses.put(guild.getIdLong(), key))) return CompletableFuture.completedFuture(null);
        return sendStatus(voice, text).whenComplete((ok, error) -> {
            if (error != null) statuses.remove(guild.getIdLong(), key); // try again next time
        });
    }

    private CompletableFuture<Void> sendStatus(VoiceChannel voice, String text) {
        try {
            return voice.modifyStatus(text).submit().whenComplete((ok, error) -> {
                if (error != null) {
                    System.err.println("Voice status: " + error.getMessage());
                    return;
                }
                if (text.isEmpty()) showing.remove(voice.getIdLong());
                else showing.add(voice.getIdLong());
                saveShowing();
            });
        } catch (Exception e) {
            System.err.println("Voice status: " + e.getMessage());
            return CompletableFuture.failedFuture(e);
        }
    }

    private synchronized void saveShowing() {
        try {
            Files.write(STATUS_FILE, showing.stream().map(String::valueOf).toList());
        } catch (java.io.IOException e) {
            System.err.println("Could not save status.txt: " + e.getMessage());
        }
    }

    /** Clears statuses left behind if the bot was force-closed. Needs Manage Channels. */
    private void clearLeftovers(net.dv8tion.jda.api.JDA jda) {
        try {
            if (!Files.exists(STATUS_FILE)) return;
            for (String line : Files.readAllLines(STATUS_FILE)) {
                if (line.isBlank()) continue;
                VoiceChannel voice = jda.getVoiceChannelById(line.trim());
                if (voice != null) sendStatus(voice, "");
            }
        } catch (Exception e) {
            System.err.println("Could not clear old statuses: " + e.getMessage());
        }
    }

    /** Clears the status first: once disconnected, Discord may refuse the change. */
    private CompletableFuture<Void> leave(Guild guild) {
        return setStatus(guild, "").orTimeout(5, TimeUnit.SECONDS).handle((ok, error) -> {
            guild.getAudioManager().closeAudioConnection();
            return null;
        });
    }

    /** After 2 days, restarts when nothing is playing, or after 6 more hours regardless. */
    private void restartIfDue(net.dv8tion.jda.api.JDA jda) {
        long hours = java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime() / 3_600_000;
        boolean playing = players.values().stream().anyMatch(p -> p.current() != null);
        if (hours < 48 || (playing && hours < 54)) return;
        try {
            Restart.save();
            var leaving = jda.getGuilds().stream().map(this::leave).toArray(CompletableFuture[]::new);
            CompletableFuture.allOf(leaving).join();
            Thread.sleep(1000); // let the disconnects go out
            System.out.println("Scheduled restart");
            System.exit(Restart.EXIT_CODE);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void updateStatus(Guild guild, Player p) {
        Track now = p.current();
        setStatus(guild, now == null ? "" : cut((p.paused ? "⏸ " : "🎵 ") + now.title, 500));
    }

    private void tick(Guild guild, Player p) {
        long id = guild.getIdLong();
        var connected = guild.getAudioManager().getConnectedChannel();
        refresh(guild, p);
        if (connected != null) {
            updateStatus(guild, p);
        }
        if (connected == null) {
            statuses.remove(id);
            lastActive.remove(id);
            panels.remove(id);
            return;
        }
        long now = System.nanoTime();
        lastActive.putIfAbsent(id, now);
        if (p.current() != null && !p.paused && !listeners(guild).isEmpty()) {
            lastActive.put(id, now);
        } else if (now - lastActive.get(id) >= IDLE_LIMIT) {
            p.stop();
            leave(guild);
            lastActive.remove(id);
            refresh(guild, p);
            panels.remove(id);
            var channel = guild.getChannelById(net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel.class,
                    textChannels.getOrDefault(id, 0L));
            if (channel != null) channel.sendMessage("Left the voice channel after 25 minutes of being idle.").queue();
        }
    }

    private void refresh(Guild guild, Player p) {
        Panel panel = panels.get(guild.getIdLong());
        if (panel == null) return;
        MessageEmbed embed = panel(p);
        if (embed.equals(panel.shown)) return;
        var channel = guild.getChannelById(net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel.class,
                panel.channelId);
        if (channel == null) return;
        panel.shown = embed;
        channel.editMessageEmbedsById(panel.messageId, embed)
                .queue(null, error -> panels.remove(guild.getIdLong(), panel)); // e.g. message deleted
    }

    private static Set<Long> listeners(Guild guild) {
        var channel = guild.getAudioManager().getConnectedChannel();
        Set<Long> ids = new HashSet<>();
        if (channel != null) {
            for (Member m : channel.getMembers()) if (!m.getUser().isBot()) ids.add(m.getIdLong());
        }
        return ids;
    }

    static List<CommandData> commands() {
        List<CommandData> list = List.of(
                Commands.message("Play to VC"),
                Commands.slash("play", "Play a file, link or YouTube search")
                        .addOption(OptionType.STRING, "query", "YouTube/TikTok/Spotify link or search words")
                        .addOption(OptionType.ATTACHMENT, "file", "mp3, mp4, wav, webm or midi"),
                Commands.slash("controls", "Now playing and playback buttons"),
                Commands.slash("queuelist", "Show current and upcoming audio"),
                Commands.slash("leavevc", "Leave voice and clear the queue"),
                Commands.slash("queueloop", "Turn looping of the whole queue on or off"),
                Commands.slash("skiploop", "Vote to skip the looped audio"),
                Commands.slash("volume", "Set volume")
                        .addOptions(new OptionData(OptionType.INTEGER, "percent", "0 to 200", true)
                                .setRequiredRange(0, 200)),
                Commands.slash("pitch", "Set pitch")
                        .addOptions(new OptionData(OptionType.NUMBER, "value", "0.5 to 2.0 (1 = normal)", true)
                                .setRequiredRange(0.5, 2.0)),
                Commands.slash("speed", "Set speed")
                        .addOptions(new OptionData(OptionType.NUMBER, "value", "0.5 to 2.0 (1 = normal)", true)
                                .setRequiredRange(0.5, 2.0)),
                Commands.slash("whitelist", "Owner only: manage trusted users").addSubcommands(
                        new SubcommandData("add", "Trust a user").addOption(OptionType.USER, "user", "User", true),
                        new SubcommandData("remove", "Untrust a user").addOption(OptionType.USER, "user", "User", true),
                        new SubcommandData("list", "Show trusted users")));
        list.forEach(c -> c.setContexts(InteractionContextType.GUILD));
        return list;
    }

    private Player player(Guild guild) {
        return players.computeIfAbsent(guild.getIdLong(), id -> {
            Player p = new Player(message -> {
                var channel = guild.getChannelById(net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel.class,
                        textChannels.getOrDefault(id, 0L));
                if (channel != null) channel.sendMessage(message).queue();
            });
            guild.getAudioManager().setSendingHandler(p);
            p.changed = () -> {
                ticker.execute(() -> updateStatus(guild, p));
                // Again shortly after, in case the voice connection wasn't ready yet.
                ticker.schedule(() -> updateStatus(guild, p), 1500, TimeUnit.MILLISECONDS);
            };
            return p;
        });
    }

    @Override
    public void onSlashCommandInteraction(SlashCommandInteractionEvent event) {
        Guild guild = event.getGuild();
        if (guild == null) return;
        long user = event.getUser().getIdLong();
        String name = event.getName();

        if (name.equals("whitelist") && !permissions.isOwner(user)) {
            event.reply("Only the owner can use this.").setEphemeral(true).queue();
            return;
        }
        if (Set.of("volume", "pitch", "speed", "leavevc", "queueloop").contains(name) && !permissions.isTrusted(user)) {
            event.reply("Only the owner or whitelisted users can use this.").setEphemeral(true).queue();
            return;
        }

        switch (name) {
            case "play" -> play(event);
            case "controls" -> {
                Player p = player(guild);
                if (p.current() == null) event.reply("Nothing is playing.").setEphemeral(true).queue();
                else {
                    textChannels.put(guild.getIdLong(), event.getChannelIdLong());
                    event.replyEmbeds(panel(p)).addComponents(buttons())
                            .queue(hook -> hook.retrieveOriginal().queue(m -> panels.put(guild.getIdLong(),
                                    new Panel(m.getChannelIdLong(), m.getIdLong()))));
                }
            }
            case "queuelist" -> event.replyEmbeds(queueList(player(guild))).queue();
            case "leavevc" -> {
                player(guild).stop();
                leave(guild);
                event.reply("Left the voice channel.").queue();
            }
            case "volume" -> {
                player(guild).volume = event.getOption("percent").getAsInt();
                event.reply("Volume: " + player(guild).volume + "%").queue();
            }
            case "speed", "pitch" -> {
                Player p = player(guild);
                double value = event.getOption("value").getAsDouble();
                if (name.equals("speed")) p.speed = value;
                else p.pitch = value;
                p.refilter();
                event.reply(name + " set to " + value + "x").queue();
            }
            case "whitelist" -> whitelist(event);
            case "queueloop" -> {
                Player p = player(guild);
                if (p.current() == null) {
                    event.reply("Nothing is playing.").setEphemeral(true).queue();
                } else {
                    p.queueLoop = !p.queueLoop;
                    event.reply("Queue loop " + (p.queueLoop ? "on. Add more with /play." : "off.")).queue();
                }
            }
            case "skiploop" -> {
                Player p = player(guild);
                Track t = p.current();
                if (t == null || !(p.loop || p.queueLoop)) {
                    event.reply("Nothing is looping.").setEphemeral(true).queue();
                } else {
                    event.reply("Skip the looped audio **" + t.title + "**? At least half of the listeners must vote.")
                            .addComponents(ActionRow.of(Button.primary("v:" + p.playId(), "Vote to skip"))).queue();
                }
            }
            default -> { }
        }
    }

    private void whitelist(SlashCommandInteractionEvent event) {
        String sub = event.getSubcommandName();
        String reply;
        if ("list".equals(sub)) {
            var ids = permissions.list();
            reply = ids.isEmpty() ? "Whitelist is empty."
                    : String.join("\n", ids.stream().map(id -> "<@" + id + ">").toList());
        } else {
            User target = event.getOption("user").getAsUser();
            boolean add = "add".equals(sub);
            boolean changed = add ? permissions.add(target.getIdLong()) : permissions.remove(target.getIdLong());
            reply = !changed ? "No change." : (add ? "Added " : "Removed ") + target.getAsMention();
        }
        event.reply(reply).setEphemeral(true).queue();
    }

    private void play(SlashCommandInteractionEvent event) {
        Guild guild = event.getGuild();
        var query = event.getOption("query");
        var file = event.getOption("file");
        if ((query == null) == (file == null)) {
            event.reply("Give either a query or a file.").setEphemeral(true).queue();
            return;
        }
        enqueue(event, query == null ? null : query.getAsString(), file == null ? null : file.getAsAttachment());
    }

    /** Shared by /play, "Play to VC" and the knock-knock pop-up. */
    private void enqueue(IReplyCallback event, String text, Message.Attachment attachment) {
        Guild guild = event.getGuild();
        var voice = event.getMember().getVoiceState();
        AudioChannel channel = voice == null ? null : voice.getChannel();
        if (channel == null) {
            event.reply("Join a voice channel first.").setEphemeral(true).queue();
            return;
        }
        var audio = guild.getAudioManager();
        if (audio.getConnectedChannel() != null && !audio.getConnectedChannel().equals(channel)) {
            event.reply("I'm already in another voice channel.").setEphemeral(true).queue();
            return;
        }
        boolean midi = attachment != null && attachment.getFileName().toLowerCase(Locale.ROOT).matches(".*\\.midi?");
        event.reply(midi ? "🎹 Rendering the MIDI file..."
                : attachment != null ? "📥 Reading the file..." : "🔍 Looking it up...").queue();
        textChannels.put(guild.getIdLong(), event.getChannelIdLong());
        long user = event.getUser().getIdLong();

        Media.LOOKUPS.execute(() -> {
            Path folder = Config.DOWNLOADS.resolve(UUID.randomUUID().toString());
            Track track = null;
            try {
                Files.createDirectories(folder);
                track = attachment != null ? upload(attachment, user, folder) : lookup(text, user, folder);
                Player p = player(guild);
                audio.openAudioConnection(channel);
                int place = p.add(track);
                if (place < 0) {
                    track.discard();
                    event.getHook().editOriginal("The queue is full (20).").queue();
                } else {
                    String done = (place == 0 ? "▶️ Playing **" : "📋 Queued #" + place + " **")
                            + track.title + "** (" + Track.time(track.duration) + ")"
                            + (track.url.isEmpty() ? "" : "\n" + track.url);
                    if (place == 0) follow(event.getHook(), track, done, "");
                    else event.getHook().editOriginal(done).queue();
                }
            } catch (Exception e) {
                if (track != null) track.discard();
                else Track.delete(folder);
                event.getHook().editOriginal("Couldn't play that: " + e.getMessage()).queue();
            }
        });
    }

    /** Keeps the reply updated with the download percentage until the audio is ready. */
    private void follow(InteractionHook hook, Track track, String done, String shown) {
        if (track.discarded) {
            hook.editOriginal("⏹️ **" + track.title + "** was stopped or skipped.").queue();
        } else if (track.file.isDone()) {
            hook.editOriginal(track.file.isCompletedExceptionally()
                    ? "Couldn't download **" + track.title + "**." : done).queue();
        } else {
            String percent = "";
            try {
                percent = " " + Integer.parseInt(Files.readString(track.folder.resolve("progress.txt")).trim()) + "%";
            } catch (java.io.IOException | NumberFormatException ignored) {
                // not started yet
            }
            String text = "⬇️ Downloading **" + track.title + "**..." + percent;
            if (!text.equals(shown)) hook.editOriginal(text).queue(null, error -> { });
            ticker.schedule(() -> follow(hook, track, done, text), 2, TimeUnit.SECONDS);
        }
    }

    private Track lookup(String query, long user, Path folder) {
        var info = Media.info(query);
        return new Track(info.getString("title"), info.getString("url"), info.getString("thumbnail"),
                info.getInt("duration"), user, folder);
    }

    private Track upload(Message.Attachment a, long user, Path folder) throws Exception {
        String ext = a.getFileExtension() == null ? "" : a.getFileExtension().toLowerCase(Locale.ROOT);
        if (!Set.of("mp3", "mp4", "wav", "webm", "mid", "midi").contains(ext)) throw new IllegalArgumentException("Only mp3, mp4, wav, webm, mid or midi.");
        long limit = Config.maxFileBytes();
        if (limit == 0) throw new IllegalArgumentException("The disk is almost full.");
        if (a.getSize() > limit) {
            throw new IllegalArgumentException("File is over the current " + limit / (1024 * 1024) + " MB limit.");
        }
        Path path = folder.resolve("audio." + ext);
        a.getProxy().downloadToFile(path.toFile()).join();
        if (ext.startsWith("mid")) {
            Path rendered = folder.resolve("audio.m4a");
            Midi.render(path, rendered, Config.MAX_SECONDS);
            Files.delete(path);
            path = rendered;
        }
        int seconds = Media.probeSeconds(path);
        if (seconds > Config.MAX_SECONDS) throw new IllegalArgumentException("That's longer than the 3 hour limit.");
        Track t = new Track(a.getFileName(), "", "", seconds, user, folder);
        t.file = java.util.concurrent.CompletableFuture.completedFuture(path);
        return t;
    }

    private static ActionRow[] buttons() {
        return new ActionRow[]{
                ActionRow.of(Button.primary("c:toggle", "⏯ Play/Pause"), Button.danger("c:stop", "⏹ Stop"),
                        Button.secondary("c:skip", "⏭ Skip")),
                ActionRow.of(Button.secondary("c:back", "⏪ 10s"), Button.secondary("c:forward", "10s ⏩"),
                        Button.secondary("c:loop", "🔁 Loop"))};
    }

    private static MessageEmbed panel(Player p) {
        Track t = p.current();
        if (t == null) return new EmbedBuilder().setDescription("Nothing is playing.").build();
        var embed = new EmbedBuilder()
                .setTitle(cut(t.title, 200), t.url.isEmpty() ? null : t.url)
                .setDescription("Requested by <@" + t.requesterId + ">")
                .addField("Position", bar(p.position(), t.duration) + "\n" + Track.time(p.position()) + " / " + Track.time(t.duration), false)
                .addField("State", (p.paused ? "Paused" : "Playing") + (p.loop ? " · looping" : "") + (p.queueLoop ? " · queue loop" : ""), true)
                .addField("Sound", "vol " + p.volume + "% · speed " + p.speed + "x · pitch " + p.pitch + "x", false);
        if (!t.thumbnail.isEmpty()) embed.setThumbnail(t.thumbnail);
        return embed.build();
    }

    private static String bar(double position, int duration) {
        int dot = duration <= 0 ? 0 : (int) Math.min(14, position * 15 / duration);
        return "▬".repeat(dot) + "🔘" + "▬".repeat(14 - dot);
    }

    private static MessageEmbed queueList(Player p) {
        Track now = p.current();
        var text = new StringBuilder("**Now:** ");
        text.append(now == null ? "nothing" : cut(now.title, 80) + " — <@" + now.requesterId + ">");
        int i = 1;
        for (Track t : p.upcoming()) {
            text.append("\n").append(i++).append(". ").append(cut(t.title, 80))
                    .append(" (").append(Track.time(t.duration)).append(") — <@").append(t.requesterId).append(">");
        }
        return new EmbedBuilder().setTitle("Queue").setDescription(text).build();
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    @Override
    public void onButtonInteraction(ButtonInteractionEvent event) {
        String id = event.getComponentId();
        if (event.getGuild() == null) return;
        if (id.equals("k:play")) {
            var voice = event.getMember().getVoiceState();
            if (voice == null || voice.getChannel() == null) {
                event.reply("Join a voice channel first.").setEphemeral(true).queue();
                return;
            }
            var input = TextInput.create("query", TextInputStyle.SHORT)
                    .setPlaceholder("YouTube, TikTok or Spotify link, or a song name").build();
            event.replyModal(Modal.create("k:modal", "Play some music")
                    .addComponents(Label.of("Link or search", input)).build()).queue();
            return;
        }
        if (id.startsWith("v:")) {
            vote(event, Integer.parseInt(id.substring(2)));
            return;
        }
        if (!id.startsWith("c:")) return;
        Player p = player(event.getGuild());
        Track t = p.current();
        if (t == null) {
            event.reply("Nothing is playing.").setEphemeral(true).queue();
            return;
        }
        long user = event.getUser().getIdLong();
        if (user != t.requesterId && !permissions.isTrusted(user)) {
            event.reply("Only the requester, whitelisted users or the owner can do that.").setEphemeral(true).queue();
            return;
        }
        event.deferEdit().queue();
        switch (id.substring(2)) {
            case "toggle" -> {
                p.paused = !p.paused;
                p.changed.run();
            }
            case "stop" -> p.stop();
            case "skip" -> p.advance(true);
            case "back" -> p.seek(p.position() - 10);
            case "forward" -> {
                if (p.position() + 10 >= t.duration) p.advance(true);
                else p.seek(p.position() + 10);
            }
            case "loop" -> p.loop = !p.loop;
            default -> { }
        }
        event.getHook().editOriginalEmbeds(panel(p)).queue();
    }

    private void vote(ButtonInteractionEvent event, int playId) {
        Guild guild = event.getGuild();
        Player p = player(guild);
        Set<Long> listeners = listeners(guild);
        long user = event.getUser().getIdLong();
        if (!listeners.contains(user)) {
            event.reply("Join my voice channel to vote.").setEphemeral(true).queue();
            return;
        }
        int votes = p.vote(playId, user, listeners);
        int needed = (listeners.size() + 1) / 2;
        if (votes < 0) {
            event.editMessage("This vote has ended.").setComponents(List.of()).queue();
        } else if (votes >= needed) {
            boolean skipped = p.voteSkip(playId);
            event.editMessage(skipped ? "Vote passed. Skipped." : "This vote has ended.")
                    .setComponents(List.of()).queue();
        } else {
            event.reply("Vote counted: " + votes + "/" + needed).queue();
        }
    }

    private static final Pattern URL = Pattern.compile("https?://[^\\s<>|)\\]]+");
    private static final long KNOCK_COOLDOWN = TimeUnit.MINUTES.toNanos(30);
    private final Map<Long, Knock> pending = new ConcurrentHashMap<>();
    private final Map<Long, Long> lastKnock = new ConcurrentHashMap<>();

    private record Knock(long userId, ScheduledFuture<?> timer) { }

    @Override
    public void onMessageContextInteraction(MessageContextInteractionEvent event) {
        if (!event.getName().equals("Play to VC") || event.getGuild() == null) return;
        Message target = event.getTarget();
        String link = null;
        var found = URL.matcher(target.getContentRaw());
        while (found.find()) {
            String candidate = found.group();
            if (link == null) link = candidate;
            if (candidate.matches("(?i).*(youtube\\.com|youtu\\.be|tiktok\\.com|spotify\\.com)/.*")) {
                link = candidate;
                break;
            }
        }
        if (link != null) {
            enqueue(event, link, null);
            return;
        }
        for (Message.Attachment a : target.getAttachments()) {
            String ext = a.getFileExtension() == null ? "" : a.getFileExtension().toLowerCase(Locale.ROOT);
            if (Set.of("mp3", "mp4", "wav", "webm", "mid", "midi").contains(ext)) {
                enqueue(event, null, a);
                return;
            }
        }
        event.reply("That message has no link or audio file.").setEphemeral(true).queue();
    }

    @Override
    public void onModalInteraction(ModalInteractionEvent event) {
        if (event.getModalId().equals("k:modal") && event.getGuild() != null) {
            enqueue(event, event.getValue("query").getAsString().trim(), null);
        }
    }

    /** 30 seconds after the first person joins a channel, offer to play music there. */
    private void scheduleKnock(GuildVoiceUpdateEvent event) {
        if (!Boolean.parseBoolean(Config.get("KNOCK", "true"))) return;
        Guild guild = event.getGuild();
        Member member = event.getMember();
        long guildId = guild.getIdLong();

        Knock old = pending.get(guildId);
        if (old != null && old.userId() == member.getIdLong()) { // they left or moved
            old.timer().cancel(false);
            pending.remove(guildId);
        }
        var joined = event.getChannelJoined();
        if (joined == null || member.getUser().isBot() || pending.containsKey(guildId)
                || guild.getAudioManager().getConnectedChannel() != null
                || joined.getMembers().stream().filter(m -> !m.getUser().isBot()).count() != 1) {
            return;
        }
        Long last = lastKnock.get(guildId);
        if (last != null && System.nanoTime() - last < KNOCK_COOLDOWN) return;

        long channelId = joined.getIdLong();
        pending.put(guildId, new Knock(member.getIdLong(), ticker.schedule(() -> {
            pending.remove(guildId);
            try {
                var voice = member.getVoiceState();
                if (voice == null || voice.getChannel() == null || voice.getChannel().getIdLong() != channelId
                        || guild.getAudioManager().getConnectedChannel() != null) {
                    return;
                }
                var chat = guild.getChannelById(
                        net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel.class, channelId);
                if (chat == null) return;
                chat.sendMessage("Knock knock, " + member.getAsMention()
                                + "\nCan i join in your vc? I got some music blaster up here if you want")
                        .addComponents(ActionRow.of(Button.primary("k:play", "▶ Play")))
                        .queue(m -> lastKnock.put(guildId, System.nanoTime()),
                                error -> System.err.println("Knock: " + error.getMessage()));
            } catch (Exception e) {
                System.err.println("Knock: " + e.getMessage());
            }
        }, 30, TimeUnit.SECONDS)));
    }

    /** Cleans up if the bot is disconnected by someone else. */
    @Override
    public void onGuildVoiceUpdate(GuildVoiceUpdateEvent event) {
        scheduleKnock(event);
        if (event.getMember().equals(event.getGuild().getSelfMember()) && event.getChannelJoined() == null) {
            Player p = players.get(event.getGuild().getIdLong());
            if (p != null) p.stop();
            // Disconnected by someone else: try to clear the status (needs Manage Channels by now).
            if (event.getChannelLeft() instanceof VoiceChannel left && showing.contains(left.getIdLong())) {
                statuses.remove(event.getGuild().getIdLong());
                sendStatus(left, "");
            }
        }
    }
}
