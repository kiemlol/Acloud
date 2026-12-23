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
    private static final int EXPORT_BACKUP=32;
    private final MainActivity ui;
    private final FileManager browser;
    private final ExecutorService reader=Executors.newSingleThreadExecutor();
    private final SharedPreferences picker;
    private int generation;
    private TextView playerSummary, performanceSummary, chartDetail;
    private LinearLayout playerList;
    private String lastNames="";
    private TpsChart chart;
    private boolean lastLive;
    private Account shownAccount;
    ManagementPages(MainActivity ui) {
        this.ui=ui; browser=new FileManager(ui); picker=ui.getSharedPreferences("management-picker",Context.MODE_PRIVATE);
    }
    void close() { browser.close(); generation++; reader.shutdownNow(); }
    void restore(Bundle state) {
        browser.restore(state);
    }
    void save(Bundle state) {
        browser.save(state);
    }
    void show(int tab) {
        generation++; lastLive=live(); shownAccount=ServerService.account;
        if (tab==PEOPLE) players();
        if (tab==PERFORMANCE) performance();
        if (tab==FILES) browser.show();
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
    private File backupDirectory() { return new File(ui.getFilesDir(),"backups/"+ui.currentId()); }
    private void backups() {
        LinearLayout tools=section(R.drawable.ic_archive,"Sao lưu máy chủ");
        ui.tip(tools,"Mỗi ZIP chứa toàn bộ thư mục máy chủ, gồm world, plugin, cấu hình, nhật ký và bộ nhớ đệm. Giữ tối đa 3 bản. Khi tạo thành công bản thứ 4, bản cũ nhất sẽ bị xóa.");
        if (busy.get()) ui.tip(tools,"Cần dừng hẳn máy chủ trước khi sao lưu hoặc khôi phục.");
        else if (ui.managementLocked()) ui.tip(tools,"Đang xử lý… Hãy giữ ứng dụng mở.");
        button(tools,"Sao lưu",this::createBackup,!ui.managementLocked());
        ui.tip(tools,"Tải ZIP về nơi riêng tư trước khi gỡ ứng dụng. ZIP có thể chứa thông tin nhạy cảm của người chơi và plugin.");
        LinearLayout list=section(R.drawable.ic_archive,"Bản sao đã lưu");
        TextView status=ui.label("Đang đọc…",13,DIM,false);
        ui.add(list,status,10);
        int ticket=generation;
        File directory=backupDirectory();
        reader.execute(()->{
            try {
                File[] backups=BackupStore.list(directory);
                File[] legacy=directory.listFiles(f->f.isFile()&&!Files.isSymbolicLink(f.toPath())&&
                    f.getName().matches("(server|world|before-restore)-[0-9]+-[a-f0-9]+[.]zip"));
                ui.runOnUiThread(()->{
                    if(ui.isDestroyed()||ticket!=generation||ui.currentPage()!=BACKUPS) return;
                    status.setText(backups.length==0?"Chưa có bản sao lưu.":backups.length+" / 3 bản · mới nhất trước");
                    for(File file:backups) {
                        ui.rule(list);
                        long stamp=BackupStore.stamp(file);
                        String name="Acloud-"+stamp+".zip";
                        ui.add(list,ui.label(name,15,TEXT,true),12);
                        ui.add(list,ui.label(date(stamp)+"  ·  "+size(file.length()),13,DIM,false),4);
                        LinearLayout actions=ui.box(true);
                        Button save=ui.button("Tải về",SOFT,()->download(file,name));
                        Button restore=ui.button("Khôi phục",SOFT,()->restoreLocal(file));
                        ui.enable(save,!ui.managementLocked());
                        ui.enable(restore,!ui.managementLocked());
                        ui.grow(actions,save,0);ui.grow(actions,restore,8);
                        ImageButton delete=ui.action(R.drawable.ic_trash,"Xóa "+name,RED,()->confirm("Xóa "+name+"?",
                            "Chỉ xóa ZIP này, giữ nguyên máy chủ.",()->ui.managementTask(()->{
                                Files.delete(ServerFiles.resolve(directory,file.getName()).toPath());
                                ui.runOnUiThread(()->ui.toast("Đã xóa bản sao lưu."));
                            })));
                        delete.setEnabled(!ui.managementLocked());actions.addView(delete);ui.add(list,actions,10);
                    }
                    if(legacy!=null&&legacy.length>0) {
                        String[] names=new String[legacy.length];
                        for(int i=0;i<names.length;i++) names[i]=legacy[i].getName();
                        button(list,"Tải ZIP từ phiên bản cũ",()->new AlertDialog.Builder(ui)
                            .setTitle("Bản cũ · chỉ tải về").setItems(names,(d,i)->download(legacy[i],names[i]))
                            .setNegativeButton("Đóng",null).show(),!ui.managementLocked());
                    }
                });
            } catch(IOException failure) {
                ui.runOnUiThread(()->{if(!ui.isDestroyed()&&ticket==generation) status.setText(failure.getMessage());});
            }
        });
    }
    private void createBackup() {
        File server=ui.currentServer(), directory=backupDirectory();
        String id=ui.currentId();
        ui.managementTask(()->{
            if(!ServerService.flushFilesIfStopped(ui,id)) throw new IOException("Hãy dừng hẳn máy chủ.");
            BackupStore.create(server,directory);
            ui.runOnUiThread(()->ui.toast("Đã tạo và kiểm tra ZIP máy chủ."));
        });
    }
    private void restoreLocal(File file) {
        if(ui.managementLocked()) {ui.toast("Hãy dừng hẳn máy chủ trước khi khôi phục.");return;}
        File server=ui.currentServer();
        String id=ui.currentId();
        confirm("Khôi phục bản "+date(BackupStore.stamp(file))+"?",
            "Toàn bộ tệp và thư mục hiện tại, gồm world và plugin, sẽ được thay bằng nội dung ZIP. Không tạo bản sao tự động. Thao tác này không thể hoàn tác.",
            ()->ui.managementTask(()->{
                if(busy.get()||!id.equals(ui.currentId())) throw new IOException("Hãy dừng hẳn máy chủ đã chọn.");
                FileWorkspace files=workspace(ui,id);
                if(files.pending()>0) throw new IOException("Mở Tệp để áp dụng hoặc bỏ thay đổi đang chờ trước khi khôi phục.");
                if(busy.get()) throw new IOException("Hãy dừng hẳn máy chủ trước khi khôi phục.");
                files.settingsPending();
                BackupStore.restore(server,file,()->!busy.get()&&instance==null,ServerService::log);
                applyFileSettings(ui,id,Collections.singleton("server.properties"));
                ui.runOnUiThread(()->ui.toast("Đã thay toàn bộ dữ liệu máy chủ bằng bản sao lưu."));
            }));
    }
    private void download(File file,String name) {
        if(ui.managementLocked()) return;
        picker.edit().clear().putString("profile",ui.currentId()).putString("path",file.getName()).apply();
        ui.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip").putExtra(Intent.EXTRA_TITLE,name),EXPORT_BACKUP);
    }
    boolean result(int request,int result,Intent data) {
        if(browser.result(request,result,data)) return true;
        if(request!=EXPORT_BACKUP) return false;
        if(result!=Activity.RESULT_OK||data==null||data.getData()==null) return true;
        if(!ui.currentId().equals(picker.getString("profile",""))) {ui.toast("Máy chủ đã thay đổi.");return true;}
        Uri uri=data.getData();
        File directory=backupDirectory();
        String relative=picker.getString("path","");
        ui.managementTask(()->{
            try(OutputStream out=ui.getContentResolver().openOutputStream(uri,"wt")) {
                if(out==null) throw new IOException("Không ghi được ZIP.");
                ServerFiles.copy(directory,relative,out);
            }
            ui.runOnUiThread(()->ui.toast("Đã tải bản sao lưu về thiết bị."));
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
        help("Cửa hàng plugin","Trong Plugin, chọn Cửa hàng rồi chọn Modrinth hoặc SpigotMC. Tìm theo tên, kiểm tra trang gốc và các phụ thuộc trước khi cài. Một số plugin yêu cầu tải thủ công. Nếu máy chủ đang chạy, khởi động lại để nạp plugin. Chỉ cài mã bạn tin tưởng.",2);
        help("Tệp và plugin","Tệp được lưu riêng cho từng máy chủ. Mở toàn bộ thư mục, sửa/lưu văn bản, nhập tệp hoặc thư mục từ điện thoại, tải xuống, đổi tên, tạo và xóa. Khi máy chủ đang chạy, thay đổi chờ Khởi động lại; bản trước được giữ trong Thùng rác. Cài plugin Bukkit/Spigot/Paper Java tương thích 1.21.4 trong Plugin. Plugin Java có thể truy cập dữ liệu và mạng trong ứng dụng.",FILES);
        help("Sao lưu và khôi phục","Dừng hẳn máy chủ rồi bấm Sao lưu. Ba ZIP mới nhất được giữ riêng cho máy chủ này. Tải về để giữ lâu hơn. Khôi phục thay toàn bộ thư mục máy chủ và không tạo thêm bản sao.",BACKUPS);
        help("Tài khoản","Xem thông tin relay, đổi mật khẩu hoặc thu hồi phiên các thiết bị khác. World và plugin vẫn nằm trên điện thoại và không đồng bộ theo tài khoản. Mật khẩu không được lưu, phiên được mã hóa bằng Android Keystore.",ACCOUNT);
        help("Cập nhật ứng dụng","Dừng và sao lưu máy chủ trước khi cập nhật. Cài APK có cùng chữ ký và versionCode cao hơn đè lên ứng dụng hiện tại. Không gỡ app hoặc xóa dữ liệu. Bản test dùng manifest riêng và cần cài thủ công bản stable có code cao hơn để về kênh chính thức.",4);
    }
    private void help(String title,String text,int page) {
        LinearLayout card=section(R.drawable.ic_info,title);ui.add(card,ui.label(text,14,DIM,false),12);
        button(card,"Mở "+ui.pageTitle(page),()->ui.navigate(page),true);
    }
}
