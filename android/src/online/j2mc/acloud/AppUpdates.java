package online.j2mc.acloud;

import android.app.*;
import android.content.*;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.widget.*;
import java.io.*;
import java.util.concurrent.*;
import static online.j2mc.acloud.Panel.*;

/** Activity-side update flow. Only the system installer is allowed to replace the app. */
final class AppUpdates {
    private static final int PERMISSION=80, INSTALL=81;
    private static final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"apk-update"));
    private final MainActivity ui;
    private final SharedPreferences prefs;
    private final PackageInfo current;
    private boolean checking,manual,active,resumed,closed,installing;
    private Runnable next;
    private File apk;

    AppUpdates(MainActivity ui,Bundle state) {
        this.ui=ui;
        prefs=ui.getSharedPreferences("updates",Context.MODE_PRIVATE);
        try { current=ui.getPackageManager().getPackageInfo(ui.getPackageName(),0); }
        catch (Exception e) { throw new IllegalStateException(e); }
        if (state!=null && state.containsKey("installing")) {
            apk=ApkProvider.file(ui,state.getString("installing"));
            installing=active=true;
        }
        File keep=apk;
        File cache=ui.getCacheDir();
        worker.execute(()->{
            File[] files=cache.listFiles(f->f.getName().matches("update-[0-9]+[.]apk"));
            if (files!=null) for (File f:files) if (!f.equals(keep)) f.delete();
        });
    }

    void save(Bundle b) { if (installing && apk!=null) b.putString("installing",apk.getName()); }
    void resume() {
        resumed=true;
        if (next!=null) {
            Runnable action=next;
            next=null;
            action.run();
        }
    }
    void pause() { resumed=false; }
    void close() {
        closed=true;
        next=null;
        if (!installing) clear();
    }
    boolean installing() { return installing; }
    private void foreground(Runnable action) {
        if (closed || ui.isFinishing()) { if (!installing) clear(); return; }
        if (resumed) action.run(); else next=action;
    }
    private void clear() {
        if (apk!=null) {
            ui.revokeUriPermission(ApkProvider.uri(apk),Intent.FLAG_GRANT_READ_URI_PERMISSION);
            apk.delete();
        }
        apk=null;
        active=installing=false;
    }
    private void fail(String why) {
        clear();
        if (!closed) ui.toast(why);
    }
    private String testURL() {
        return BuildChannel.TEST?prefs.getString("testURL","https://localhost:9443/test-latest.json"):"";
    }
    void settings() {
        LinearLayout card=ui.card();
        TextView header=ui.label("Cập nhật ứng dụng",18,TEXT,true);
        ui.decorate(header,R.drawable.ic_restart,LILAC);
        ui.add(card,header,0);
        ui.add(card,ui.label("Acloud "+current.versionName+" · "+(BuildChannel.TEST?"Kênh thử nghiệm":"Kênh ổn định"),14,DIM,false),14);
        ui.add(card,ui.button("Kiểm tra cập nhật",ACCENT,()->check(true)),20);
        ui.add(card,ui.label("Tự kiểm tra khi mở ứng dụng. Bạn sẽ được hỏi trước khi tải và cài đặt.",13,DIM,false),14);
        if (BuildChannel.TEST) {
            LinearLayout test=ui.card();
            ui.add(test,ui.label("Manifest thử nghiệm",16,TEXT,true),0);
            EditText field=new EditText(ui);
            field.setSingleLine(true);
            field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
            field.setTextColor(TEXT);
            field.setTextSize(13);
            field.setText(testURL());
            ui.add(test,field,10);
            ui.add(test,ui.button("Lưu đường dẫn thử",SOFT,()->{
                try {
                    String url=UpdateFeed.source(field.getText().toString().trim()).toString();
                    prefs.edit().putString("testURL",url).apply();
                    ui.toast("Đã lưu địa chỉ thử nghiệm.");
                } catch (IOException e) { ui.toast("Cần URL HTTPS kết thúc bằng /test-latest.json."); }
            }),10);
        }
    }
    void check(boolean requested) {
        if (active) { if (requested) ui.toast("Đang cập nhật ứng dụng."); return; }
        manual|=requested;
        if (requested) ui.toast("Đang kiểm tra cập nhật…");
        if (checking) return;
        checking=true;
        String source=testURL();
        worker.execute(()->{
            try {
                UpdateFeed offer=UpdateFeed.check(source,current.getLongVersionCode());
                ui.runOnUiThread(()->foreground(()->checked(offer,false)));
            } catch (Exception e) {
                ui.runOnUiThread(()->foreground(()->checked(null,true)));
            }
        });
    }
    private void checked(UpdateFeed offer,boolean error) {
        checking=false;
        boolean explicit=manual;
        manual=false;
        if (offer==null) {
            if (explicit) ui.toast(error?"Không kiểm tra được cập nhật. Vui lòng thử lại sau.":"Bạn đang dùng phiên bản mới nhất.");
            return;
        }
        active=true;
        new AlertDialog.Builder(ui).setTitle("Có bản cập nhật Acloud "+offer.name)
            .setMessage("Đang dùng "+current.versionName+"\n\n"+offer.notes)
            .setPositiveButton("Cập nhật ngay",(d,w)->download(offer))
            .setNegativeButton("Để sau",(d,w)->clear()).setOnCancelListener(d->clear()).show();
    }
    private void download(UpdateFeed offer) {
        ui.toast("Đang tải và xác minh APK…");
        Context context=ui.getApplicationContext();
        worker.execute(()->{
            try {
                File result=offer.download(context);
                ui.runOnUiThread(()->{
                    apk=result;
                    foreground(this::permission);
                });
            } catch (Exception e) {
                ui.runOnUiThread(()->foreground(()->fail(e instanceof UpdateFeed.Failure?e.getMessage():"Tải hoặc xác minh APK thất bại. Vui lòng thử lại.")));
            }
        });
    }
    private void permission() {
        if (ui.getPackageManager().canRequestPackageInstalls()) { prepare(); return; }
        new AlertDialog.Builder(ui).setTitle("Cho phép cài đặt từ Acloud")
            .setMessage("Bật quyền cài ứng dụng từ nguồn này trong Cài đặt Android, sau đó quay lại Acloud.")
            .setNegativeButton("Để sau",(d,w)->clear()).setOnCancelListener(d->clear())
            .setPositiveButton("Mở cài đặt",(d,w)->{
                try {
                    ui.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"+ui.getPackageName())),PERMISSION);
                } catch (RuntimeException e) { fail("Không mở được cài đặt quyền cài ứng dụng."); }
            }).show();
    }
    private void prepare() {
        if (!ServerService.busy.get()) { install(); return; }
        ServerService server=ServerService.instance;
        if (server==null || server.stopping || ServerService.since==0) {
            fail("Máy chủ đang khởi động hoặc dừng. Hãy thử lại sau.");
            return;
        }
        new AlertDialog.Builder(ui).setTitle("Lưu và dừng máy chủ?")
            .setMessage("Người chơi sẽ bị ngắt kết nối. Acloud chỉ mở trình cài sau khi Paper lưu thế giới và dừng thành công.")
            .setNegativeButton("Để sau",(d,w)->clear()).setOnCancelListener(d->clear())
            .setPositiveButton("Lưu và dừng",(d,w)->{
                if (server!=ServerService.instance) { fail("Trạng thái máy chủ đã thay đổi."); return; }
                server.stopForUpdate(ok->foreground(()->{
                    if (ok) install(); else fail("Chưa xác nhận được việc lưu và dừng. Đã hủy cập nhật.");
                }));
            }).show();
    }
    private void install() {
        if (!ui.canInstall() || apk==null || !apk.isFile()) {
            fail("Chưa thể cài đặt. Hãy kiểm tra trạng thái máy chủ rồi thử lại.");
            return;
        }
        installing=true;
        try {
            Intent intent=new Intent(Intent.ACTION_INSTALL_PACKAGE,ApkProvider.uri(apk))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra(Intent.EXTRA_RETURN_RESULT,true);
            ui.startActivityForResult(intent,INSTALL);
        } catch (RuntimeException e) { fail("Không mở được trình cài đặt Android."); }
    }
    boolean result(int request,int code) {
        if (request==PERMISSION) {
            if (apk==null || !ui.getPackageManager().canRequestPackageInstalls())
                fail("Chưa cấp quyền cài đặt. Ứng dụng hiện tại vẫn được giữ nguyên.");
            else foreground(this::prepare);
            return true;
        }
        if (request!=INSTALL) return false;
        clear();
        if (code!=Activity.RESULT_OK) ui.toast("Đã hủy hoặc không thể cài bản cập nhật.");
        return true;
    }
}
