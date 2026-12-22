package online.j2mc.acloud;

import android.app.*;
import android.content.*;
import android.os.*;
import java.lang.Process;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ServerService extends Service {
    static final String STOP="online.j2mc.acloud.STOP";
    static final int PORT=25565;
    static final AtomicBoolean busy=new AtomicBoolean();
    static volatile String status="Đã dừng", address="";
    static volatile long since, sampledAt;
    static volatile String bedrockAddress="";
    static volatile boolean bedrockEnabled;
    private Crossplay cross;
    private volatile boolean proxyFailed;
    private volatile BedrockTunnel bedrock;
    static volatile Readings readings;
    static volatile PlayerSnapshot playerSnapshot;
    static volatile long playersAt;
    static final MetricHistory history=new MetricHistory();
    static Readings currentReadings() {
        return SystemClock.elapsedRealtime()-sampledAt < 12000 ? readings : null;
    }
    static volatile Account account;
    static volatile ServerService instance;
    static volatile int logVersion;
    static final StringBuilder logs=new StringBuilder();
    static final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Installer installer=new Installer(this::phase);
    private PowerManager.WakeLock wake;
    private android.net.wifi.WifiManager.WifiLock wifi;
    volatile boolean stopping;
    private volatile Process javaProcess;
    private volatile UpdateStop updateStop;
    private java.util.function.Consumer<Boolean> afterStop;
    private volatile Tunnel relay;
    private volatile Thread connector;
    private String name;
    private final RestartPlan restart=new RestartPlan();
    private volatile boolean destroyed;
    private static final class Cycle {boolean error,saved;}
    private File world;
    private static final String CHANNEL="paper";
    static final int NOTIFICATION=31;

    static void log(String message) {
        synchronized (logs) {
            logs.append(message).append('\n');
            if (logs.length()>50000) logs.delete(0,logs.length()-40000);
            logVersion++;
        }
    }
    static String console() { synchronized(logs) { return logs.toString(); } }

    public IBinder onBind(Intent intent) { return null; }
    private Notification notification() {
        int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),flags);
        PendingIntent halt=PendingIntent.getService(this,1,new Intent(this,ServerService.class).setAction(STOP),flags);
        return new Notification.Builder(this,CHANNEL).setContentTitle("Acloud · "+name)
            .setSmallIcon(R.drawable.ic_notify).setOngoing(true).setContentIntent(open).setOnlyAlertOnce(true)
            .setContentText(status+(address.isEmpty()?"":" · "+address))
            .addAction(new Notification.Action.Builder(null,"Dừng máy chủ",halt).build()).build();
    }
    private void phase(String message) {
        if (stopping) return;
        status=message;
        log(message);
        getSystemService(NotificationManager.class).notify(NOTIFICATION,notification());
    }
    public int onStartCommand(Intent intent,int flags,int id) {
        if (intent==null || STOP.equals(intent.getAction())) {
            if (instance==this) stopServer(); else stopSelf();
            return START_NOT_STICKY;
        }
        if (instance!=null) return START_NOT_STICKY;
        name=intent.getStringExtra("name");
        instance=this;
        busy.set(true);
        stopping=false;
        bedrockEnabled=intent.getBooleanExtra("bedrock",false);
        bedrockAddress="";
        playerSnapshot=null; playersAt=0; readings=null; sampledAt=0; history.clear();
        status="Đang chuẩn bị";
        address="";
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL,"Máy chủ Minecraft",NotificationManager.IMPORTANCE_LOW));
        startForeground(NOTIFICATION,notification());
        new Thread(()->host(intent),"paper-host").start();
        return START_NOT_STICKY;
    }

    static File folder(Context context,String id) {
        if (!id.matches("[a-z0-9-]{1,40}")) throw new IllegalArgumentException("Tên máy chủ không hợp lệ.");
        return new File(context.getFilesDir(),"servers/"+id);
    }
    static FileWorkspace workspace(Context context,String id) {
        File root=folder(context,id);
        return new FileWorkspace(root,new File(context.getFilesDir(),"file-state/"+id));
    }
    static void applyFileSettings(Context context,String id,Set<String> changed) throws IOException {
        if(!changed.contains("server.properties"))return;
        File file=new File(folder(context,id),"server.properties");if(!file.isFile()){workspace(context,id).settingsSynced();return;}
        Properties p=new Properties();try(InputStream in=new FileInputStream(file)){p.load(in);}catch(IllegalArgumentException invalid){throw new IOException("server.properties chứa ký tự escape không hợp lệ. Hãy sửa tệp trước khi khởi động.",invalid);}
        android.content.SharedPreferences.Editor editor=context.getSharedPreferences("profiles",0).edit();
        for(String[] setting:new String[][]{{"max-players","players","1","32"},{"view-distance","view","2","12"}})try{
            int value=Integer.parseInt(p.getProperty(setting[0],""));
            editor.putInt(id+"."+setting[1],Math.max(Integer.parseInt(setting[2]),Math.min(Integer.parseInt(setting[3]),value)));
        }catch(NumberFormatException ignored){}
        if(!editor.commit())throw new IOException("Chưa đồng bộ được cấu hình. Thay đổi vẫn được giữ để thử lại.");
        workspace(context,id).settingsSynced();
    }
    static boolean flushFilesIfStopped(Context context,String id) throws IOException {
        synchronized(FileWorkspace.class){
            if(busy.get())return false;
            applyFileSettings(context,id,workspace(context,id).apply());return true;
        }
    }
    boolean restarting(){return restart.pending();}
    synchronized void restartServer(){
        if(stopping||since==0||javaProcess==null||!javaProcess.isAlive())return;
        restart.request();beginSaveStop();
        status="Đang lưu thế giới để khởi động lại";
        UpdateStop token=updateStop;
        new Handler(Looper.getMainLooper()).postDelayed(()->{synchronized(ServerService.this){
            if(updateStop==token&&restart.pending()){restart.cancel();log("Đã hủy tự khởi động lại vì chưa xác nhận dừng sạch sau 90 giây.");}
        }},90000);
    }
    private void host(Intent intent) {
        for(;;){
            Cycle cycle=new Cycle();runServer(intent,cycle);
            synchronized(this){
                if(restart.pending()&&!cycle.saved){cycle.error=true;log("Đã hủy khởi động lại vì chưa xác nhận lưu thế giới và dừng sạch. Xem log lưu thế giới trước khi bật lại.");}
                if(!destroyed&&restart.next(cycle.saved)){
                    stopping=false;proxyFailed=false;javaProcess=null;updateStop=null;cross=null;connector=null;relay=null;
                    since=0;address="";bedrockAddress="";readings=null;sampledAt=0;playerSnapshot=null;playersAt=0;history.clear();
                    status="Đang khởi động lại";log("Đã lưu và dừng sạch. Đang áp dụng thay đổi và khởi động lại máy chủ.");
                    continue;
                }
                restart.cancel();
            }
            new Handler(Looper.getMainLooper()).post(()->{
                status=cycle.error?"Lỗi · xem Console":"Đã dừng";address="";bedrockAddress="";bedrockEnabled=false;since=0;
                readings=null;playerSnapshot=null;playersAt=0;stopForeground(STOP_FOREGROUND_REMOVE);
                instance=null;busy.set(false);stopSelf();finishUpdateStop(cycle.saved);
            });
            return;
        }
    }
    private void runServer(Intent intent,Cycle cycle) {
        boolean failed=false;
        int result=-1;
        try {
            PowerManager power=getSystemService(PowerManager.class);
            wake=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Acloud:Paper");
            wake.acquire();
            try {
                android.net.wifi.WifiManager manager=(android.net.wifi.WifiManager)
                    getApplicationContext().getSystemService(WIFI_SERVICE);
                if (manager!=null) {
                    wifi=manager.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF,"Acloud:relay");
                    wifi.acquire();
                }
            } catch(RuntimeException e) { log("Không giữ được Wi-Fi khi chạy nền. Kiểm tra cài đặt pin và mạng."); }
            log(power.isIgnoringBatteryOptimizations(getPackageName())
                ?"Chạy nền · đã được miễn tối ưu pin."
                :"Chạy nền · Android đang tối ưu pin. Mở Cấu hình → Cài đặt chạy nền nếu TPS giảm hoặc relay ngắt khi chuyển ứng dụng.");
            File root=getFilesDir();
            String id=intent.getStringExtra("id");
            world=folder(this,id);
            RestoreTransaction.recover(world);
            Set<String> changed=workspace(this,id).apply();applyFileSettings(this,id,changed);
            android.content.SharedPreferences settings=getSharedPreferences("profiles",0);
            intent.putExtra("players",settings.getInt(id+".players",intent.getIntExtra("players",6)));
            intent.putExtra("view",settings.getInt(id+".view",intent.getIntExtra("view",4)));
            if (!intent.getBooleanExtra("eula",false)) throw new IOException("Chưa đồng ý EULA.");
            try (InputStream lock=getAssets().open("runtime.lock")) {
                File home=installer.prepare(root,world,lock);
                if (stopping) return;
                FilesHelper.configure(world,intent.getIntExtra("players",6),intent.getIntExtra("view",4));
                FilesHelper.write(new File(world,"eula.txt"),"eula=true\n".getBytes(StandardCharsets.UTF_8));
                File dashboard = new File(root,"dashboard.jar");
                try (InputStream stream=getAssets().open("dashboard.jar")) {
                    java.nio.file.Files.copy(stream,dashboard.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                int ram=intent.getIntExtra("ram",1024), cores=intent.getIntExtra("cores",2);
                ProcessBuilder builder=new ProcessBuilder(
                    getApplicationInfo().nativeLibraryDir+"/libacloud.so",
                    "-Xms256m","-Xmx"+ram+"m","-XX:ActiveProcessorCount="+cores,"-XX:-UsePerfData",
                    "-Djava.home="+home,"-Djava.io.tmpdir="+getCacheDir(),"-Duser.home="+world,
                    "-Djava.awt.headless=true","-Dfile.encoding=UTF-8","-Djava.net.preferIPv4Stack=true",
                    // The bundled Linux async-profiler depends on glibc. Android uses Bionic.
                    "-Dspark.backgroundProfiler=false",
                    "-Dio.netty.transport.noNative=true","-Djna.boot.library.path="+home+"/lib",
                    "-jar","paper.jar","--nogui","--nojline","--host","127.0.0.1",
                    "--add-plugin",dashboard.getAbsolutePath());
                if (bedrockEnabled) {
                    Crossplay.checkPlugins(world);
                    File via=installer.viaVersion(root);
                    cross=new Crossplay(new File(root,"crossplay/"+id));
                    cross.configure(world,name,intent.getIntExtra("players",6),intent.getIntExtra("view",4),
                        cores,via,builder.command());
                    if (stopping) return;
                    phase("Đang mở cổng Bedrock");
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT);
                    cross.start(new File(getApplicationInfo().nativeLibraryDir,"libcross.so"),ServerService::log,()->{
                        if (stopping) return;
                        log("Bộ chuyển đổi Bedrock đã thoát. Đang dừng Paper để bảo vệ thế giới.");
                        proxyFailed=true;
                        stopServer();
                    });
                } else Collections.addAll(builder.command(),"--port",Integer.toString(PORT),"--online-mode","true");
                if (stopping) return;
                builder.directory(world).redirectErrorStream(true);
                Map<String,String> env=builder.environment();
                env.put("LD_LIBRARY_PATH",home+"/lib/server:"+home+"/lib");
                env.put("JAVA_HOME",home.toString());
                env.put("HOME",world.toString());
                env.put("TMPDIR",getCacheDir().toString());
                phase("Đang mở Paper");
                // Avoid passing a background thread priority into the JVM.
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT);
                javaProcess=builder.start();
                if (stopping) javaProcess.destroy();
                try (BufferedReader reader=new BufferedReader(new InputStreamReader(javaProcess.getInputStream(),StandardCharsets.UTF_8))) {
                    for (String line;(line=reader.readLine())!=null;) {
                        Readings data=Readings.parse(line);
                        if (data!=null) {
                            readings=data;
                            sampledAt=SystemClock.elapsedRealtime();
                            history.add(sampledAt,data);
                            continue;
                        }
                        if (line.startsWith("@acloud-players ")) {
                            PlayerSnapshot names=PlayerSnapshot.parse(line);
                            if (names!=null) { playerSnapshot=names; playersAt=SystemClock.elapsedRealtime(); }
                            continue;
                        }
                        if (updateStop!=null) updateStop.observe(line);
                        boolean firstTick=PaperStartup.ready(line);
                        if (!firstTick && !line.startsWith("@acloud-block-cache")) log(line);
                        if (stopping || since!=0) continue;
                        if (!firstTick) {
                            String next=PaperStartup.phase(line);
                            if (next!=null) phase(next);
                        } else {
                            log("Paper đã xử lý tick đầu tiên.");
                            since=SystemClock.elapsedRealtime();
                            address="127.0.0.1:"+PORT;
                            if (bedrockEnabled) {
                                bedrockAddress="127.0.0.1:"+Crossplay.UDP;
                                log("Bedrock trên thiết bị · "+bedrockAddress);
                                if (account!=null && !account.bedrock)
                                    log("Relay chưa bật Bedrock. Chỉ có thể kết nối Bedrock trên thiết bị.");
                            }
                            phase("Đang chạy");
                            if (intent.getBooleanExtra("public",false)) connect(id,account);
                        }
                    }
                }
                int exit=javaProcess.waitFor();
                result=exit;
                if (!stopping && (exit!=0 || since==0)) throw new IOException("Paper đã thoát (mã "+exit+"). Xem Console.");
            }
        } catch (Exception e) {
            if (!stopping) { failed=true; log("Lỗi · "+e); }
        } finally {
            stopping=true;
            disconnect();
            if (javaProcess!=null && javaProcess.isAlive()) {
                javaProcess.destroy();
                boolean interrupted=false;
                // File and backup operations become available only after Paper really exits.
                while (javaProcess.isAlive()) {
                    try {
                        if (!javaProcess.waitFor(10,TimeUnit.SECONDS)) javaProcess.destroyForcibly();
                    } catch(InterruptedException e) {
                        interrupted=true; javaProcess.destroyForcibly();
                    }
                }
                if (interrupted) Thread.currentThread().interrupt();
            }
            if (cross!=null) cross.close();
            cycle.error=failed||proxyFailed;
            cycle.saved=!cycle.error&&updateStop!=null&&updateStop.complete(result);
            Thread old=connector;
            if(old!=null&&old.isAlive())try{old.join(15000);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            if(old!=null&&old.isAlive()){restart.cancel();log("Không khởi động lại khi kết nối relay cũ chưa đóng xong.");}
            if(wifi!=null&&wifi.isHeld())wifi.release();
            if(wake!=null&&wake.isHeld())wake.release();
        }
    }

    private void connect(String id, Account session) {
        connector=new Thread(()->{
            int delay=3;
            while (!stopping) {
                boolean[] connected={false};
                try {
                    // Validate the saved cookie and fetch the current authenticated relay configuration.
                    Account current=session.refresh();
                    Account shown=account;
                    if (shown!=null && shown.user.equals(session.user) && shown.cookie.equals(session.cookie)) account=current;
                    if (stopping) return;
                    try (Tunnel t=new Tunnel(Account.HTTP,current.socket,current.pin,name,PORT,
                            new File(getFilesDir(),id+".identity"))) {
                        relay=t;
                        if (stopping) return;
                        t.serve(host->{
                            if (stopping) return;
                            connected[0]=true;
                            address=host;
                            phase("Đang chạy");
                            log("Địa chỉ Java · "+host);
                            if (bedrockEnabled && current.bedrock) openBedrock(current,host);
                        });
                    }
                } catch(Account.Expired e) {
                    closeBedrock();
                    if (stopping) return;
                    Account shown=account;
                    if (shown!=null && shown.user.equals(session.user) && shown.cookie.equals(session.cookie)) {
                        new AccountStore(this).clear(); account=null;
                    }
                    address="127.0.0.1:"+PORT;
                    phase("Phiên đăng nhập hết hạn · Paper vẫn chạy trên thiết bị");
                    log(e.getMessage());
                    return;
                } catch(Exception e) {
                    closeBedrock();
                    if (stopping) return;
                    address="127.0.0.1:"+PORT;
                    phase("Đang nối lại relay");
                    if (connected[0]) delay=3;
                    log("Relay bị gián đoạn ("+e.getClass().getSimpleName()+") · thử lại sau "+delay+
                        " giây. Phiên đăng nhập vẫn được giữ.");
                    try { Thread.sleep(delay*1000L); }
                    catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
                    delay=Math.min(60,delay*2);
                } finally { relay=null; }
            }
        },"relay");
        connector.start();
    }
    private synchronized void openBedrock(Account session,String host) {
        if (stopping) return;
        bedrockAddress="";
        String domain=host.split(":",2)[0];
        bedrock=new BedrockTunnel(Account.HTTP,session.socket,host,Crossplay.UDP,port->{
            if (stopping || !host.equals(address)) return;
            bedrockAddress=port==0?"":domain+":"+port;
            log(port==0?"Đang kết nối lại cổng Bedrock…":"Địa chỉ Bedrock · "+bedrockAddress);
        });
        bedrock.start();
    }
    private synchronized void closeBedrock() {
        if (bedrock==null) return;
        bedrock.close();
        bedrock=null;
        bedrockAddress="";
    }
    private void disconnect() {
        closeBedrock();
        if (connector!=null) connector.interrupt();
        if (relay!=null) relay.close();
    }
    void send(String command) {
        Process p=javaProcess;
        if (p==null || !p.isAlive()) return;
        io.execute(()->{
            try {
                OutputStream stdin=p.getOutputStream();
                stdin.write((command+"\n").getBytes(StandardCharsets.UTF_8));
                stdin.flush();
            } catch(IOException e) { log("Console · "+e); }
        });
    }
    // Called only after consent. Do not use the normal watchdog's forced shutdown for an update.
    synchronized void stopForUpdate(java.util.function.Consumer<Boolean> done) {
        if (stopping || since==0 || javaProcess==null || !javaProcess.isAlive()) {
            done.accept(false);
            return;
        }
        restart.cancel();afterStop=done;beginSaveStop();
        new Handler(Looper.getMainLooper()).postDelayed(()->finishUpdateStop(false),90000);
    }
    private void beginSaveStop(){
        stopping=true;status="Đang lưu thế giới";updateStop=new UpdateStop();
        new Thread(this::disconnect,"relay-close").start();send("minecraft:save-all flush\nminecraft:stop");
    }
    private synchronized void finishUpdateStop(boolean ok) {
        java.util.function.Consumer<Boolean> done=afterStop;
        afterStop=null;
        if (done!=null) done.accept(ok);
    }
    synchronized void stopServer() {
        restart.cancel();
        if (stopping) return;
        stopping=true;
        status="Đang dừng";
        installer.stop();
        Process p=javaProcess;
        if (p!=null) {
            send("stop");
            new Thread(()->{
                try {
                    if (!p.waitFor(60,TimeUnit.SECONDS)) {
                        log("Paper chưa dừng sau 60 giây. Đang gửi tín hiệu kết thúc.");
                        p.destroy();
                    }
                } catch(InterruptedException e) { Thread.currentThread().interrupt(); }
            },"stop-watch").start();
        }
        new Thread(this::disconnect,"relay-close").start();
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level==TRIM_MEMORY_RUNNING_LOW || level==TRIM_MEMORY_RUNNING_CRITICAL)
            log("Android báo thiếu RAM. Chạy Minecraft cùng máy chủ có thể làm giảm TPS hoặc khiến hệ thống dừng ứng dụng. Hãy giảm heap và khoảng cách hiển thị.");
    }
    public void onDestroy() {
        destroyed=true;restart.cancel();
        if (instance==this) stopServer();
        super.onDestroy();
    }
}
