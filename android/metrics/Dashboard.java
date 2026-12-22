package online.j2mc.dashboard;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import java.io.FileDescriptor;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Base64;
import org.bukkit.World;
import org.bukkit.entity.Player;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.bukkit.Bukkit;
import org.bukkit.Material;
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
        // Paper lazily builds the entire CraftBlockData cache on the first
        // block event (e.g. flowing water). Do it on the server thread in
        // POSTWORLD, before the tick watchdog starts, without touching a world.
        pipe.println("@acloud-block-cache");
        Bukkit.createBlockData(Material.STONE);
        pipe.println("@acloud-block-cache-ready");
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
            int chunks=0, entities=0;
            for (World world:Bukkit.getWorlds()) {
                chunks+=world.getChunkCount(); entities+=world.getEntityCount();
            }
            pipe.println("@acloud-metrics " + used + " " + online + " " + tps + " " +
                Bukkit.getAverageTickTime() + " " + chunks + " " + entities + " " + (jvm.totalMemory() >> 20));
            try {
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                DataOutputStream names=new DataOutputStream(bytes);
                names.writeInt(Math.min(256,online));
                int sent=0;
                for (Player player:Bukkit.getOnlinePlayers()) {
                    if (sent++==256) break;
                    names.writeUTF(player.getName());
                }
                names.flush();
                pipe.println("@acloud-players " + Base64.getEncoder().encodeToString(bytes.toByteArray()));
            } catch(IOException impossible) { /* in-memory stream */ }
        }, 1L, 40L);
    }
}
