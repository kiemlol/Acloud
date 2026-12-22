package online.j2mc.acloud;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/** Backups live outside server folders and survive APK upgrades. */
final class BackupStore {
    static File create(File server,File directory,boolean worldsOnly,boolean automatic) throws IOException {
        RestoreTransaction.recover(server);
        if (!hasData(server)) throw new IOException("Chưa có dữ liệu máy chủ để sao lưu.");
        ServerFiles.resolve(directory,"");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Không tạo được thư mục sao lưu.");
        File pending=File.createTempFile("backup-",".part",directory);
        String name=(automatic?"before-restore-":worldsOnly?"world-":"server-")+System.currentTimeMillis()+"-"+
            UUID.randomUUID().toString().substring(0,8)+".zip";
        File target=new File(directory,name);
        try {
            try (FileOutputStream out=new FileOutputStream(pending)) {
                if (worldsOnly) ServerFiles.backupWorlds(server,out); else FilesHelper.backup(server,out);
            }
            Files.move(pending.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
            return target;
        } finally { pending.delete(); }
    }
    private static boolean hasData(File server) {
        File[] files=server.listFiles();
        if (files==null) return false;
        for (File file:files) if (!Files.isSymbolicLink(file.toPath()) &&
            !file.getName().matches("cache|libraries|versions|logs|crash-reports|paper[.]jar|eula[.]txt")) return true;
        return false;
    }
    static File[] list(File directory) {
        File[] files=directory.listFiles(f->f.isFile() && !Files.isSymbolicLink(f.toPath()) && f.getName().endsWith(".zip"));
        if (files==null) return new File[0];
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());
        return files;
    }
    static void restore(File server,File backups,InputStream in,boolean worldsOnly,Consumer<String> log) throws IOException {
        RestoreTransaction.recover(server);
        if (hasData(server)) create(server,backups,false,true);
        File previous=ServerFiles.restore(server,in,worldsOnly);
        if (previous!=null) try { ServerFiles.deleteTree(previous); }
        catch(IOException cleanup) { log.accept("Đã khôi phục. Bản dữ liệu trước đó còn giữ trên thiết bị do chưa dọn được thư mục tạm."); }
    }
}
