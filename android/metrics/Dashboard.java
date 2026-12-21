package online.j2mc.dashboard;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

/** Sample on the server thread. Send to the parent process without polluting game logs. */
public final class Dashboard extends JavaPlugin {
    @Override public void onEnable() {
        PrintStream pipe = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            Runtime jvm = Runtime.getRuntime();
            long used = (jvm.totalMemory() - jvm.freeMemory()) >> 20;
            int online = Bukkit.getOnlinePlayers().size();
            double tps = Bukkit.getTPS()[0];
            pipe.println("@acloud-metrics " + used + " " + online + " " + tps);
        }, 1L, 40L);
    }
}
