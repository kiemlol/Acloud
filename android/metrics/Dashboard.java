package online.j2mc.dashboard;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

/** Sample on the server thread. Send to the parent process without polluting game logs. */
public final class Dashboard extends JavaPlugin implements Listener {
    private final StartupWatch watch = new StartupWatch();
    private PrintStream pipe;

    @Override public void onEnable() {
        pipe = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
        Bukkit.getPluginManager().registerEvents(this, this);
        watch.start(pipe);
    }

    @Override public void onDisable() {
        watch.finish();
    }

    @EventHandler public void firstTick(ServerTickEndEvent event) {
        HandlerList.unregisterAll((Listener) this);
        watch.finish();
        pipe.println("@acloud-first-tick");
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            Runtime jvm = Runtime.getRuntime();
            long used = (jvm.totalMemory() - jvm.freeMemory()) >> 20;
            int online = Bukkit.getOnlinePlayers().size();
            double tps = Bukkit.getTPS()[0];
            pipe.println("@acloud-metrics " + used + " " + online + " " + tps);
        }, 1L, 40L);
    }
}
