package online.j2mc.acloud;

import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONException;
import static online.j2mc.acloud.Panel.*;
import static online.j2mc.acloud.PluginCatalog.*;

/** Two views in Plugin, with catalog state independent of each server's installed files. */
final class PluginShop {
    private final MainActivity ui;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Source source=Source.MODRINTH;
    private String query="",draft="";
    private boolean browsing;
    private int page=1,generation;
    private PluginCatalog search;
    private Page results;
    private LinearLayout listing;
    private AlertDialog modal;
    private PluginCatalog operation;

    PluginShop(MainActivity ui,Bundle saved) {
        this.ui=ui;
        if(saved==null)return;
        browsing=saved.getBoolean("shop.open");
        source=saved.getBoolean("shop.spigot")?Source.SPIGOT:Source.MODRINTH;
        query=saved.getString("shop.query","");
        draft=saved.getString("shop.draft",query);
        page=Math.max(1,saved.getInt("shop.page",1));
    }
    void save(Bundle out) {
        out.putBoolean("shop.open",browsing);out.putBoolean("shop.spigot",source==Source.SPIGOT);
        out.putString("shop.query",query);out.putString("shop.draft",draft);out.putInt("shop.page",page);
    }
    void detach() {
        generation++;
        if(search!=null)search.cancel();
        search=null;
        listing=null;
    }
    void close() {
        detach();
        if(operation!=null)operation.cancel();
        if(modal!=null)modal.dismiss();
        worker.shutdownNow();
    }
    private Button option(String title,boolean active,Runnable action) {
        Button button=ui.button(title,active?0xff372c53:0,action);
        button.setTextColor(active?LILAC:DIM);
        button.setTextSize(14);
        return button;
    }
    boolean show() {
        LinearLayout tabs=ui.box(true);
        tabs.setBackground(ui.shape(CARD,12,BORDER));ui.pad(tabs,4,4);
        ui.grow(tabs,option("Đã cài",!browsing,()->{browsing=false;ui.redraw();}),0);
        ui.grow(tabs,option("Cửa hàng",browsing,()->{browsing=true;ui.redraw();}),4);
        ui.add(ui.body,tabs,0);
        if(!browsing) {
            pendingNotice();
            return false;
        }
        LinearLayout card=ui.card(),header=ui.box(true);
        ui.heading(header,R.drawable.ic_plug,"Cửa hàng plugin");
        TextView game=ui.label("Paper "+GAME,12,MINT,true);
        game.setBackground(ui.shape(0xff153a37,7,0));ui.pad(game,8,5);header.addView(game);
        ui.add(card,header,0);
        LinearLayout sources=ui.box(true);
        sources.setBackground(ui.shape(INPUT,10,BORDER));ui.pad(sources,3,3);
        for(Source choice:Source.values())ui.grow(sources,option(choice.label,source==choice,()->{
            if(source!=choice){source=choice;submit(draft,1);}
        }),0);
        ui.add(card,sources,14);
        LinearLayout row=ui.box(true);
        EditText input=ui.field("Tìm theo tên plugin",false);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});
        input.setText(draft);input.setSelection(draft.length());input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){draft=s.toString();}
            public void afterTextChanged(Editable value){}
        });
        Runnable find=()->{
            ui.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);
            submit(draft,1);
        };
        input.setOnEditorActionListener((v,action,event)->{
            if(action!=EditorInfo.IME_ACTION_SEARCH)return false;
            find.run();return true;
        });
        ui.grow(row,input,0);
        if(!query.isEmpty())row.addView(ui.action(R.drawable.ic_restart,"Xóa tìm kiếm",DIM,()->submit("",1)));
        ui.inline(row,ui.button("Tìm",ACCENT,find),8);
        ui.add(card,row,12);
        ui.tip(card,source==Source.MODRINTH?"Chọn bản phát hành dành cho Paper, Spigot hoặc Bukkit "+GAME+"."
            :"Dữ liệu từ Spiget. Nhãn 1.21.x chỉ cho biết tác giả đã thử dòng 1.21. Hãy xem trang gốc để kiểm tra bản vá.");
        listing=ui.box(false);ui.add(ui.body,listing,14);
        if(results==null)load();else render();
        return true;
    }
    private void pendingNotice() {
        String id=ui.currentId();
        int ticket=generation;
        LinearLayout note=ui.box(false);ui.add(ui.body,note,0);
        worker.execute(()->{
            try {
                FileWorkspace fs=ServerService.workspace(ui,id);
                if(!fs.pending("plugins"))return;
                List<String> names=new ArrayList<>();
                if("directory".equals(fs.revision("plugins"))) {
                    for(FileWorkspace.Entry entry:fs.list("plugins","",false)) {
                        if(!entry.directory&&entry.pending&&entry.name.toLowerCase(Locale.ROOT).endsWith(".jar"))names.add(entry.name);
                    }
                }
                ui.runOnUiThread(()->{
                    if(ui.isDestroyed()||ticket!=generation)return;
                    String list=names.isEmpty()?"Có thay đổi trong thư mục plugin.":TextUtils.join(", ",names);
                    ui.add(note,ui.label("Chờ khởi động lại",14,GOLD,true),14);
                    ui.add(note,ui.label(list,13,TEXT,false),6);
                    ui.tip(note,"Mở Tệp để xem trước. Máy chủ sẽ áp dụng trong lần khởi động tiếp theo.");
                    if(ServerService.since!=0)ui.add(note,ui.button("Khởi động lại máy chủ",SOFT,ui::requestRestart),10);
                });
            } catch(IOException ignored) { /* The Files page reports recovery errors. */ }
        });
    }
    private void submit(String term,int target) {
        draft=query=term.trim();page=target;results=null;ui.redraw();
    }
    private void load() {
        final int ticket=++generation,number=page;
        Source selected=source;
        String term=query;
        PluginCatalog request=new PluginCatalog();
        search=request;
        listing.removeAllViews();
        ProgressBar spinner=new ProgressBar(ui);listing.addView(spinner,ui.dp(30),ui.dp(30));
        ui.add(listing,ui.label("Đang tìm trên "+selected.label+"…",14,DIM,false),8);
        worker.execute(()->{
            try {
                Page response=request.search(selected,term,number);
                ui.runOnUiThread(()->{
                    if(ui.isDestroyed()||ticket!=generation)return;
                    results=response;render();
                });
            } catch(Exception e) {
                ui.runOnUiThread(()->{
                    if(ui.isDestroyed()||ticket!=generation)return;
                    listing.removeAllViews();
                    ui.add(listing,ui.label(error(e),14,RED,false),0);
                    ui.add(listing,ui.button("Thử lại",SOFT,this::load),12);
                });
            }
        });
    }
    private static String error(Exception e) {
        if(e instanceof JSONException)return "Nguồn plugin trả về dữ liệu không hợp lệ.";
        if(e instanceof java.net.SocketTimeoutException)return "Kết nối quá lâu. Hãy thử lại.";
        if(e instanceof java.net.UnknownHostException||e instanceof java.net.SocketException)return "Không kết nối được. Hãy kiểm tra Internet.";
        return e.getMessage()==null?"Không thể xử lý plugin. Hãy thử lại.":e.getMessage();
    }
    private void render() {
        listing.removeAllViews();
        LinearLayout heading=ui.box(true);
        TextView label=ui.label(query.isEmpty()?"Phổ biến":"Kết quả cho “"+query+"”",16,TEXT,true);
        ui.single(label);ui.grow(heading,label,0);
        heading.addView(ui.action(R.drawable.ic_restart,"Làm mới",DIM,()->{results=null;load();}));
        ui.add(listing,heading,0);
        if(results.items.isEmpty()) {
            String empty=results.more?"Trang này không có plugin phù hợp. Hãy xem trang tiếp theo.":"Không tìm thấy plugin phù hợp. Thử tên khác hoặc đổi nguồn.";
            ui.add(listing,ui.label(empty,14,DIM,false),12);
        }
        for(Item item:results.items) {
            LinearLayout card=ui.surface(),top=ui.box(true);
            ui.pad(card,14,14);
            TextView initials=ui.label(item.title.substring(0,item.title.offsetByCodePoints(0,1)).toUpperCase(Locale.ROOT),18,
                source==Source.MODRINTH?MINT:GOLD,true);
            initials.setGravity(Gravity.CENTER);
            initials.setBackground(ui.shape(source==Source.MODRINTH?0xff163632:0xff392e22,10,0));
            top.addView(initials,ui.dp(42),ui.dp(42));
            LinearLayout info=ui.box(false);
            TextView title=ui.label(item.title,16,TEXT,true);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
            ui.add(info,title,0);
            String author=item.author.isEmpty()?source.label:item.author;
            TextView meta=ui.label(author+"  ·  "+item.compatibility,12,LILAC,false);ui.single(meta);ui.add(info,meta,3);
            ui.grow(top,info,10);
            top.addView(ui.action(R.drawable.ic_globe,"Trang gốc của "+item.title,DIM,()->open(item)));
            ui.add(card,top,0);
            if(!item.description.isEmpty()) {
                TextView desc=ui.label(item.description,13,DIM,false);desc.setMaxLines(3);
                desc.setEllipsize(TextUtils.TruncateAt.END);ui.add(card,desc,10);
            }
            LinearLayout actions=ui.box(true);
            ui.grow(actions,ui.label(String.format(new Locale("vi","VN"),"%,d lượt tải",item.downloads),12,DIM,false),0);
            ui.inline(actions,ui.button(item.direct?"Cài plugin":"Trang gốc",item.direct?ACCENT:SOFT,
                ()->{if(item.direct)resolve(item);else open(item);}),6);
            ui.add(card,actions,12);
            ui.add(listing,card,10);
        }
        if(page>1||results.more) {
            LinearLayout controls=ui.box(true);
            Button prev=ui.button("‹ Trước",SOFT,()->submit(query,page-1)),next=ui.button("Tiếp ›",SOFT,()->submit(query,page+1));
            ui.enable(prev,page>1);ui.enable(next,results.more);
            controls.addView(prev);
            TextView index=ui.label("Trang "+page,13,TEXT,true);index.setGravity(Gravity.CENTER);
            ui.grow(controls,index,0);controls.addView(next);ui.add(listing,controls,14);
        }
    }
    private void open(Item item) {
        try {ui.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(item.page())));}
        catch(ActivityNotFoundException e){ui.toast("Không có trình duyệt để mở "+item.page());}
    }
    private boolean current(PluginCatalog request) {return !ui.isDestroyed()&&operation==request;}
    private void stop(PluginCatalog request) {
        if(operation!=request)return;
        request.cancel();operation=null;
        if(modal!=null)modal.dismiss();
    }
    private void fail(PluginCatalog request,Item item,Exception e) {
        ui.runOnUiThread(()->{
            if(!current(request))return;
            stop(request);
            modal=new AlertDialog.Builder(ui).setTitle(item.title).setMessage(error(e))
                .setPositiveButton("Trang gốc",(d,w)->open(item)).setNegativeButton("Đóng",null).show();
        });
    }
    private void resolve(Item item) {
        if(operation!=null)return;
        String profile=ui.currentId(),server=ui.serverName();
        PluginCatalog request=new PluginCatalog();operation=request;
        modal=new AlertDialog.Builder(ui).setTitle(item.title).setMessage("Đang kiểm tra phiên bản cho Paper "+GAME+"…")
            .setNegativeButton("Hủy",(d,w)->stop(request)).setOnCancelListener(d->stop(request)).show();
        worker.execute(()->{
            try {
                Release release=request.resolve(item);
                ui.runOnUiThread(()->{
                    if(!current(request))return;
                    stop(request);
                    if(!profile.equals(ui.currentId()))return;
                    String message=release.item.source.label+" · "+release.loader+" "+release.version+
                        "\nMáy chủ "+server+" · Paper "+GAME+"\n"+release.item.description+
                        (release.size>0?String.format(Locale.ROOT,"\n%.2f MiB",release.size/1048576.0):"")+
                        (release.dependencies>0?"\nCần thêm "+release.dependencies+" thành phần. Kiểm tra và cài riêng theo trang gốc.":"")+
                        (release.item.source==Source.SPIGOT?"\nBản mới nhất qua Spiget. Kiểm tra hỗ trợ "+GAME+" trên trang gốc.":"")+
                        "\n\nChỉ cài plugin bạn tin tưởng. Plugin có thể đọc và sửa dữ liệu ứng dụng, kể cả máy chủ khác, và truy cập mạng."+
                        (ServerService.busy.get()?"\nKhởi động lại máy chủ để áp dụng.":"");
                    modal=new AlertDialog.Builder(ui).setTitle("Cài "+release.item.title+"?").setMessage(message)
                        .setNeutralButton("Trang gốc",(d,w)->open(item)).setNegativeButton("Hủy",null)
                        .setPositiveButton("Cài đặt",(d,w)->install(profile,release)).show();
                });
            } catch(Exception e){fail(request,item,e);}
        });
    }
    private void install(String id,Release release) {
        if(!id.equals(ui.currentId())||operation!=null)return;
        PluginCatalog request=new PluginCatalog();operation=request;
        ProgressBar progress=new ProgressBar(ui,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);progress.setIndeterminate(true);
        LinearLayout form=ui.box(false);ui.pad(form,22,14);ui.add(form,progress,0);
        TextView status=ui.label("Đang tải…",14,TEXT,false);ui.add(form,status,10);
        AlertDialog dialog=new AlertDialog.Builder(ui).setTitle(release.item.title).setView(form)
            .setNegativeButton("Hủy",(d,w)->stop(request)).setCancelable(false).create();
        modal=dialog;dialog.show();
        worker.execute(()->{
            try {
                File temp=File.createTempFile("plugin-",".part",ui.getCacheDir());
                try {
                    long[] last={0};
                    request.download(release,temp,(bytes,total)->{
                        long now=SystemClock.elapsedRealtime();
                        if(now-last[0]<160&&bytes!=total)return;
                        last[0]=now;
                        ui.runOnUiThread(()->{
                            if(!current(request))return;
                            if(total>0){progress.setIndeterminate(false);progress.setProgress((int)(bytes*100/total));}
                            status.setText(String.format(Locale.ROOT,"Đã tải %.2f MiB",bytes/1048576.0));
                        });
                    });
                    PluginJar jar=PluginJar.inspect(temp,true);
                    // Serialize cancellation against the final handoff to the durable queue.
                    FutureTask<Boolean> ready=new FutureTask<>(()->{
                        if(!current(request))return false;
                        if(!id.equals(ui.currentId())){stop(request);return false;}
                        ui.enable(dialog.getButton(-2),false);
                        status.setText("Đang cài đặt…");
                        return true;
                    });
                    ui.runOnUiThread(ready);
                    if(!ready.get())return;
                    String filename;
                    boolean applied;
                    String extra="";
                    synchronized(FileWorkspace.class) {
                        boolean bedrock=ui.getSharedPreferences("profiles",0).getBoolean(id+".bedrock",false);
                        filename=jar.stage(ServerService.workspace(ui,id),temp,bedrock);
                        try {applied=ServerService.flushFilesIfStopped(ui,id);}
                        catch(IOException deferred) {
                            applied=false;
                            extra="Chưa hoàn tất áp dụng. "+deferred.getMessage();
                        }
                    }
                    boolean installed=applied;
                    String message=extra.isEmpty()?"Plugin sẽ được cài khi khởi động lại máy chủ. Bạn có thể xem bản chờ trong Tệp.":extra;
                    ui.runOnUiThread(()->{
                        if(!current(request))return;
                        stop(request);
                        if(!id.equals(ui.currentId()))return;
                        if(installed) {
                            browsing=false;ui.redraw();ui.toast("Đã cài "+filename+". Plugin sẽ nạp khi mở máy chủ.");
                        } else {
                            AlertDialog.Builder done=new AlertDialog.Builder(ui).setTitle("Đã lưu "+filename)
                                .setMessage(message)
                                .setNegativeButton("Để sau",null);
                            if(ServerService.since!=0)done.setPositiveButton("Khởi động lại",(d,w)->ui.requestRestart());
                            modal=done.show();
                        }
                    });
                } finally {temp.delete();}
            } catch(Exception e){fail(request,release.item,e);}
        });
    }
}
