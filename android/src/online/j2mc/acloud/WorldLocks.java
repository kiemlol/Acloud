package online.j2mc.acloud;

import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;

/** A second check against a Paper process still holding a world after UI restart. */
final class WorldLocks implements Closeable {
    private final List<FileChannel> channels=new ArrayList<>();
    static WorldLocks acquire(File root) throws IOException {
        WorldLocks held=new WorldLocks();
        try {
            ArrayList<File> directories=new ArrayList<>();directories.add(root);
            File[] children=root.listFiles();
            if (children!=null) for(File child:children) if(child.isDirectory() && !Files.isSymbolicLink(child.toPath())) directories.add(child);
            for(File directory:directories) {
                File file=new File(directory,"session.lock");
                if (!file.exists()) continue;
                if (Files.isSymbolicLink(file.toPath())) throw new IOException("Tệp khóa thế giới không hợp lệ.");
                FileChannel channel=FileChannel.open(file.toPath(),StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS);
                held.channels.add(channel);
                try {
                    if (channel.tryLock(0,Long.MAX_VALUE,true)==null) throw new IOException("Thế giới vẫn đang được sử dụng. Hãy đợi Paper dừng hẳn rồi thử lại.");
                } catch(OverlappingFileLockException e) {throw new IOException("Thế giới đang có thao tác khác. Hãy thử lại sau.",e);}
            }
            return held;
        } catch(IOException|RuntimeException failure) {
            try {held.close();} catch(IOException cleanup) {failure.addSuppressed(cleanup);}
            throw failure;
        }
    }
    public void close() throws IOException {
        IOException failure=null;
        for(FileChannel channel:channels) try {channel.close();} catch(IOException e) {failure=e;}
        if(failure!=null)throw failure;
    }
}
