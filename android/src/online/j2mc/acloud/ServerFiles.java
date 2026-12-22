package online.j2mc.acloud;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Profile-relative reads and staged restores. Never follow symbolic links. */
final class ServerFiles {
    static final int PREVIEW_LIMIT=128*1024, MAX_ENTRIES=100000;
    static final long MAX_RESTORE_BYTES=8L*1024*1024*1024;
    static final class Entry {
        final String name, path;
        final boolean directory;
        final long size, modified;
        Entry(File file,String path) {
            name=file.getName(); this.path=path; directory=file.isDirectory();
            size=directory?0:file.length(); modified=file.lastModified();
        }
    }
    static File resolve(File root,String path) throws IOException {
        if (Files.isSymbolicLink(root.toPath())) throw new IOException("Thư mục máy chủ không hợp lệ.");
        if (path==null || path.length()>1024 || path.startsWith("/") || path.contains("\\") || path.indexOf(':')>=0)
            throw new IOException("Đường dẫn không hợp lệ.");
        File current=root;
        if (!path.isEmpty()) for (String part:path.split("/",-1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.chars().anyMatch(Character::isISOControl))
                throw new IOException("Đường dẫn không hợp lệ.");
            current=new File(current,part);
            if (Files.isSymbolicLink(current.toPath())) throw new IOException("Không mở liên kết tượng trưng.");
        }
        String base=root.getCanonicalPath(), target=current.getCanonicalPath();
        if (!target.equals(base) && !target.startsWith(base+File.separator)) throw new IOException("Tệp nằm ngoài máy chủ.");
        return current;
    }
    static List<Entry> list(File root,String path,String query,boolean descending) throws IOException {
        RestoreTransaction.recover(root);
        File directory=resolve(root,path);
        if (!directory.exists() && path.isEmpty()) return Collections.emptyList();
        File[] files=directory.listFiles();
        if (files==null) throw new IOException("Không đọc được thư mục.");
        ArrayList<Entry> entries=new ArrayList<>();
        String needle=query.toLowerCase(Locale.ROOT);
        for (File f:files) {
            if (Files.isSymbolicLink(f.toPath()) || !f.getName().toLowerCase(Locale.ROOT).contains(needle)) continue;
            String relative=path.isEmpty()?f.getName():path+"/"+f.getName();
            resolve(root,relative);
            entries.add(new Entry(f,relative));
        }
        Comparator<Entry> byName=Comparator.comparing(e->e.name.toLowerCase(Locale.ROOT));
        if (descending) byName=byName.reversed();
        entries.sort(Comparator.<Entry,Boolean>comparing(e->!e.directory).thenComparing(byName));
        return entries;
    }
    static String preview(File root,String path) throws IOException {
        RestoreTransaction.recover(root);
        File file=resolve(root,path);
        if (!file.isFile()) throw new IOException("Tệp không tồn tại.");
        String lower=file.getName().toLowerCase(Locale.ROOT);
        if (!(lower.matches(".*[.](txt|yml|yaml|json|properties|log|conf|cfg|md|xml|toml|ini|list|mcmeta)") || !lower.contains(".")))
            return null;
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try (InputStream in=Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS)) {
            byte[] buf=new byte[8192]; int n;
            while (out.size()<PREVIEW_LIMIT && (n=in.read(buf,0,Math.min(buf.length,PREVIEW_LIMIT-out.size())))!=-1) out.write(buf,0,n);
        }
        byte[] bytes=out.toByteArray();
        for (byte b:bytes) if (b==0) return null;
        int trims=file.length()>bytes.length?3:0;
        for (int trim=0;trim<=Math.min(trims,bytes.length);trim++) try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes,0,bytes.length-trim)).toString();
        } catch(CharacterCodingException invalid) { /* last code point can be truncated */ }
        return null;
    }
    static void copy(File root,String path,OutputStream out) throws IOException {
        RestoreTransaction.recover(root);
        File file=resolve(root,path);
        if (!file.isFile()) throw new IOException("Tệp không tồn tại.");
        try (WorldLocks held=WorldLocks.acquire(root); InputStream in=Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS)) { transfer(in,out,Long.MAX_VALUE); }
    }
    private static long transfer(InputStream in,OutputStream out,long limit) throws IOException {
        byte[] bytes=new byte[65536]; long total=0;
        for (int n;(n=in.read(bytes))!=-1;) {
            total+=n;
            if (Thread.currentThread().isInterrupted()) throw new IOException("Đã hủy thao tác.");
            if (total>limit) throw new IOException("Dữ liệu vượt giới hạn hoặc thiết bị không còn đủ dung lượng trống.");
            out.write(bytes,0,n);
        }
        return total;
    }
    static List<File> worlds(File root) throws IOException {
        ArrayList<File> result=new ArrayList<>();
        File[] children=root.listFiles();
        if (children!=null) for (File f:children) if (f.isDirectory() && !reservedWorld(f.getName()) && !Files.isSymbolicLink(f.toPath()) &&
                new File(f,"level.dat").isFile() && !Files.isSymbolicLink(new File(f,"level.dat").toPath())) result.add(f);
        return result;
    }
    static void backupWorlds(File root,OutputStream destination) throws IOException {
        RestoreTransaction.recover(root);
        List<File> worlds=worlds(root);
        if (worlds.isEmpty()) throw new IOException("Chưa có thế giới Java để xuất.");
        try (WorldLocks held=WorldLocks.acquire(root); ZipOutputStream out=new ZipOutputStream(new BufferedOutputStream(destination))) {
            out.setLevel(2);
            for (File world:worlds) archive(world,world.getName()+"/",out,0);
        }
    }
    private static void archive(File directory,String prefix,ZipOutputStream out,int depth) throws IOException {
        if (depth>64) throw new IOException("Cấu trúc thư mục quá sâu.");
        File[] files=directory.listFiles();
        if (files==null) throw new IOException("Không đọc được dữ liệu thế giới.");
        out.putNextEntry(new ZipEntry(prefix)); out.closeEntry();
        for (File f:files) {
            if (Files.isSymbolicLink(f.toPath()) || f.getName().equals("session.lock")) continue;
            resolve(directory,f.getName());
            if (f.isDirectory()) archive(f,prefix+f.getName()+"/",out,depth+1);
            else if (f.isFile()) {
                out.putNextEntry(new ZipEntry(prefix+f.getName()));
                Files.copy(f.toPath(),out); out.closeEntry();
            }
        }
    }
    private static boolean forbidden(String path) {
        String top=path.split("/",2)[0];
        return top.matches("cache|libraries|versions|logs|crash-reports|paper[.]jar|eula[.]txt") ||
            path.startsWith("plugins/.paper-remapped/") || path.equals("plugins/.paper-remapped");
    }
    // The old directory is returned for cleanup only after the complete swap succeeds.
    // Callers create a recovery ZIP first and must keep the server stopped throughout.
    static File restore(File root,InputStream input,boolean worldsOnly) throws IOException {
        return restore(root,input,worldsOnly,MAX_RESTORE_BYTES);
    }
    static File restore(File root,InputStream input,boolean worldsOnly,long limit) throws IOException {
        RestoreTransaction.recover(root);
        try (WorldLocks held=WorldLocks.acquire(root)) {return restoreUnlocked(root,input,worldsOnly,limit);}
    }
    private static File restoreUnlocked(File root,InputStream input,boolean worldsOnly,long limit) throws IOException {
        resolve(root,"");
        File parent=root.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Không tạo được thư mục máy chủ.");
        File extracted=Files.createTempDirectory(parent.toPath(),"restore-").toFile();
        File prepared=extracted;
        try {
            Set<String> paths=new HashSet<>();
            long total=0; int count=0;
            try (ZipInputStream zip=new ZipInputStream(new BufferedInputStream(input))) {
                for (ZipEntry entry;(entry=zip.getNextEntry())!=null;) {
                    if (++count>MAX_ENTRIES) throw new IOException("ZIP chứa quá nhiều tệp.");
                    String path=entry.getName();
                    if (entry.isDirectory() && path.endsWith("/")) path=path.substring(0,path.length()-1);
                    if (path.isEmpty() || !paths.add(path) || forbidden(path)) throw new IOException("ZIP có đường dẫn trùng hoặc không được phép.");
                    if (path.split("/",-1).length>64) throw new IOException("ZIP có thư mục quá sâu.");
                    File target=resolve(extracted,path);
                    if (entry.isDirectory()) {
                        if (!target.isDirectory() && !target.mkdirs()) throw new IOException("Không tạo được thư mục trong ZIP.");
                    } else {
                        if (!target.getParentFile().isDirectory() && !target.getParentFile().mkdirs()) throw new IOException("Không tạo được thư mục trong ZIP.");
                        try (OutputStream out=Files.newOutputStream(target.toPath(),StandardOpenOption.CREATE_NEW)) {
                            long available=Math.min(limit-total,Math.max(0,parent.getUsableSpace()-32L*1024*1024));
                            total+=transfer(zip,out,available);
                        }
                    }
                    zip.closeEntry();
                }
            }
            if (count==0) throw new IOException("ZIP trống hoặc không hợp lệ.");
            if (new File(extracted,"level.dat").isFile()) {
                File wrapper=Files.createTempDirectory(parent.toPath(),"world-import-").toFile();
                String worldName=worldsOnly?primary(root):"world";
                try { Files.move(extracted.toPath(),new File(wrapper,worldName).toPath(),StandardCopyOption.ATOMIC_MOVE); }
                catch(IOException e) { deleteTree(wrapper); throw e; }
                extracted=wrapper; prepared=wrapper;
            }
            primary(extracted);
            List<File> newWorlds=worlds(extracted);
            if (newWorlds.isEmpty() && (worldsOnly || !new File(extracted,"server.properties").isFile() && !new File(extracted,"plugins").isDirectory()))
                throw new IOException("Cần ZIP máy chủ Paper/Java hoặc thế giới có level.dat.");
            if (worldsOnly) {
                Set<String> allowed=new HashSet<>();
                for (File f:newWorlds) allowed.add(f.getName());
                for (File f:Objects.requireNonNull(extracted.listFiles())) if (!allowed.contains(f.getName()))
                    throw new IOException("ZIP thế giới chứa tệp ngoài các thư mục thế giới.");
                prepared=Files.createTempDirectory(parent.toPath(),"merge-world-").toFile();
                Set<String> replaced=new HashSet<>(allowed);
                for (File f:worlds(root)) replaced.add(f.getName());
                File[] existing=root.listFiles();
                if (existing!=null) for (File f:existing) if (!replaced.contains(f.getName())) copyTree(f,new File(prepared,f.getName()),0);
                for (File f:newWorlds) copyTree(f,new File(prepared,f.getName()),0);
                String selected=primary(root);
                if (!allowed.contains(selected)) selected=allowed.contains("world")?"world":
                    newWorlds.stream().map(File::getName).filter(n->!n.endsWith("_nether") && !n.endsWith("_the_end"))
                        .sorted().findFirst().orElse(newWorlds.get(0).getName());
                Properties properties=new Properties();
                File config=new File(prepared,"server.properties");
                if (config.isFile()) try (InputStream in=new FileInputStream(config)) { properties.load(in); }
                properties.setProperty("level-name",selected);
                ByteArrayOutputStream bytes=new ByteArrayOutputStream(); properties.store(bytes,"Acloud restored world");
                FilesHelper.write(config,bytes.toByteArray());
                deleteTree(extracted);
                extracted=prepared;
            }
            return RestoreTransaction.commit(root,prepared);
        } finally {
            if (!prepared.equals(extracted) && prepared.exists()) deleteTree(prepared);
            if (extracted.exists()) deleteTree(extracted);
        }
    }
    private static boolean reservedWorld(String name) {
        return name.matches("plugins|cache|libraries|versions|logs|crash-reports|config") || name.startsWith(".acloud-");
    }
    private static String primary(File root) throws IOException {
        Properties properties=new Properties();
        File config=new File(root,"server.properties");
        if (config.isFile() && !Files.isSymbolicLink(config.toPath()))
            try (InputStream in=new FileInputStream(config)) { properties.load(in); }
        String name=properties.getProperty("level-name","world");
        if (name.isEmpty() || name.contains("/") || reservedWorld(name)) throw new IOException("Tên thế giới trong cấu hình không hợp lệ.");
        resolve(root,name);
        return name;
    }
    private static void copyTree(File from,File to,int depth) throws IOException {
        if (depth>64) throw new IOException("Thư mục quá sâu.");
        if (Files.isSymbolicLink(from.toPath())) return;
        if (from.isDirectory()) {
            if (!to.mkdirs()) throw new IOException("Không tạo được thư mục khôi phục.");
            File[] children=from.listFiles();
            if (children==null) throw new IOException("Không đọc được dữ liệu hiện tại.");
            for (File child:children) copyTree(child,new File(to,child.getName()),depth+1);
        } else if (from.isFile()) Files.copy(from.toPath(),to.toPath());
    }
    static void deleteTree(File file) throws IOException {
        if (file.isDirectory() && !Files.isSymbolicLink(file.toPath())) {
            File[] children=file.listFiles();
            if (children==null) throw new IOException("Không đọc được thư mục cần dọn.");
            for (File child:children) deleteTree(child);
        }
        Files.deleteIfExists(file.toPath());
    }
}
