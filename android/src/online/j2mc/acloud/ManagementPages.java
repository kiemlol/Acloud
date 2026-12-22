package online.j2mc.acloud;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.*;
import static online.j2mc.acloud.Panel.*;
import static online.j2mc.acloud.ServerService.*;

/** Native management views. All file IO stays off the UI thread. */
final class ManagementPages {
    static final int PEOPLE=5, PERFORMANCE=6, FILES=7, BACKUPS=8, ACCOUNT=9, GUIDE=10;
    private static final int EXPORT_FILE=31, EXPORT_BACKUP=32, IMPORT_BACKUP=33, LINK_BACKUP_FOLDER=34, PAGE_SIZE=40;
    private final MainActivity ui;
    private final ExecutorService reader=Executors.newSingleThreadExecutor();
    private final SharedPreferences picker, folders;
    private String profile="", path="", query="";
    private boolean descending;
    private int page, generation, backupPage;
    private TextView playerSummary, performanceSummary, chartDetail;
    private LinearLayout playerList, fileList;
    private String lastNames="";
    private TpsChart chart;
    private boolean lastLive;
    private Account shownAccount;
    ManagementPages(MainActivity ui) {
        this.ui=ui; picker=ui.getSharedPreferences("management-picker",Context.MODE_PRIVATE);
        folders=ui.getSharedPreferences("backup-folders",Context.MODE_PRIVATE);
    }
    void close() { generation++; reader.shutdownNow(); }
    void restore(Bundle state) {
        if (state==null) return;
        profile=state.getString("management.profile",""); path=state.getString("management.path","");
        query=state.getString("management.query","");page=state.getInt("management.page");
        descending=state.getBoolean("management.descending");backupPage=state.getInt("management.backupPage");
    }
    void save(Bundle state) {
        state.putString("management.profile",profile);state.putString("management.path",path);state.putString("management.query",query);
        state.putInt("management.page",page);state.putBoolean("management.descending",descending);state.putInt("management.backupPage",backupPage);
    }
    void show(int tab) {
        generation++; lastLive=live(); shownAccount=ServerService.account;
        if (!profile.equals(ui.currentId())) { profile=ui.currentId(); path=""; query=""; page=0; backupPage=0; }
        if (tab==PEOPLE) players();
        if (tab==PERFORMANCE) performance();
        if (tab==FILES) files();
        if (tab==BACKUPS) backups();
        if (tab==ACCOUNT) account();
        if (tab==GUIDE) guide();
    }
    private LinearLayout section(int icon,String title) {
        LinearLayout card=ui.card(), row=ui.box(true);
        ui.heading(row,icon,title); ui.add(card,row,0); return card;
    }
    private void button(LinearLayout card,String text,Runnable run,boolean enabled) {
        Button b=ui.button(text,SOFT,run); ui.enable(b,enabled); ui.add(card,b,10);
    }
    private String date(long value) { return DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT,new Locale("vi","VN")).format(new Date(value)); }
    private static String size(long bytes) {
        if (bytes<1024) return bytes+" B";
        if (bytes<1048576) return String.format(Locale.ROOT,"%.1f KiB",bytes/1024.0);
        if (bytes<1073741824L) return String.format(Locale.ROOT,"%.1f MiB",bytes/1048576.0);
        return String.format(Locale.ROOT,"%.2f GiB",bytes/1073741824.0);
    }
    private void confirm(String title,String message,Runnable run) {
        new AlertDialog.Builder(ui).setTitle(title).setMessage(message).setNegativeButton("Hủy",null)
            .setPositiveButton("Tiếp tục",(d,w)->run.run()).show();
    }
    private boolean live() { return since!=0 && instance!=null && !instance.stopping; }
    private void players() {
        LinearLayout card=section(R.drawable.ic_users,"Người chơi trực tuyến");
        playerSummary=ui.label("",14,DIM,false); ui.add(card,playerSummary,10);
        playerList=ui.box(false); ui.add(card,playerList,4); lastNames="";
        LinearLayout actions=section(R.drawable.ic_users,"Quản lý người chơi");
        button(actions,"Thêm tên vào whitelist / quản lý quyền",this::namedPlayerAction,live());
        button(actions,"Bật whitelist",()->confirm("Bật whitelist?","Chỉ người trong danh sách được vào máy chủ.",()->send("minecraft:whitelist on")),live());
        button(actions,"Tắt whitelist",()->confirm("Tắt whitelist?","Người chơi có thể vào nếu đáp ứng các điều kiện khác của máy chủ.",()->send("minecraft:whitelist off")),live());
        ui.tip(actions,"Chạm tên để ngắt kết nối, cấm, cấp OP hoặc chỉnh whitelist. Lệnh được Paper xử lý và ghi kết quả trong Console.");
        button(actions,"Mở Console",()->ui.navigate(1),true);
        update();
    }
    private void send(String command) {
        if (!live()) { ui.toast("Máy chủ chưa sẵn sàng."); return; }
        instance.send(command); ui.toast("Đã gửi lệnh. Xem kết quả trong Console.");
    }
    private void playerAction(String name) {
        String[] titles={"Ngắt kết nối","Cấm người chơi","Bỏ cấm","Cấp OP","Thu hồi OP","Thêm whitelist","Xóa whitelist"};
        String[] actions={"kick","ban","pardon","op","deop","allow","deny"};
        new AlertDialog.Builder(ui).setTitle(name).setItems(titles,(d,index)->{
            try {
                String command=PlayerCommands.command(actions[index],name);
                confirm(titles[index]+"?",name+(actions[index].equals("op")?" sẽ có quyền quản trị máy chủ.":""),()->send(command));
            } catch(IllegalArgumentException e) { ui.toast(e.getMessage()); }
        }).setNegativeButton("Đóng",null).show();
    }
    private void namedPlayerAction() {
        EditText input=ui.field("Tên Java hoặc tên Bedrock có dấu chấm đầu",false);
        LinearLayout form=ui.box(false); ui.pad(form,20,8); ui.add(form,input,0);
        new AlertDialog.Builder(ui).setTitle("Tên người chơi").setView(form).setNegativeButton("Hủy",null)
            .setPositiveButton("Chọn thao tác",(d,w)->{
                String name=input.getText().toString().trim();
                try { PlayerCommands.command("allow",name); playerAction(name); }
                catch(IllegalArgumentException e) { ui.toast(e.getMessage()); }
            }).show();
    }
    private void performance() {
        LinearLayout card=section(R.drawable.ic_pulse,"Lịch sử TPS");
        chartDetail=ui.label("Chạm biểu đồ để xem một mẫu.",13,DIM,false);
        chart=new TpsChart(ui,point->{
            long ago=Math.max(0,(SystemClock.elapsedRealtime()-point.time)/1000);
            chartDetail.setText(String.format(Locale.ROOT,"%d giây trước · %.1f TPS · %.2f ms/tick",ago,point.data.tps,point.data.mspt));
        });
        card.addView(chart,new LinearLayout.LayoutParams(-1,ui.dp(205))); ui.add(card,chartDetail,4);
        LinearLayout stats=section(R.drawable.ic_cpu,"Số liệu Paper");
        performanceSummary=ui.label("",15,TEXT,false); performanceSummary.setTextIsSelectable(true); ui.add(stats,performanceSummary,12);
        ui.tip(stats,"Mục tiêu 20 TPS và dưới 50 ms/tick. Heap JVM khác tổng RAM Android, runtime và bộ chuyển đổi Bedrock còn dùng bộ nhớ riêng.");
        button(stats,"Điều chỉnh CPU, RAM và khoảng cách hiển thị",()->ui.navigate(3),true);
        update();
    }
    void update() {
        if ((ui.currentPage()==PEOPLE && lastLive!=live()) ||
                (ui.currentPage()==ACCOUNT && shownAccount!=ServerService.account)) {ui.redraw();return;}
        if (ui.currentPage()==PEOPLE && playerSummary!=null) {
            PlayerSnapshot snapshot=playerSnapshot;
            boolean fresh=live() && snapshot!=null && SystemClock.elapsedRealtime()-playersAt<12000;
            List<String> names=fresh?snapshot.names:Collections.emptyList();
            playerSummary.setText(!live()?"Máy chủ đã dừng.":!fresh?"Chờ danh sách mới từ Paper…":names.size()+" người trực tuyến");
            String key=(fresh?"live:":"stale:")+names.toString();
            if (!key.equals(lastNames)) {
                lastNames=key; playerList.removeAllViews();
                if (names.isEmpty()) ui.add(playerList,ui.label(fresh?"Chưa có người chơi trực tuyến.":"—",14,DIM,false),12);
                for (String name:names) button(playerList,name,()->playerAction(name),fresh);
            }
        }
        if (ui.currentPage()==PERFORMANCE && performanceSummary!=null) {
            Readings sample=currentReadings();
            if (sample==null) performanceSummary.setText(live()?"Chờ mẫu mới từ Paper…":"Máy chủ đã dừng. Biểu đồ giữ lại các mẫu gần nhất.");
            else performanceSummary.setText(String.format(Locale.ROOT,
                "TPS    %.1f / 20\nTick    %s\nHeap dùng    %d MiB / %d MiB\nHeap đã cấp phát    %s\nChunk đã tải    %s\nThực thể    %s\nNgười chơi    %d\nCPU đã chọn    %d luồng\nThời gian chạy    %s",
                sample.tps,sample.mspt<0?"—":String.format(Locale.ROOT,"%.2f / 50 ms",sample.mspt),sample.heap,ui.selectedRam(),
                sample.reserved<0?"—":sample.reserved+" MiB",sample.chunks<0?"—":sample.chunks,sample.entities<0?"—":sample.entities,
                sample.players,ui.selectedCores(),ui.serverElapsed()));
            List<MetricHistory.Point> points=history.snapshot(); chart.data(points);
            if (points.isEmpty()) chartDetail.setText("Chờ dữ liệu Paper. Mỗi mẫu được lấy sau khoảng 40 tick.");
        }
    }
    private void files() {
        LinearLayout tools=section(R.drawable.ic_folder,"Tệp máy chủ");
        TextView location=ui.label("/"+path,13,LILAC,false); location.setTextIsSelectable(true); ui.add(tools,location,10);
        LinearLayout navigation=ui.box(true);
        ui.grow(navigation,ui.button("Thư mục gốc",SOFT,()->{path="";page=0;query="";ui.redraw();}),0);
        Button up=ui.button("Lên một cấp",SOFT,()->{int slash=path.lastIndexOf('/');path=slash<0?"":path.substring(0,slash);page=0;query="";ui.redraw();});
        ui.enable(up,!path.isEmpty()); ui.grow(navigation,up,8); ui.add(tools,navigation,10);
        EditText search=ui.field("Tìm tên trong thư mục",false); search.setText(query); ui.add(tools,search,12);
        LinearLayout controls=ui.box(true);
        ui.grow(controls,ui.button("Tìm / làm mới",SOFT,()->{query=search.getText().toString().trim();page=0;loadFiles();}),0);
        ui.grow(controls,ui.button(descending?"Tên Z–A":"Tên A–Z",SOFT,()->{descending=!descending;page=0;ui.redraw();}),8);
        ui.add(tools,controls,8);
        ui.tip(tools,"Dữ liệu nằm trên điện thoại. Có thể xem tệp khi đang chạy; dừng máy chủ để xuất tệp. Liên kết tượng trưng không được mở.");
        fileList=ui.box(false); ui.add(ui.body,fileList,12); loadFiles();
    }
    private void loadFiles() {
        final int ticket=++generation;
        final File root=ui.currentServer(); final String selectedPath=path, selectedQuery=query;
        final boolean order=descending; final LinearLayout target=fileList;
        target.removeAllViews(); ui.add(target,ui.label("Đang đọc thư mục…",14,DIM,false),8);
        reader.execute(()->{
            try {
                List<ServerFiles.Entry> entries=ServerFiles.list(root,selectedPath,selectedQuery,order);
                ui.runOnUiThread(()->{
                    if (ui.isDestroyed() || generation!=ticket || ui.currentPage()!=FILES) return;
                    target.removeAllViews();
                    ui.add(target,ui.label(entries.size()+" mục",13,DIM,false),0);
                    page=Math.min(page,Math.max(0,(entries.size()-1)/PAGE_SIZE));
                    for (int i=page*PAGE_SIZE;i<Math.min(entries.size(),(page+1)*PAGE_SIZE);i++) {
                        ServerFiles.Entry entry=entries.get(i);
                        LinearLayout row=ui.surface(); ui.pad(row,16,16); ui.add(target,row,10);
                        Button open=ui.button(entry.name,0,()->{
                            if (entry.directory) { path=entry.path;page=0;query="";ui.redraw(); } else inspect(entry);
                        });
                        open.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                        ui.decorate(open,entry.directory?R.drawable.ic_folder:R.drawable.ic_document,entry.directory?LILAC:BLUE);
                        ui.add(row,open,0); ui.add(row,ui.label((entry.directory?"Thư mục":size(entry.size))+" · "+date(entry.modified),12,DIM,false),5);
                    }
                    if (entries.isEmpty()) ui.add(target,ui.label("Thư mục trống hoặc không có tên phù hợp.",14,DIM,false),12);
                    pagination(target,page,entries.size(),()->{page--;loadFiles();},()->{page++;loadFiles();});
                });
            } catch(Exception e) { ui.runOnUiThread(()->{
                if (!ui.isDestroyed() && generation==ticket) { target.removeAllViews();ui.add(target,ui.label("Không đọc được thư mục. "+e.getMessage(),14,RED,false),8); }
            }); }
        });
    }
    private void pagination(LinearLayout parent,int current,int count,Runnable previous,Runnable next) {
        if (count<=PAGE_SIZE) return;
        LinearLayout line=ui.box(true);
        Button back=ui.button("‹",SOFT,previous), forward=ui.button("›",SOFT,next);
        ui.enable(back,current>0); ui.enable(forward,(current+1)*PAGE_SIZE<count);
        line.addView(back); ui.grow(line,ui.label("Trang "+(current+1)+" / "+Math.max(1,(count+PAGE_SIZE-1)/PAGE_SIZE),13,DIM,false),8);line.addView(forward);
        ui.add(parent,line,12);
    }
    private void inspect(ServerFiles.Entry entry) {
        File root=ui.currentServer(); String id=ui.currentId();
        LinearLayout content=ui.box(false); ui.pad(content,18,8);
        ui.add(content,ui.label(size(entry.size)+" · "+date(entry.modified),12,DIM,false),0);
        TextView text=ui.label("Đang đọc tệp…",13,TEXT,false);text.setTextIsSelectable(true);
        text.setTypeface(android.graphics.Typeface.MONOSPACE); ui.add(content,text,10);
        ScrollView scroll=new ScrollView(ui);scroll.addView(content);
        AlertDialog dialog=new AlertDialog.Builder(ui).setTitle(entry.name).setView(scroll).setNegativeButton("Đóng",null)
            .setPositiveButton("Xuất tệp",(d,w)->chooseExport(EXPORT_FILE,entry.path,entry.name)).create();
        dialog.setOnShowListener(d->ui.enable(dialog.getButton(AlertDialog.BUTTON_POSITIVE),!ui.managementLocked()));dialog.show();
        reader.execute(()->{
            String preview;
            try { preview=ServerFiles.preview(root,entry.path); }
            catch(Exception e) { preview="Không đọc được tệp. "+e.getMessage(); }
            String shown=preview==null?"Chưa hỗ trợ xem trước tệp nhị phân này.":preview+(entry.size>ServerFiles.PREVIEW_LIMIT?"\n\nChỉ hiển thị 128 KiB đầu tiên.":"");
            ui.runOnUiThread(()->{if (!ui.isDestroyed() && dialog.isShowing() && id.equals(ui.currentId())) text.setText(shown);});
        });
    }
    private File backupDirectory() { return new File(ui.getFilesDir(),"backups/"+ui.currentId()); }
    private void backups() {
        LinearLayout tools=section(R.drawable.ic_archive,"Sao lưu và khôi phục");
        ui.tip(tools,"Dừng máy chủ trước khi sao lưu hoặc khôi phục. ZIP máy chủ chứa world, cấu hình và plugin Java. ZIP thế giới chỉ chứa các thế giới có level.dat. Tài khoản và khóa relay không nằm trong ZIP. Nhập tối đa 8 GiB dữ liệu giải nén, 100.000 mục và cần đủ dung lượng trống.");
        button(tools,"Tạo bản sao toàn bộ máy chủ",()->createBackup(false),!ui.managementLocked());
        button(tools,"Tạo bản sao các thế giới",()->createBackup(true),!ui.managementLocked());
        button(tools,"Nhập ZIP từ thiết bị",this::chooseRestore,!ui.managementLocked());
        ui.tip(tools,"Bản sao bên dưới nằm trong dữ liệu riêng của ứng dụng. Hãy xuất ZIP ra nơi khác trước khi gỡ app hoặc đổi điện thoại.");
        LinearLayout linked=section(R.drawable.ic_folder,"Thư mục sao lưu bên ngoài");
        String tree=folders.getString(ui.currentId(),"");
        ui.tip(linked,tree.isEmpty()?"Chọn thư mục trên thiết bị hoặc nhà cung cấp lưu trữ để chép các ZIP sao lưu.":
            "Đã liên kết thư mục. Đồng bộ sẽ chép các ZIP chưa có, giữ nguyên tệp đã có và không xóa dữ liệu bên ngoài.");
        button(linked,tree.isEmpty()?"Liên kết thư mục":"Đổi thư mục",this::chooseBackupFolder,!ui.managementLocked());
        if (!tree.isEmpty()) {
            File source=backupDirectory(); String selected=ui.currentId();
            button(linked,"Đồng bộ các ZIP mới",()->ui.managementTask(()->{
                int copied=BackupDirectory.sync(ui,Uri.parse(tree),source);
                ui.runOnUiThread(()->ui.toast("Đã chép "+copied+" ZIP mới vào thư mục đã chọn."));
            }),!ui.managementLocked());
            button(linked,"Bỏ liên kết",()->{
                if (ui.managementLocked()) return;
                folders.edit().remove(selected).apply();
                if (!folders.getAll().containsValue(tree)) try {
                    ui.getContentResolver().releasePersistableUriPermission(Uri.parse(tree),Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                } catch(SecurityException ignored) {}
                ui.redraw();
            },!ui.managementLocked());
        }
        LinearLayout list=section(R.drawable.ic_archive,"Bản sao trên điện thoại");
        TextView status=ui.label("Đang đọc danh sách…",13,DIM,false);ui.add(list,status,10);
        int ticket=generation;File directory=backupDirectory();
        reader.execute(()->{
            File[] backups=BackupStore.list(directory);
            ui.runOnUiThread(()->{
                if (ui.isDestroyed() || ticket!=generation || ui.currentPage()!=BACKUPS) return;
                list.removeView(status);
                if (backups.length==0) {ui.add(list,ui.label("Chưa có bản sao lưu.",14,DIM,false),14);return;}
                backupPage=Math.min(backupPage,Math.max(0,(backups.length-1)/PAGE_SIZE));
                for (int i=backupPage*PAGE_SIZE;i<Math.min(backups.length,(backupPage+1)*PAGE_SIZE);i++) {
                    File file=backups[i]; ui.rule(list);
                    String kind=file.getName().startsWith("world-")?"Thế giới":file.getName().startsWith("before-restore-")?"Trước khôi phục":"Máy chủ";
                    TextView name=ui.label(kind+" · "+date(file.lastModified()),14,TEXT,true);ui.add(list,name,12);
                    ui.add(list,ui.label(size(file.length()),12,DIM,false),4);
                    button(list,"Xuất ZIP",()->chooseExport(EXPORT_BACKUP,file.getName(),file.getName()),!ui.managementLocked());
                    button(list,"Khôi phục",()->restoreLocal(file),!ui.managementLocked());
                    button(list,"Xóa bản sao",()->confirm("Xóa bản sao lưu?","Chỉ xóa ZIP này, giữ nguyên máy chủ hiện tại.",()->ui.managementTask(()->{
                        File safe=ServerFiles.resolve(directory,file.getName());
                        Files.delete(safe.toPath());ui.runOnUiThread(()->ui.toast("Đã xóa bản sao lưu."));
                    })),!ui.managementLocked());
                }
                pagination(list,backupPage,backups.length,()->{backupPage--;ui.redraw();},()->{backupPage++;ui.redraw();});
            });
        });
    }
    private void createBackup(boolean worldsOnly) {
        File server=ui.currentServer(), directory=backupDirectory();
        ui.managementTask(()->{
            BackupStore.create(server,directory,worldsOnly,false);
            ui.runOnUiThread(()->ui.toast("Đã tạo bản sao. Dùng Xuất ZIP để lưu ra ngoài ứng dụng."));
        });
    }
    private void restoreLocal(File file) {
        boolean worldsOnly=file.getName().startsWith("world-");
        File server=ui.currentServer(), directory=backupDirectory();
        confirm("Khôi phục "+(worldsOnly?"thế giới?":"máy chủ?"),
            (worldsOnly?"Thay thế các thế giới hiện tại và giữ plugin/cấu hình khác.":"Thay toàn bộ world, plugin và cấu hình máy chủ đang chọn.")+
            " Ứng dụng sẽ tạo bản sao trước khi khôi phục. Chỉ dùng ZIP bạn tin tưởng.",()->ui.managementTask(()->{
                File safe=ServerFiles.resolve(directory,file.getName());
                try (InputStream in=Files.newInputStream(safe.toPath(),LinkOption.NOFOLLOW_LINKS)) {
                    BackupStore.restore(server,directory,in,worldsOnly,ServerService::log);
                    if (!worldsOnly) ui.restoreGameSettings(server);
                }
                ui.runOnUiThread(()->ui.toast("Đã khôi phục. Dữ liệu trước đó còn trong bản sao tự động."));
            }));
    }
    private void chooseRestore() {
        new AlertDialog.Builder(ui).setTitle("Nhập bản sao lưu Java/Paper").setItems(
            new String[]{"Thay toàn bộ máy chủ","Chỉ thay thế giới, giữ plugin"},(dialog,index)->
                confirm("Nhập ZIP?",(index==1?"Các thế giới hiện tại sẽ được thay thế.":"World, plugin và cấu hình của máy chủ hiện tại sẽ được thay thế.")+
                    " Tạo bản sao tự động trước khi thay. Plugin Java trong ZIP có quyền truy cập dữ liệu ứng dụng.",()->{
                        if (ui.managementLocked()) {ui.toast("Hãy dừng máy chủ trước.");return;}
                        picker.edit().clear().putString("profile",ui.currentId()).putBoolean("worldsOnly",index==1).apply();
                        ui.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/zip"),IMPORT_BACKUP);
                    })).setNegativeButton("Hủy",null).show();
    }
    private void chooseExport(int request,String relative,String filename) {
        if (ui.managementLocked()) {ui.toast("Hãy dừng máy chủ và chờ xử lý xong.");return;}
        picker.edit().clear().putString("profile",ui.currentId()).putString("path",relative).apply();
        ui.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(request==EXPORT_BACKUP?"application/zip":"application/octet-stream")
            .putExtra(Intent.EXTRA_TITLE,filename),request);
    }
    private void chooseBackupFolder() {
        if (ui.managementLocked()) return;
        picker.edit().clear().putString("profile",ui.currentId()).apply();
        ui.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION),LINK_BACKUP_FOLDER);
    }
    boolean result(int request,int result,Intent data) {
        if (request!=EXPORT_FILE && request!=EXPORT_BACKUP && request!=IMPORT_BACKUP && request!=LINK_BACKUP_FOLDER) return false;
        if (result!=Activity.RESULT_OK || data==null || data.getData()==null) return true;
        if (!ui.currentId().equals(picker.getString("profile",""))) {ui.toast("Máy chủ đã thay đổi. Hãy chọn lại thao tác.");return true;}
        Uri uri=data.getData();
        if (request==LINK_BACKUP_FOLDER) {
            try {
                int flags=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                ui.getContentResolver().takePersistableUriPermission(uri,flags);
                folders.edit().putString(ui.currentId(),uri.toString()).apply();ui.redraw();
            } catch(SecurityException e) {ui.toast("Không giữ được quyền thư mục. Hãy chọn lại.");}
            return true;
        }
        String relative=picker.getString("path","");
        boolean worldsOnly=picker.getBoolean("worldsOnly",false);
        File server=ui.currentServer(), directory=backupDirectory();
        ui.managementTask(()->{
            if (request==IMPORT_BACKUP) {
                try (InputStream in=ui.getContentResolver().openInputStream(uri)) {
                    if (in==null) throw new IOException("Không mở được ZIP.");
                    BackupStore.restore(server,directory,in,worldsOnly,ServerService::log);
                    if (!worldsOnly) ui.restoreGameSettings(server);
                }
                ui.runOnUiThread(()->ui.toast("Đã khôi phục. Bản sao dữ liệu trước đó được giữ trên điện thoại."));
            } else {
                try (OutputStream out=ui.getContentResolver().openOutputStream(uri,"wt")) {
                    if (out==null) throw new IOException("Không ghi được tệp đã chọn.");
                    ServerFiles.copy(request==EXPORT_FILE?server:directory,relative,out);
                }
                ui.runOnUiThread(()->ui.toast("Đã xuất tệp."));
            }
        });
        return true;
    }
    private void account() {
        Account session=ServerService.account;
        LinearLayout card=section(R.drawable.ic_gear,"Tài khoản Acloud");
        ui.add(card,ui.label(session==null?"Chưa đăng nhập":session.user,22,TEXT,true),16);
        ui.add(card,ui.label("panel.j2mc.online",13,DIM,false),5);
        if (session==null) {
            ui.tip(card,"Đăng nhập tài khoản panel để nhận địa chỉ công khai. World và plugin vẫn thuộc thiết bị này khi đổi tài khoản.");
            button(card,"Đăng nhập Acloud",ui::showLogin,!ui.managementLocked());return;
        }
        ui.add(card,ui.label(session.serverLimit>0?"Giới hạn relay · "+session.serverLimit+" máy chủ":"Giới hạn relay · Cập nhật thông tin để xem",14,DIM,false),12);
        ui.add(card,ui.label("Bedrock qua relay · "+(session.bedrock?"Được hỗ trợ":"Chưa bật trên relay"),14,DIM,false),8);
        ui.tip(card,"Phiên đăng nhập được lưu mã hóa trên điện thoại, không lưu mật khẩu. Dừng máy chủ trước khi thay đổi tài khoản.");
        button(card,"Cập nhật thông tin",()->ui.managementTask(()->{
            Account refreshed=session.refresh();
            new AccountStore(ui).save(refreshed);ServerService.account=refreshed;
            ui.runOnUiThread(()->ui.toast("Đã cập nhật thông tin tài khoản."));
        }),!ui.managementLocked());
        LinearLayout security=section(R.drawable.ic_gear,"Bảo mật tài khoản");
        button(security,"Đổi mật khẩu",()->password(session),!ui.managementLocked());
        button(security,"Đăng xuất các thiết bị khác",()->confirm("Đăng xuất thiết bị khác?",
            "Ngắt relay và phiên đăng nhập trên các thiết bị khác. Phiên điện thoại này được giữ lại.",()->ui.managementTask(()->{
                session.logoutOthers();ui.runOnUiThread(()->ui.toast("Đã đăng xuất các thiết bị khác."));
            })),!ui.managementLocked());
        button(security,"Đăng xuất điện thoại này",()->confirm("Đăng xuất?","Xóa phiên đã lưu trên điện thoại. World và plugin được giữ nguyên.",ui::showLogout),!ui.managementLocked());
    }
    private void password(Account session) {
        LinearLayout form=ui.box(false);ui.pad(form,20,8);
        EditText current=ui.field("Mật khẩu hiện tại",true), next=ui.field("Mật khẩu mới, ít nhất 12 ký tự",true), repeat=ui.field("Nhập lại mật khẩu mới",true);
        for (EditText field:new EditText[]{current,next,repeat}) {field.setSaveEnabled(false);ui.add(form,field,10);}
        ui.tip(form,"Đổi mật khẩu sẽ đăng xuất các thiết bị khác.");
        AlertDialog dialog=new AlertDialog.Builder(ui).setTitle("Đổi mật khẩu").setView(form).setNegativeButton("Hủy",null).setPositiveButton("Đổi mật khẩu",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String old=current.getText().toString(), value=next.getText().toString();
            if (!value.equals(repeat.getText().toString())) {repeat.setError("Hai mật khẩu mới chưa khớp.");return;}
            if (value.length()<12 || value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>256) {next.setError("Cần ít nhất 12 ký tự, tối đa 256 byte.");return;}
            current.setText("");next.setText("");repeat.setText("");dialog.dismiss();
            ui.managementTask(()->{
                Account updated=session.changePassword(old,value);ServerService.account=updated;
                try {new AccountStore(ui).save(updated);}
                catch(Exception failure) {new AccountStore(ui).clear();throw new IOException("Mật khẩu đã đổi nhưng chưa lưu được phiên. Đăng nhập lại nếu đóng ứng dụng.");}
                ui.runOnUiThread(()->ui.toast("Đã đổi mật khẩu và đăng xuất các thiết bị khác."));
            });
        }));dialog.show();
    }
    private void guide() {
        help("Khởi động và mời người chơi","Chọn hoặc tạo máy chủ, chỉnh CPU/RAM rồi nhấn Khởi động và đồng ý Minecraft EULA. Đợi Paper xử lý tick đầu tiên và relay cấp địa chỉ công khai. Java dùng Paper 1.21.4. Đăng nhập Acloud trước khi khởi động để chia sẻ qua play.j2mc.online.",0);
        help("Java và Bedrock","Trong Cấu hình bật Java + Bedrock trước khi khởi động. Java và Bedrock dùng chung thế giới. Bedrock cần tài khoản Xbox và nhập riêng tên miền, cổng được hiển thị. Chỉ dùng phiên bản Bedrock được bản ứng dụng hỗ trợ. Đừng cài thêm Geyser/Floodgate trùng với bộ chuyển đổi tích hợp.",3);
        help("Người chơi và quyền quản trị","Xem danh sách trực tuyến, chạm tên để kick, ban, cấp/thu hồi OP hoặc chỉnh whitelist. OP có quyền quản trị, chỉ cấp cho người tin cậy. Các lệnh có kết quả trong Console. Tên Bedrock thường có dấu chấm ở đầu.",PEOPLE);
        help("TPS và tài nguyên","Mục tiêu là 20 TPS và dưới 50 ms mỗi tick. Xem biểu đồ và chạm để kiểm tra từng mẫu. Giảm tầm nhìn, số người chơi hoặc plugin nặng nếu máy nóng hoặc TPS thấp. RAM Java là heap; Android, runtime và Bedrock còn cần RAM riêng.",PERFORMANCE);
        help("Chạy nền khi mở Minecraft","Cho phép pin không hạn chế trong Cấu hình → Cài đặt chạy nền, bật thông báo và cho phép chạy nền theo hãng điện thoại. Mở Minecraft trên cùng điện thoại có thể làm thiếu RAM hoặc nóng máy. Android vẫn có thể dừng ứng dụng.",3);
        help("Tệp và plugin","Tệp được lưu riêng cho từng máy chủ. Có thể tìm, sắp xếp, xem tệp văn bản và xuất từng tệp khi máy chủ dừng. Cài plugin Bukkit/Spigot/Paper Java tương thích 1.21.4 trong Plugin. Plugin Java có thể truy cập dữ liệu và mạng trong ứng dụng.",FILES);
        help("Sao lưu và khôi phục","Dừng máy chủ, tạo bản sao máy chủ hoặc thế giới rồi Xuất ZIP ra ngoài ứng dụng. Khi nhập ZIP Java/Paper, chọn thay toàn bộ máy chủ hoặc chỉ các thế giới. Một bản sao tự động được tạo trước khôi phục. Có thể liên kết thư mục ngoài và đồng bộ các ZIP mới. World của bản web có thể dùng định dạng khác và không tự chuyển thành world Paper.",BACKUPS);
        help("Tài khoản","Xem thông tin relay, đổi mật khẩu hoặc thu hồi phiên các thiết bị khác. World và plugin vẫn nằm trên điện thoại và không đồng bộ theo tài khoản. Mật khẩu không được lưu, phiên được mã hóa bằng Android Keystore.",ACCOUNT);
        help("Cập nhật ứng dụng","Dừng và sao lưu máy chủ trước khi cập nhật. Cài APK có cùng chữ ký và versionCode cao hơn đè lên ứng dụng hiện tại. Không gỡ app hoặc xóa dữ liệu. Bản test dùng manifest riêng và cần cài thủ công bản stable có code cao hơn để về kênh chính thức.",4);
    }
    private void help(String title,String text,int page) {
        LinearLayout card=section(R.drawable.ic_info,title);ui.add(card,ui.label(text,14,DIM,false),12);
        button(card,"Mở "+ui.pageTitle(page),()->ui.navigate(page),true);
    }
}
