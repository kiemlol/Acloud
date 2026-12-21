package online.j2mc.acloud;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class CrossplayTest {
    private static String text(File parent,String path) throws IOException {
        return new String(Files.readAllBytes(new File(parent,path).toPath()),UTF_8);
    }
    public static void main(String[] args) throws Exception {
        File world=new File(args[0],"server"), dir=new File(args[0],"cross");
        File plugins=new File(world,"plugins");
        if (!plugins.mkdirs()) throw new AssertionError();
        FilesHelper.configure(world,6,4);
        String prior=text(world,"server.properties");
        Crossplay cross=new Crossplay(dir);
        List<String> flags=new ArrayList<>();
        cross.configure(world,"smile",6,4,2,new File(args[0],"ViaVersion.jar"),flags);
        String toml=text(dir,"proxy.toml"),paper=text(dir,"paper-global.yml"),key=text(dir,"forwarding.secret");
        if (!key.matches("[0-9a-f]{64}") || !paper.contains(key) || !paper.contains("enabled: true") ||
            !toml.contains("player-info-forwarding = \"modern\"") || !toml.contains("127.0.0.1:25566") ||
            !toml.contains("127.0.0.1:19132") || toml.split("online-mode = true").length!=3 ||
            !prior.equals(text(world,"server.properties")) || !prior.contains("online-mode=true") ||
            !text(dir,"backend.properties").contains("server-ip=127.0.0.1") ||
            !flags.contains("--paper-dir")) throw new AssertionError("isolated forwarding config");
        cross.configure(world,"smile",6,4,2,new File(args[0],"ViaVersion.jar"),new ArrayList<>());
        if (text(dir,"forwarding.secret").equals(key)) throw new AssertionError("session key reuse");
        Crossplay.checkPlugins(world);
        File jar=new File(plugins,"custom.jar");
        try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("plugin.yml"));
            zip.write("name: 'ViaVersion'\n".getBytes(UTF_8)); zip.closeEntry();
        }
        try { Crossplay.checkPlugins(world); throw new AssertionError("duplicate ViaVersion"); }
        catch (IOException expected) { if (!expected.getMessage().contains("custom.jar")) throw expected; }
        Files.move(jar.toPath(),new File(plugins,"custom.jar.off").toPath());
        Crossplay.checkPlugins(world);
        System.out.println("Isolated Paper backend, fresh forwarding key and plugin conflict checks OK");
    }
}
