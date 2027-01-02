package bot;

import com.sun.management.OperatingSystemMXBean;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDAInfo;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.utils.FileUpload;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.util.LinkedHashMap;
import java.util.Map;

/** Collects the numbers for /botstats. Art draws them. */
final class BotStats {
    private static final double GB = 1024.0 * 1024 * 1024;

    static void send(SlashCommandInteractionEvent event) {
        event.reply("🖥️ Checking the system...").queue();
        Media.LOOKUPS.execute(() -> {
            try {
                event.getHook().editOriginal("").setFiles(FileUpload.fromData(draw(event.getJDA()), "botstats.png")).queue();
            } catch (Exception e) {
                event.getHook().editOriginal("Couldn't build bot stats: " + e.getMessage()).queue();
            }
        });
    }

    private static byte[] draw(JDA jda) throws Exception {
        var os = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
        os.getCpuLoad(); // the first reading is often empty
        var info = Media.system();
        Thread.sleep(500);
        double cpu = os.getCpuLoad();
        long ram = os.getTotalMemorySize(), ramUsed = ram - os.getFreeMemorySize();
        File here = new File(".").getAbsoluteFile();
        long disk = here.getTotalSpace(), diskUsed = disk - here.getUsableSpace();
        Runtime vm = Runtime.getRuntime();

        Map<String, String> top = new LinkedHashMap<>();
        top.put("Gateway ping", jda.getGatewayPing() + " ms");
        top.put("Servers", String.valueOf(jda.getGuildCache().size()));
        top.put("Voice sessions", String.valueOf(jda.getGuildCache().stream()
                .filter(g -> g.getAudioManager().getConnectedChannel() != null).count()));
        top.put("Commands", String.valueOf(Bot.commands().size() + Extras.commands().size()));

        Map<String, String> system = new LinkedHashMap<>();
        system.put("OS", info.getString("os"));
        system.put("CPU", info.getString("cpu"));
        system.put("GPU", info.getString("gpu"));
        system.put("Architecture", info.getString("arch"));
        long machine = info.getLong("uptime");
        system.put("PC uptime", machine < 0 ? "Unknown" : span(machine));

        Map<String, String> software = new LinkedHashMap<>();
        software.put("Java", Runtime.version().toString());
        software.put("JDA", JDAInfo.VERSION);
        software.put("Python", info.getString("python"));
        software.put("yt-dlp", info.getString("ytdlp"));
        software.put("ffmpeg", info.getString("ffmpeg"));
        software.put("Bot memory", (vm.totalMemory() - vm.freeMemory()) / (1024 * 1024) + " MB heap");

        var self = jda.getSelfUser();
        var avatar = Art.read(self.getEffectiveAvatar().download(512).join());
        long uptime = (System.currentTimeMillis() - Restart.SINCE) / 1000;
        return Art.botStats(avatar, self.getName(), "Online for " + span(uptime), top,
                new double[]{cpu, ram == 0 ? 0 : ramUsed / (double) ram, disk == 0 ? 0 : diskUsed / (double) disk},
                new String[]{vm.availableProcessors() + " threads",
                        "%.1f / %.1f GB".formatted(ramUsed / GB, ram / GB),
                        "%.0f / %.0f GB".formatted(diskUsed / GB, disk / GB)},
                system, software);
    }

    private static String span(long seconds) {
        long days = seconds / 86400, hours = seconds % 86400 / 3600, minutes = seconds % 3600 / 60;
        return (days > 0 ? days + "d " : "") + hours + "h " + minutes + "m";
    }
}
