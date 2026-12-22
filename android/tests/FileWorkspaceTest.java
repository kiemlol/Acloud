package online.j2mc.acloud;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

/** Real filesystem tests for the running-server overlay and interruption recovery. */
public final class FileWorkspaceTest {
    private static void check(boolean value){if(!value)throw new AssertionError();}
    private interface Checked {void run()throws Exception;}
    private static void reject(Checked action)throws Exception {try{action.run();throw new AssertionError("Expected rejection");}catch(IOException expected){}}
    private static void write(File root,String path,String data)throws Exception {File f=ServerFiles.resolve(root,path);f.getParentFile().mkdirs();Files.write(f.toPath(),data.getBytes(StandardCharsets.UTF_8));}
    private static String read(File root,String path)throws Exception{return new String(Files.readAllBytes(ServerFiles.resolve(root,path).toPath()),StandardCharsets.UTF_8);}
    private static boolean has(List<FileWorkspace.Entry> list,String name){return list.stream().anyMatch(e->e.name.equals(name));}
    private static void crashResume(FileWorkspace files)throws Exception {
        reject(()->files.apply(op->{throw new IOException("Simulated process death after mutation, before cursor commit");}));
        FileWorkspace reopened=new FileWorkspace(files.root,files.state);reopened.apply();check(reopened.pending()==0);
    }
    private static byte[] zip(String... entries)throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();try(ZipOutputStream zip=new ZipOutputStream(bytes)){
            for(int i=0;i<entries.length;i+=2){zip.putNextEntry(new ZipEntry(entries[i]));zip.write(entries[i+1].getBytes(StandardCharsets.UTF_8));zip.closeEntry();}
        }return bytes.toByteArray();
    }
    public static void main(String[] args)throws Exception {
        File base=new File(args[0]);base.mkdirs();File root=new File(base,"servers/main"),state=new File(base,"state/main");root.mkdirs();
        write(root,"plugins/Example/config.yml","message: Xin chào\r\nenabled: true\r\n");write(root,"world/level.dat","world");write(root,"world/region/a.mca","region");
        FileWorkspace files=new FileWorkspace(root,state);
        FileWorkspace.Document original=files.open("plugins/Example/config.yml");check(original.text.contains("\r\n")&&!original.pending);
        files.save("plugins/Example/config.yml","message: Đã sửa\r\nenabled: false\r\n",original.revision);
        check(read(root,"plugins/Example/config.yml").equals(original.text));check(files.open("plugins/Example/config.yml").pending);
        reject(()->files.save("plugins/Example/config.yml","lost update",original.revision));
        check(files.list("plugins/Example","config",false).get(0).pending);
        files.rename("plugins/Example","Renamed");check(has(files.list("plugins","",false),"Renamed")&&!has(files.list("plugins","",false),"Example"));
        check(files.open("plugins/Renamed/config.yml").text.contains("Đã sửa"));
        files.mkdir("plugins/Renamed/nested");files.save("plugins/Renamed/nested/commands.mcfunction","say hello\n",null);
        files.rename("plugins/Renamed","Final");check(has(files.list("plugins/Final/nested","",false),"commands.mcfunction"));
        files.delete("world");check(!has(files.list("","",false),"world"));check(new File(root,"world/region/a.mca").isFile());
        FileWorkspace reopened=new FileWorkspace(root,state);check(reopened.pending()==6);reopened.apply();
        check(reopened.pending()==0&&!new File(root,"world").exists());check(read(root,"plugins/Final/config.yml").contains("Đã sửa"));
        check(read(root,"plugins/Final/nested/commands.mcfunction").equals("say hello\n"));
        List<FileWorkspace.Trash> trash=reopened.trash();FileWorkspace.Trash world=trash.stream().filter(t->t.path.equals("world")).findFirst().orElseThrow(AssertionError::new);
        reopened.restore(world.id);reject(()->reopened.restore(world.id,true));check(has(reopened.list("world","",false),"region"));crashResume(reopened);check(read(root,"world/region/a.mca").equals("region"));
        String config="plugins/Final/config.yml";
        FileWorkspace.Document viewed=reopened.open(config);write(root,config,"runtime changed after editor opened");
        reject(()->reopened.save(config,"stale edit",viewed.revision));check(read(root,config).equals("runtime changed after editor opened"));
        reopened.save(config,"resumed\n",reopened.open(config).revision);crashResume(reopened);check(read(root,config).equals("resumed\n"));
        reopened.rename("plugins/Final/nested","moved");crashResume(reopened);check(new File(root,"plugins/Final/moved/commands.mcfunction").isFile());
        reopened.mkdir("empty");crashResume(reopened);check(new File(root,"empty").isDirectory());
        reopened.delete("empty");crashResume(reopened);check(!new File(root,"empty").exists());
        File lock=new File(root,"world/session.lock");Files.write(lock.toPath(),new byte[]{1});
        reopened.save(config,"wait for Paper",reopened.open(config).revision);
        try(java.nio.channels.FileChannel channel=java.nio.channels.FileChannel.open(lock.toPath(),StandardOpenOption.WRITE);java.nio.channels.FileLock held=channel.lock()){
            reject(reopened::apply);check(read(root,config).equals("resumed\n"));
        }
        reopened.apply();check(read(root,config).equals("wait for Paper"));
        for(String bad:new String[]{"../outside.txt","/absolute.txt","plugins/link/config.yml","plugins/.paper-remapped/x.yml","paper.jar","eula.txt","world/session.lock"}){
            if(bad.contains("link")){File outside=new File(base,"outside");outside.mkdirs();write(outside,"config.yml","outside");Files.createSymbolicLink(new File(root,"plugins/link").toPath(),outside.toPath());}
            reject(()->reopened.save(bad,"invalid",null));
        }
        for(String name:new String[]{"..","a/b","a\\b","a:b","","a\nb"})reject(()->FileWorkspace.child("plugins",name));
        reject(()->reopened.mkdir("plugins"));reject(()->reopened.rename("plugins","world"));
        write(root,"binary.yml","a\0b");reject(()->reopened.open("binary.yml"));
        write(root,"non-utf8.yml","ok");Files.write(new File(root,"non-utf8.yml").toPath(),new byte[]{(byte)0xff});reject(()->reopened.open("non-utf8.yml"));
        reject(()->reopened.save(config,"\ud800",reopened.open(config).revision));
        char[] large=new char[FileWorkspace.TEXT_LIMIT+1];Arrays.fill(large,'x');reject(()->reopened.save(config,new String(large),reopened.open(config).revision));
        reject(()->reopened.put("plugins/Invalid.jar",new ByteArrayInputStream(new byte[]{1,2,3}),null));
        ByteArrayOutputStream jar=new ByteArrayOutputStream();try(ZipOutputStream zip=new ZipOutputStream(jar)){zip.putNextEntry(new ZipEntry("plugin.yml"));zip.write("name: Example\nversion: 1\nmain: test.Example\n".getBytes(StandardCharsets.UTF_8));zip.closeEntry();}
        reopened.put("plugins/Example.jar",new ByteArrayInputStream(jar.toByteArray()),null);check(!new File(root,"plugins/Example.jar").exists());reopened.apply();check(new File(root,"plugins/Example.jar").isFile());
        String before=reopened.open(config).text;reopened.save(config,"discard me",reopened.open(config).revision);reopened.discard();check(reopened.open(config).text.equals(before));
        ExecutorService pool=Executors.newFixedThreadPool(2);String revision=reopened.open(config).revision;
        try {
            List<Future<Boolean>> results=new ArrayList<>();for(String text:new String[]{"first","second"})results.add(pool.submit(()->{try{reopened.save(config,text,revision);return true;}catch(IOException stale){return false;}}));
            check(results.get(0).get()!=results.get(1).get());reopened.apply();
        }finally{pool.shutdownNow();}
        File virgin=new File(base,"new-servers/other");FileWorkspace empty=new FileWorkspace(virgin,new File(base,"new-state/other"));empty.mkdir("plugins");empty.save("plugins/new.yml","hello",null);check(has(empty.list("","",false),"plugins"));empty.apply();check(read(virgin,"plugins/new.yml").equals("hello"));
        // Runtime writes made during a pending rename are retained rather than overwritten.
        reopened.rename(config,"renamed.yml");write(root,"plugins/Final/renamed.yml","runtime-created");reopened.apply();
        check(reopened.trash().stream().anyMatch(t->t.path.equals("plugins/Final/renamed.yml")));
        reopened.mkdir("multi");reopened.save("multi/one.yml","one",null);reopened.rename("multi","multimoved");
        reject(()->reopened.apply(op->{if(op==1)throw new IOException("Interrupted second operation");}));
        reopened.apply();check(read(root,"multimoved/one.yml").equals("one"));
        reopened.emptyTrash();check(reopened.trash().isEmpty());
        reopened.save("server.properties","max-players=12\nview-distance=6\n",null);
        check(reopened.apply().contains("server.properties"));check(new FileWorkspace(root,state).apply().contains("server.properties"));
        reopened.settingsSynced();check(!reopened.apply().contains("server.properties"));
        int[] match=EditorText.find("İ X [test] ☀ ĐÚNG","[test]",0);check(match[0]==4&&match[1]==10);
        check(EditorText.find("ĐÚNG đúng","đúng",4)[0]==5);check(EditorText.find("hello","[",0)==null);
        check(EditorText.find("wrap wrap","wrap",9)[0]==0);
        FileWorkspace capped=new FileWorkspace(new File(base,"limits/server"),new File(base,"limits/state"));
        for(int i=0;i<FileWorkspace.MAX_OPERATIONS;i++)capped.mkdir("folder"+i);
        reject(()->capped.mkdir("overflow"));check(capped.pending()==FileWorkspace.MAX_OPERATIONS);capped.discard();check(capped.pending()==0);
        File zipRoot=new File(base,"zip/server");zipRoot.mkdirs();FileWorkspace archives=new FileWorkspace(zipRoot,new File(base,"zip/state"));
        archives.put("config.zip",new ByteArrayInputStream(zip("Example/config.yml","enabled: true","Example/nested/commands.mcfunction","say hello")),null);
        archives.extract("config.zip","unpacked",false);check(archives.open("unpacked/Example/config.yml").text.equals("enabled: true"));
        check(!new File(zipRoot,"unpacked").exists());archives.apply();check(read(zipRoot,"unpacked/Example/nested/commands.mcfunction").equals("say hello"));
        for(String path:new String[]{"../escape.yml","/absolute.yml","C:/drive.yml","a/../../escape.yml","plugins/../escape.yml"}){
            archives.put("bad.zip",new ByteArrayInputStream(zip(path,"bad")),archives.revision("bad.zip"));int count=archives.pending();
            reject(()->archives.extract("bad.zip","safe",false));check(archives.pending()==count&&!new File(zipRoot,"safe").exists());archives.discard();
        }
        archives.put("eula.zip",new ByteArrayInputStream(zip("eula.txt","eula=true")),null);int count=archives.pending();reject(()->archives.extract("eula.zip","",true));check(archives.pending()==count);archives.discard();
        archives.put("replace.zip",new ByteArrayInputStream(zip("Example/config.yml","enabled: false")),null);
        count=archives.pending();reject(()->archives.extract("replace.zip","unpacked",false));check(archives.pending()==count);
        archives.extract("replace.zip","unpacked",true);check(archives.open("unpacked/Example/config.yml").text.equals("enabled: false"));
        check(read(zipRoot,"unpacked/Example/config.yml").equals("enabled: true"));archives.apply();check(read(zipRoot,"unpacked/Example/config.yml").equals("enabled: false"));
        ByteArrayOutputStream bomb=new ByteArrayOutputStream();try(ZipOutputStream zip=new ZipOutputStream(bomb)){
            zip.putNextEntry(new ZipEntry("oversized.bin"));byte[] zeros=new byte[8192];for(long length=0;length<=FileWorkspace.UPLOAD_LIMIT;length+=zeros.length)zip.write(zeros);zip.closeEntry();
        }
        archives.put("bomb.zip",new ByteArrayInputStream(bomb.toByteArray()),null);count=archives.pending();reject(()->archives.extract("bomb.zip","bomb",false));check(archives.pending()==count&&!new File(zipRoot,"bomb").exists());archives.discard();
        reopened.mkdir("source");reopened.mkdir("destination");reopened.mkdir("source/folder");reopened.save("source/folder/config.yml","nested",null);reopened.save("source/a.yml","a",null);reopened.apply();
        reopened.move(Arrays.asList("source/folder","source/a.yml","source/folder/config.yml"),"destination");
        check(has(reopened.list("destination","",false),"folder")&&has(reopened.list("destination","",false),"a.yml"));
        check(reopened.open("destination/folder/config.yml").text.equals("nested"));check(new File(root,"source/a.yml").exists());
        reject(()->reopened.apply(op->{if(op==1)throw new IOException("Interrupted batch move");}));reopened.apply();
        check(read(root,"destination/folder/config.yml").equals("nested")&&!new File(root,"source/a.yml").exists());
        reopened.move(Arrays.asList("destination/a.yml","destination/folder"),"");reopened.apply();check(read(root,"a.yml").equals("a")&&read(root,"folder/config.yml").equals("nested"));
        int unchanged=reopened.pending();reject(()->reopened.move(Collections.singletonList("folder"),"folder"));check(reopened.pending()==unchanged);
        reopened.mkdir("other");reopened.save("other/config.yml","duplicate",null);reopened.apply();
        unchanged=reopened.pending();reject(()->reopened.move(Arrays.asList("folder/config.yml","other/config.yml"),"destination"));check(reopened.pending()==unchanged);
        reopened.delete(Arrays.asList("folder","a.yml","folder/config.yml"));check(!has(reopened.list("","",false),"folder"));check(new File(root,"folder/config.yml").exists());reopened.apply();check(!new File(root,"folder").exists());
        RestartPlan restart=new RestartPlan();check(!restart.next(true));restart.request();check(restart.pending());check(!restart.next(false));
        restart.request();restart.cancel();check(!restart.next(true));restart.request();check(restart.next(true));check(!restart.next(true));
        System.out.println("Live file overlay, whole plugin tree, conflict checks, interrupted apply recovery, trash restore, bounded ZIP extraction, atomic multi-select moves and clean restart gating OK");
    }
}
