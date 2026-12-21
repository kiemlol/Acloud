package online.j2mc.acloud;

import java.io.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.zip.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Paper is private to the local, authenticated proxy in cross-play mode.
 * Keep keys and generated proxy configuration out of world backups. */
final class Crossplay implements Closeable {
    static final int UDP=19132, PAPER=25566;
    private final File dir;
    private volatile Process process;
    private volatile boolean closed;
    private volatile boolean ready;
    Crossplay(File dir) { this.dir=dir; }

    static void checkPlugins(File world) throws IOException {
        File[] plugins=new File(world,"plugins").listFiles(f->f.getName().toLowerCase(Locale.ROOT).endsWith(".jar"));
        if (plugins==null) return;
        for (File plugin:plugins) {
            try (ZipFile zip=new ZipFile(plugin)) {
                for (String name:new String[]{"plugin.yml","paper-plugin.yml"}) {
                    ZipEntry entry=zip.getEntry(name);
                    if (entry==null || entry.getSize()<1 || entry.getSize()>1048576) continue;
                    try (BufferedReader in=new BufferedReader(new InputStreamReader(zip.getInputStream(entry),UTF_8))) {
                        for (String line;(line=in.readLine())!=null;) {
                            if (line.matches("(?i)^name\\s*:\\s*['\\\"]?(viaversion|geyser(-spigot)?|floodgate)['\\\"]?\\s*(#.*)?$"))
                                throw new IOException("Hãy tắt "+plugin.getName()+" trong Plugin trước khi bật Bedrock.");
                        }
                    }
                }
            } catch (ZipException bad) { throw new IOException("Tệp plugin không hợp lệ: "+plugin.getName()); }
        }
    }
    void configure(File world,String name,int players,int view,int cores,File via,List<String> args) throws IOException {
        if (!name.matches("[a-z0-9-]{1,32}")) throw new IOException("Tên máy chủ không hợp lệ.");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Không tạo được thư mục Bedrock.");
        byte[] random=new byte[32]; new SecureRandom().nextBytes(random);
        String secret=Installer.hex(random);
        FilesHelper.write(new File(dir,"forwarding.secret"),secret.getBytes(UTF_8));
        FilesHelper.write(new File(dir,"proxy.toml"),(
            "bind = \"127.0.0.1:25565\"\nonline-mode = true\ntrusted-link = false\n"+
            "motd = \""+name+"\"\nmax-players = "+players+"\nio-threads = "+Math.min(2,cores)+"\n"+
            "player-info-forwarding = \"modern\"\nolder-versions = \"all\"\ntry = [\"lobby\"]\n"+
            "[servers]\nlobby = \"127.0.0.1:"+PAPER+"\"\n[limits]\nmax-connections = 80\nlogin-interval-ms = 250\n"+
            "[bedrock]\nenabled = true\nonline-mode = true\nbind = \"127.0.0.1:"+UDP+"\"\n"+
            "max-connections-per-ip = 32\nmax-view-distance = "+view+"\nchunk-cache-sections = 1024\nthreads = 1\n"
        ).getBytes(UTF_8));
        FilesHelper.write(new File(dir,"paper-global.yml"),(
            "_version: 29\nproxies:\n  velocity:\n    enabled: true\n    online-mode: true\n    secret: '"+secret+"'\n"
        ).getBytes(UTF_8));
        Properties settings=new Properties();
        try (InputStream in=new FileInputStream(new File(world,"server.properties"))) { settings.load(in); }
        settings.setProperty("server-ip","127.0.0.1");
        settings.setProperty("server-port",String.valueOf(PAPER));
        settings.setProperty("online-mode","false");
        settings.setProperty("enforce-secure-profile","false");
        File props=new File(dir,"backend.properties");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        settings.store(out,"Private Velocity backend");
        FilesHelper.write(props,out.toByteArray());
        Collections.addAll(args,"--config",props.getAbsolutePath(),"--paper-dir",dir.getAbsolutePath(),
            "--port",String.valueOf(PAPER),"--online-mode","false","--add-plugin",via.getAbsolutePath());
    }

    void start(File executable,Consumer<String> log,Runnable failed) throws Exception {
        CountDownLatch startup=new CountDownLatch(1);
        Process p=new ProcessBuilder(executable.getAbsolutePath()).directory(dir).redirectErrorStream(true).start();
        process=p;
        new Thread(()->{
            try (BufferedReader lines=new BufferedReader(new InputStreamReader(p.getInputStream(),UTF_8))) {
                boolean both=false;
                for (String line;(line=lines.readLine())!=null;) {
                    log.accept("[Bedrock] "+line);
                    if (line.contains("Bedrock listening on UDP") && line.contains("TCP (NetherNet)")) both=true;
                    if (both && line.contains("Proxy listening on 127.0.0.1:25565")) {
                        ready=true;
                        startup.countDown();
                    }
                }
            } catch (IOException ignored) { /* process shutdown */ }
            finally {
                startup.countDown();
                if (ready && !closed) failed.run();
            }
        },"crossplay-monitor").start();
        if (!startup.await(45,TimeUnit.SECONDS) || !ready || !p.isAlive())
            throw new IOException("Không mở được cổng Java và Bedrock. Xem Console.");
    }
    public void close() {
        closed=true;
        Process p=process;
        if (p==null) return;
        try {
            OutputStream out=p.getOutputStream();
            out.write("end\n".getBytes(UTF_8)); out.flush();
            if (!p.waitFor(3,TimeUnit.SECONDS)) p.destroy();
        } catch (IOException e) { p.destroy(); }
        catch (InterruptedException e) { p.destroy(); Thread.currentThread().interrupt(); }
    }
}
