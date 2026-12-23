package online.j2mc.acloud;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/** Read only top-level scalar metadata. Never load downloaded classes in Android. */
final class PluginJar {
    private static final Pattern FIELD=Pattern.compile("(?m)^['\"]?(name|main|api-version)['\"]?[ \\t]*:[ \\t]*([^\\r\\n#]+)");
    final String name;
    private PluginJar(String name){this.name=name;}

    static PluginJar inspect(File file,boolean installing) throws IOException {
        try(ZipFile jar=new ZipFile(file)) {
            ZipEntry descriptor=jar.getEntry("paper-plugin.yml");
            if(descriptor==null)descriptor=jar.getEntry("plugin.yml");
            if(descriptor==null||descriptor.isDirectory()||descriptor.getSize()<1||descriptor.getSize()>1048576)
                throw new IOException("Tệp tải về thiếu plugin.yml hoặc paper-plugin.yml hợp lệ.");
            byte[] bytes=new byte[(int)descriptor.getSize()];
            try(DataInputStream in=new DataInputStream(jar.getInputStream(descriptor))) {
                in.readFully(bytes);
                if(in.read()!=-1)throw new IOException("Mô tả plugin bị lỗi.");
            }
            Matcher matcher=FIELD.matcher(new String(bytes,StandardCharsets.UTF_8).replace("\ufeff",""));
            Map<String,String> fields=new HashMap<>();
            while(matcher.find()) {
                String value=matcher.group(2).trim();
                if(value.length()>=2&&(value.startsWith("\"")&&value.endsWith("\"")||value.startsWith("'")&&value.endsWith("'")))
                    value=value.substring(1,value.length()-1);
                fields.put(matcher.group(1),value);
            }
            String name=fields.get("name");
            if(name==null||!name.matches("[a-zA-Z0-9_][a-zA-Z0-9_. -]{0,99}"))throw new IOException("Tên plugin không hợp lệ.");
            if(installing) {
                String api=fields.get("api-version");
                if(api!=null&&newer(api,PluginCatalog.GAME))throw new IOException("Plugin yêu cầu API "+api+", máy chủ dùng "+PluginCatalog.GAME+".");
                String main=fields.get("main");
                ZipEntry entry=main==null?null:jar.getEntry(main.replace('.','/')+".class");
                if(entry==null||entry.isDirectory())throw new IOException("Thiếu lớp khởi động của plugin.");
                try(DataInputStream input=new DataInputStream(jar.getInputStream(entry))) {
                    if(input.readInt()!=0xcafebabe)throw new IOException("Lớp khởi động không hợp lệ.");
                    input.readUnsignedShort();
                    if(input.readUnsignedShort()>65)throw new IOException("Plugin cần Java mới hơn Java 21.");
                }
            }
            return new PluginJar(name);
        } catch(ZipException invalid) {throw new IOException("Nguồn không trả về tệp JAR hợp lệ. Hãy kiểm tra trang gốc.",invalid);}
    }
    private static boolean newer(String api,String game)throws IOException {
        if(!api.matches("[0-9]{1,4}([.][0-9]{1,4}){1,2}"))throw new IOException("Không xác định được phiên bản API của plugin.");
        String[] a=api.split("[.]"),b=game.split("[.]");
        for(int i=0;i<3;i++) {
            int x=i<a.length?Integer.parseInt(a[i]):0,y=i<b.length?Integer.parseInt(b[i]):0;
            if(x!=y)return x>y;
        }
        return false;
    }

    String stage(FileWorkspace workspace,File jar,boolean bedrock)throws IOException {
        if(bedrock&&name.matches("(?i)viaversion|geyser(-spigot)?|floodgate"))
            throw new IOException("Plugin này xung đột với chế độ Java + Bedrock của Acloud.");
        String filename=name+".jar";
        LocalImport.Source source=new LocalImport.Source() {
            public InputStream open()throws IOException {return new FileInputStream(jar);}
            public boolean deleteIfEmpty(){return false;}
        };
        LocalImport.Item file=new LocalImport.Item(filename,jar.length(),source,null);
        LocalImport.Item folder=new LocalImport.Item("plugins",0,null,Collections.singletonList(file));
        synchronized(FileWorkspace.class) {
            if(workspace.hasPlugin(name))throw new IOException("Đã có "+name+" trong máy chủ, kể cả bản đã tắt hoặc đang chờ. Hãy kiểm tra mục Đã cài và Tệp.");
            workspace.importLocal("",new LocalImport(Collections.singletonList(folder),LocalImport.Conflict.REPLACE,false,bytes->{}));
        }
        return filename;
    }
}
