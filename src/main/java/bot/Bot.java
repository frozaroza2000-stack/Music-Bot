package bot;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.entities.channel.middleman.AudioChannel;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.InteractionContextType;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.*;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

final class Bot extends ListenerAdapter {
    private final Permissions permissions;
    private final Map<Long, Player> players = new ConcurrentHashMap<>();
    private final Map<Long, Long> textChannels = new ConcurrentHashMap<>();

    Bot(Permissions permissions) { this.permissions = permissions; }

    static List<SlashCommandData> commands() {
        var list = List.of(
                Commands.slash("play", "Play a file, link or YouTube search")
                        .addOption(OptionType.STRING, "query", "YouTube/TikTok/Spotify link or search words")
                        .addOption(OptionType.ATTACHMENT, "file", "mp3, mp4 or wav"),
                Commands.slash("ping", "Check latency"),
                Commands.slash("controls", "Now playing and playback buttons"),
                Commands.slash("queuelist", "Show current and upcoming audio"),
                Commands.slash("leavevc", "Leave voice and clear the queue"),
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
        if (Set.of("volume", "pitch", "speed", "leavevc").contains(name) && !permissions.isTrusted(user)) {
            event.reply("Only the owner or whitelisted users can use this.").setEphemeral(true).queue();
            return;
        }

        switch (name) {
            case "ping" -> event.reply("Pong! Gateway: " + event.getJDA().getGatewayPing() + " ms").queue();
            case "play" -> play(event);
            case "controls" -> {
                Player p = player(guild);
                if (p.current() == null) event.reply("Nothing is playing.").setEphemeral(true).queue();
                else event.replyEmbeds(panel(p)).addComponents(buttons()).queue();
            }
            case "queuelist" -> event.replyEmbeds(queueList(player(guild))).queue();
            case "leavevc" -> {
                player(guild).stop();
                guild.getAudioManager().closeAudioConnection();
                event.reply("Left the voice channel.").queue();
            }
            case "volume" -> {
                player(guild).volume = event.getOption("percent").getAsInt();
                event.reply("Volume: " + player(guild).volume + "%").queue();
            }
            case "speed", "pitch" -> {
                Player p = player(guild);
                double value = event.getOption("value").getAsDouble();
                event.deferReply().queue();
                if (name.equals("speed")) p.speed = value;
                else p.pitch = value;
                p.refilter();
                event.getHook().sendMessage(name + " set to " + value + "x").queue();
            }
            case "whitelist" -> whitelist(event);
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
        event.deferReply().queue();
        textChannels.put(guild.getIdLong(), event.getChannelIdLong());
        Message.Attachment attachment = file == null ? null : file.getAsAttachment();
        String text = query == null ? null : query.getAsString();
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
                    event.getHook().sendMessage("The queue is full (20).").queue();
                } else {
                    event.getHook().sendMessage((place == 0 ? "Playing **" : "Queued #" + place + " **")
                            + track.title + "** (" + Track.time(track.duration) + ")").queue();
                }
            } catch (Exception e) {
                if (track != null) track.discard();
                else Track.delete(folder);
                event.getHook().sendMessage("Couldn't play that: " + e.getMessage()).queue();
            }
        });
    }

    private Track lookup(String query, long user, Path folder) {
        var info = Media.info(query);
        return new Track(info.getString("title"), info.getString("url"), info.getString("thumbnail"),
                info.getInt("duration"), user, folder);
    }

    private Track upload(Message.Attachment a, long user, Path folder) throws Exception {
        String ext = a.getFileExtension() == null ? "" : a.getFileExtension().toLowerCase(Locale.ROOT);
        if (!Set.of("mp3", "mp4", "wav").contains(ext)) throw new IllegalArgumentException("Only mp3, mp4 or wav.");
        if (a.getSize() > 200L * 1024 * 1024) throw new IllegalArgumentException("File is over 200 MB.");
        Path path = folder.resolve("audio." + ext);
        a.getProxy().downloadToFile(path.toFile()).join();
        int seconds = Media.probeSeconds(path);
        if (seconds > Config.MAX_SECONDS) throw new IllegalArgumentException("That's longer than the 30:00 limit.");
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
                .addField("Position", Track.time(p.position()) + " / " + Track.time(t.duration), true)
                .addField("State", (p.paused ? "Paused" : "Playing") + (p.loop ? " · looping" : ""), true)
                .addField("Sound", "vol " + p.volume + "% · speed " + p.speed + "x · pitch " + p.pitch + "x", false);
        if (!t.thumbnail.isEmpty()) embed.setThumbnail(t.thumbnail);
        return embed.build();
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
        if (!id.startsWith("c:") || event.getGuild() == null) return;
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
            case "toggle" -> p.paused = !p.paused;
            case "stop" -> p.stop();
            case "skip" -> p.advance();
            case "back" -> p.seek(p.position() - 10);
            case "forward" -> {
                if (p.position() + 10 >= t.duration) p.seek(t.duration);
                else p.seek(p.position() + 10);
            }
            case "loop" -> p.loop = !p.loop;
            default -> { }
        }
        event.getHook().editOriginalEmbeds(panel(p)).queue();
    }

    /** Cleans up if the bot is disconnected by someone else. */
    @Override
    public void onGuildVoiceUpdate(GuildVoiceUpdateEvent event) {
        if (event.getMember().equals(event.getGuild().getSelfMember()) && event.getChannelJoined() == null) {
            Player p = players.get(event.getGuild().getIdLong());
            if (p != null) p.stop();
        }
    }
}
