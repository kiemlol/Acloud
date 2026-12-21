package online.j2mc.acloud;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static online.j2mc.acloud.ServerService.*;

public final class MainActivity extends Activity {
    private static final int BG=0xff101116, CARD=0xff1b1c25, TEXT=0xfff5f4fc, DIM=0xffabaec1,
        ACCENT=0xff8158eb, LILAC=0xffc6b0ff, MINT=0xff69e7c2, RED=0xffffa4b6;
    private final Handler clock=new Handler(Looper.getMainLooper());
    private static final String[] tabs={"Tổng quan","Console","Plugin","Cấu hình"};
    private final Button[] navigation=new Button[4];
    private LinearLayout body;
    private ScrollView scroll, terminal;
    private TextView state,host,time,output,available;
    private Button start,selector,copy;
    private SharedPreferences prefs;
    private int tab, lastLog=-1;
    private String id;
    private static volatile boolean editing;
    private boolean wasBusy, wasEditing;
    private int cpu, total;
    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
    private GradientDrawable shape(int color,int radius) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(radius));
        return d;
    }
    private LinearLayout box(boolean horizontal) {
        LinearLayout layout=new LinearLayout(this);
        layout.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if (horizontal) layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }
    private void add(LinearLayout parent, View view,int top) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.topMargin=dp(top);
        parent.addView(view,p);
    }
    private void grow(LinearLayout parent,View child,int gap) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
        p.leftMargin=dp(gap);
        parent.addView(child,p);
    }
    private TextView label(String value,int size,int color,boolean bold) {
        TextView v=new TextView(this);
        v.setText(value);
        v.setTextSize(size); v.setTextColor(color); v.setIncludeFontPadding(false);
        v.setLineSpacing(dp(3),1);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
    private Button button(String text,int color,Runnable action) {
        Button b=new Button(this);
        b.setAllCaps(false); b.setText(text); b.setTextSize(14); b.setTextColor(TEXT);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setPadding(dp(10),dp(10),dp(10),dp(10));
        b.setMinHeight(dp(46));
        b.setBackground(shape(color,12));
        b.setOnClickListener(v->action.run());
        return b;
    }
    private EditText field(String hint,boolean password) {
        EditText input=new EditText(this);
        input.setSingleLine(); input.setHint(hint); input.setTextColor(TEXT); input.setTextSize(15);
        input.setInputType(InputType.TYPE_CLASS_TEXT|(password ? InputType.TYPE_TEXT_VARIATION_PASSWORD :
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        return input;
    }
    private LinearLayout card() {
        LinearLayout c=box(false);
        c.setBackground(shape(CARD,17));
        c.setPadding(dp(17),dp(17),dp(17),dp(17));
        add(body,c,14);
        return c;
    }
    private void tip(LinearLayout parent,String text) { add(parent,label(text,13,DIM,false),10); }
    private void toast(String text) { Toast.makeText(this,text,Toast.LENGTH_LONG).show(); }
    private void error(Exception e) {
        log(e.toString());
        toast(e.getMessage()==null?"Xem Console để biết thêm.":e.getMessage());
    }
    private String key(String option) { return id+"."+option; }
    private String name() { return prefs.getString(key("name"),"myserver"); }
    private int value(String k,int fallback) { return prefs.getInt(key(k),fallback); }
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
        top.setPadding(dp(14),dp(10),dp(14),dp(10));
        ImageView logo=new ImageView(this); logo.setImageResource(R.drawable.ic_launcher);
        top.addView(logo,dp(36),dp(36));
        grow(top,label("Acloud",21,TEXT,true),8);
        selector=button("Máy chủ  ▾",CARD,this::selectServer);
        top.addView(selector);
        add(root,top,0);
        body=box(false);
        body.setPadding(dp(16),dp(8),dp(16),dp(25));
        scroll=new ScrollView(this);
        scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout nav=box(true);
        nav.setBackgroundColor(0xff171821);
        nav.setPadding(dp(5),dp(8),dp(5),dp(9));
        for (int i=0;i<tabs.length;i++) {
            int page=i;
            Button item=button(tabs[i],0,()->draw(page));
            item.setTextSize(12); item.setPadding(dp(2),dp(8),dp(2),dp(8));
            navigation[i]=item;
            grow(nav,item,1);
        }
        add(root,nav,0);
        setContentView(root);
        draw(saved==null?0:saved.getInt("tab"));
    }
    @Override public void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("tab",tab); }
    @Override public void onResume() { super.onResume(); clock.post(tick); }
    @Override public void onPause() { clock.removeCallbacks(tick); super.onPause(); }
    private final Runnable tick=new Runnable() {
        public void run() {
            if ((wasBusy!=busy.get() || wasEditing!=editing) && tab!=1) draw(tab);
            update();
            clock.postDelayed(this,700);
        }
    };
    private void draw(int page) {
        tab=page;
        wasBusy=busy.get();
        wasEditing=editing;
        body.removeAllViews();
        for (int i=0;i<tabs.length;i++) {
            navigation[i].setBackground(shape(page==i?0xff382c59:0,12));
            navigation[i].setTextColor(page==i?LILAC:DIM);
        }
        selector.setEnabled(!locked());
        selector.setAlpha(locked()?0.55f:1f);
        add(body,label(tabs[page],25,TEXT,true),6);
        if (page==0) home();
        if (page==1) consolePage();
        if (page==2) pluginPage();
        if (page==3) settings();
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
        if (tab==0) {
            state.setText("●  "+status);
            state.setTextColor(since!=0?MINT:busy.get()?0xffffd799:TEXT);
            host.setText(address.isEmpty()?"Có địa chỉ sau khi khởi động":address);
            copy.setEnabled(!address.isEmpty());
            start.setEnabled(!editing && (!busy.get() || instance!=null && !instance.stopping));
            time.setText(elapsed());
            available.setText((memory().availMem>>20)+" MiB khả dụng trên thiết bị");
        } else if (tab==1 && lastLog!=logVersion) {
            lastLog=logVersion;
            String lines=console();
            output.setText(lines.isEmpty()?"Chưa có nhật ký.":lines);
            terminal.post(()->terminal.fullScroll(View.FOCUS_DOWN));
        }
    }
    private void home() {
        LinearLayout hero=card();
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{0xff3a3063,0xff28243f,0xff212030});
        bg.setCornerRadius(dp(17)); hero.setBackground(bg);
        state=label("",14,TEXT,true); add(hero,state,0);
        add(hero,label(name(),26,TEXT,true),18);
        add(hero,label("Paper 1.21.4  ·  Java 21  ·  ARM64",14,0xffded8f6,false),7);
        start=button(busy.get()?"Dừng máy chủ":"Khởi động",busy.get()?0xff783748:ACCENT,()->{
            if (busy.get()) {
                if (instance!=null) instance.stopServer();
            } else launch();
        });
        add(hero,start,20);
        LinearLayout row=box(true);
        host=label("",13,LILAC,true); host.setTextIsSelectable(true);
        grow(row,host,0);
        copy=button("Chép",0xff403959,()->{
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Minecraft",address));
            toast("Đã sao chép địa chỉ.");
        });
        row.addView(copy); add(hero,row,12);
        LinearLayout stats=card();
        LinearLayout pair=box(true);
        grow(pair,label("CPU đã chọn",13,DIM,false),0); grow(pair,label("Heap Java tối đa",13,DIM,false),6);
        add(stats,pair,0);
        pair=box(true);
        grow(pair,label(cores()+" / "+cpu+" luồng",17,MINT,true),0);
        grow(pair,label(ram()+" MiB",17,LILAC,true),6);
        add(stats,pair,6);
        available=label("",13,DIM,false); add(stats,available,12);
        LinearLayout timer=box(true);
        grow(timer,label("Thời gian chạy",14,DIM,false),0);
        time=label("",16,TEXT,true); timer.addView(time); add(stats,timer,15);
        LinearLayout connection=card();
        add(connection,label(account==null?"Chơi trên thiết bị":"Relay · "+account.user,16,TEXT,true),0);
        tip(connection,account==null?"Đăng nhập panel để chia sẻ máy chủ qua play.j2mc.online.":"Máy chủ dùng địa chỉ relay riêng. Tên đã đặt trên web có thể được thêm số.");
        if (!locked()) add(connection,button(account==null?"Đăng nhập Acloud":"Đăng xuất",0xff343043,
            ()->{ if (account==null) login(); else logout(); }),14);
        tip(body,"Android có thể dừng máy chủ khi quá nóng hoặc thiếu RAM. Hãy dừng máy chủ trước khi đóng ứng dụng.");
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
    private void startPaper() {
        if (!busy.compareAndSet(false,true)) return;
        synchronized(logs) { logs.setLength(0); logVersion++; }
        try {
            startForegroundService(new Intent(this,ServerService.class).putExtra("id",id).putExtra("name",name())
                .putExtra("public",account!=null).putExtra("eula",prefs.getBoolean("eula-1.21.4",false))
                .putExtra("ram",ram()).putExtra("cores",cores()).putExtra("players",value("players",6))
                .putExtra("view",value("view",4)));
        } catch(Exception e) { busy.set(false); error(e); }
        draw(0);
    }
    private void consolePage() {
        tip(body,name()+" · Paper 1.21.4");
        terminal=new ScrollView(this);
        terminal.setBackground(shape(0xff16171e,13));
        terminal.setOnTouchListener((v,e)->{v.getParent().requestDisallowInterceptTouchEvent(true);return false;});
        output=label("",12,0xffd6d5e2,false); output.setTypeface(Typeface.MONOSPACE);
        output.setTextIsSelectable(true); output.setPadding(dp(14),dp(14),dp(14),dp(14));
        terminal.addView(output);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Math.max(dp(230),(int)(getResources().getDisplayMetrics().heightPixels*0.50)));
        p.topMargin=dp(14);
        body.addView(terminal,p);
        lastLog=-1;
        LinearLayout row=box(true);
        EditText input=field("Nhập lệnh, ví dụ list",false);
        grow(row,input,0);
        Runnable send=()->{
            String cmd=input.getText().toString().trim().replaceFirst("^/","");
            if (instance==null || since==0) { toast("Máy chủ chưa sẵn sàng."); return; }
            if (cmd.isEmpty() || cmd.contains("\n") || cmd.contains("\r")) return;
            instance.send(cmd); input.setText("");
        };
        input.setOnEditorActionListener((v,a,e)->{send.run();return true;});
        row.addView(button("Gửi",ACCENT,send)); add(body,row,12);
    }
    private void pluginPage() {
        tip(body,name()+"  /  plugins");
        if (!locked()) add(body,button("＋  Cài plugin từ tệp .jar",ACCENT,()->{
            new AlertDialog.Builder(this).setTitle("Chỉ cài mã bạn tin tưởng")
                .setMessage("Plugin Java có quyền đọc, sửa hoặc xóa dữ liệu các máy chủ trong ứng dụng và truy cập mạng. Hãy kiểm tra nguồn và phiên bản trước khi cài.")
                .setNegativeButton("Hủy",null).setPositiveButton("Chọn tệp",(d,w)->{
                    prefs.edit().putString("picker",id).apply();
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),9);
                }).show();
        }),15);
        tip(body,locked()?"Dừng máy chủ trước khi chỉnh sửa plugin.":"Hỗ trợ plugin Paper và Spigot tương thích 1.21.4. Tệp cài xong sẽ hiện ngay tại đây.");
        File[] files=plugins().listFiles(f->f.isFile() && f.getName().matches("(?i).+[.]jar([.]off)?"));
        if (files==null || files.length==0) {
            LinearLayout empty=card();
            add(empty,label("Chưa có plugin",17,TEXT,true),0);
            tip(empty,"Bạn có thể cài từ bộ nhớ điện thoại trước khi chạy máy chủ lần đầu.");
            return;
        }
        Arrays.sort(files,Comparator.comparing(File::getName));
        for (File file:files) {
            boolean off=file.getName().endsWith(".off");
            LinearLayout row=card();
            add(row,label(file.getName().replaceFirst("[.]off$",""),16,TEXT,true),0);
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
    private interface Task { void run() throws Exception; }
    private void background(Task work) {
        if (locked()) return;
        editing=true;
        draw(tab);
        io.execute(()->{
            try { work.run(); }
            catch(Exception e) { runOnUiThread(()->error(e)); }
            finally { runOnUiThread(()->{editing=false; if (!isDestroyed()) draw(tab);}); }
        });
    }
    @Override protected void onActivityResult(int request,int code,Intent data) {
        super.onActivityResult(request,code,data);
        if (request==10 && code==RESULT_OK && data!=null && data.getData()!=null && !locked()
                && id.equals(prefs.getString("picker",""))) {
            Uri uri=data.getData();
            File server=folder(this,id);
            toast("Đang sao lưu, hãy giữ ứng dụng mở.");
            background(()->{
                try (OutputStream out=getContentResolver().openOutputStream(uri,"wt")) {
                    if (out==null) throw new IOException("Không thể ghi tệp.");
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
        tip(form,"panel.j2mc.online · Phiên được giữ trong bộ nhớ khi ứng dụng còn chạy.");
        new AlertDialog.Builder(this).setTitle("Đăng nhập Acloud").setView(form).setNegativeButton("Hủy",null)
            .setPositiveButton("Đăng nhập",(d,w)->{
                String login=user.getText().toString().trim().toLowerCase(Locale.ROOT);
                String secret=pass.getText().toString();
                pass.setText("");
                background(()->account=Account.login(login,secret));
            }).show();
    }
    private void logout() {
        background(()->{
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
                status="Đã dừng"; draw(0);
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
                    status="Đã dừng";
                }
                prefs.edit().putStringSet("servers",ids).putString(key("name"),value).putString("current",id).apply();
                draw(0);
            }).show();
    }
    private void choice(LinearLayout form,String title,String k,int initial,int min,int max,int step,String suffix) {
        add(form,label(title,13,DIM,true),14);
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
        add(form,spinner,2);
    }
    private void settings() {
        LinearLayout form=card();
        add(form,label(name(),19,TEXT,true),0);
        if (!locked()) add(form,button("Đổi tên",0xff353245,()->rename(false)),10);
        choice(form,"CPU · "+cpu+" luồng khả dụng","cores",cores(),1,cpu,1," luồng");
        choice(form,"Heap Java · RAM thiết bị "+total+" MiB","ram",ram(),768,Math.max(1024,Math.min(6144,total/2)),256," MiB");
        choice(form,"Người chơi tối đa","players",value("players",6),1,32,1,"");
        choice(form,"Khoảng cách hiển thị","view",value("view",4),2,12,1," chunk");
        tip(form,"CPU là số bộ xử lý báo cho JVM. Bộ nhớ ngoài heap dùng thêm RAM. Thay đổi được lưu riêng cho máy chủ này.");
        tip(body,locked()?"Dừng máy chủ để chỉnh cấu hình.":"Acloud Android 0.1.0 alpha · Paper 1.21.4");
        if (!locked() && folder(this,id).isDirectory()) {
            add(body,button("Xuất bản sao lưu ZIP",0xff353245,()->{
                prefs.edit().putString("picker",id).apply();
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name()+"-backup.zip"),10);
            }),15);
            tip(body,"ZIP có dữ liệu người chơi và cấu hình plugin. Hãy lưu ở nơi riêng tư.");
        }
        tip(body,"Thế giới nằm trên thiết bị này. Gỡ ứng dụng hoặc xóa dữ liệu ứng dụng sẽ xóa cả thế giới và plugin.");
    }
}
