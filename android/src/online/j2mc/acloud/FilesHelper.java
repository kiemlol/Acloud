package online.j2mc.acloud;

import java.io.*;
import java.nio.file.*;
import java.util.Properties;
import java.util.zip.*;

final class FilesHelper {
    static void write(File file,byte[] data) throws IOException {
        File tmp=File.createTempFile("new",".part",file.getParentFile());
        try {
            Files.write(tmp.toPath(),data);
            Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE);
        } finally { tmp.delete(); }
    }

    static void configure(File server, int maxPlayers,int view) throws IOException {
        File file=new File(server,"server.properties");
        Properties p=new Properties();
        if (file.isFile()) try (InputStream in=new FileInputStream(file)) { p.load(in); }
        p.setProperty("server-ip","127.0.0.1");
        p.setProperty("online-mode","true");
        p.setProperty("enable-rcon","false");
        p.setProperty("enable-query","false");
        p.setProperty("max-players",String.valueOf(maxPlayers));
        p.setProperty("view-distance",String.valueOf(view));
        p.setProperty("simulation-distance",String.valueOf(Math.min(4,view)));
        p.setProperty("use-native-transport","false");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        p.store(bytes,"Acloud Android");
        write(file,bytes.toByteArray());
    }

    // Export world and plugin data only. Never follow plugin-created links or
    // include downloaded runtime jars, caches, session state or tunnel keys.
    static void backup(File server, OutputStream destination) throws IOException {
        RestoreTransaction.recover(server);
        try (WorldLocks held=WorldLocks.acquire(server); ZipOutputStream out=new ZipOutputStream(new BufferedOutputStream(destination))) {
            out.setLevel(2);
            if (!server.isDirectory() || Files.isSymbolicLink(server.toPath())) throw new IOException("Thiếu thư mục máy chủ.");
            archive(server,"",out,0);
        }
    }
    private static void archive(File dir,String prefix,ZipOutputStream out,int depth) throws IOException {
        File[] files=dir.listFiles();
        if (files==null || depth>64) throw new IOException("Không đọc được "+prefix);
        if (!prefix.isEmpty()) { out.putNextEntry(new ZipEntry(prefix)); out.closeEntry(); }
        for (File file:files) {
            String name=file.getName();
            if (Files.isSymbolicLink(file.toPath()) || name.contains("\\") || name.equals("session.lock")) continue;
            if (depth==0 && name.matches("cache|libraries|versions|logs|crash-reports|paper[.]jar|eula[.]txt")) continue;
            if (depth==1 && prefix.equals("plugins/") && name.equals(".paper-remapped")) continue;
            if (file.isDirectory()) archive(file,prefix+name+"/",out,depth+1);
            else if (file.isFile()) {
                out.putNextEntry(new ZipEntry(prefix+name));
                Files.copy(file.toPath(),out);
                out.closeEntry();
            }
        }
    }

    static String install(File dir,String name,InputStream in) throws IOException {
        if (name==null || !name.matches("(?i)[a-z0-9_][a-z0-9_.+ ()-]{0,115}[.]jar"))
            throw new IOException("Chọn tệp .jar có tên hợp lệ.");
        dir.mkdirs();
        File target=new File(dir,name);
        if (target.exists() || new File(dir,name+".off").exists()) throw new IOException("Tệp đã tồn tại. Hãy gỡ bản cũ trước.");
        File tmp=File.createTempFile("import",".part",dir.getParentFile());
        try {
            try (FileOutputStream out=new FileOutputStream(tmp)) {
                byte[] bytes=new byte[32768];
                int total=0;
                for (int n; (n=in.read(bytes))!=-1;) {
                    total+=n;
                    if (total>128*1024*1024) throw new IOException("Tệp vượt quá 128 MiB.");
                    out.write(bytes,0,n);
                }
            }
            try (ZipFile zip=new ZipFile(tmp)) {
                ZipEntry entry=zip.getEntry("plugin.yml");
                if (entry==null) entry=zip.getEntry("paper-plugin.yml");
                if (entry==null || entry.isDirectory() || entry.getSize()<1 || entry.getSize()>1024*1024)
                    throw new IOException("Thiếu plugin.yml hoặc paper-plugin.yml hợp lệ.");
            }
            Files.move(tmp.toPath(),target.toPath());
            return name;
        } finally { tmp.delete(); }
    }
}
