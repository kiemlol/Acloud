package online.j2mc.acloud;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Durable copy-on-write changes. Paper's active files are never modified by staging. */
final class FileWorkspace {
    static final int TEXT_LIMIT=4*1024*1024, MAX_OPERATIONS=200;
    static final long UPLOAD_LIMIT=128L*1024*1024, QUEUE_LIMIT=512L*1024*1024;
    private static final int PUT=1, DIRECTORY=2, MOVE=3, REMOVE=4, RESTORE=5, IMPORT=6;
    final File root, state;
    static final class Entry {
        final String name,path; final boolean directory,pending; final long size;
        Entry(String path,Node node,boolean pending) {
            this.path=path;name=path.substring(path.lastIndexOf('/')+1);directory=node.directory;
            size=directory?0:node.file.length();this.pending=pending;
        }
    }
    static final class Document {
        final String text,revision; final boolean pending;
        Document(String text,String revision,boolean pending) {this.text=text;this.revision=revision;this.pending=pending;}
    }
    static final class Trash {
        final String id,path; final boolean directory;final long modified;
        Trash(String id,String path,boolean directory,long modified) {this.id=id;this.path=path;this.directory=directory;this.modified=modified;}
    }
    private static final class Node {
        final File file; final boolean directory;
        Node(File file,boolean directory) {this.file=file;this.directory=directory;}
    }
    private static final class Op {
        final int type;final String id,path,destination;
        Op(int type,String id,String path,String destination) {this.type=type;this.id=id;this.path=path;this.destination=destination;}
    }
    private static final class Queue {
        boolean applying;int cursor;final List<Op> ops=new ArrayList<>();
    }
    FileWorkspace(File root,File state) {this.root=root;this.state=state;}
    private static boolean below(String path,String parent) {return path.equals(parent)||path.startsWith(parent+"/");}
    static String child(String parent,String name) throws IOException {
        if (name==null || name.isEmpty() || name.length()>180 || name.contains("/") || name.contains("\\") || name.contains(":") ||
            name.equals(".") || name.equals("..") || name.chars().anyMatch(Character::isISOControl)) throw new IOException("Tên tệp hoặc thư mục không hợp lệ.");
        return parent.isEmpty()?name:parent+"/"+name;
    }
    static boolean editable(String path) {
        String name=path.substring(path.lastIndexOf('/')+1).toLowerCase(Locale.ROOT);
        return name.matches(".*[.](txt|yml|yaml|json|properties|log|conf|cfg|md|xml|toml|ini|list|mcmeta|mcfunction|sk|js|ts|lua|csv|snbt|html|css|sh)") || !name.contains(".");
    }
    static boolean writable(String path) {
        if (path.isEmpty()) return false;
        String top=path.split("/",2)[0];
        return !top.matches("paper[.]jar|eula[.]txt|cache|libraries|versions") && !top.startsWith(".acloud-") &&
            !below(path,"plugins/.paper-remapped") && !path.endsWith("/session.lock") && !path.equals("session.lock");
    }
    private File safe(String path) throws IOException {return ServerFiles.resolve(root,path);}
    private void check(String path) throws IOException {
        safe(path);if(!writable(path))throw new IOException("Tệp này do runtime quản lý, chỉ có thể xem hoặc tải xuống.");
    }
    private void prepareState() throws IOException {
        ServerFiles.resolve(state,"");
        if(!state.isDirectory()&&!state.mkdirs())throw new IOException("Không tạo được vùng lưu thay đổi.");
        for(String folder:new String[]{"payloads","trash"}) {
            File dir=ServerFiles.resolve(state,folder);
            if(!dir.isDirectory()&&!dir.mkdir())throw new IOException("Không tạo được vùng lưu thay đổi.");
        }
    }
    private Queue read() throws IOException {
        ServerFiles.resolve(state,"");File file=ServerFiles.resolve(state,"pending");Queue q=new Queue();
        if(!file.exists())return q;
        if(file.length()>2*1024*1024)throw new IOException("Danh sách thay đổi quá lớn.");
        try(DataInputStream in=new DataInputStream(new FileInputStream(file))) {
            if(in.readInt()!=1)throw new IOException("Danh sách thay đổi không hợp lệ.");
            q.applying=in.readBoolean();q.cursor=in.readInt();int count=in.readInt();
            if(count<0||count>MAX_OPERATIONS||q.cursor<0||q.cursor>count)throw new IOException("Danh sách thay đổi không hợp lệ.");
            for(int i=0;i<count;i++) {
                int type=in.readInt();String id=in.readUTF(),path=in.readUTF(),dest=in.readUTF();
                if(type<PUT||type>IMPORT||!id.matches("[a-f0-9-]{36}"))throw new IOException("Thay đổi không hợp lệ.");
                if(type==IMPORT&&(!dest.matches("[0-9]{1,10}")||Long.parseLong(dest)>LocalImport.LIMIT))throw new IOException("Kích thước nhập không hợp lệ.");
                check(path);if(type==MOVE)check(dest);
                if(type==RESTORE&&!dest.matches("[a-f0-9-]{36}"))throw new IOException("Bản khôi phục không hợp lệ.");
                q.ops.add(new Op(type,id,path,dest));
            }
            if(in.available()!=0)throw new IOException("Danh sách thay đổi không hợp lệ.");
        }
        return q;
    }
    private void write(Queue q) throws IOException {
        prepareState();File temp=File.createTempFile("pending-",".part",state);
        try {
            try(FileOutputStream stream=new FileOutputStream(temp);DataOutputStream out=new DataOutputStream(stream)) {
                out.writeInt(1);out.writeBoolean(q.applying);out.writeInt(q.cursor);out.writeInt(q.ops.size());
                for(Op op:q.ops) {out.writeInt(op.type);out.writeUTF(op.id);out.writeUTF(op.path);out.writeUTF(op.destination);}
                out.flush();stream.getFD().sync();
            }
            Files.move(temp.toPath(),new File(state,"pending").toPath(),StandardCopyOption.ATOMIC_MOVE);
        } finally {temp.delete();}
    }
    private File payload(String id) throws IOException {return ServerFiles.resolve(state,"payloads/"+id);}
    private File trashData(String id) throws IOException {return ServerFiles.resolve(state,"trash/"+id+"/data");}
    private Node physical(File file) throws IOException {
        if(Files.isSymbolicLink(file.toPath()))throw new IOException("Không mở liên kết tượng trưng.");
        return file.isDirectory()?new Node(file,true):file.isFile()?new Node(file,false):null;
    }
    private Node node(String path,Queue q) throws IOException {
        safe(path);String mapped=path;
        for(int i=q.ops.size()-1;i>=q.cursor;i--) {
            Op op=q.ops.get(i);
            if(op.type==IMPORT&&below(mapped,op.path)) {
                File base=payload(op.id);
                if(!base.exists()&&q.applying) base=safe(op.path);
                return physical(ServerFiles.resolve(base,mapped.equals(op.path)?"":mapped.substring(op.path.length()+1)));
            }
            if(op.type==PUT && below(mapped,op.path))return mapped.equals(op.path)?physical(payload(op.id)):null;
            if(op.type==DIRECTORY && mapped.equals(op.path))return new Node(null,true);
            if(op.type==REMOVE && below(mapped,op.path))return null;
            if(op.type==MOVE) {
                if(below(mapped,op.destination))mapped=op.path+mapped.substring(op.destination.length());
                else if(below(mapped,op.path))return null;
            }
            if(op.type==RESTORE && below(mapped,op.path)) {
                File base=trashData(op.destination);
                return physical(ServerFiles.resolve(base,mapped.equals(op.path)?"":mapped.substring(op.path.length()+1)));
            }
        }
        Node base=physical(safe(mapped));return base==null && mapped.isEmpty()?new Node(null,true):base;
    }
    private String finalPath(String path,int after,Queue q) {
        for(int i=after+1;i<q.ops.size();i++) {
            Op op=q.ops.get(i);
            if(op.type==REMOVE && below(path,op.path))return null;
            if(op.type==MOVE) {
                if(below(path,op.path))path=op.destination+path.substring(op.path.length());
                else if(below(path,op.destination))return null;
            }
        }
        return path;
    }
    int pending() throws IOException {synchronized(FileWorkspace.class){return read().ops.size();}}
    boolean pending(String path) throws IOException {synchronized(FileWorkspace.class){return affected(path,read());}}
    private boolean affected(String path,Queue q) {
        for(int i=q.cursor;i<q.ops.size();i++) {
            Op op=q.ops.get(i);String target=finalPath(op.type==MOVE?op.destination:op.path,i,q);
            if(target!=null&&(below(path,target)||below(target,path)))return true;
        }
        return false;
    }
    List<Entry> list(String path,String query,boolean descending) throws IOException {synchronized(FileWorkspace.class){
        Queue q=read();Node dir=node(path,q);
        if(dir==null && path.isEmpty())return Collections.emptyList();
        if(dir==null||!dir.directory)throw new IOException("Thư mục không tồn tại hoặc đã được đổi tên.");
        Set<String> names=new HashSet<>();
        if(dir.file!=null) {String[] children=dir.file.list();if(children==null)throw new IOException("Không đọc được thư mục.");Collections.addAll(names,children);}
        String prefix=path.isEmpty()?"":path+"/";
        for(int i=q.cursor;i<q.ops.size();i++) {
            Op op=q.ops.get(i);String target=finalPath(op.type==MOVE?op.destination:op.path,i,q);
            if(target!=null&&target.startsWith(prefix)&&target.length()>prefix.length())names.add(target.substring(prefix.length()).split("/",2)[0]);
        }
        List<Entry> entries=new ArrayList<>();
        for(String name:names) {
            if(!name.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))continue;
            String relative=child(path,name);
            try {Node n=node(relative,q);if(n!=null)entries.add(new Entry(relative,n,affected(relative,q)));}
            catch(IOException inaccessible) { /* Unsupported or linked entries cannot be opened. */ }
        }
        Comparator<Entry> order=Comparator.comparing(e->e.name.toLowerCase(Locale.ROOT));if(descending)order=order.reversed();
        entries.sort(Comparator.<Entry,Boolean>comparing(e->!e.directory).thenComparing(order));return entries;
    }}
    boolean hasPlugin(String name) throws IOException {synchronized(FileWorkspace.class){
        Queue q=read();
        Node dir=node("plugins",q);
        if(dir==null)return false;
        if(!dir.directory)throw new IOException("Đường dẫn plugins không phải thư mục.");
        for(Entry entry:list("plugins","",false)) {
            String filename=entry.name.replaceFirst("(?i)[.]off$","");
            if(filename.equalsIgnoreCase(name+".jar"))return true;
            if(entry.directory||!filename.toLowerCase(Locale.ROOT).endsWith(".jar"))continue;
            Node effective=node(entry.path,q);
            if(effective==null||effective.file==null)continue;
            try {if(name.equalsIgnoreCase(PluginJar.inspect(effective.file,false).name))return true;}
            catch(IOException invalid) { /* Unreadable third-party JARs still reserve their filenames. */ }
        }
        return false;
    }}
    private static String revision(File file) throws IOException {
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(InputStream in=Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS)) {byte[] b=new byte[65536];for(int n;(n=in.read(b))!=-1;)digest.update(b,0,n);}
            StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString();
        } catch(NoSuchAlgorithmException impossible) {throw new IOException(impossible);}
    }
    String revision(String path) throws IOException {synchronized(FileWorkspace.class){Node n=node(path,read());return n==null?null:n.directory?"directory":revision(n.file);}}
    Document open(String path) throws IOException {synchronized(FileWorkspace.class){
        Queue q=read();Node n=node(path,q);
        if(n==null||n.directory)throw new IOException("Tệp không tồn tại.");
        if(!editable(path))throw new IOException("Tệp nhị phân chỉ hỗ trợ tải xuống, đổi tên hoặc xóa.");
        if(n.file.length()>TEXT_LIMIT)throw new IOException("Trình soạn thảo hỗ trợ tệp văn bản tối đa 4 MiB.");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(InputStream input=Files.newInputStream(n.file.toPath(),LinkOption.NOFOLLOW_LINKS)){
            byte[] buffer=new byte[8192];for(int count;(count=input.read(buffer))!=-1;){
                if(bytes.size()+count>TEXT_LIMIT)throw new IOException("Tệp đang tăng kích thước và đã vượt giới hạn 4 MiB.");
                bytes.write(buffer,0,count);
            }
        }
        byte[] data=bytes.toByteArray();
        for(byte b:data)if(b==0)throw new IOException("Đây là tệp nhị phân, không thể sửa bằng trình văn bản.");
        try {return new Document(StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString(),Installer.hex(MessageDigest.getInstance("SHA-256").digest(data)),affected(path,q));}
        catch(CharacterCodingException e){throw new IOException("Tệp không dùng UTF-8, hãy tải xuống để sửa bằng công cụ phù hợp.");}
        catch(NoSuchAlgorithmException impossible){throw new IOException(impossible);}
    }}
    private Queue writableQueue() throws IOException {
        Queue q=read();if(q.applying)throw new IOException("Cần hoàn tất áp dụng thay đổi. Hãy khởi động lại máy chủ.");
        if(q.ops.size()>=MAX_OPERATIONS)throw new IOException("Đã có 200 thay đổi chờ. Hãy khởi động lại để áp dụng trước.");return q;
    }
    private void parent(String path,Queue q) throws IOException {
        int slash=path.lastIndexOf('/');String parent=slash<0?"":path.substring(0,slash);Node n=node(parent,q);
        if(n==null&&!parent.isEmpty()||n!=null&&!n.directory)throw new IOException("Thư mục cha không tồn tại.");
    }
    private void append(Queue q,int type,String path,String dest,String id) throws IOException {
        q.ops.add(new Op(type,id,path,dest));write(q);
    }
    void put(String path,InputStream input,String expected) throws IOException {synchronized(FileWorkspace.class){
        check(path);Queue q=writableQueue();parent(path,q);Node old=node(path,q);
        String actual=old==null?null:old.directory?"directory":revision(old.file);
        if(!Objects.equals(expected,actual))throw new IOException("Tệp đã thay đổi kể từ khi mở. Hãy tải lại trước khi lưu.");
        if(old!=null&&old.directory)throw new IOException("Tên này đang là thư mục.");
        prepareState();String id=UUID.randomUUID().toString();File target=payload(id);
        long total=0,queued=0;for(Op op:q.ops)if(op.type==PUT)queued+=payload(op.id).length();
        try {
            try(FileOutputStream out=new FileOutputStream(target)) {
                byte[] bytes=new byte[65536];for(int n;(n=input.read(bytes))!=-1;) {
                    total+=n;if(total>UPLOAD_LIMIT||total+queued>QUEUE_LIMIT||state.getUsableSpace()<32L*1024*1024)throw new IOException("Tối đa 128 MiB/tệp, 512 MiB chờ và cần thêm dung lượng trống.");
                    if(Thread.currentThread().isInterrupted())throw new IOException("Đã hủy ghi tệp.");out.write(bytes,0,n);
                }
                out.getFD().sync();
            }
            validatePayload(path,target);
            append(q,PUT,path,"",id);
        } catch(IOException|RuntimeException e){target.delete();throw e;}
    }}
    /** A new subtree is one journal entry. Existing directories merge at their children. */
    void importLocal(String folder,LocalImport batch) throws IOException {synchronized(FileWorkspace.class){
        Queue q=writableQueue();
        Node target=node(folder,q);
        if(target==null||!target.directory) throw new IOException("Thư mục đích đã thay đổi.");
        prepareState();
        batch.available=Math.min(LocalImport.LIMIT,state.getUsableSpace()-32L*1024*1024);
        long queued=0;
        for(Op op:q.ops) if(op.type==IMPORT) queued+=Long.parseLong(op.destination);
        batch.available=Math.min(batch.available,LocalImport.LIMIT-queued);
        Set<String> destinations=new HashSet<>();
        List<File> staging=new ArrayList<>();
        boolean committed=false;
        try {
            for(LocalImport.Item item:batch.items) importOne(batch,item,folder,null,q,staging,destinations,0);
            batch.progress.update(batch.bytes);
            if(!staging.isEmpty()) write(q);
            committed=true;
        } finally {
            if(!committed) for(File f:staging) ServerFiles.deleteTree(f);
        }
    }}
    private void importOne(LocalImport batch,LocalImport.Item item,String folder,File stagedParent,
                           Queue q,List<File> staging,Set<String> destinations,int depth) throws IOException {
        if(depth>64||destinations.size()>=LocalImport.MAX_ENTRIES) throw new IOException("Thư mục quá sâu hoặc quá nhiều mục.");
        String name=item.name,path=child(folder,name);
        // Paper regenerates session locks and remapping caches. Never move those originals.
        if(depth>0&&(path.endsWith("/session.lock")||path.equals("plugins/.paper-remapped"))) {
            batch.skipped++;
            return;
        }
        check(path);
        Node existing=stagedParent==null?node(path,q):null;
        if(existing!=null||destinations.contains(path)) {
            if(batch.conflict==LocalImport.Conflict.KEEP_BOTH) {
                int number=1;
                do {
                    name=LocalImport.alternate(item.name,item.directory(),number++);
                    path=child(folder,name);
                    check(path);
                } while(destinations.contains(path)||stagedParent==null&&node(path,q)!=null);
            } else if(existing!=null&&existing.directory&&item.directory()&&!destinations.contains(path)) {
                destinations.add(path);
                item.destination=path;
                batch.copied.add(item);
                for(LocalImport.Item next:item.children) importOne(batch,next,path,null,q,staging,destinations,depth+1);
                return;
            } else if(batch.conflict==LocalImport.Conflict.SKIP) {
                batch.skipped++;return;
            } else if(destinations.contains(path)||item.directory()||existing.directory) {
                throw new IOException("Xung đột tên tại /"+path+". Chọn Giữ cả hai.");
            }
        }
        destinations.add(path);
        File output;
        String id=null;
        if(stagedParent==null) {
            if(q.ops.size()>=MAX_OPERATIONS) throw new IOException("Quá 200 thay đổi chờ. Hãy chia nhỏ hoặc nhập vào thư mục mới.");
            id=UUID.randomUUID().toString();
            output=payload(id);
            staging.add(output);
        } else output=ServerFiles.resolve(stagedParent,name);
        long before=batch.bytes;
        batch.copy(item,output,path);
        if(item.directory()) for(LocalImport.Item next:item.children)
            importOne(batch,next,path,output,q,staging,destinations,depth+1);
        if(id!=null) q.ops.add(new Op(IMPORT,id,path,Long.toString(batch.bytes-before)));
    }
    static void validatePayload(String path,File target) throws IOException {
        if(path.matches("(?i)plugins/[^/]+[.]jar"))try(ZipFile zip=new ZipFile(target)) {
            ZipEntry entry=zip.getEntry("plugin.yml");if(entry==null)entry=zip.getEntry("paper-plugin.yml");
            if(entry==null||entry.isDirectory()||entry.getSize()<1||entry.getSize()>1048576)throw new IOException("Plugin JAR thiếu mô tả Bukkit/Paper hợp lệ.");
        }
    }
    private void addDirectory(String path,Queue q) throws IOException {
        if(path.isEmpty())return;check(path);Node n=node(path,q);
        if(n!=null){if(!n.directory)throw new IOException("Đường dẫn đang là tệp: "+path);return;}
        if(q.ops.size()>=MAX_OPERATIONS)throw new IOException("Quá 200 thay đổi chờ. Hãy khởi động lại để áp dụng trước.");
        q.ops.add(new Op(DIRECTORY,UUID.randomUUID().toString(),path,""));
    }
    private void addParents(String path,Queue q) throws IOException {
        int slash=path.lastIndexOf('/');if(slash<0)return;
        String prefix="";for(String part:path.substring(0,slash).split("/")){prefix=prefix.isEmpty()?part:prefix+"/"+part;addDirectory(prefix,q);}
    }
    void extract(String archive,String destination,boolean replace) throws IOException {synchronized(FileWorkspace.class){
        safe(destination);Queue q=writableQueue();Node source=node(archive,q);
        if(source==null||source.directory||!archive.toLowerCase(Locale.ROOT).endsWith(".zip"))throw new IOException("Chọn tệp ZIP để giải nén.");
        prepareState();List<File> created=new ArrayList<>();Set<String> names=new HashSet<>();long bytes=0;int count=0;
        long queued=0;for(Op op:q.ops)if(op.type==PUT)queued+=payload(op.id).length();
        boolean committed=false;
        try {
            if(!destination.isEmpty()){addParents(destination,q);addDirectory(destination,q);}
            try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(Files.newInputStream(source.file.toPath(),LinkOption.NOFOLLOW_LINKS)))) {
                for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){
                    if(++count>MAX_OPERATIONS)throw new IOException("ZIP có quá nhiều mục cho một lần giải nén (tối đa 200).");
                    String relative=entry.getName();if(entry.isDirectory()&&relative.endsWith("/"))relative=relative.substring(0,relative.length()-1);
                    if(relative.isEmpty()||!names.add(relative))throw new IOException("ZIP có đường dẫn trùng hoặc không hợp lệ.");
                    // Validate the archive name before prefixing, so absolute/drive paths stay invalid.
                    ServerFiles.resolve(root,relative);
                    if(relative.split("/",-1).length>64)throw new IOException("Thư mục ZIP quá sâu.");
                    String path=destination.isEmpty()?relative:destination+"/"+relative;check(path);addParents(path,q);
                    if(entry.isDirectory())addDirectory(path,q);
                    else {
                        Node existing=node(path,q);if(existing!=null&&(!replace||existing.directory))throw new IOException("Đã có mục "+path+". Chọn thay thế tệp trùng tên hoặc một thư mục khác.");
                        if(q.ops.size()>=MAX_OPERATIONS)throw new IOException("Quá 200 thay đổi chờ. Hãy khởi động lại để áp dụng trước.");
                        String id=UUID.randomUUID().toString();File file=payload(id);created.add(file);long expanded=0;
                        try(FileOutputStream out=new FileOutputStream(file)) {
                            byte[] buffer=new byte[65536];for(int n;(n=zip.read(buffer))!=-1;){
                                expanded+=n;bytes+=n;
                                if(expanded>UPLOAD_LIMIT||bytes+queued>QUEUE_LIMIT||state.getUsableSpace()<32L*1024*1024)throw new IOException("ZIP vượt 128 MiB/tệp, 512 MiB tổng dữ liệu chờ hoặc không đủ dung lượng.");
                                if(Thread.currentThread().isInterrupted())throw new IOException("Đã hủy giải nén.");out.write(buffer,0,n);
                            }
                            out.getFD().sync();
                        }
                        validatePayload(path,file);q.ops.add(new Op(PUT,id,path,""));
                    }
                    zip.closeEntry();
                }
            }
            if(count==0)throw new IOException("ZIP trống hoặc không hợp lệ.");
            write(q);committed=true;
        } finally {if(!committed)for(File file:created)file.delete();}
    }}
    void save(String path,String text,String expected) throws IOException {
        if(!StandardCharsets.UTF_8.newEncoder().canEncode(text))throw new IOException("Nội dung chứa ký tự Unicode chưa hoàn chỉnh.");
        byte[] data=text.getBytes(StandardCharsets.UTF_8);
        if(!editable(path)||data.length>TEXT_LIMIT||text.indexOf('\0')>=0)throw new IOException("Chỉ lưu văn bản UTF-8 tối đa 4 MiB.");
        put(path,new ByteArrayInputStream(data),expected);
    }
    void mkdir(String path) throws IOException {synchronized(FileWorkspace.class){
        check(path);Queue q=writableQueue();parent(path,q);if(node(path,q)!=null)throw new IOException("Tên đã tồn tại.");append(q,DIRECTORY,path,"",UUID.randomUUID().toString());
    }}
    void rename(String path,String name) throws IOException {synchronized(FileWorkspace.class){
        check(path);String dest=child(path.contains("/")?path.substring(0,path.lastIndexOf('/')):"",name);check(dest);
        Queue q=writableQueue();if(node(path,q)==null)throw new IOException("Mục không tồn tại.");if(node(dest,q)!=null)throw new IOException("Tên đã tồn tại.");append(q,MOVE,path,dest,UUID.randomUUID().toString());
    }}
    private List<String> topLevel(Collection<String> paths) throws IOException {
        List<String> sorted=new ArrayList<>(new HashSet<>(paths));sorted.sort(Comparator.comparingInt(String::length));
        List<String> result=new ArrayList<>();
        for(String path:sorted){check(path);boolean covered=false;for(String parent:result)if(below(path,parent)){covered=true;break;}if(!covered)result.add(path);}
        if(result.isEmpty())throw new IOException("Chưa chọn tệp hoặc thư mục.");return result;
    }
    void move(Collection<String> paths,String destination) throws IOException {synchronized(FileWorkspace.class){
        safe(destination);Queue q=writableQueue();Node folder=node(destination,q);
        if(folder==null||!folder.directory)throw new IOException("Thư mục đích không tồn tại.");
        List<String> selected=topLevel(paths);Set<String> targets=new HashSet<>();
        for(String path:selected){
            if(node(path,q)==null)throw new IOException("Mục đã thay đổi hoặc không tồn tại: "+path);
            if(below(destination,path))throw new IOException("Không thể chuyển thư mục vào chính nó hoặc thư mục con.");
            String target=child(destination,path.substring(path.lastIndexOf('/')+1));check(target);
            if(target.equals(path))continue;
            if(!targets.add(target)||node(target,q)!=null)throw new IOException("Tên đã tồn tại ở thư mục đích: "+target);
            if(q.ops.size()>=MAX_OPERATIONS)throw new IOException("Quá 200 thay đổi chờ. Hãy khởi động lại trước.");
            q.ops.add(new Op(MOVE,UUID.randomUUID().toString(),path,target));
        }
        write(q);
    }}
    void delete(String path) throws IOException {delete(Collections.singletonList(path));}
    void delete(Collection<String> paths) throws IOException {synchronized(FileWorkspace.class){
        Queue q=writableQueue();for(String path:topLevel(paths)){
            if(node(path,q)==null)throw new IOException("Mục không tồn tại: "+path);
            if(q.ops.size()>=MAX_OPERATIONS)throw new IOException("Quá 200 thay đổi chờ. Hãy khởi động lại trước.");
            q.ops.add(new Op(REMOVE,UUID.randomUUID().toString(),path,""));
        }write(q);
    }}
    void copy(String path,OutputStream out) throws IOException {synchronized(FileWorkspace.class){
        Node n=node(path,read());if(n==null||n.directory)throw new IOException("Tệp không tồn tại.");Files.copy(n.file.toPath(),out);
    }}
    List<Trash> trash() throws IOException {synchronized(FileWorkspace.class){
        List<Trash> result=new ArrayList<>();File folder=ServerFiles.resolve(state,"trash");File[] files=folder.listFiles();
        if(files!=null)for(File f:files)if(f.getName().matches("[a-f0-9-]{36}")&&!Files.isSymbolicLink(f.toPath())&&trashData(f.getName()).exists()) {
            try(DataInputStream in=new DataInputStream(new FileInputStream(ServerFiles.resolve(f,"info")))) {String path=in.readUTF();safe(path);result.add(new Trash(f.getName(),path,trashData(f.getName()).isDirectory(),new File(f,"info").lastModified()));}
        }
        result.sort(Comparator.comparingLong((Trash t)->t.modified).reversed());return result;
    }}
    void restore(String id) throws IOException {restore(id,false);}
    void restore(String id,boolean replace) throws IOException {synchronized(FileWorkspace.class){
        if(!id.matches("[a-f0-9-]{36}"))throw new IOException("Bản khôi phục không hợp lệ.");
        Queue q=writableQueue();String path;
        try(DataInputStream in=new DataInputStream(new FileInputStream(ServerFiles.resolve(state,"trash/"+id+"/info")))) {path=in.readUTF();}
        check(path);parent(path,q);if(!replace&&node(path,q)!=null)throw new IOException("Tên gốc đang tồn tại. Hãy đổi tên hoặc xóa mục đó trước.");
        for(Op op:q.ops)if(op.type==RESTORE&&op.destination.equals(id))throw new IOException("Bản này đã có trong danh sách chờ khôi phục.");
        if(!trashData(id).exists())throw new IOException("Bản khôi phục không còn tồn tại.");append(q,RESTORE,path,id,UUID.randomUUID().toString());
    }}
    void emptyTrash() throws IOException {synchronized(FileWorkspace.class){
        if(!read().ops.isEmpty())throw new IOException("Hãy áp dụng hết thay đổi trước khi dọn thùng rác.");
        File dir=ServerFiles.resolve(state,"trash");if(dir.exists())ServerFiles.deleteTree(dir);
    }}
    void discard() throws IOException {synchronized(FileWorkspace.class){
        Queue q=read();
        write(new Queue());File folder=ServerFiles.resolve(state,"payloads");if(folder.exists())ServerFiles.deleteTree(folder);
    }}
    private void retain(File file,String id,String path) throws IOException {
        if(!file.exists())return;File dir=ServerFiles.resolve(state,"trash/"+id);if(!dir.exists()&&!dir.mkdir())throw new IOException("Không giữ được bản trước khi thay đổi.");
        File data=ServerFiles.resolve(dir,"data");if(data.exists())return;
        File info=ServerFiles.resolve(dir,"info");
        try(FileOutputStream stream=new FileOutputStream(info);DataOutputStream out=new DataOutputStream(stream)) {out.writeUTF(path);out.flush();stream.getFD().sync();}
        Files.move(file.toPath(),data.toPath(),StandardCopyOption.ATOMIC_MOVE);
    }
    void settingsPending() throws IOException {
        prepareState();
        FilesHelper.write(new File(state,"settings"),new byte[]{1});
    }
    void settingsSynced() throws IOException {synchronized(FileWorkspace.class){Files.deleteIfExists(ServerFiles.resolve(state,"settings").toPath());}}
    interface Checkpoint {void reached(int operation)throws IOException;}
    Set<String> apply() throws IOException {return apply(null);}
    Set<String> apply(Checkpoint checkpoint) throws IOException {synchronized(FileWorkspace.class){
        RestoreTransaction.recover(root);
        Queue q=read();Set<String> changed=new HashSet<>();if(ServerFiles.resolve(state,"settings").exists())changed.add("server.properties");if(q.ops.isEmpty())return changed;
        prepareState();
        if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Không tạo được thư mục máy chủ.");
        try(WorldLocks held=WorldLocks.acquire(root)) {
            q.applying=true;write(q);
            for(int i=q.cursor;i<q.ops.size();i++) {
                Op op=q.ops.get(i);File file=safe(op.path);check(op.path);
                if(op.type==IMPORT) {
                    File from=payload(op.id);
                    if(from.exists()) {
                        retain(file,op.id,op.path);
                        Files.move(from.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE);
                    } else if(!file.exists()) throw new IOException("Thiếu dữ liệu nhập cho "+op.path);
                } else if(op.type==PUT) {
                    retain(file,op.id,op.path);
                    File temp=File.createTempFile("acloud-edit-",".part",file.getParentFile());
                    try {Files.copy(payload(op.id).toPath(),temp.toPath(),StandardCopyOption.REPLACE_EXISTING);try(FileOutputStream out=new FileOutputStream(temp,true)){out.getFD().sync();}Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE);}
                    finally {temp.delete();}
                } else if(op.type==DIRECTORY) {
                    if(!file.isDirectory()&&!file.mkdir())throw new IOException("Không tạo được thư mục "+op.path);
                } else if(op.type==REMOVE)retain(file,op.id,op.path);
                else {
                    File from=op.type==MOVE?file:trashData(op.destination),to=op.type==MOVE?safe(op.destination):file;
                    if(from.exists()) {if(to.exists())retain(to,op.id,op.type==MOVE?op.destination:op.path);Files.move(from.toPath(),to.toPath(),StandardCopyOption.ATOMIC_MOVE);}
                    else if(!to.exists())throw new IOException("Thiếu dữ liệu để hoàn tất "+op.path);
                }
                changed.add(op.path);if(op.type==MOVE)changed.add(op.destination);
                if(checkpoint!=null)checkpoint.reached(i);
                q.cursor=i+1;write(q);
            }
            // Report all paths even when resuming a partially applied queue.
            for(Op op:q.ops){changed.add(op.path);if(op.type==MOVE)changed.add(op.destination);}
            if(changed.contains("server.properties"))settingsPending();
            write(new Queue());
            File payloads=ServerFiles.resolve(state,"payloads");if(payloads.exists())try{ServerFiles.deleteTree(payloads);}catch(IOException ignored){}
        }
        return changed;
    }}
}
