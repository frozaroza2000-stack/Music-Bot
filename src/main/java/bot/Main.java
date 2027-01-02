package bot;

import club.minnced.discord.jdave.interop.JDaveSessionFactory;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.audio.AudioModuleConfig;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.dv8tion.jda.api.utils.MemberCachePolicy;
import net.dv8tion.jda.api.utils.cache.CacheFlag;

import java.nio.file.Files;
import java.util.EnumSet;

public final class Main {
    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        String token = Config.get("DISCORD_TOKEN", null);
        if (token == null) throw new IllegalStateException("Set DISCORD_TOKEN in .env");

        long since = Restart.SINCE; // read the saved uptime right at boot
        Track.delete(Config.DOWNLOADS); // leftovers from a crash
        Files.createDirectories(Config.DOWNLOADS);

        var intents = EnumSet.of(GatewayIntent.GUILD_VOICE_STATES, GatewayIntent.GUILD_EXPRESSIONS);
        // Optional privileged intent, only for /quote with a message link.
        if (Boolean.parseBoolean(Config.get("MESSAGE_CONTENT", "false"))) intents.add(GatewayIntent.MESSAGE_CONTENT);
        net.dv8tion.jda.api.utils.messages.MessageRequest.setDefaultMentions(
                EnumSet.of(net.dv8tion.jda.api.entities.Message.MentionType.USER));
        JDA jda = JDABuilder.createLight(token, intents)
                .enableCache(CacheFlag.VOICE_STATE, CacheFlag.EMOJI, CacheFlag.STICKER)
                .setMemberCachePolicy(MemberCachePolicy.VOICE)
                .setAudioModuleConfig(new AudioModuleConfig()
                        .withDaveSessionFactory(new JDaveSessionFactory()))
                .addEventListeners(new Bot(new Permissions()), new Extras())
                .build();
        jda.updateCommands().addCommands(Bot.commands()).addCommands(Extras.commands()).queue();
        jda.awaitReady();
        System.out.println("Ready as " + jda.getSelfUser().getName());
    }
}
