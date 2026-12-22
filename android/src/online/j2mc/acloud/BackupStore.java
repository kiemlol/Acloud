package online.j2mc.acloud;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import java.util.zip.*;

/** Complete per-profile snapshots. Only a finished, verified ZIP can evict an older one. */
final class BackupStore {
    static final int KEEP=3;
    private static final String NAME="full-[0-9]{13}-[a-f0-9]{64}[.]zip";

    private static MessageDigest digest() {
        try {return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException impossible) {throw new AssertionError(impossible);}
    }

    private static void verify(File file,String expected) throws IOException {
        MessageDigest hash=digest();
        try(InputStream in=Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS)) {
            byte[] block=new byte[131072];
            for(int n;(n=in.read(block))!=-1;) hash.update(block,0,n);
        }
        if(!Installer.hex(hash.digest()).equals(expected)) throw new IOException("ZIP bị hỏng hoặc chưa ghi xong.");
        try(ZipFile zip=new ZipFile(file)) {
            if(zip.size()==0) throw new IOException("Chưa có dữ liệu máy chủ để sao lưu.");
        }
    }

    private static void archive(File root,String prefix,ZipOutputStream out,int depth,byte[] buffer) throws IOException {
        File[] files=ServerFiles.resolve(root,prefix).listFiles();
        if(files==null || depth>64) throw new IOException("Không đọc được thư mục /"+prefix);
        for(File file:files) {
            if(Files.isSymbolicLink(file.toPath())) continue;
            String path=prefix.isEmpty()?file.getName():prefix+"/"+file.getName();
            ServerFiles.resolve(root,path);
            boolean directory=file.isDirectory();
            if(!directory&&!file.isFile()) throw new IOException("Không thể sao lưu /"+path);
            ZipEntry entry=new ZipEntry(directory?path+"/":path);
            entry.setTime(file.lastModified());
            out.putNextEntry(entry);
            if(!directory) try(InputStream in=Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS)) {
                transfer(in,out,Long.MAX_VALUE,buffer);
            }
            out.closeEntry();
            if(directory) archive(root,path,out,depth+1,buffer);
        }
    }

    private static void transfer(InputStream in,OutputStream out,long remaining,byte[] buffer) throws IOException {
        for(int n;(n=in.read(buffer))!=-1;) {
            if(Thread.currentThread().isInterrupted()) throw new IOException("Đã hủy thao tác.");
            if((remaining-=n)<0) throw new IOException("Thiết bị không đủ dung lượng để khôi phục.");
            out.write(buffer,0,n);
        }
    }

    static synchronized File create(File server,File directory) throws IOException {
        RestoreTransaction.recover(server);
        ServerFiles.resolve(server,"");
        ServerFiles.resolve(directory,"");
        if(!directory.isDirectory()&&!directory.mkdirs()) throw new IOException("Không tạo được thư mục sao lưu.");
        File[] current=list(directory);
        long time=System.currentTimeMillis();
        if(current.length>0) time=Math.max(time,stamp(current[0])+1);
        File pending=File.createTempFile("snapshot-",".part",directory);
        try {
            MessageDigest hash=digest();
            try(WorldLocks locks=WorldLocks.acquire(server);
                FileOutputStream stream=new FileOutputStream(pending);
                ZipOutputStream out=new ZipOutputStream(new BufferedOutputStream(new DigestOutputStream(stream,hash)))) {
                out.setLevel(1);
                archive(server,"",out,0,new byte[131072]);
                out.finish();
                out.flush();
                stream.getFD().sync();
            }
            String checksum=Installer.hex(hash.digest());
            verify(pending,checksum);
            File target=new File(directory,"full-"+time+"-"+checksum+".zip");
            Files.move(pending.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
            list(directory);
            return target;
        } finally {pending.delete();}
    }

    static long stamp(File file) {return Long.parseLong(file.getName().substring(5,18));}

    static synchronized File[] list(File directory) throws IOException {
        ServerFiles.resolve(directory,"");
        if(!directory.exists()) return new File[0];
        File[] files=directory.listFiles(f->f.getName().matches(NAME)&&!Files.isSymbolicLink(f.toPath())&&f.isFile());
        if(files==null) throw new IOException("Không đọc được thư mục sao lưu.");
        Arrays.sort(files,Comparator.comparing(File::getName).reversed());
        // Also finish retention if Android stopped the process immediately after the rename.
        for(int i=KEEP;i<files.length;i++) Files.delete(files[i].toPath());
        File[] partial=directory.listFiles(f->f.getName().matches("snapshot-[0-9]+[.]part"));
        if(partial!=null) for(File f:partial) f.delete();
        return Arrays.copyOf(files,Math.min(files.length,KEEP));
    }

    private static void requireStopped(BooleanSupplier stopped) throws IOException {
        if(!stopped.getAsBoolean()) throw new IOException("Hãy dừng hẳn máy chủ trước khi khôi phục.");
    }

    static synchronized void restore(File server,File file,BooleanSupplier stopped,Consumer<String> log) throws IOException {
        requireStopped(stopped);
        if(!file.getName().matches(NAME)) throw new IOException("Chọn bản sao toàn bộ máy chủ.");
        RestoreTransaction.recover(server);
        ServerFiles.resolve(server,"");
        String expected=file.getName().substring(19,83);
        verify(file,expected);
        File parent=server.getParentFile();
        Files.createDirectories(parent.toPath());
        try(WorldLocks locks=WorldLocks.acquire(server); ZipFile index=new ZipFile(file)) {
            File prepared=Files.createTempDirectory(parent.toPath(),"restore-").toFile();
            try {
                Set<String> paths=new HashSet<>();
                byte[] buffer=new byte[131072];
                Enumeration<? extends ZipEntry> entries=index.entries();
                while(entries.hasMoreElements()) {
                    ZipEntry entry=entries.nextElement();
                    String path=entry.getName();
                    if(entry.isDirectory()) path=path.substring(0,path.length()-1);
                    if(path.isEmpty()||!paths.add(path)||path.split("/").length>65)
                        throw new IOException("Đường dẫn ZIP không hợp lệ.");
                    File target=ServerFiles.resolve(prepared,path);
                    if(entry.isDirectory()) {
                        Files.createDirectory(target.toPath());
                        continue;
                    }
                    CRC32 crc=new CRC32();
                    try(InputStream in=new CheckedInputStream(index.getInputStream(entry),crc);
                        OutputStream out=Files.newOutputStream(target.toPath(),StandardOpenOption.CREATE_NEW)) {
                        transfer(in,out,Math.max(0,parent.getUsableSpace()-32L*1024*1024),buffer);
                    }
                    if(crc.getValue()!=entry.getCrc()||target.length()!=entry.getSize())
                        throw new IOException("Nội dung ZIP bị lỗi.");
                    if(entry.getTime()>0) target.setLastModified(entry.getTime());
                }
                if(paths.isEmpty()||paths.size()!=index.size()) throw new IOException("ZIP không đầy đủ.");
                requireStopped(stopped);
                File previous=RestoreTransaction.commit(server,prepared);
                if(previous!=null) try {ServerFiles.deleteTree(previous);}
                catch(IOException e) {log.accept("Đã khôi phục nhưng chưa dọn được thư mục tạm.");}
            } finally {if(prepared.exists()) ServerFiles.deleteTree(prepared);}
        }
    }
}
