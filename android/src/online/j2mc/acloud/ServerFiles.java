package online.j2mc.acloud;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

/** Profile-relative file operations. Never follow symbolic links. */
final class ServerFiles {
    static final int PREVIEW_LIMIT=128*1024;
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
    static void deleteTree(File file) throws IOException {
        if (file.isDirectory() && !Files.isSymbolicLink(file.toPath())) {
            File[] children=file.listFiles();
            if (children==null) throw new IOException("Không đọc được thư mục cần dọn.");
            for (File child:children) deleteTree(child);
        }
        Files.deleteIfExists(file.toPath());
    }
}
