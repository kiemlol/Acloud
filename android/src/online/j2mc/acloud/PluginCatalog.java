package online.j2mc.acloud;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.json.*;

/** Public catalogs only. No panel credentials, device IDs or server data. */
final class PluginCatalog {
    static final String GAME="1.21.4";
    private static final String SERIES=GAME.substring(0,GAME.lastIndexOf('.'));
    private static final String MOD="https://api.modrinth.com/v2/";
    private static final String SPI="https://api.spiget.org/v2/";
    private static final String FIELDS="id,name,tag,testedVersions,external,premium,file,downloads,version,category";
    private static final String AGENT="kiemlol/Acloud-Android (https://github.com/kiemlol/Acloud)";
    private static final OkHttpClient CLIENT=new OkHttpClient.Builder().followRedirects(false)
        .connectTimeout(10,TimeUnit.SECONDS).readTimeout(25,TimeUnit.SECONDS).build();
    private final OkHttpClient client;
    private volatile Call active;
    private volatile boolean cancelled;
    PluginCatalog() {this(CLIENT);}
    PluginCatalog(OkHttpClient client) {this.client=client;}
    void cancel() {cancelled=true;Call current=active;if(current!=null)current.cancel();}

    enum Source {
        MODRINTH("Modrinth"), SPIGOT("SpigotMC");
        final String label;
        Source(String label){this.label=label;}
    }
    static final class Item {
        final Source source;
        final String id,title,description,author,compatibility;
        final long downloads;
        final boolean direct;
        Item(Source source,String id,String title,String description,String author,String compatibility,long downloads,boolean direct) {
            this.source=source;this.id=id;this.title=title;this.description=description;this.author=author;
            this.compatibility=compatibility;this.downloads=downloads;this.direct=direct;
        }
        String page() {
            return source==Source.MODRINTH?"https://modrinth.com/plugin/"+id:"https://www.spigotmc.org/resources/"+id+"/";
        }
    }
    static final class Page {
        final List<Item> items;
        final boolean more;
        Page(List<Item> items,boolean more){this.items=items;this.more=more;}
    }
    static final class Release {
        final Item item;
        final String version,loader,hash;
        final HttpUrl url;
        final long size;
        final int dependencies;
        Release(Item item,String version,String loader,HttpUrl url,long size,String hash,int dependencies) {
            this.item=item;this.version=version;this.loader=loader;this.url=url;this.size=size;
            this.hash=hash;this.dependencies=dependencies;
        }
    }
    private Response request(HttpUrl url,boolean jar) throws IOException {
        Request.Builder builder=new Request.Builder().url(url).header("User-Agent",AGENT);
        if(!jar) builder.header("Accept","application/json");
        Call call=client.newCall(builder.build());
        call.timeout().timeout(jar?150:30,TimeUnit.SECONDS);
        active=call;
        if(cancelled) throw new InterruptedIOException();
        return call.execute();
    }
    private static IOException failure(int status) {
        if(status==429) return new IOException("Nguồn đang giới hạn lượt truy cập. Hãy thử lại sau.");
        if(status==404) return new IOException("Không còn bản tải phù hợp. Hãy xem trang plugin.");
        return new IOException("Không tải được từ nguồn plugin (HTTP "+status+").");
    }
    private static String json(Response r) throws IOException {
        if(r.code()!=200||r.body()==null)throw failure(r.code());
        okio.BufferedSource body=r.body().source();
        if(body.request(8*1024*1024+1))throw new IOException("Danh sách phiên bản quá lớn.");
        return body.readString(StandardCharsets.UTF_8);
    }
    private static String text(JSONObject o,String key,int max) {
        String value=o.isNull(key)?"":o.optString(key,"").replaceAll("[\\p{Cntrl}\\u202a-\\u202e\\u2066-\\u2069]"," ").trim();
        return value.length()<=max?value:value.substring(0,max)+"…";
    }
    private static boolean has(JSONArray values,String value) {
        if(values!=null) for(int i=0;i<values.length();i++) if(value.equals(values.optString(i)))return true;
        return false;
    }
    private static String loader(JSONArray loaders) {
        for(String key:new String[]{"paper","spigot","bukkit"}) if(has(loaders,key))return key;
        return "";
    }
    private static Item item(Source source,JSONObject row) {
        if(row==null)return null;
        boolean mod=source==Source.MODRINTH;
        String id=row.optString(mod?"project_id":"id","");
        String title=text(row,mod?"title":"name",120);
        long count=Math.max(0,row.optLong("downloads",0));
        if(title.isEmpty()||row.isNull(mod?"project_id":"id"))return null;
        if(mod) {
            if(!id.matches("[A-Za-z0-9]{1,32}")||!has(row.optJSONArray("versions"),GAME)
                    ||loader(row.optJSONArray("categories")).isEmpty())return null;
            return new Item(source,id,title,text(row,"description",600),text(row,"author",64),GAME,count,true);
        }
        if(!id.matches("[1-9][0-9]{0,10}"))return null;
        JSONObject category=row.optJSONObject("category"),file=row.optJSONObject("file");
        int cat=category==null?0:category.optInt("id");
        if(cat!=4&&!(cat>=14&&cat<=18)&&!(cat>=20&&cat<=24)&&cat!=26)return null;
        JSONArray versions=row.optJSONArray("testedVersions");
        String support=has(versions,GAME)?GAME:has(versions,SERIES)?SERIES+".x":"";
        if(support.isEmpty())return null;
        boolean direct=cat!=20&&!row.optBoolean("premium",true)&&!row.optBoolean("external",true)
            &&file!=null&&".jar".equalsIgnoreCase(file.optString("type"));
        return new Item(source,id,title,text(row,"tag",600),"",support,count,direct);
    }
    Page search(Source source,String query,int page) throws IOException,JSONException {
        String q=query.trim();
        if(q.length()>100||q.equals(".")||q.equals("..")||q.contains("/")||q.contains("\\")||page<1||page>100000)
            throw new IOException("Nhập tên plugin hợp lệ, tối đa 100 ký tự.");
        boolean mod=source==Source.MODRINTH;
        int limit=mod?12:32;
        HttpUrl.Builder url;
        if(mod) {
            String facets="[[\"categories:paper\",\"categories:spigot\",\"categories:bukkit\"],[\"versions:"+GAME+"\"],[\"project_type:plugin\"]]";
            url=HttpUrl.get(MOD+"search").newBuilder().addQueryParameter("facets",facets)
                .addQueryParameter("index",q.isEmpty()?"downloads":"relevance")
                .addQueryParameter("query",q).addQueryParameter("limit",String.valueOf(limit))
                .addQueryParameter("offset",String.valueOf((page-1)*limit));
        } else {
            url=HttpUrl.get(SPI+(q.isEmpty()?"resources/free":"search/resources")).newBuilder();
            if(!q.isEmpty())url.addPathSegment(q).addQueryParameter("field","name");
            url.addQueryParameter("size",String.valueOf(limit)).addQueryParameter("page",String.valueOf(page))
                .addQueryParameter("sort","-downloads").addQueryParameter("fields",FIELDS);
        }
        try(Response response=request(url.build(),false)) {
            if(!mod&&!q.isEmpty()&&response.code()==404)return new Page(Collections.emptyList(),false);
            JSONArray rows;
            boolean more;
            if(mod) {
                JSONObject result=new JSONObject(json(response));
                rows=result.getJSONArray("hits");
                more=rows.length()>0&&(page-1)*limit+rows.length()<result.getInt("total_hits");
            } else {
                rows=new JSONArray(json(response));
                String pages=response.header("X-Page-Count","");
                more=pages.matches("[0-9]{1,8}")?page<Integer.parseInt(pages):rows.length()==limit;
            }
            List<Item> result=new ArrayList<>();
            Set<String> seen=new HashSet<>();
            for(int i=0;i<Math.min(limit,rows.length());i++) {
                Item entry=item(source,rows.optJSONObject(i));
                if(entry!=null&&seen.add(entry.id))result.add(entry);
            }
            return new Page(result,more);
        }
    }

    Release resolve(Item project) throws IOException,JSONException {
        if(!project.direct)throw new IOException("Plugin này cần được tải từ trang gốc.");
        if(project.source==Source.SPIGOT) {
            HttpUrl url=HttpUrl.get(SPI+"resources/"+project.id).newBuilder().addQueryParameter("fields",FIELDS).build();
            try(Response response=request(url,false)) {
                JSONObject row=new JSONObject(json(response));
                Item latest=item(Source.SPIGOT,row);
                if(latest==null||!latest.direct||!latest.id.equals(project.id))
                    throw new IOException("SpigotMC không còn bản JAR phù hợp để cài trực tiếp.");
                String version=row.getJSONObject("version").optString("id","");
                if(!version.matches("[0-9]{1,12}"))throw new IOException("Thiếu thông tin bản phát hành.");
                return new Release(latest,"#"+version,"Spigot",HttpUrl.get(SPI+"resources/"+project.id+"/download"),-1,"",0);
            }
        }
        HttpUrl url=HttpUrl.get(MOD+"project/"+project.id+"/version").newBuilder()
            .addQueryParameter("loaders","[\"paper\",\"spigot\",\"bukkit\"]")
            .addQueryParameter("game_versions","[\""+GAME+"\"]").addQueryParameter("include_changelog","false").build();
        try(Response response=request(url,false)) {
            JSONArray versions=new JSONArray(json(response));
            for(int i=0;i<versions.length();i++) {
                JSONObject row=versions.optJSONObject(i);
                if(row==null||!project.id.equals(row.optString("project_id"))||!"release".equals(row.optString("version_type"))
                        ||!has(row.optJSONArray("game_versions"),GAME))continue;
                String platform=loader(row.optJSONArray("loaders")),id=row.optString("id","");
                if(platform.isEmpty()||!id.matches("[A-Za-z0-9]{1,32}"))continue;
                JSONArray files=row.optJSONArray("files");
                if(files==null)continue;
                for(int f=0;f<files.length();f++) {
                    JSONObject file=files.optJSONObject(f);
                    if(file==null||!file.optBoolean("primary")||!file.optString("filename").toLowerCase(Locale.ROOT).endsWith(".jar"))continue;
                    JSONObject hashes=file.optJSONObject("hashes");
                    String hash=hashes==null?"":hashes.optString("sha512","");
                    HttpUrl asset=HttpUrl.parse(file.optString("url",""));
                    long size=file.optLong("size",-1);
                    if(!hash.matches("[a-fA-F0-9]{128}")||size<=0||size>FileWorkspace.UPLOAD_LIMIT
                            ||!trusted(asset,"cdn.modrinth.com")||!asset.encodedPath().startsWith("/data/"+project.id+"/versions/"+id+"/")
                            ||!asset.encodedPath().toLowerCase(Locale.ROOT).endsWith(".jar"))continue;
                    JSONArray deps=row.optJSONArray("dependencies");
                    int required=0;
                    if(deps!=null)for(int j=0;j<deps.length();j++) {
                        JSONObject dependency=deps.optJSONObject(j);
                        if(dependency!=null&&"required".equals(dependency.optString("dependency_type")))required++;
                    }
                    return new Release(project,text(row,"version_number",70),platform,asset,size,hash,required);
                }
            }
        }
        throw new IOException("Không có bản JAR chính thức phù hợp Paper "+GAME+" trên Modrinth.");
    }

    private static boolean trusted(HttpUrl url,String host) {
        return url!=null&&url.isHttps()&&url.port()==443&&host.equals(url.host())&&url.username().isEmpty()
            &&url.password().isEmpty()&&url.fragment()==null;
    }
    interface Progress {void update(long bytes,long total);}
    void download(Release release,File target,Progress progress) throws IOException {
        HttpUrl url=release.url;
        boolean mod=release.item.source==Source.MODRINTH;
        String spigot=SPI+"resources/"+release.item.id+"/download";
        if(mod ? !trusted(url,"cdn.modrinth.com") : !url.toString().equals(spigot))
            throw new IOException("Địa chỉ tải plugin không hợp lệ.");
        for(int step=0;step<2;step++)try(Response response=request(url,true)) {
            if(!mod&&step==0&&response.isRedirect()) {
                HttpUrl next=url.resolve(response.header("Location",""));
                if(!trusted(next,"cdn.spiget.org")||!next.encodedPath().equals("/file/spiget-resources/"+release.item.id+".jar"))
                    throw new IOException("Chỉ tải thủ công từ trang gốc của plugin này.");
                url=next;continue;
            }
            if(response.code()!=200||response.body()==null)throw failure(response.code());
            long length=response.body().contentLength(),expected=mod?release.size:length;
            if(length>FileWorkspace.UPLOAD_LIMIT||expected>FileWorkspace.UPLOAD_LIMIT)throw new IOException("Plugin vượt 128 MiB.");
            MessageDigest digest;
            try {digest=MessageDigest.getInstance("SHA-512");}
            catch(NoSuchAlgorithmException e){throw new IOException(e);}
            long total=0;
            try(InputStream in=response.body().byteStream();FileOutputStream out=new FileOutputStream(target)) {
                byte[] bytes=new byte[65536];
                for(int n;(n=in.read(bytes))!=-1;) {
                    if(cancelled)throw new InterruptedIOException();
                    total+=n;
                    if(total>FileWorkspace.UPLOAD_LIMIT||expected>=0&&total>expected)throw new IOException("Kích thước JAR không hợp lệ.");
                    if(mod)digest.update(bytes,0,n);
                    out.write(bytes,0,n);
                    progress.update(total,expected);
                }
            }
            if(total==0||expected>=0&&total!=expected||mod&&!release.hash.equalsIgnoreCase(Installer.hex(digest.digest())))
                throw new IOException("Tệp tải về chưa đủ hoặc không khớp với bản phát hành.");
            return;
        }
        throw new IOException("Không thể tải plugin.");
    }
}
