package online.j2mc.acloud;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import okhttp3.*;
import org.json.*;
import static online.j2mc.acloud.PluginCatalog.*;

/** Deterministic catalog and filesystem tests. Never execute downloaded plugin code. */
public final class PluginShopTest {
    private static void check(boolean ok) {if(!ok)throw new AssertionError();}
    private interface Task {void run() throws Exception;}
    private static void reject(Task task) throws Exception {
        try {task.run();throw new AssertionError("Should have failed");}catch(IOException expected){}
    }
    private static final class Remote implements Interceptor {
        String data="[]",redirect;
        int code=200;
        HttpUrl last;
        byte[] file;
        PluginCatalog client(){return new PluginCatalog(new OkHttpClient.Builder().followRedirects(false).addInterceptor(this).build());}
        public Response intercept(Chain chain) {
            Request request=chain.request();last=request.url();
            check(last.isHttps()&&request.header("Authorization")==null&&request.header("Cookie")==null);
            check(request.header("User-Agent").contains("Acloud"));
            Response.Builder r=new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .message("fixture").header("X-Page-Count","3");
            if(redirect!=null&&last.host().equals("api.spiget.org")&&last.encodedPath().endsWith("download"))
                return r.code(302).header("Location",redirect).body(ResponseBody.create(null,"")).build();
            return r.code(code).body(ResponseBody.create(null,file!=null?file:data.getBytes(StandardCharsets.UTF_8))).build();
        }
    }
    private static byte[] jar(String name,String descriptor,String api,int major)throws Exception {
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(buffer)) {
            zip.putNextEntry(new ZipEntry(descriptor));
            zip.write(("name: '"+name+"'\nmain: example.Main\napi-version: \""+api+"\" # Paper\n").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("example/Main.class"));
            zip.write(new byte[]{(byte)0xca,(byte)0xfe,(byte)0xba,(byte)0xbe,0,0,0,(byte)major});
            zip.closeEntry();
        }
        return buffer.toByteArray();
    }
    private static JSONObject version(String loader,String game,String channel,String url,String hash,int size) {
        return new JSONObject().put("project_id","MyProject").put("id","V1").put("version_type",channel)
            .put("version_number","1.0").put("loaders",new JSONArray().put(loader))
            .put("game_versions",new JSONArray().put(game))
            .put("dependencies",new JSONArray().put(new JSONObject().put("dependency_type","required")))
            .put("files",new JSONArray().put(new JSONObject().put("primary",true).put("url",url)
            .put("filename","test.jar").put("hashes",new JSONObject().put("sha512",hash)).put("size",size)));
    }
    private static JSONObject spigot(int id,String version,boolean premium,boolean external) {
        return new JSONObject().put("id",id).put("name","Example").put("tag","plugin")
            .put("testedVersions",new JSONArray().put(version)).put("category",new JSONObject().put("id",15))
            .put("premium",premium).put("external",external).put("file",new JSONObject().put("type",".jar"))
            .put("version",new JSONObject().put("id",1234));
    }
    public static void main(String[] args)throws Exception {
        File base=new File(args[0]);base.mkdirs();
        File downloaded=new File(base,"downloaded.jar");
        byte[] jar=jar("Example","paper-plugin.yml","1.21.4",65);
        String hash=Installer.hex(MessageDigest.getInstance("SHA-512").digest(jar));
        String url="https://cdn.modrinth.com/data/MyProject/versions/V1/test.jar";
        Remote remote=new Remote();
        PluginCatalog catalog=remote.client();
        JSONObject good=new JSONObject().put("project_id","MyProject").put("title","Example")
            .put("categories",new JSONArray().put("paper")).put("versions",new JSONArray().put(GAME));
        remote.data=new JSONObject().put("total_hits",100).put("hits",new JSONArray().put(good).put(good)
            .put(new JSONObject(good.toString()).put("project_id","WrongLoader").put("categories",new JSONArray().put("fabric")))
            .put(new JSONObject(good.toString()).put("project_id","WrongGame").put("versions",new JSONArray().put("1.21.5")))).toString();
        Page page=catalog.search(Source.MODRINTH,"A + B",2);
        check(page.more&&page.items.size()==1&&remote.last.queryParameter("offset").equals("12"));
        check(remote.last.queryParameter("query").equals("A + B")&&remote.last.queryParameter("facets").contains(GAME));
        Item mod=page.items.get(0);
        JSONArray versions=new JSONArray().put(version("fabric",GAME,"release",url,hash,jar.length))
            .put(version("paper","1.20","release",url,hash,jar.length))
            .put(version("bukkit",GAME,"beta",url,hash,jar.length))
            .put(version("paper",GAME,"release",url.replace("cdn.modrinth.com","invalid.test"),hash,jar.length))
            .put(version("paper",GAME,"release",url.replace("/MyProject/","/other/"),hash,jar.length))
            .put(version("paper",GAME,"release",url,"bad",jar.length));
        remote.data=versions.toString();
        reject(()->catalog.resolve(mod));
        remote.data=versions.put(version("spigot",GAME,"release",url,hash,jar.length)).toString();
        Release release=catalog.resolve(mod);
        check(release.dependencies==1&&release.loader.equals("spigot")&&release.url.toString().equals(url));
        remote.file=Arrays.copyOf(jar,jar.length);
        remote.file[5]^=1;
        reject(()->catalog.download(release,downloaded,(a,b)->{}));
        remote.file=jar;
        catalog.download(release,downloaded,(a,b)->check(a<=b));
        PluginJar plugin=PluginJar.inspect(downloaded,true);
        FileWorkspace workspace=new FileWorkspace(new File(base,"server"),new File(base,"state"));
        check(plugin.stage(workspace,downloaded,false).equals("Example.jar"));
        check(!workspace.root.exists()&&workspace.hasPlugin("example"));
        reject(()->plugin.stage(workspace,downloaded,false));
        check(workspace.pending()==1);
        new FileWorkspace(workspace.root,workspace.state).apply();
        File installed=new File(workspace.root,"plugins/Example.jar");
        check(Arrays.equals(jar,Files.readAllBytes(installed.toPath())));
        Files.move(installed.toPath(),new File(installed.getParent(),"renamed.jar.off").toPath());
        reject(()->plugin.stage(workspace,downloaded,false));
        check(workspace.pending()==0);
        for(byte[] invalid:new byte[][]{jar("Broken","plugin.yml","1.21.5",65),jar("Broken","plugin.yml","1.21",66),
            jar("../demo","plugin.yml","1.20",61),jar("Fabric","fabric.mod.json","1.21",65),new byte[]{1,2,3}}) {
            Files.write(downloaded.toPath(),invalid);
            reject(()->PluginJar.inspect(downloaded,true));
        }
        Files.write(downloaded.toPath(),jar("ViaVersion","plugin.yml","1.13",52));
        reject(()->PluginJar.inspect(downloaded,true).stage(workspace,downloaded,true));
        check(workspace.pending()==0);
        remote.file=null;
        JSONObject direct=spigot(12,"1.21",false,false);
        remote.data=new JSONArray().put(direct).put(spigot(13,GAME,true,false)).put(spigot(14,GAME,false,true))
            .put(spigot(15,"1.21.8",false,false)).put(spigot(16,GAME,false,false).put("category",new JSONObject().put("id",3))).toString();
        Page sp=catalog.search(Source.SPIGOT,"Home Sweet",1);
        check(remote.last.encodedPath().endsWith("Home%20Sweet")&&remote.last.queryParameter("field").equals("name"));
        check(sp.more&&sp.items.size()==3&&sp.items.get(0).compatibility.equals("1.21.x"));
        check(sp.items.get(0).direct&&!sp.items.get(1).direct&&!sp.items.get(2).direct);
        reject(()->catalog.resolve(sp.items.get(2)));
        remote.data=spigot(12,GAME,true,false).toString();
        reject(()->catalog.resolve(sp.items.get(0)));
        remote.data=direct.toString();
        Release spi=catalog.resolve(sp.items.get(0));
        check(spi.version.equals("#1234"));
        for(String bad:new String[]{"http://cdn.spiget.org/file/spiget-resources/12.jar",
                "https://cdn.spiget.org/file/spiget-resources/13.jar","https://invalid.test/12.jar"}) {
            remote.redirect=bad;
            reject(()->catalog.download(spi,downloaded,(a,b)->{}));
        }
        remote.redirect="https://cdn.spiget.org/file/spiget-resources/12.jar";
        remote.file=jar("Other","plugin.yml","1.14",52);
        catalog.download(spi,downloaded,(a,b)->{});
        PluginJar.inspect(downloaded,true).stage(workspace,downloaded,false);
        check(workspace.hasPlugin("Other")&&!new File(workspace.root,"plugins/Other.jar").exists());
        workspace.discard();check(!workspace.hasPlugin("Other"));
        remote.file=null;remote.code=404;
        check(catalog.search(Source.SPIGOT,"nothing",1).items.isEmpty());
        remote.code=429;
        reject(()->catalog.search(Source.MODRINTH,"",1));
        catalog.cancel();reject(()->catalog.search(Source.SPIGOT,"",1));
        System.out.println("Catalog search, compatibility, downloads, JAR verification, duplicate protection and pending installs OK");
    }
}
