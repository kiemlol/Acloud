package online.j2mc.acloud;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;
import okhttp3.*;
import org.tukaani.xz.XZInputStream;

/** Only hashed release artifacts are unpacked. No package scripts or archive links run. */
final class Installer {
    private final OkHttpClient http = new OkHttpClient.Builder().followSslRedirects(false).build();
    private final Consumer<String> progress;
    private volatile Call call;
    private volatile boolean cancelled;
    Installer(Consumer<String> progress) { this.progress = progress; }

    void stop() {
        cancelled = true;
        Call current = call;
        if (current != null) current.cancel();
    }
    private void check() throws IOException {
        if (cancelled) throw new InterruptedIOException("Đã hủy.");
    }
    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(Locale.ROOT,"%02x",x & 255));
        return s.toString();
    }
    static boolean matches(File f, String expected) throws Exception {
        if (!f.isFile()) return false;
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            for (int n; (n=in.read(buf))!=-1;) sha.update(buf,0,n);
        }
        return hex(sha.digest()).equals(expected);
    }
    private File get(File downloads, String[] spec) throws Exception {
        File dest = new File(downloads,spec[0]);
        if (matches(dest,spec[2])) return dest;
        File part = new File(downloads,"download.part");
        progress.accept("Đang tải " + spec[0]);
        Request request = new Request.Builder().url(spec[1])
            .header("User-Agent","AcloudAndroid/0.1 (https://github.com/kiemlol/Acloud)").build();
        call = http.newCall(request);
        check();
        try (Response response = call.execute()) {
            if (!response.isSuccessful()) throw new IOException(spec[0]+" · HTTP "+response.code());
            try (InputStream in=response.body().byteStream(); OutputStream out=new FileOutputStream(part)) {
                long total=0, last=0;
                byte[] buf = new byte[65536];
                for (int n; (n=in.read(buf))!=-1;) {
                    check();
                    total+=n;
                    if (total>140L*1024*1024) throw new IOException("Gói cài đặt quá lớn.");
                    out.write(buf,0,n);
                    if (total-last >= 8*1024*1024) {
                        last=total;
                        progress.accept("Đang tải "+spec[0]+" · "+(total>>20)+" MiB");
                    }
                }
            }
            if (!matches(part,spec[2])) throw new IOException("Sai mã kiểm tra "+spec[0]);
            Files.move(part.toPath(),dest.toPath(),StandardCopyOption.REPLACE_EXISTING);
            return dest;
        } finally {
            Files.deleteIfExists(part.toPath());
        }
    }
    File viaVersion(File root) throws Exception {
        File cache=new File(root,"packages");
        cache.mkdirs();
        return get(cache,new String[]{"ViaVersion-5.13.2.jar",
            "https://github.com/ViaVersion/ViaVersion/releases/download/5.13.2/ViaVersion-5.13.2.jar",
            "89272f936bc2248a0329a35962f1d8ef56ce0fb4f1bab203ecb6145502f4dc00"});
    }
    // Keep the complete runtime private to the app. Its directory is published once.
    File prepare(File root, File server, InputStream lock) throws Exception {
        File downloads=new File(root,"packages"), home=new File(root,"jdk-21-r1");
        File work=new File(root,"install-21-r1");
        downloads.mkdirs();
        server.mkdirs();
        boolean install=!home.isDirectory();
        if (install) work.mkdirs();
        else checkPolicies(home, true);
        try (BufferedReader r=new BufferedReader(new InputStreamReader(lock,StandardCharsets.UTF_8))) {
            for (String line; (line=r.readLine())!=null;) {
                check();
                String[] spec=line.split(" ");
                String name=spec[0];
                if (name.equals("paper") || name.equals("mojang")) {
                    File dest=new File(server,name.equals("paper") ? "paper.jar" : "cache/mojang_1.21.4.jar");
                    if (!matches(dest,spec[2])) {
                        dest.getParentFile().mkdirs();
                        Files.copy(get(downloads,spec).toPath(),dest.toPath(),StandardCopyOption.REPLACE_EXISTING);
                    }
                } else if (install) {
                    File f=get(downloads,spec);
                    progress.accept("Đang cài "+name);
                    if (name.equals("jna")) {
                        try (ZipFile z=new ZipFile(f); InputStream in=z.getInputStream(z.getEntry("jni/arm64-v8a/libjnidispatch.so"))) {
                            Files.copy(in,new File(work,"lib/libjnidispatch.so").toPath(),StandardCopyOption.REPLACE_EXISTING);
                        }
                    } else extract(f,work);
                }
            }
        }
        check();
        if (install) {
            for (String path:new String[]{"lib/server/libjvm.so","lib/modules","lib/libjli.so","lib/libz.so.1",
                    "lib/libc++_shared.so","lib/security/cacerts","conf/security/java.security","lib/libjnidispatch.so"}) {
                if (!new File(work,path).isFile()) throw new IOException("Thiếu "+path);
            }
            checkPolicies(work, false);
            Files.move(work.toPath(),home.toPath(),StandardCopyOption.ATOMIC_MOVE);
            for (File f:Objects.requireNonNull(downloads.listFiles())) {
                if (!f.getName().equals("mojang") && !f.getName().equals("paper")) f.delete();
            }
        }
        return home;
    }
    // OpenJDK 21.0.13.1 in runtime.lock. Prior builds used the 100-byte tar
    // header name instead of the GNU LongLink. Restore only verified originals.
    private static final String EXPORT_SHA="758b930a526fc670ab7537f8c26321527050a31f5f42149a2dda623c56a0a1a9";
    private static final String[][] POLICIES={
        {"unlimited/default_US_export.policy", EXPORT_SHA},
        {"unlimited/default_local.policy", "8d8a318e6d90dfd7e26612d2b6385aa704f686ca6134c551f8928418d92b851a"},
        {"limited/default_US_export.policy", EXPORT_SHA},
        {"limited/default_local.policy", "2b2627548e61316150d47ffc3e6cad465ca05b3cccd4785eb7d21aa7baa0f441"},
        {"limited/exempt_local.policy", "8c3d7648abcd95a272ce12db870082937f4d7f6878d730d83cb7fbb31eb8b2c9"}
    };
    static void checkPolicies(File home,boolean repair) throws Exception {
        String prefix="conf/security/policy/";
        int cutoff=100-"./data/data/com.termux/files/usr/lib/jvm/java-21-openjdk/".length();
        for (String[] policy:POLICIES) {
            String path=prefix+policy[0];
            File target=new File(home,path);
            if (matches(target,policy[1])) continue;
            File legacy=new File(home,path.substring(0,cutoff));
            if (!repair || Files.isSymbolicLink(legacy.toPath()) || !matches(legacy,policy[1]))
                throw new IOException("Tệp bảo mật Java bị thiếu hoặc hỏng · "+policy[0]);
            Files.move(legacy.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
        }
    }
    private static String field(byte[] b,int start,int size) {
        int end=start;
        while (end<start+size && b[end]!=0) end++;
        return new String(b,start,end-start,StandardCharsets.US_ASCII).trim();
    }
    private static String map(String path) {
        String prefix="./data/data/com.termux/files/usr/";
        if (!path.startsWith(prefix) || path.contains("..")) return null;
        String p=path.substring(prefix.length());
        String jdk="lib/jvm/java-21-openjdk/";
        if (p.startsWith(jdk)) {
            String f=p.substring(jdk.length());
            if (f.startsWith("conf/") || f.startsWith("legal/") || f.equals("release") ||
                    f.startsWith("lib/") && !f.equals("lib/ct.sym") && !f.equals("lib/src.zip")) return f;
        }
        if (p.equals("etc/tls/certs/java/cacerts")) return "lib/security/cacerts";
        if (p.equals("lib/libz.so.1.4")) return "lib/libz.so.1";
        if (p.equals("lib/libjpeg.so.8.3.2")) return "lib/libjpeg.so.8";
        return p.matches("lib/lib(android-shmem|android-spawn|iconv|charset|lcms2|c[+][+]_shared)[.]so") ? p : null;
    }
    private void extract(File f,File root) throws IOException {
        try (FileInputStream src=new FileInputStream(f); DataInputStream ar=new DataInputStream(src)) {
            byte[] header=new byte[60];
            ar.readFully(header,0,8);
            if (!field(header,0,8).equals("!<arch>")) throw new IOException("Invalid package");
            for (;;) {
                ar.readFully(header);
                if (field(header,0,16).startsWith("data.tar.xz")) break;
                long length=Long.parseLong(field(header,48,10));
                src.getChannel().position(src.getChannel().position()+length+(length&1));
            }
            try (DataInputStream tar=new DataInputStream(new XZInputStream(ar, 100*1024))) {
                byte[] block=new byte[512], buf=new byte[65536];
                String longName=null;
                for (;;) {
                    tar.readFully(block);
                    if (block[0]==0) break;
                    long size=Long.parseLong(field(block,124,12),8);
                    // GNU tar stores long paths as the payload of the preceding L record.
                    if (block[156]=='L') {
                        if (size<2 || size>4096 || longName!=null) throw new IOException("Invalid tar path");
                        tar.readFully(buf,0,(int)size);
                        longName=field(buf,0,(int)size);
                        tar.readFully(block,0,(int)((512-size%512)%512));
                        continue;
                    }
                    String name=map(longName!=null ? longName : field(block,0,100));
                    longName=null;
                    OutputStream target=null;
                    if (name!=null && (block[156]==48 || block[156]==0)) {
                        File out=new File(root,name);
                        out.getParentFile().mkdirs();
                        target=new BufferedOutputStream(new FileOutputStream(out));
                    }
                    try (OutputStream stream=target) {
                        for (long remaining=size;remaining>0;) {
                            check();
                            int n=(int)Math.min(buf.length,remaining);
                            tar.readFully(buf,0,n);
                            if (stream!=null) stream.write(buf,0,n);
                            remaining-=n;
                        }
                    }
                    tar.readFully(block,0,(int)((512-size%512)%512));
                }
            }
        }
    }
}
