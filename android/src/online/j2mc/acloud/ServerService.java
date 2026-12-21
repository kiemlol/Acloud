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
    static volatile Readings readings;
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
    volatile boolean stopping;
    private volatile Process javaProcess;
    private volatile Tunnel relay;
    private volatile Thread connector;
    private String name;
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
        status="Đang chuẩn bị";
        address="";
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL,"Máy chủ Minecraft",NotificationManager.IMPORTANCE_LOW));
        startForeground(NOTIFICATION,notification());
        wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Acloud:Paper");
        wake.acquire();
        new Thread(()->runServer(intent),"paper-host").start();
        return START_NOT_STICKY;
    }

    static File folder(Context context,String id) {
        if (!id.matches("[a-z0-9-]{1,40}")) throw new IllegalArgumentException("Tên máy chủ không hợp lệ.");
        return new File(context.getFilesDir(),"servers/"+id);
    }
    private void runServer(Intent intent) {
        boolean failed=false;
        try {
            File root=getFilesDir();
            String id=intent.getStringExtra("id");
            world=folder(this,id);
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
                    "-Dio.netty.transport.noNative=true","-Djna.boot.library.path="+home+"/lib",
                    "-jar","paper.jar","--nogui","--nojline","--host","127.0.0.1",
                    "--port",Integer.toString(PORT),"--online-mode","true","--add-plugin",dashboard.getAbsolutePath());
                builder.directory(world).redirectErrorStream(true);
                Map<String,String> env=builder.environment();
                env.put("LD_LIBRARY_PATH",home+"/lib/server:"+home+"/lib");
                env.put("JAVA_HOME",home.toString());
                env.put("HOME",world.toString());
                env.put("TMPDIR",getCacheDir().toString());
                phase("Đang mở Paper");
                javaProcess=builder.start();
                if (stopping) javaProcess.destroy();
                try (BufferedReader reader=new BufferedReader(new InputStreamReader(javaProcess.getInputStream(),StandardCharsets.UTF_8))) {
                    for (String line;(line=reader.readLine())!=null;) {
                        Readings data=Readings.parse(line);
                        if (data!=null) {
                            readings=data;
                            sampledAt=SystemClock.elapsedRealtime();
                            continue;
                        }
                        log(line);
                        if (!stopping && since==0 && line.contains("Done (") && line.contains("For help")) {
                            since=SystemClock.elapsedRealtime();
                            address="127.0.0.1:"+PORT;
                            phase("Đang chạy");
                            if (intent.getBooleanExtra("public",false)) connect(id,account);
                        }
                    }
                }
                int exit=javaProcess.waitFor();
                if (!stopping && (exit!=0 || since==0)) throw new IOException("Paper đã thoát (mã "+exit+"). Xem Console.");
            }
        } catch (Exception e) {
            if (!stopping) { failed=true; log("Lỗi · "+e); }
        } finally {
            stopping=true;
            disconnect();
            if (javaProcess!=null && javaProcess.isAlive()) javaProcess.destroy();
            boolean error=failed;
            new Handler(Looper.getMainLooper()).post(()->{
                if (wake.isHeld()) wake.release();
                status=error ? "Lỗi · xem Console" : "Đã dừng";
                address="";
                since=0;
                readings=null;
                stopForeground(STOP_FOREGROUND_REMOVE);
                instance=null;
                busy.set(false);
                stopSelf();
            });
        }
    }

    private void connect(String id, Account session) {
        connector=new Thread(()->{
            try (Tunnel t=new Tunnel(Account.HTTP,session.socket,session.pin,name,PORT,new File(getFilesDir(),id+".identity"))) {
                relay=t;
                int delay=3;
                while (!stopping) {
                    try {
                        t.serve(host->{
                            if (stopping) return;
                            address=host;
                            phase("Đang chạy");
                            log("Địa chỉ Java · "+host);
                        });
                    } catch(Exception e) {
                        if (stopping) return;
                        address="127.0.0.1:"+PORT;
                        phase("Đang nối lại relay");
                        log("Relay · "+e+". Kiểm tra tài khoản và giới hạn máy chủ.");
                        Thread.sleep(delay*1000L);
                        delay=Math.min(60,delay*2);
                    }
                }
            } catch(Exception e) { if (!stopping) log("Relay · "+e); }
        },"relay");
        connector.start();
    }
    private void disconnect() {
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
    void stopServer() {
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
    public void onDestroy() {
        if (instance==this) stopServer();
        super.onDestroy();
    }
}
