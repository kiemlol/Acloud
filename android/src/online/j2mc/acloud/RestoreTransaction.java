package online.j2mc.acloud;

import java.io.*;
import java.nio.file.*;
import java.util.UUID;

/** Recover the two directory renames if Android kills the app during a restore. */
final class RestoreTransaction {
    private static File journal(File root) throws IOException {
        if (!root.getName().matches("[A-Za-z0-9_-]{1,80}")) throw new IOException("Tên thư mục máy chủ không hợp lệ.");
        return new File(root.getParentFile(),".acloud-restore-"+root.getName()+".pending");
    }
    static synchronized void record(File root,File prepared,File previous) throws IOException {
        File file=journal(root);
        File temporary=File.createTempFile("journal-",".part",root.getParentFile());
        try {
            try (FileOutputStream stream=new FileOutputStream(temporary);DataOutputStream out=new DataOutputStream(stream)) {
                out.writeInt(1);out.writeUTF(root.getName());out.writeUTF(prepared.getName());out.writeUTF(previous.getName());
                out.flush();stream.getFD().sync();
            }
            Files.move(temporary.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE);
        } finally {temporary.delete();}
    }
    static synchronized File commit(File root,File prepared) throws IOException {
        File previous=new File(root.getParentFile(),"previous-"+UUID.randomUUID());
        boolean existed=root.exists();
        record(root,prepared,previous);
        try {
            if (existed) Files.move(root.toPath(),previous.toPath(),StandardCopyOption.ATOMIC_MOVE);
            try {Files.move(prepared.toPath(),root.toPath(),StandardCopyOption.ATOMIC_MOVE);}
            catch(IOException failure) {
                if (existed) try {Files.move(previous.toPath(),root.toPath(),StandardCopyOption.ATOMIC_MOVE);}
                catch(IOException rollback) {failure.addSuppressed(rollback);}
                throw failure;
            }
            return existed?previous:null;
        } finally {
            if (root.exists()) journal(root).delete();
        }
    }
    static synchronized void recover(File root) throws IOException {
        File file=journal(root);
        if (!file.exists()) return;
        if (Files.isSymbolicLink(file.toPath()) || file.length()>1024) throw new IOException("Nhật ký khôi phục không hợp lệ.");
        String preparedName,previousName;
        try (DataInputStream in=new DataInputStream(new FileInputStream(file))) {
            if (in.readInt()!=1 || !in.readUTF().equals(root.getName())) throw new IOException("Nhật ký khôi phục không hợp lệ.");
            preparedName=in.readUTF();previousName=in.readUTF();
            if (in.available()!=0 || !preparedName.matches("(?:restore|world-import|merge-world)-[A-Za-z0-9_-]+") ||
                    !previousName.matches("previous-[a-f0-9-]{36}")) throw new IOException("Đường dẫn khôi phục không hợp lệ.");
        }
        File prepared=new File(root.getParentFile(),preparedName),previous=new File(root.getParentFile(),previousName);
        if (Files.isSymbolicLink(root.toPath()) || Files.isSymbolicLink(prepared.toPath()) || Files.isSymbolicLink(previous.toPath()))
            throw new IOException("Thư mục khôi phục không hợp lệ.");
        if (root.exists() && prepared.exists() && previous.exists()) {
            // Preserve all copies if another process recreated the root in between.
            file.delete(); return;
        }
        if (!root.exists()) {
            File source=previous.isDirectory()?previous:prepared;
            if (!source.isDirectory()) {file.delete();throw new IOException("Thiếu dữ liệu khôi phục. Hãy chọn lại ZIP trong Sao lưu.");}
            Files.move(source.toPath(),root.toPath(),StandardCopyOption.ATOMIC_MOVE);
        }
        // A complete root now exists. Incomplete staging and old copies are redundant.
        for (File leftover:new File[]{prepared,previous}) if (leftover.exists()) try {ServerFiles.deleteTree(leftover);}
        catch(IOException ignored) { /* Preserve leftovers if cleanup fails. */ }
        file.delete();
    }
}
