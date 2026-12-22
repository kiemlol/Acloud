package online.j2mc.acloud;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class ManagementTest {
    private static void check(boolean condition) { if (!condition) throw new AssertionError(); }
    private static void write(File root,String path,String text) throws Exception {
        File file=ServerFiles.resolve(root,path); file.getParentFile().mkdirs();Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));
    }
    private static String read(File root,String path) throws Exception { return new String(Files.readAllBytes(ServerFiles.resolve(root,path).toPath()),StandardCharsets.UTF_8); }
    private static byte[] zip(String... entries) throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try (ZipOutputStream out=new ZipOutputStream(bytes)) {
            for (int i=0;i<entries.length;i+=2) {
                out.putNextEntry(new ZipEntry(entries[i]));out.write(entries[i+1].getBytes(StandardCharsets.UTF_8));out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
    private static void reject(File root,byte[] zip,boolean worlds,long limit) throws Exception {
        String original=read(root,"marker.txt");
        try {ServerFiles.restore(root,new ByteArrayInputStream(zip),worlds,limit);throw new AssertionError("Accepted invalid ZIP");}
        catch(IOException expected) {}
        check(read(root,"marker.txt").equals(original));
    }
    public static void main(String[] args) throws Exception {
        File base=new File(args[0]);base.mkdirs();File server=new File(base,"server");server.mkdirs();
        write(server,"marker.txt","keep");write(server,"server.properties","level-name=world\nmax-players=5\n");
        write(server,"world/level.dat","level");write(server,"world/region/r.0.0.mca","original-world");
        write(server,"plugins/Test/config.yml","enabled: true");new File(server,"plugins/empty").mkdirs();
        File sibling=new File(base,"other");sibling.mkdirs();write(sibling,"secret.txt","other-profile");
        for (String path:new String[]{"../other/secret.txt","/etc/passwd","world/../../other","world\\level.dat","a/./b","C:/x","x//y"}) {
            try {ServerFiles.resolve(server,path);throw new AssertionError(path);}catch(IOException expected) {}
        }
        Files.createSymbolicLink(new File(server,"link").toPath(),sibling.toPath());
        try {ServerFiles.preview(server,"link/secret.txt");throw new AssertionError();}catch(IOException expected) {}
        check(ServerFiles.list(server,"","WOR",false).get(0).name.equals("world"));
        check(ServerFiles.preview(server,"plugins/Test/config.yml").contains("enabled"));
        check(ServerFiles.preview(server,"world/level.dat")==null);
        write(server,"binary.txt","a\0b");check(ServerFiles.preview(server,"binary.txt")==null);
        for (String name:new String[]{"../escape.txt","/absolute.txt","world/../escape","world\\bad"}) reject(server,zip(name,"bad"),false,1024);
        reject(server,zip("paper.jar","binary"),false,1024);
        reject(server,zip("world/level.dat","0123456789"),false,5);
        reject(server,zip("world/level.dat","ok","plugins/Test.jar","code"),true,1024);
        reject(server,new byte[]{1,2,3},false,1024);
        reject(server,zip("plugins/level.dat","fake-world"),true,1024);
        reject(server,zip("world/level.dat","world","server.properties","level-name=../other"),false,1024);
        reject(server,zip("plugins/level.dat","world","server.properties","level-name=plugins"),false,1024);
        check(read(sibling,"secret.txt").equals("other-profile"));
        File lock=new File(server,"world/session.lock");Files.write(lock.toPath(),new byte[]{1});
        try (java.nio.channels.FileChannel channel=java.nio.channels.FileChannel.open(lock.toPath(),StandardOpenOption.WRITE);
             java.nio.channels.FileLock held=channel.lock()) {
            try {FilesHelper.backup(server,new ByteArrayOutputStream());throw new AssertionError("Backed up a locked world");}
            catch(IOException expected) {}
            reject(server,zip("world/level.dat","busy"),false,1024);
        }
        File backupDir=new File(base,"backups");
        File full=BackupStore.create(server,backupDir,false,false);
        try (ZipFile archive=new ZipFile(full)) { check(archive.getEntry("plugins/empty/")!=null && archive.getEntry("link/secret.txt")==null); }
        write(server,"world/region/r.0.0.mca","changed");write(server,"plugins/Test/config.yml","changed");
        try (InputStream in=new FileInputStream(full)) {BackupStore.restore(server,backupDir,in,false,s->{});}
        check(read(server,"world/region/r.0.0.mca").equals("original-world"));
        check(read(server,"plugins/Test/config.yml").equals("enabled: true"));
        check(BackupStore.list(backupDir).length==2);
        ByteArrayOutputStream world=new ByteArrayOutputStream();ServerFiles.backupWorlds(server,world);
        try (ZipInputStream archive=new ZipInputStream(new ByteArrayInputStream(world.toByteArray()))) {
            for (ZipEntry entry;(entry=archive.getNextEntry())!=null;) check(entry.getName().startsWith("world/"));
        }
        write(server,"plugins/Test/config.yml","preserved-plugin");
        try (InputStream in=new ByteArrayInputStream(zip("imported/level.dat","new-world","imported/region/a.mca","new-region"))) {
            BackupStore.restore(server,backupDir,in,true,s->{});
        }
        check(!new File(server,"world").exists());check(read(server,"imported/region/a.mca").equals("new-region"));
        check(read(server,"plugins/Test/config.yml").equals("preserved-plugin"));
        Properties config=new Properties();try(InputStream in=new FileInputStream(new File(server,"server.properties"))) {config.load(in);}
        check(config.getProperty("level-name").equals("imported") && config.getProperty("max-players").equals("5"));
        try (InputStream in=new ByteArrayInputStream(zip("level.dat","bare","region/b.mca","bare-region"))) {BackupStore.restore(server,backupDir,in,true,s->{});}
        check(read(server,"imported/region/b.mca").equals("bare-region"));
        // Simulate process death after each rename boundary.
        File prepared=Files.createTempDirectory(base.toPath(),"restore-").toFile();write(prepared,"marker.txt","uncommitted");
        File previous=new File(base,"previous-"+UUID.randomUUID());
        RestoreTransaction.record(server,prepared,previous);
        RestoreTransaction.recover(server);check(read(server,"marker.txt").equals("keep"));check(!prepared.exists());
        prepared=Files.createTempDirectory(base.toPath(),"restore-").toFile();write(prepared,"marker.txt","uncommitted");
        previous=new File(base,"previous-"+UUID.randomUUID());
        RestoreTransaction.record(server,prepared,previous);
        Files.move(server.toPath(),previous.toPath(),StandardCopyOption.ATOMIC_MOVE);
        RestoreTransaction.recover(server);check(read(server,"marker.txt").equals("keep"));check(!prepared.exists());
        prepared=Files.createTempDirectory(base.toPath(),"restore-").toFile();write(prepared,"marker.txt","committed");
        previous=new File(base,"previous-"+UUID.randomUUID());
        RestoreTransaction.record(server,prepared,previous);
        Files.move(server.toPath(),previous.toPath(),StandardCopyOption.ATOMIC_MOVE);
        Files.move(prepared.toPath(),server.toPath(),StandardCopyOption.ATOMIC_MOVE);
        RestoreTransaction.recover(server);check(read(server,"marker.txt").equals("committed"));check(!previous.exists());
        java.util.concurrent.ExecutorService tasks=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            for (int round=0;round<12;round++) {
                File next=Files.createTempDirectory(base.toPath(),"restore-").toFile();write(next,"marker.txt","round-"+round);
                java.util.concurrent.Future<File> committing=tasks.submit(()->RestoreTransaction.commit(server,next));
                java.util.concurrent.Future<?> recovering=tasks.submit(()->{RestoreTransaction.recover(server);return null;});
                File oldCopy=committing.get();recovering.get();
                check(read(server,"marker.txt").equals("round-"+round));
                if (oldCopy!=null) ServerFiles.deleteTree(oldCopy);
            }
        } finally {tasks.shutdownNow();}
        Readings data=Readings.parse("@acloud-metrics 128 2 19.9 12.5 54 42 256");
        check(data!=null && data.mspt==12.5 && data.chunks==54 && data.entities==42 && data.reserved==256);
        for (String bad:new String[]{"@acloud-metrics 128 2 20 NaN 1 2 256","@acloud-metrics 128 2 20 1 -1 2 256","@acloud-metrics 128 2 20 1 1 2 127"}) check(Readings.parse(bad)==null);
        ByteArrayOutputStream names=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(names);
        out.writeInt(2);out.writeUTF("Alice");out.writeUTF(".Bedrock_user");out.flush();
        PlayerSnapshot players=PlayerSnapshot.parse("@acloud-players "+Base64.getEncoder().encodeToString(names.toByteArray()));
        check(players!=null && players.names.contains("Alice") && players.names.contains(".Bedrock_user"));
        check(PlayerSnapshot.parse("@acloud-players invalid!")==null);
        MetricHistory history=new MetricHistory();for(int i=1;i<=80;i++)history.add(i,data);
        check(history.snapshot().size()==60 && history.snapshot().get(0).time==21);
        history.add(80,data);check(history.snapshot().size()==60);history.clear();check(history.snapshot().isEmpty());
        check(PlayerCommands.command("allow",".Bedrock_user").equals("minecraft:whitelist add .Bedrock_user"));
        for(String name:new String[]{"Alice\nop Bob","Alice Bob","Alice;stop",""}) {
            try {PlayerCommands.command("op",name);throw new AssertionError();}catch(IllegalArgumentException expected) {}
        }
        System.out.println("Profile file boundaries, ZIP restore rollback, world-only restore, backup round trips and management telemetry OK");
    }
}
