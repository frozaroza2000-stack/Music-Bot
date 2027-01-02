package bot;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.MessageContextInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.IntegrationType;
import net.dv8tion.jda.api.interactions.InteractionContextType;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.*;
import net.dv8tion.jda.api.modals.Modal;
import net.dv8tion.jda.api.utils.FileUpload;
import net.dv8tion.jda.api.utils.messages.MessageEditBuilder;
import net.dv8tion.jda.api.utils.messages.MessageEditData;

import java.awt.image.BufferedImage;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Quote, translate, server stats, minesweeper and ping. */
final class Extras extends ListenerAdapter {
    private static final Pattern LINK = Pattern.compile("(?:.*/channels/[^/]+/(\\d+)/)?(\\d{15,20})");
    private final Map<String, Minesweeper> games = new ConcurrentHashMap<>();

    static List<CommandData> commands() {
        var languages = new OptionData(OptionType.STRING, "to", "Target language (default: yours)");
        String[][] choices = {{"English", "en"}, {"Vietnamese", "vi"}, {"Chinese (Simplified)", "zh-CN"},
                {"Chinese (Traditional)", "zh-TW"}, {"Japanese", "ja"}, {"Korean", "ko"}, {"Thai", "th"},
                {"Indonesian", "id"}, {"Filipino", "tl"}, {"Spanish", "es"}, {"French", "fr"}, {"German", "de"},
                {"Russian", "ru"}, {"Portuguese", "pt"}, {"Arabic", "ar"}, {"Hindi", "hi"}};
        for (String[] c : choices) languages.addChoice(c[0], c[1]);

        List<CommandData> anywhere = List.of(
                Commands.slash("ping", "Check latency"),
                Commands.slash("quote", "Turn a message into a quote image")
                        .addOption(OptionType.STRING, "message", "Message link or ID from this channel")
                        .addOption(OptionType.STRING, "text", "Or quote yourself"),
                Commands.message("Quote"),
                Commands.slash("translate", "Translate text")
                        .addOption(OptionType.STRING, "text", "Text to translate", true)
                        .addOptions(languages),
                Commands.message("Translate"),
                Commands.slash("minesweeper", "Play Minesweeper"),
                Commands.slash("botstats", "Bot, system and hardware info as an image"));
        anywhere.forEach(c -> {
            c.setIntegrationTypes(IntegrationType.GUILD_INSTALL, IntegrationType.USER_INSTALL);
            c.setContexts(InteractionContextType.ALL);
        });
        var all = new ArrayList<>(anywhere);
        all.add(Commands.slash("serverstats", "Server information as an image")
                .setContexts(InteractionContextType.GUILD));
        return all;
    }

    @Override
    public void onSlashCommandInteraction(SlashCommandInteractionEvent event) {
        switch (event.getName()) {
            case "ping" -> event.reply("Pong! Gateway: " + event.getJDA().getGatewayPing() + " ms").queue();
            case "quote" -> quoteCommand(event);
            case "translate" -> {
                var to = event.getOption("to");
                event.reply("🌐 Translating...").queue();
                translate(event.getHook(), event.getOption("text").getAsString(),
                        to == null ? language(event.getUserLocale().getLocale()) : to.getAsString());
            }
            case "minesweeper" -> event.reply("Choose a difficulty.").addComponents(ActionRow.of(
                    Button.success("ms:new:easy:" + event.getUser().getId(), "Easy 8x8"),
                    Button.primary("ms:new:medium:" + event.getUser().getId(), "Medium 10x10"),
                    Button.danger("ms:new:hard:" + event.getUser().getId(), "Hard 12x12"))).queue();
            case "serverstats" -> serverStats(event);
            case "botstats" -> BotStats.send(event);
            default -> { }
        }
    }

    @Override
    public void onMessageContextInteraction(MessageContextInteractionEvent event) {
        Message target = event.getTarget();
        if (event.getName().equals("Quote")) {
            event.reply("🎨 Making the quote...").queue();
            quote(event.getHook(), target);
        } else if (event.getName().equals("Translate")) {
            if (target.getContentDisplay().isBlank()) {
                event.reply("That message has no text.").setEphemeral(true).queue();
                return;
            }
            event.reply("🌐 Translating...").setEphemeral(true).queue();
            translate(event.getHook(), target.getContentDisplay(), language(event.getUserLocale().getLocale()));
        }
    }

    private void quoteCommand(SlashCommandInteractionEvent event) {
        var link = event.getOption("message");
        var text = event.getOption("text");
        if ((link == null) == (text == null)) {
            event.reply("Give either a message link/ID or your own text. You can also right-click a message "
                    + "and choose Apps, then Quote.").setEphemeral(true).queue();
            return;
        }
        if (text != null) {
            event.reply("🎨 Making the quote...").queue();
            User user = event.getUser();
            sendQuote(event.getHook(), user, user.getEffectiveName(), text.getAsString());
            return;
        }
        var m = LINK.matcher(link.getAsString().trim());
        boolean here = m.matches() && (m.group(1) == null || m.group(1).equals(event.getChannel().getId()));
        boolean allowed = event.getGuild() == null || event.getGuild().isDetached()
                || event.getMember().hasPermission(event.getGuildChannel(), Permission.MESSAGE_HISTORY);
        if (!here || !allowed) {
            event.reply("Use a message from this channel.").setEphemeral(true).queue();
            return;
        }
        event.reply("🎨 Making the quote...").queue();
        try {
            event.getChannel().retrieveMessageById(m.group(2)).queue(
                    message -> quote(event.getHook(), message),
                    error -> event.getHook().editOriginal("I can't read that message. Right-click it instead.").queue());
        } catch (Exception e) {
            event.getHook().editOriginal("I can't read this channel. Right-click the message instead.").queue();
        }
    }

    private void quote(InteractionHook hook, Message message) {
        String text = message.getContentDisplay();
        if (text.isBlank()) {
            hook.editOriginal("I see no text in that message. By link, this needs the Message Content intent; "
                    + "right-click always works.").queue();
            return;
        }
        Member member = message.isFromGuild() ? message.getMember() : null;
        User author = message.getAuthor();
        sendQuote(hook, author, member != null ? member.getEffectiveName() : author.getEffectiveName(), text);
    }

    private void sendQuote(InteractionHook hook, User user, String name, String text) {
        String trimmed = text.length() > 600 ? text.substring(0, 599) + "…" : text;
        user.getEffectiveAvatar().download(512).thenAcceptAsync(stream -> {
            try {
                byte[] image = Art.quote(Art.read(stream), name, user.getName(), trimmed);
                hook.editOriginal("").setFiles(FileUpload.fromData(image, "quote.png")).queue();
            } catch (Exception e) {
                hook.editOriginal("Couldn't make the quote: " + e.getMessage()).queue();
            }
        }, Media.LOOKUPS);
    }

    private static String language(String locale) {
        if (locale.startsWith("zh")) return locale;
        String code = locale.split("-")[0];
        return code.equals("he") ? "iw" : code;
    }

    private void translate(InteractionHook hook, String text, String to) {
        Media.LOOKUPS.execute(() -> {
            try {
                String result = Media.translate(text, to);
                hook.editOriginal("").setEmbeds(new EmbedBuilder().setTitle("Translation (" + to + ")")
                        .setDescription(result.length() > 4000 ? result.substring(0, 4000) + "…" : result)
                        .build()).queue();
            } catch (Exception e) {
                hook.editOriginal("Translation failed: " + e.getMessage()).queue();
            }
        });
    }

    private void serverStats(SlashCommandInteractionEvent event) {
        Guild guild = event.getGuild();
        if (guild == null || guild.isDetached()) {
            event.reply("Add the bot to this server to use server stats.").setEphemeral(true).queue();
            return;
        }
        event.reply("📊 Gathering server stats...").queue();
        Media.LOOKUPS.execute(() -> {
            try {
                var meta = guild.retrieveMetaData().complete();
                String owner = guild.retrieveOwner().complete().getEffectiveName();
                BufferedImage icon = guild.getIcon() == null ? null : Art.read(guild.getIcon().download(512).join());
                Map<String, String> values = new LinkedHashMap<>();
                values.put("Members", String.valueOf(guild.getMemberCount()));
                values.put("Online", String.valueOf(meta.getApproximatePresences()));
                values.put("Boosts", String.valueOf(guild.getBoostCount()));
                values.put("Boost level", String.valueOf(guild.getBoostTier().getKey()));
                values.put("Roles", String.valueOf(guild.getRoleCache().size() - 1));
                values.put("Text channels", String.valueOf(guild.getTextChannelCache().size()));
                values.put("Voice channels", String.valueOf(guild.getVoiceChannelCache().size()));
                values.put("Categories", String.valueOf(guild.getCategoryCache().size()));
                values.put("Emojis", String.valueOf(guild.getEmojiCache().size()));
                values.put("Stickers", String.valueOf(guild.getStickerCache().size()));
                String subtitle = "Owner: " + owner + "  •  Created " + guild.getTimeCreated().toLocalDate();
                event.getHook().editOriginal("").setFiles(FileUpload.fromData(
                        Art.stats(icon, guild.getName(), subtitle, values), "stats.png")).queue();
            } catch (Exception e) {
                event.getHook().editOriginal("Couldn't build server stats: " + e.getMessage()).queue();
            }
        });
    }

    private MessageEditData view(String id, Minesweeper game) throws java.io.IOException {
        String status = game.over ? (game.won ? "🎉 You won in " : "💥 Boom. Game lasted ") + Track.time(game.elapsed())
                : "⏱ Time elapsed: started <t:" + game.started / 1000 + ":R>";
        var builder = new MessageEditBuilder().setContent("")
                .setEmbeds(new EmbedBuilder().setTitle("Minesweeper")
                        .setDescription("<@" + game.owner + ">\n🚩 " + game.flags() + "/" + game.mines + " · " + status)
                        .setImage("attachment://board.png").build())
                .setFiles(FileUpload.fromData(Art.board(game), "board.png"));
        if (game.over) builder.setComponents(List.of());
        else builder.setComponents(ActionRow.of(Button.primary("ms:open:" + id, "Open"),
                Button.secondary("ms:flag:" + id, "Flag"), Button.danger("ms:quit:" + id, "Quit")));
        return builder.build();
    }

    @Override
    public void onButtonInteraction(ButtonInteractionEvent event) {
        String[] part = event.getComponentId().split(":");
        if (!part[0].equals("ms")) return;
        long user = event.getUser().getIdLong();
        boolean isNew = part[1].equals("new");
        Minesweeper game = isNew ? null : games.get(part[2]);
        if (!isNew && game == null) {
            event.reply("That game has expired. Start a new one with /minesweeper.").setEphemeral(true).queue();
            return;
        }
        long owner = isNew ? Long.parseLong(part[3]) : game.owner;
        if (user != owner) {
            event.reply("That's not your game. Start your own with /minesweeper.").setEphemeral(true).queue();
            return;
        }
        if (part[1].equals("open") || part[1].equals("flag")) {
            var input = TextInput.create("cells", TextInputStyle.SHORT).setPlaceholder("A1 or A1 B3").build();
            event.replyModal(Modal.create("ms:" + part[1] + ":" + part[2], "Minesweeper")
                    .addComponents(Label.of(part[1].equals("open") ? "Cells to open" : "Cells to flag or unflag", input))
                    .build()).queue();
            return;
        }
        event.deferEdit().queue();
        try {
            String id;
            if (isNew) {
                games.values().removeIf(g -> System.currentTimeMillis() - g.started > 3 * 3_600_000L);
                id = UUID.randomUUID().toString();
                game = new Minesweeper(user, part[2]);
                games.put(id, game);
            } else {
                id = part[2];
                synchronized (game) { game.finish(false); }
                games.remove(id);
            }
            event.getHook().editOriginal(view(id, game)).queue();
        } catch (Exception e) {
            event.getHook().sendMessage("Game error: " + e.getMessage()).setEphemeral(true).queue();
        }
    }

    @Override
    public void onModalInteraction(ModalInteractionEvent event) {
        String[] part = event.getModalId().split(":");
        if (!part[0].equals("ms")) return;
        Minesweeper game = games.get(part[2]);
        if (game == null) {
            event.reply("That game has ended.").setEphemeral(true).queue();
            return;
        }
        synchronized (game) {
            try {
                game.play(event.getValue("cells").getAsString(), part[1].equals("flag"));
                event.deferEdit().queue();
                event.getHook().editOriginal(view(part[2], game)).queue();
                if (game.over) games.remove(part[2]);
            } catch (IllegalArgumentException e) {
                event.reply(e.getMessage()).setEphemeral(true).queue();
            } catch (java.io.IOException e) {
                event.reply("Couldn't draw the board.").setEphemeral(true).queue();
            }
        }
    }
}
