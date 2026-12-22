package online.j2mc.acloud;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** A selected document tree, with provider operations kept separate from the journal. */
final class LocalImport {
    enum Conflict { KEEP_BOTH, SKIP, REPLACE }
    static final int MAX_ENTRIES=100000;
    static final long LIMIT=8L*1024*1024*1024;
    interface Source {
        InputStream open() throws IOException;
        boolean deleteIfEmpty() throws IOException;
    }
    interface Progress {void update(long bytes) throws IOException;}
    static final class Item {
        final String name;
        final long size;
        final Source source;
        final List<Item> children;
        String destination;
        byte[] hash;
        Item(String name,long size,Source source,List<Item> children) {
            this.name=name; this.size=size; this.source=source; this.children=children;
        }
        boolean directory() {return children!=null;}
    }

    final List<Item> items;
    final Conflict conflict;
    final boolean move;
    final Progress progress;
    final List<Item> copied=new ArrayList<>();
    final byte[] buffer=new byte[131072];
    long bytes,available;
    int skipped;
    LocalImport(List<Item> items,Conflict conflict,boolean move,Progress progress) {
        this.items=items;this.conflict=conflict;this.move=move;this.progress=progress;
    }
    static String alternate(String name,boolean directory,int number) throws IOException {
        int dot=name.lastIndexOf('.');
        int split=directory||dot<=0?name.length():dot;
        String suffix=" ("+number+")"+name.substring(split);
        int end=Math.min(split,180-suffix.length());
        if(end>0&&Character.isHighSurrogate(name.charAt(end-1))) end--;
        if(end<1) throw new IOException("Tên tệp quá dài để giữ cả hai.");
        return name.substring(0,end)+suffix;
    }
    private static MessageDigest digest() {
        try {return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException impossible) {throw new AssertionError(impossible);}
    }
    void copy(Item item,File output,String destination) throws IOException {
        progress.update(bytes);
        if(item.directory()) {
            Files.createDirectory(output.toPath());
        } else {
            MessageDigest hash=move?digest():null;
            long start=bytes;
            try(InputStream in=item.source.open();FileOutputStream out=new FileOutputStream(output)) {
                for(int n;(n=in.read(buffer))!=-1;) {
                    bytes+=n;
                    if(bytes>available) throw new IOException("Không đủ dung lượng hoặc quá 8 GiB dữ liệu nhập đang chờ.");
                    if(hash!=null) hash.update(buffer,0,n);
                    out.write(buffer,0,n);
                    progress.update(bytes);
                }
                if(item.size>=0&&bytes-start!=item.size) throw new IOException("Tệp đã thay đổi hoặc đọc thiếu: "+item.name);
                out.getFD().sync();
            }
            FileWorkspace.validatePayload(destination,output);
            if(hash!=null) item.hash=hash.digest();
        }
        item.destination=destination;
        copied.add(item);
    }
    private boolean matches(InputStream input,byte[] expected) throws IOException {
        try(InputStream in=input) {
            MessageDigest hash=digest();
            for(int n;(n=in.read(buffer))!=-1;) hash.update(buffer,0,n);
            return MessageDigest.isEqual(expected,hash.digest());
        }
    }
    // Caller holds the workspace lock and has confirmed a complete, stopped apply.
    int removeOriginals(File root) {
        int kept=0;
        for(int i=copied.size()-1;i>=0;i--) {
            Item item=copied.get(i);
            try {
                File target=ServerFiles.resolve(root,item.destination);
                boolean same=item.directory()?target.isDirectory():
                    target.isFile()&&item.hash!=null&&matches(Files.newInputStream(target.toPath(),LinkOption.NOFOLLOW_LINKS),item.hash)
                        &&matches(item.source.open(),item.hash);
                if(!move||!same||!item.source.deleteIfEmpty()) kept++;
            } catch(IOException|RuntimeException unavailable) {kept++;}
        }
        return kept;
    }
}
