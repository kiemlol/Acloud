package online.j2mc.acloud;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static online.j2mc.acloud.ServerService.*;

public final class MainActivity extends Panel {
    private AppUpdates updates;
    private ManagementPages management;
    private final Handler clock=new Handler(Looper.getMainLooper());
    private static final String[] tabs={"Tổng quan","Console","Plugin","Cấu hình","Cài đặt","Người chơi","Hiệu suất","Tệp","Sao lưu","Tài khoản","Hướng dẫn"};
    private static final int[] icons={R.drawable.ic_grid,R.drawable.ic_terminal,R.drawable.ic_plug,R.drawable.ic_sliders,R.drawable.ic_gear,R.drawable.ic_users,R.drawable.ic_pulse,R.drawable.ic_folder,R.drawable.ic_archive,R.drawable.ic_gear,R.drawable.ic_info};
    private ScrollView scroll, terminal;
    private TextView title,state,host,output,bedrockHost;
    private ImageButton copyBedrock;
    private Button restartButton,start,selector;
    private ImageButton create,copy;
    private SharedPreferences prefs;
    private int tab, lastLog=-1;
    private String id;
    private static volatile boolean editing;
    private boolean wasBusy, wasEditing;
    private int cpu, total;
    private Metric threads,heap,disk,tps,players,timer;
    private long storageAt;
    private String lastState;
    private void menu() {
        Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);
        LinearLayout panel=box(false); pad(panel,16,22);
        panel.setBackgroundColor(0xff15161d);
        LinearLayout brand=box(true);
        ImageView logo=new ImageView(this); logo.setImageResource(R.drawable.ic_launcher);
        brand.addView(logo,dp(36),dp(36));
        grow(brand,label("Acloud",24,TEXT,true),9);
        brand.addView(action(R.drawable.ic_menu,"Đóng trình đơn",DIM,dialog::dismiss));
        add(panel,brand,0);
        for (int page:new int[]{0,1,5,6,3,2,7,8,9,10,4}) {
            if (page==0 || page==3) {
                TextView group=label(page==0?"MÁY CHỦ":"QUẢN LÝ",11,DIM,true);
                group.setLetterSpacing(0.12f); pad(group,12,6); add(panel,group,22);
            }
            boolean selected=tab==page;
            Button item=button(tabs[page],0,()->{dialog.dismiss();draw(page);});
            item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            int color=selected?LILAC:0xffc0c1d2;
            item.setTextColor(color); decorate(item,icons[page],color);
            item.setCompoundDrawablePadding(dp(13));
            if (selected) style(item,0xff302747,10,0xff40315f);
            add(panel,item,5);
        }
        TextView profile=label(account==null?"Trên thiết bị này":account.user,14,TEXT,true);
        decorate(profile,R.drawable.ic_server,LILAC); add(panel,profile,42);
        add(panel,label("panel.j2mc.online",12,DIM,false),7);
        if (!locked()) add(panel,button(account==null?"Đăng nhập Acloud":"Đăng xuất",SOFT,()->{
            dialog.dismiss(); if (account==null) login(); else logout();
        }),14);
        ScrollView list=new ScrollView(this); list.addView(panel);
        dialog.setContentView(list);
        Window w=dialog.getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xff15161d));
        w.setGravity(Gravity.LEFT);
        w.setLayout(dp(Math.min(288,width()-42)),-1);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setDimAmount(0.58f); dialog.setCanceledOnTouchOutside(true);
        dialog.show();
    }
    @Override public void onBackPressed() {
        if (tab!=0) draw(0); else super.onBackPressed();
    }
    private void error(Exception e) {
        log(e.toString());
        toast(e.getMessage()==null?"Xem Console để biết thêm.":e.getMessage());
    }
    private String key(String option) { return id+"."+option; }
    private String name() { return prefs.getString(key("name"),"myserver"); }
    private int value(String k,int fallback) { return prefs.getInt(key(k),fallback); }
    private boolean crossplay() { return prefs.getBoolean(key("bedrock"),false); }
    private boolean locked() { return busy.get() || editing; }
    private int ram() { return value("ram",total>=5600?1536:1024); }
    private int cores() { return Math.min(cpu,value("cores",Math.min(cpu,2))); }
    private File plugins() { return new File(folder(this,id),"plugins"); }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs=getSharedPreferences("profiles",MODE_PRIVATE);
        id=prefs.getString("current","main");
        total=(int)(memory().totalMem>>20);
        cpu=Math.max(1,Runtime.getRuntime().availableProcessors());
        LinearLayout root=box(false);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i.consumeSystemWindowInsets();
        });
        LinearLayout top=box(true);
        top.setPadding(dp(6),dp(12),dp(14),dp(12));
        top.addView(action(R.drawable.ic_menu,"Mở trình đơn",DIM,this::menu));
        title=label("",width()<=400?17:19,TEXT,true);
        single(title); grow(top,title,4);
        selector=button("",CARD,this::selectServer);
        single(selector); selector.setMaxWidth(dp(Math.max(86,width()/3)));
        selector.setTextSize(13); selector.setTextColor(0xffdcddea);
        selector.setCompoundDrawables(null,null,glyph(R.drawable.ic_down,DIM,18),null);
        selector.setCompoundDrawablePadding(dp(6));
        inline(top,selector,5);
        create=action(R.drawable.ic_plus,"Tạo máy chủ",TEXT,()->rename(true));
        style(create,SOFT,9,0xff353640); create.setMinimumHeight(dp(44));
        inline(top,create,8);
        add(root,top,0);
        body=box(false);
        body.setPadding(dp(14),0,dp(14),dp(25));
        scroll=new ScrollView(this);
        scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        management=new ManagementPages(this);
        management.restore(saved);
        updates=new AppUpdates(this,saved);
        draw(saved==null?0:saved.getInt("tab"));
        if (saved==null) updates.check(false);
        if (account==null && !locked()) background(()->{
            try { account=new AccountStore(this).load(); }
            catch(Exception e) {
                new AccountStore(this).clear();
                runOnUiThread(()->toast("Không đọc được phiên đã lưu. Hãy đăng nhập lại."));
            }
        });
    }
    @Override public void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("tab",tab); updates.save(b); management.save(b); }
    @Override public void onResume() { super.onResume(); updates.resume(); if (tab==3 || tab==7) draw(tab); clock.post(tick); }
    @Override public void onPause() { updates.pause(); clock.removeCallbacks(tick); super.onPause(); }
    @Override public void onDestroy() { updates.close(); management.close(); super.onDestroy(); }
    boolean canInstall() { return !locked() && instance==null && !updates.installing(); }
    private final Runnable tick=new Runnable() {
        public void run() {
            if ((wasBusy!=busy.get() || wasEditing!=editing) && tab!=1) draw(tab);
            update();
            clock.postDelayed(this,700);
        }
    };
    private void draw(int page) {
        page=Math.max(0,Math.min(tabs.length-1,page));
        tab=page;
        wasBusy=busy.get();
        wasEditing=editing;
        body.removeAllViews();
        lastState=null;
        title.setText(tabs[page]);
        selector.setText(name());
        enable(selector,!locked()); enable(create,!locked());
        if (page==0) home();
        if (page==1) consolePage();
        if (page==2) pluginPage();
        if (page==3) settings();
        if (page==4) updates.settings();
        if (page>=5) management.show(page);
        update();
        scroll.scrollTo(0,0);
    }
    private ActivityManager.MemoryInfo memory() {
        ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(m);
        return m;
    }
    private String elapsed() {
        long n=since==0 ? 0 : (SystemClock.elapsedRealtime()-since)/1000;
        return String.format(Locale.ROOT,"%02d:%02d:%02d",n/3600,n/60%60,n%60);
    }
    private void update() {
        if (management!=null) management.update();
        enable(selector,!locked()); enable(create,!locked());
        if (tab==0) {
            boolean live=since!=0;
            String shown=editing?"Đang xử lý":status;
            if (!shown.equals(lastState)) {
                lastState=shown;
                boolean warning=shown.startsWith("Lỗi") || shown.contains("nối lại") || shown.contains("dừng") && locked();
                boolean running=live && !warning;
                state.setText("●  "+shown);
                state.setTextColor(running?0xff6aecc6:locked()||warning?0xffffcf8f:0xffd5d6e2);
                state.setBackground(shape(running?0xff153a37:locked()||warning?0xff493443:0xed323144,20,0x15ffffff));
            }
            String addr=address;
            host.setText((crossplay()?"Java · ":"")+(addr.isEmpty()?"Có sau khi khởi động":addr));
            host.setTextColor(addr.isEmpty()?DIM:0xffd0bbff);
            host.setTypeface(addr.isEmpty()?Typeface.DEFAULT:Typeface.MONOSPACE);
            enable(copy,!addr.isEmpty());
            if (bedrockHost!=null) {
                String bed=bedrockAddress;
                boolean local=bed.startsWith("127.0.0.1:");
                String message=live?"Đang nối relay…":"Có sau khi khởi động";
                if (!bed.isEmpty()) message=bed.replace(":", "  ·  Cổng ")+(local?" (trên máy)":"");
                bedrockHost.setText("Bedrock · "+message);
                enable(copyBedrock,!bed.isEmpty());
            }
            enable(start,!editing && (!busy.get() || instance!=null && (!instance.stopping||instance.restarting())));
            if(restartButton!=null)enable(restartButton,live&&instance!=null&&!instance.stopping);
            updateMetrics(live);
        }
        if ((tab==0 || tab==1) && lastLog!=logVersion) {
            lastLog=logVersion;
            String lines=console();
            boolean atEnd=!terminal.canScrollVertically(1);
            output.setText(lines.isEmpty()?"Đã chọn "+name()+".\nSẵn sàng khởi động trên thiết bị này.":lines);
            if (atEnd) {
                ScrollView current=terminal;
                current.post(()->current.scrollTo(0,current.getChildAt(0).getHeight()));
            }
        }
    }
    private void updateMetrics(boolean live) {
        Readings sample=currentReadings();
        String unknown=live?"—":"0";
        int cap=value("players",6);
        heap.set(sample==null?unknown:String.valueOf(sample.heap)," / "+ram()+" MiB",
            sample==null?0:sample.heap/(double)ram());
        players.set(sample==null?unknown:String.valueOf(sample.players)," / "+cap,
            sample==null?0:sample.players/(double)cap);
        tps.set(sample==null?"—":String.format(Locale.ROOT,"%.1f",sample.tps),
            " / 20",sample==null?0:sample.tps/20);
        timer.set(elapsed(),"",0);
        timer.caption.setText(live?"Từ "+android.text.format.DateFormat.format("HH:mm:ss",
            System.currentTimeMillis()-SystemClock.elapsedRealtime()+since):"Chưa hoạt động");
        long now=SystemClock.elapsedRealtime();
        if (now>=storageAt) {
            storageAt=now+15000;
            File f=getFilesDir();
            long size=f.getTotalSpace(),used=size-f.getUsableSpace();
            double gib=1073741824.0;
            disk.set(size==0?"—":String.format(Locale.ROOT,"%.1f",used/gib),
                String.format(Locale.ROOT," GiB / %.1f GiB",size/gib),size==0?0:used/(double)size);
        }
    }
    private void home() {
        LinearLayout panel=surface(); add(body,panel,0);
        LinearLayout hero=box(false); hero.setBackground(landscape()); pad(hero,width()<355?12:18,18);
        add(panel,hero,0);
        state=label("",12,TEXT,true); pad(state,12,6);
        hero.addView(state,-2,-2);
        LinearLayout nameRow=box(true);
        TextView server=label(name(),24,TEXT,true); single(server);
        server.setMaxWidth(dp((int)(width()*0.65)));
        nameRow.addView(server);
        ImageButton edit=action(R.drawable.ic_edit,"Đổi tên",0xffcbc5e3,()->rename(false));
        enable(edit,!locked()); nameRow.addView(edit);
        add(hero,nameRow,6);
        LinearLayout version=box(true);
        View block=new View(this);
        GradientDrawable grass=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xff89cd67,0xff89cd67,0xff52893d,0xffaf714d,0xffaf714d,0xffaf714d,0xff5c3829});
        grass.setCornerRadius(dp(3)); block.setBackground(grass);
        version.addView(block,dp(16),dp(16));
        inline(version,label("Minecraft Java",13,0xffeee9ff,false),7);
        TextView build=label("Paper 1.21.4",12,TEXT,false);
        build.setBackground(shape(0x22ffffff,5,0)); pad(build,6,2); inline(version,build,7);
        add(hero,version,2);
        add(hero,label(cores()+" luồng CPU · "+ram()+" MiB RAM",12,0xffe5dff9,false),5);
        LinearLayout actions=box(true);
        boolean active=busy.get();
        start=button(active?"Dừng":"Khởi động",active?0xff472532:ACCENT,()->{
            if (busy.get()) {
                if (instance!=null) instance.stopServer();
            } else launch();
        });
        if (active) { style(start,0xff472532,9,0xff67313e); start.setTextColor(RED); }
        decorate(start,active?R.drawable.ic_stop:R.drawable.ic_play,active?RED:TEXT);
        Button settings=button(active?"Khởi động lại":"Cấu hình",0xb636334b,()->{if(active)requestRestart();else draw(3);});
        restartButton=active?settings:null;
        style(settings,0xbb373346,9,0x46ffffff);
        decorate(settings,active?R.drawable.ic_restart:R.drawable.ic_gear,TEXT);
        for (Button b:new Button[]{start,settings}) {
            b.setTextSize(13); pad(b,width()<360?8:12,8);
            inline(actions,b,b==start?0:8);
        }
        add(hero,actions,20);
        LinearLayout row=box(true); row.setPadding(dp(13),dp(5),dp(6),dp(5));
        row.addView(icon(R.drawable.ic_globe,DIM,19));
        host=label("",13,LILAC,false); host.setTextIsSelectable(true);
        grow(row,host,8);
        copy=action(R.drawable.ic_copy,"Sao chép địa chỉ",0xffd5cdff,()->{
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Minecraft",address));
            toast("Đã sao chép địa chỉ.");
        });
        row.addView(copy); rule(panel); add(panel,row,0);
        bedrockHost=null;
        if (crossplay()) {
            LinearLayout bed=box(true);
            bed.setPadding(dp(13),dp(5),dp(6),dp(5));
            bed.addView(icon(R.drawable.ic_server,MINT,19));
            bedrockHost=label("",13,MINT,false);
            bedrockHost.setTextIsSelectable(true); grow(bed,bedrockHost,8);
            copyBedrock=action(R.drawable.ic_copy,"Sao chép địa chỉ Bedrock",MINT,()->{
                String addr=bedrockAddress;
                if (addr.isEmpty()) return;
                getSystemService(ClipboardManager.class).setPrimaryClip(
                    ClipData.newPlainText("Minecraft Bedrock",addr.split(":",2)[0]));
                toast("Đã chép tên máy chủ. Nhập riêng cổng "+addr.split(":",2)[1]+" trong Bedrock.");
            });
            bed.addView(copyBedrock); rule(panel); add(panel,bed,0);
        }
        threads=new Metric(R.drawable.ic_cpu,CYAN,"CPU đã chọn",true);
        threads.set(String.valueOf(cores())," / "+cpu+" luồng",cores()/(double)cpu);
        heap=new Metric(R.drawable.ic_ram,0xffa992ff,"RAM đang dùng",true);
        disk=new Metric(R.drawable.ic_disk,PINK,"Lưu trữ chung",true);
        tps=new Metric(R.drawable.ic_pulse,MINT,"Hiệu suất TPS",true);
        players=new Metric(R.drawable.ic_users,BLUE,"Người chơi",true);
        timer=new Metric(R.drawable.ic_clock,GOLD,"Thời gian chạy",false);
        pair(threads,heap); pair(disk,tps); pair(players,timer); storageAt=0;
        consolePage();
        LinearLayout connection=card(), line=box(true);
        heading(line,R.drawable.ic_globe,account==null?"Chơi trên thiết bị":"Relay · "+account.user);
        add(connection,line,0);
        tip(connection,account==null?"Đăng nhập trước khi khởi động để chia sẻ máy chủ qua play.j2mc.online.":"Máy chủ dùng địa chỉ relay riêng. Tên trùng được thêm số ở cuối.");
        if (!locked()) add(connection,button(account==null?"Đăng nhập Acloud":"Đăng xuất",SOFT,
            ()->{ if (account==null) login(); else logout(); }),14);
        tip(body,"RAM hiển thị phần heap của Java. Lưu trữ chung tính cả dữ liệu khác trên thiết bị.");
        tip(body,"Android có thể dừng máy chủ khi quá nóng hoặc thiếu RAM. Hãy dừng máy chủ trước khi đóng ứng dụng.");
    }
    void requestRestart(){
        ServerService current=instance;
        if(current==null||since==0||current.stopping){toast("Máy chủ chưa sẵn sàng để khởi động lại.");return;}
        current.restartServer();
    }
    private void launch() {
        if (locked()) return;
        if (!prefs.getBoolean("eula-1.21.4",false)) {
            new AlertDialog.Builder(this).setTitle("Trước lần chạy đầu tiên")
                .setMessage("Ứng dụng tải khoảng 220 MB gồm Java 21, Paper và máy chủ Minecraft. Nên dùng Wi-Fi và còn trống ít nhất 2 GiB. Chỉ tiếp tục nếu bạn đồng ý với Minecraft EULA.")
                .setNeutralButton("Xem EULA",(d,w)->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://aka.ms/MinecraftEULA"))))
                .setNegativeButton("Hủy",null).setPositiveButton("Tôi đồng ý",(d,w)->{
                    prefs.edit().putBoolean("eula-1.21.4",true).apply(); launch();
                }).show();
            return;
        }
        if (Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=0 &&
                !prefs.getBoolean("asked",false)) {
            prefs.edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},8); return;
        }
        if (memory().availMem/1048576 < ram()+384L) {
            new AlertDialog.Builder(this).setTitle("RAM khả dụng thấp").setMessage("Hãy giảm heap trong Cấu hình hoặc đóng ứng dụng khác để tránh bị Android dừng máy chủ.")
                .setNegativeButton("Quay lại",null).setPositiveButton("Vẫn chạy",(d,w)->startPaper()).show();
        } else startPaper();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants) {
        super.onRequestPermissionsResult(request,permissions,grants);
        if (request==8) launch();
    }
    private boolean batteryUnrestricted() {
        return getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
    }
    private void backgroundSettings() {
        try {
            Intent intent=batteryUnrestricted()
                ?new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:"+getPackageName()))
                :new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:"+getPackageName()));
            startActivity(intent);
        } catch(ActivityNotFoundException e) {
            try { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:"+getPackageName()))); }
            catch(ActivityNotFoundException missing) { toast("Mở cài đặt hệ thống và cho phép Acloud chạy nền."); }
        }
    }
    private void startPaper() {
        if (!batteryUnrestricted() && !prefs.getBoolean("background-explained",false)) {
            new AlertDialog.Builder(this).setTitle("Cho phép máy chủ chạy nền")
                .setMessage("Để máy chủ tiếp tục chạy khi về màn hình chính, mở Minecraft hoặc tắt màn hình, hãy cho phép Acloud sử dụng pin không hạn chế. Sau khi cấp quyền, quay lại bấm Khởi động. Bạn có thể chỉnh lại trong Cấu hình.")
                .setNegativeButton("Để sau",(d,w)->{
                    prefs.edit().putBoolean("background-explained",true).apply(); startPaperNow();
                }).setPositiveButton("Mở cài đặt",(d,w)->{
                    prefs.edit().putBoolean("background-explained",true).apply(); backgroundSettings();
                }).show();
            return;
        }
        startPaperNow();
    }
    private void startPaperNow() {
        if (updates.installing() || !busy.compareAndSet(false,true)) return;
        synchronized(logs) { logs.setLength(0); logVersion++; }
        try {
            startForegroundService(new Intent(this,ServerService.class).putExtra("id",id).putExtra("name",name())
                .putExtra("public",account!=null).putExtra("eula",prefs.getBoolean("eula-1.21.4",false))
                .putExtra("ram",ram()).putExtra("cores",cores()).putExtra("players",value("players",6))
                .putExtra("bedrock",crossplay()).putExtra("view",value("view",4)));
        } catch(Exception e) { busy.set(false); error(e); }
        draw(0);
    }
    private void consolePage() {
        LinearLayout panel=surface();
        add(body,panel,tab==0?12:0);
        LinearLayout bar=box(true);
        bar.setPadding(dp(16),dp(4),dp(5),dp(4));
        heading(bar,R.drawable.ic_terminal,"Console");
        bar.addView(action(R.drawable.ic_trash,"Xóa nhật ký trên màn hình",DIM,()->{
            synchronized(logs) { logs.setLength(0); logVersion++; }
            update(); output.setText("");
        }));
        bar.addView(action(R.drawable.ic_expand,tab==0?"Mở rộng Console":"Thu nhỏ Console",DIM,()->draw(tab==0?1:0)));
        add(panel,bar,0); rule(panel);
        terminal=new ScrollView(this);
        terminal.setOnTouchListener((v,e)->{
            if (v.canScrollVertically(1) || v.canScrollVertically(-1))
                v.getParent().requestDisallowInterceptTouchEvent(true);
            return false;
        });
        output=label("",12,0xffc7c6d7,false); output.setTypeface(Typeface.MONOSPACE);
        output.setTextIsSelectable(true); pad(output,15,12);
        terminal.addView(output);
        int height=getResources().getConfiguration().screenHeightDp;
        panel.addView(terminal,-1,dp(tab==0?185:Math.max(220,height-242)));
        lastLog=-1;
        rule(panel);
        LinearLayout row=box(true);
        row.setPadding(dp(12),dp(4),dp(6),dp(4));
        row.addView(icon(R.drawable.ic_right,LILAC,18));
        EditText input=field("Nhập lệnh máy chủ…",false);
        input.setBackground(null); pad(input,7,8);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        grow(row,input,0);
        Runnable send=()->{
            String cmd=input.getText().toString().trim().replaceFirst("^/","");
            if (instance==null || since==0) { toast("Máy chủ chưa sẵn sàng."); return; }
            if (cmd.isEmpty() || cmd.contains("\n") || cmd.contains("\r")) return;
            instance.send(cmd); input.setText("");
        };
        input.setOnEditorActionListener((v,a,e)->{send.run();return true;});
        row.addView(action(R.drawable.ic_send,"Gửi lệnh",LILAC,send)); add(panel,row,0);
    }
    private void pluginPage() {
        File[] files=plugins().listFiles(f->f.isFile() && f.getName().matches("(?i).+[.]jar([.]off)?"));
        LinearLayout panel=card(), heading=box(true);
        heading(heading,R.drawable.ic_plug,"Plugin máy chủ");
        TextView count=label(String.valueOf(files==null?0:files.length),13,LILAC,true);
        count.setBackground(shape(0xff302747,8,0)); pad(count,10,4);
        heading.addView(count); add(panel,heading,0);
        TextView path=label(name()+"  /  plugins",13,LILAC,false);
        decorate(path,R.drawable.ic_folder,LILAC);
        add(panel,path,14);
        Button installer=button("Cài plugin từ tệp .jar",ACCENT,this::installPlugin);
        decorate(installer,R.drawable.ic_upload,TEXT);
        enable(installer,!locked()); add(panel,installer,18);
        tip(panel,locked()?"Dừng máy chủ trước khi chỉnh sửa plugin.":"Chọn plugin Paper hoặc Spigot tương thích với 1.21.4. Tối đa 128 MiB mỗi tệp.");
        if (files==null || files.length==0) {
            LinearLayout empty=card(); empty.setGravity(Gravity.CENTER_HORIZONTAL); pad(empty,24,30);
            empty.addView(tile(R.drawable.ic_plug,LILAC,46));
            TextView text=label("Chưa có plugin",17,TEXT,true);
            text.setGravity(Gravity.CENTER); add(empty,text,14);
            text=label("Plugin bạn cài sẽ xuất hiện ở đây. Bạn có thể bật, tắt hoặc gỡ từng tệp.",13,DIM,false);
            text.setGravity(Gravity.CENTER); add(empty,text,8);
            return;
        }
        Arrays.sort(files,Comparator.comparing(File::getName));
        for (File file:files) {
            boolean off=file.getName().endsWith(".off");
            LinearLayout row=card();
            TextView filename=label(file.getName().replaceFirst("[.]off$",""),15,TEXT,true);
            decorate(filename,R.drawable.ic_document,BLUE); add(row,filename,0);
            add(row,label((off?"Đã tắt":"Đã cài")+"  ·  "+Math.max(1,file.length()/1024)+" KiB",13,off?DIM:MINT,false),6);
            if (locked()) continue;
            LinearLayout pair=box(true);
            grow(pair,button(off?"Bật":"Tắt",0xff343043,()->{
                if (locked()) return;
                String target=off?file.getName().replaceFirst("[.]off$",""):file.getName()+".off";
                try { Files.move(file.toPath(),new File(file.getParentFile(),target).toPath()); draw(2); }
                catch(Exception e) { error(e); }
            }),0);
            grow(pair,button("Gỡ",0xff502937,()->new AlertDialog.Builder(this).setTitle("Gỡ plugin?")
                .setMessage("Xóa "+file.getName()+" và giữ thư mục dữ liệu của plugin.")
                .setNegativeButton("Hủy",null).setPositiveButton("Gỡ",(d,w)->{
                    if (locked()) return;
                    if (!file.delete()) toast("Không thể gỡ tệp.");
                    draw(2);
                }).show()),9);
            add(row,pair,12);
        }
    }
    private void installPlugin() {
        if (locked()) return;
            new AlertDialog.Builder(this).setTitle("Chỉ cài mã bạn tin tưởng")
                .setMessage("Plugin Java có quyền đọc, sửa hoặc xóa dữ liệu các máy chủ trong ứng dụng và truy cập mạng. Hãy kiểm tra nguồn và phiên bản trước khi cài.")
                .setNegativeButton("Hủy",null).setPositiveButton("Chọn tệp",(d,w)->{
                    prefs.edit().putString("picker",id).apply();
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),9);
                }).show();
    }
    String currentId() { return id; }
    File currentServer() { return folder(this,id); }
    int currentPage() { return tab; }
    String pageTitle(int page) { return tabs[page]; }
    int selectedRam() { return ram(); }
    int selectedCores() { return cores(); }
    String serverElapsed() { return elapsed(); }
    boolean managementLocked() { return locked(); }
    void showLogin() { login(); }
    void showLogout() { logout(); }
    void navigate(int page) { draw(page); }
    void redraw() { draw(tab); }
    void restoreGameSettings(File server) throws IOException {
        java.util.Properties properties=new java.util.Properties();
        File file=new File(server,"server.properties");
        if (!file.isFile()) return;
        try (InputStream in=new FileInputStream(file)) {properties.load(in);}
        SharedPreferences.Editor editor=prefs.edit();
        for (String[] item:new String[][]{{"max-players","players","1","32"},{"view-distance","view","2","12"}}) {
            try {
                int value=Integer.parseInt(properties.getProperty(item[0],""));
                editor.putInt(key(item[1]),Math.max(Integer.parseInt(item[2]),Math.min(Integer.parseInt(item[3]),value)));
            } catch(NumberFormatException ignored) {}
        }
        editor.apply();
    }
    void managementTask(Task task) {
        final String selected=id;
        final long deadline=SystemClock.elapsedRealtime()+60000;
        new Runnable() {
            public void run() {
                if (isDestroyed()) return;
                if (!selected.equals(id)) { toast("Máy chủ đã thay đổi. Hãy chọn lại thao tác."); return; }
                if (busy.get()) { toast("Hãy dừng máy chủ trước khi thay đổi dữ liệu hoặc tài khoản."); return; }
                if (editing) {
                    if (SystemClock.elapsedRealtime()<deadline) clock.postDelayed(this,250);
                    else toast("Thao tác trước chưa xong. Hãy thử lại sau.");
                    return;
                }
                background(task);
            }
        }.run();
    }
    interface Task { void run() throws Exception; }
    private void background(Task work) {
        if (locked()) return;
        editing=true;
        draw(tab);
        io.execute(()->{
            try { synchronized(FileWorkspace.class) { work.run(); } }
            catch(Exception e) { runOnUiThread(()->error(e)); }
            finally { runOnUiThread(()->{editing=false; if (!isDestroyed()) draw(tab);}); }
        });
    }
    @Override protected void onActivityResult(int request,int code,Intent data) {
        super.onActivityResult(request,code,data);
        if (updates.result(request,code)) return;
        if (management.result(request,code,data)) return;
        if (request==10 && code==RESULT_OK && data!=null && data.getData()!=null && !locked()
                && id.equals(prefs.getString("picker",""))) {
            Uri uri=data.getData();
            File server=folder(this,id);
            toast("Đang sao lưu, hãy giữ ứng dụng mở.");
            background(()->{
                try (OutputStream out=getContentResolver().openOutputStream(uri,"wt")) {
                    if (out==null) throw new IOException("Không thể ghi tệp.");
                    flushFilesIfStopped(this,id);
                    FilesHelper.backup(server,out);
                }
                runOnUiThread(()->toast("Đã xuất bản sao lưu ZIP."));
            });
            return;
        }
        if (request!=9 || code!=RESULT_OK || data==null || data.getData()==null || locked() ||
                !id.equals(prefs.getString("picker",""))) return;
        Uri uri=data.getData();
        File dir=plugins();
        background(()->{
            String filename;
            try (Cursor cursor=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)) {
                if (cursor==null || !cursor.moveToFirst()) throw new IOException("Không đọc được tên tệp.");
                filename=cursor.getString(0);
            }
            try (InputStream in=getContentResolver().openInputStream(uri)) {
                if (in==null) throw new IOException("Không mở được tệp.");
                flushFilesIfStopped(this,id);
                FilesHelper.install(dir,filename,in);
            }
            runOnUiThread(()->toast("Đã cài "+filename));
        });
    }
    private LinearLayout form() {
        LinearLayout panel=box(false);
        panel.setPadding(dp(24),dp(8),dp(24),0);
        return panel;
    }
    private void login() {
        LinearLayout form=form();
        EditText user=field("Tên đăng nhập",false), pass=field("Mật khẩu",true);
        pass.setSaveEnabled(false);
        add(form,user,0); add(form,pass,8);
        tip(form,"Phiên đăng nhập được lưu mã hóa trên thiết bị. Ứng dụng không lưu mật khẩu.");
        new AlertDialog.Builder(this).setTitle("Đăng nhập Acloud").setView(form).setNegativeButton("Hủy",null)
            .setPositiveButton("Đăng nhập",(d,w)->{
                String login=user.getText().toString().trim().toLowerCase(Locale.ROOT);
                String secret=pass.getText().toString();
                pass.setText("");
                background(()->{
                    Account next=Account.login(login,secret);
                    try { new AccountStore(this).save(next); }
                    catch(Exception e) {
                        try { next.logout(); } catch(Exception ignored) {}
                        throw new IOException("Không lưu được phiên đăng nhập. Hãy thử lại.");
                    }
                    account=next;
                });
            }).show();
    }
    private void logout() {
        background(()->{
            new AccountStore(this).clear();
            Account old=account; account=null;
            if (old!=null) old.logout();
        });
    }
    private void selectServer() {
        if (locked()) return;
        ArrayList<String> ids=new ArrayList<>(prefs.getStringSet("servers",Collections.singleton("main")));
        Collections.sort(ids);
        String[] options=new String[ids.size()+1];
        for (int i=0;i<ids.size();i++) options[i]=prefs.getString(ids.get(i)+".name","myserver");
        options[ids.size()]="＋  Tạo máy chủ";
        new AlertDialog.Builder(this).setTitle("Máy chủ trên thiết bị").setItems(options,(d,index)->{
            if (index==ids.size()) rename(true);
            else {
                id=ids.get(index); prefs.edit().putString("current",id).apply();
                synchronized(logs) { logs.setLength(0); logVersion++; }
                status="Đã dừng"; history.clear(); draw(0);
            }
        }).show();
    }
    private void rename(boolean create) {
        LinearLayout form=form();
        EditText input=field("Ví dụ smile",false);
        if (!create) input.setText(name());
        add(form,input,0); tip(form,"Dùng chữ a–z, số hoặc dấu gạch nối. Dữ liệu mỗi máy chủ lưu riêng trên thiết bị.");
        new AlertDialog.Builder(this).setTitle(create?"Tạo máy chủ":"Đổi tên máy chủ").setView(form)
            .setNegativeButton("Hủy",null).setPositiveButton("Lưu",(d,w)->{
                String value=input.getText().toString().trim().toLowerCase(Locale.ROOT);
                if (value.length()>32 || !value.matches("[a-z0-9]+(-[a-z0-9]+)*")) {toast("Tên không hợp lệ.");return;}
                Set<String> ids=new HashSet<>(prefs.getStringSet("servers",Collections.singleton("main")));
                if (create) {
                    id=UUID.randomUUID().toString(); ids.add(id);
                    synchronized(logs) { logs.setLength(0); logVersion++; }
                    status="Đã dừng"; history.clear();
                }
                prefs.edit().putStringSet("servers",ids).putString(key("name"),value).putString("current",id).apply();
                draw(0);
            }).show();
    }
    private void choice(LinearLayout form,String title,String k,int initial,int min,int max,int step,String suffix) {
        TextView description=label(title,13,0xffd0d2de,false);
        int icon=k.equals("cores")?R.drawable.ic_cpu:k.equals("ram")?R.drawable.ic_ram:
            k.equals("players")?R.drawable.ic_users:R.drawable.ic_grid;
        decorate(description,icon,k.equals("cores")?CYAN:k.equals("ram")?LILAC:k.equals("players")?BLUE:MINT);
        add(form,description,18);
        ArrayList<String> choices=new ArrayList<>();
        for (int i=min;i<=max;i+=step) choices.add(i+suffix);
        Spinner spinner=new Spinner(this);
        spinner.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,choices));
        spinner.setSelection(Math.max(0,Math.min(choices.size()-1,(initial-min)/step)));
        spinner.setEnabled(!locked());
        spinner.setMinimumHeight(dp(48));
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> a,View v,int position,long row) {
                if (!locked() && tab==3 && spinner.isAttachedToWindow()) prefs.edit().putInt(key(k),min+position*step).apply();
            }
            public void onNothingSelected(AdapterView<?> a) {}
        });
        LinearLayout field=box(true);
        field.setBackground(shape(INPUT,9,0xff353640));
        grow(field,spinner,4);
        add(form,field,6);
    }
    private void settings() {
        LinearLayout background=card();
        add(background,label("Chạy nền",17,TEXT,true),0);
        tip(background,batteryUnrestricted()
            ?"Đã được miễn tối ưu pin. Nếu máy vẫn dừng khi chuyển ứng dụng, hãy cho phép hoạt động nền trong cài đặt của điện thoại."
            :"Tối ưu pin có thể làm giảm TPS và ngắt relay khi về màn hình chính hoặc mở Minecraft.");
        add(background,button("Cài đặt chạy nền",SOFT,this::backgroundSettings),10);

        LinearLayout mode=card(), row=box(true);
        heading(row,R.drawable.ic_globe,"Java + Bedrock");
        Switch toggle=new Switch(this);
        toggle.setContentDescription("Chơi chung Java và Bedrock");
        toggle.setChecked(crossplay());
        toggle.setEnabled(!locked());
        toggle.setMinimumHeight(dp(40));
        row.addView(toggle); add(mode,row,0);
        TextView details=label("",13,DIM,false);
        add(mode,details,7);
        Runnable explain=()->details.setText(!toggle.isChecked()
            ?"Chỉ Java. Bật để chơi chung thế giới với Bedrock. Lần đầu cần tải ViaVersion."
            :"Bedrock cần đăng nhập Xbox. "+(account==null?"Đăng nhập Acloud trước khi chạy để cấp cổng công khai."
                :account.bedrock?"Xem địa chỉ và cổng riêng trên trang Tổng quan khi máy chủ chạy."
                :"Relay chưa bật cổng Bedrock. Chỉ hỗ trợ Bedrock trên thiết bị này.")
                +" Dùng thêm RAM ngoài heap Java. Hãy tắt Geyser, Floodgate và ViaVersion tự cài.");
        toggle.setOnCheckedChangeListener((v,on)->{
            if (locked()) return;
            prefs.edit().putBoolean(key("bedrock"),on).apply();
            explain.run();
        });
        explain.run();
        LinearLayout form=card();
        LinearLayout line=box(true);
        heading(line,R.drawable.ic_server,name());
        if (!locked()) line.addView(action(R.drawable.ic_edit,"Đổi tên",DIM,()->rename(false)));
        add(form,line,0);
        rule(form);
        choice(form,"CPU · "+cpu+" luồng khả dụng","cores",cores(),1,cpu,1," luồng");
        choice(form,"Heap Java · RAM thiết bị "+total+" MiB","ram",ram(),768,Math.max(1024,Math.min(6144,total/2)),256," MiB");
        tip(form,"CPU là số luồng báo cho JVM. Ngoài heap, Java còn dùng thêm RAM.");
        form=card();
        line=box(true); heading(line,R.drawable.ic_sliders,"Trò chơi"); add(form,line,0);
        choice(form,"Người chơi tối đa","players",value("players",6),1,32,1,"");
        choice(form,"Khoảng cách hiển thị","view",value("view",4),2,12,1," chunk");

        tip(body,locked()?"Dừng máy chủ để chỉnh cấu hình.":"Cấu hình được lưu tự động riêng cho máy chủ này.");
        if (!locked() && folder(this,id).isDirectory()) {
            Button backup=button("Xuất bản sao lưu ZIP",SOFT,()->{
                prefs.edit().putString("picker",id).apply();
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name()+"-backup.zip"),10);
            });
            decorate(backup,R.drawable.ic_archive,LILAC); add(body,backup,15);
            tip(body,"ZIP có dữ liệu người chơi và cấu hình plugin. Hãy lưu ở nơi riêng tư.");
        }
        tip(body,"Thế giới nằm trên thiết bị này. Gỡ ứng dụng hoặc xóa dữ liệu ứng dụng sẽ xóa cả thế giới và plugin.");
    }
}
