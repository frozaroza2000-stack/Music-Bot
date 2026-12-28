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
        String token = Config.get("DISCORD_TOKEN", null);
        if (token == null) throw new IllegalStateException("Set DISCORD_TOKEN in .env");

        Track.delete(Config.DOWNLOADS); // leftovers from a crash
        Files.createDirectories(Config.DOWNLOADS);

        JDA jda = JDABuilder.createLight(token, EnumSet.of(GatewayIntent.GUILD_VOICE_STATES))
                .enableCache(CacheFlag.VOICE_STATE)
                .setMemberCachePolicy(MemberCachePolicy.VOICE)
                .setAudioModuleConfig(new AudioModuleConfig()
                        .withDaveSessionFactory(new JDaveSessionFactory()))
                .addEventListeners(new Bot(new Permissions()))
                .build();
        jda.updateCommands().addCommands(Bot.commands()).queue();
        jda.awaitReady();
        System.out.println("Ready as " + jda.getSelfUser().getName());
    }
}
