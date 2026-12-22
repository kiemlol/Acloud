package online.j2mc.acloud;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import static online.j2mc.acloud.LocalImport.Conflict.*;

public class LocalImportTest {
    private static void check(boolean ok) {if(!ok) throw new AssertionError();}
    private interface Work {void run() throws IOException;}
    private static void reject(Work task) throws IOException {
        try {task.run();throw new AssertionError("Expected error");}catch(IOException expected) {}
    }
    private static class Source implements LocalImport.Source {
        byte[] data;
        boolean removed;
        Source(byte[] data) {this.data=data;}
        public InputStream open(){return new ByteArrayInputStream(data);}
        public boolean deleteIfEmpty(){removed=true;return true;}
    }
    private static LocalImport.Item file(String name,String text) {
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);
        return new LocalImport.Item(name,bytes.length,new Source(bytes),null);
    }
    private static LocalImport.Item dir(String name,LocalImport.Item... children) {
        return new LocalImport.Item(name,0,new Source(null),Arrays.asList(children));
    }
    private static LocalImport batch(LocalImport.Conflict conflict,LocalImport.Item... items) {
        return new LocalImport(Arrays.asList(items),conflict,false,n->{});
    }
    private static LocalImport move(LocalImport.Item... items) {
        return new LocalImport(Arrays.asList(items),REPLACE,true,n->{});
    }
    private static LocalImport.Item zip(String name,String path) throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ZipOutputStream out=new ZipOutputStream(bytes)) {
            out.putNextEntry(new ZipEntry(path));
            out.write("data".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return new LocalImport.Item(name,bytes.size(),new Source(bytes.toByteArray()),null);
    }
    public static void main(String[] args) throws Exception {
        File base=new File(args[0]),root=new File(base,"server"),state=new File(base,"state");
        FileWorkspace fs=new FileWorkspace(root,state);
        LocalImport.Item plugins=dir("plugins",dir("MyPlugin",file("config.yml","abc"),dir("empty")),
            zip("Example.jar","plugin.yml"),dir(".paper-remapped",file("ignored","cache")));
        LocalImport batch=batch(KEEP_BOTH,plugins,zip("files.zip","nested/file.txt"),file("hello.txt","Tiếng Việt"));
        fs.importLocal("",batch);
        check(fs.pending()==3&&!root.exists()&&batch.skipped==1);
        check(fs.open("plugins/MyPlugin/config.yml").text.equals("abc"));
        check(fs.list("plugins/MyPlugin/empty","",false).isEmpty());
        fs.extract("files.zip","expanded",false);
        check(fs.open("expanded/nested/file.txt").text.equals("data"));
        fs.rename("plugins/MyPlugin","Changed");
        check(fs.open("plugins/Changed/config.yml").text.equals("abc"));
        reject(()->fs.apply(i->{throw new IOException("Interrupted rename");}));
        new FileWorkspace(root,state).apply();
        check(fs.open("plugins/Changed/config.yml").text.equals("abc"));
        check(new File(root,"plugins/Changed/empty").isDirectory());
        check(!new File(root,"plugins/.paper-remapped").exists());
        fs.importLocal("plugins",batch(KEEP_BOTH,dir("Changed",file("a.yml","new"))));
        check(fs.open("plugins/Changed (1)/a.yml").text.equals("new"));
        fs.discard();
        check(!new File(root,"plugins/Changed (1)").exists());
        fs.importLocal("",batch(KEEP_BOTH,file("hello.txt","A"),file("hello.txt","B")));
        check(fs.open("hello (1).txt").text.equals("A")&&fs.open("hello (2).txt").text.equals("B"));
        fs.apply();
        LocalImport skip=batch(SKIP,dir("plugins",dir("Changed",file("config.yml","skip"),file("other.txt","extra"))));
        fs.importLocal("",skip);
        check(skip.skipped==1&&fs.open("plugins/Changed/config.yml").text.equals("abc"));
        fs.apply();
        fs.importLocal("plugins",batch(REPLACE,dir("Changed",file("config.yml","new"))));
        check(fs.open("plugins/Changed/config.yml").text.equals("new"));
        check(new String(Files.readAllBytes(new File(root,"plugins/Changed/config.yml").toPath()),StandardCharsets.UTF_8).equals("abc"));
        fs.apply();
        check(fs.trash().stream().anyMatch(t->t.path.equals("plugins/Changed/config.yml")));
        check(fs.open("plugins/Changed/other.txt").text.equals("extra"));
        fs.mkdir("prior");
        reject(()->fs.importLocal("",batch(REPLACE,file("first.txt","first"),dir("plugins",file("Invalid.jar","broken")))));
        reject(()->fs.importLocal("",batch(REPLACE,dir("unsafe",file("../escape","bad")))));
        reject(()->fs.importLocal("",batch(REPLACE,file("eula.txt","bad"))));
        reject(()->fs.importLocal("",batch(REPLACE,new LocalImport.Item("broken.txt",7,new Source(new byte[1]),null))));
        reject(()->fs.importLocal("",new LocalImport(Arrays.asList(file("a","a"),file("b","b")),REPLACE,false,n->{
            if(n>1) throw new IOException("read cancelled");
        })));
        check(fs.pending()==1&&new File(state,"payloads").list().length==0);
        fs.apply();
        LocalImport.Item[] many=new LocalImport.Item[300];
        for(int i=0;i<many.length;i++) many[i]=file("a"+i,"value");
        fs.importLocal("",batch(REPLACE,dir("many",many)));
        check(fs.pending()==1&&fs.list("many","",false).size()==300);
        fs.apply();
        LocalImport.Item a=file("a.txt","one"),b=file("b.txt","two"),c=file("c.txt","three");
        LocalImport moved=move(a,b,c);
        fs.importLocal("",moved);
        check(!((Source)a.source).removed);
        fs.apply();
        ((Source)b.source).data=new byte[]{0};
        Files.write(new File(root,"c.txt").toPath(),new byte[]{0});
        check(moved.removeOriginals(root)==2);
        check(((Source)a.source).removed&&!((Source)b.source).removed&&!((Source)c.source).removed);
        char[] large=new char[1024*1024];Arrays.fill(large,'Đ');
        fs.save("large.yml",new String(large),null);
        fs.apply();
        check(fs.open("large.yml").text.equals(new String(large)));
        System.out.println("Local imports: folders, multiple files, overwrite/skip/keep, ZIP, rollback, move verification and 2 MiB editing OK");
    }
}
