package online.j2mc.acloud;

import java.io.*;
import java.nio.file.*;
import java.util.Properties;
import java.util.zip.*;

public class PluginTest {
    private static byte[] jar(String descriptor) throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try (ZipOutputStream out=new ZipOutputStream(bytes)) {
            out.putNextEntry(new ZipEntry(descriptor));
            out.write("name: Example\nversion: 1.0\nmain: example.Main\n".getBytes("UTF-8"));
            out.closeEntry();
        }
        return bytes.toByteArray();
    }
    private static void reject(File dir,String name,byte[] data) throws Exception {
        try { FilesHelper.install(dir,name,new ByteArrayInputStream(data)); }
        catch(IOException expected) { return; }
        throw new AssertionError("Unexpected install: "+name);
    }
    public static void main(String[] args) throws Exception {
        File server=new File(args[0]);
        File dir=new File(server,"plugins");
        byte[] data=jar("plugin.yml");
        FilesHelper.install(dir,"Test-1.0.jar",new ByteArrayInputStream(data));
        FilesHelper.install(dir,"PaperPlugin.jar",new ByteArrayInputStream(jar("paper-plugin.yml")));
        reject(dir,"Test-1.0.jar",data);
        reject(dir,"../other.jar",data);
        reject(dir,"broken.jar",new byte[]{1,2});
        reject(dir,"mod.jar",jar("fabric.mod.json"));
        if (dir.list().length!=2) throw new AssertionError();
        FilesHelper.write(new File(server,"server.properties"),"level-name=test\nonline-mode=false".getBytes("UTF-8"));
        FilesHelper.configure(server,6,3);
        Properties props=new Properties();
        try (FileInputStream in=new FileInputStream(new File(server,"server.properties"))) { props.load(in); }
        if (!"test".equals(props.getProperty("level-name")) || !"true".equals(props.getProperty("online-mode"))
                || !"127.0.0.1".equals(props.getProperty("server-ip"))) throw new AssertionError();
        FilesHelper.write(new File(server,"paper.jar"),data);
        Files.createSymbolicLink(new File(dir,"link").toPath(),server.toPath());
        File backup=new File(dir.getParentFile().getParentFile(),"test.zip");
        FilesHelper.backup(server,new FileOutputStream(backup));
        try (ZipFile zip=new ZipFile(backup)) {
            if (zip.getEntry("paper.jar")!=null || zip.getEntry("plugins/Test-1.0.jar")==null ||
                    zip.getEntry("server.properties")==null || zip.getEntry("plugins/")==null ||
                    zip.getEntry("plugins/link/")!=null || zip.stream().filter(entry->!entry.isDirectory()).count()!=3) throw new AssertionError();
        }
        System.out.println("Backup excludes symlinks and server binaries");
        System.out.println("Plugin installation, conflicts, invalid archives and configuration OK");
    }
}
