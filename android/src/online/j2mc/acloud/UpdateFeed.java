package online.j2mc.acloud;

import android.content.Context;
import android.content.pm.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.json.JSONObject;

/** The channel is compiled into the APK. Release discovery never enumerates GitHub releases. */
final class UpdateFeed {
    private static final String RELEASES="https://github.com/kiemlol/Acloud/releases/download/";
    private static final int MAX_APK=128*1024*1024;
    private static final OkHttpClient HTTP=new OkHttpClient.Builder()
        .followSslRedirects(false)
        .connectionPool(new ConnectionPool(0,1,TimeUnit.SECONDS))
        .connectTimeout(6,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).build();

    final long code;
    final String name,notes,url,sha;
    private UpdateFeed(JSONObject doc,HttpUrl source) throws Exception {
        if (!(doc.get("versionCode") instanceof Integer)) throw invalid();
        code=doc.getInt("versionCode");
        name=doc.getString("versionName");
        notes=doc.getString("notes");
        url=doc.getString("apkUrl");
        sha=doc.getString("sha256");
        if (code<1 || name.length()>60 || notes.trim().isEmpty() || notes.length()>4000 ||
            !sha.matches("[a-f0-9]{64}") || doc.optBoolean("prerelease",false) || doc.optBoolean("draft",false))
            throw invalid();
        HttpUrl asset=https(url);
        if (BuildChannel.TEST) {
            if (!"test".equals(doc.getString("channel")) || !name.matches("[0-9]+[.][0-9]+[.][0-9]+-test[.][0-9]+")
                || !asset.host().equals(source.host()) || asset.port()!=source.port()) throw invalid();
        } else if (!"stable".equals(doc.getString("channel")) || !name.matches("[0-9]+[.][0-9]+[.][0-9]+")
            || !url.equals(RELEASES+"android-v"+name+"/Acloud-"+name+"-arm64.apk")) throw invalid();
    }

    static final class Failure extends IOException {
        Failure(String message) { super(message); }
    }
    static IOException invalid() { return new Failure("Thông tin cập nhật không hợp lệ."); }
    private static HttpUrl https(String value) throws IOException {
        HttpUrl url=HttpUrl.parse(value);
        if (url==null || !url.isHttps() || !url.username().isEmpty() || !url.password().isEmpty()
            || url.fragment()!=null) throw invalid();
        return url;
    }
    static HttpUrl source(String testURL) throws IOException {
        if (!BuildChannel.TEST) return HttpUrl.get(RELEASES+"android-stable/latest.json");
        HttpUrl source=https(testURL);
        if (!source.encodedPath().endsWith("/test-latest.json")) throw invalid();
        return source;
    }
    private static Response fetch(HttpUrl url,int seconds) throws IOException {
        Call call=HTTP.newCall(new Request.Builder().url(url).header("Cache-Control","no-cache").build());
        call.timeout().timeout(seconds,TimeUnit.SECONDS);
        Response response=call.execute();
        if (response.code()!=200 || !response.request().url().isHttps() || response.body()==null) {
            response.close();
            throw new Failure("Không tải được bản cập nhật (HTTP "+response.code()+").");
        }
        return response;
    }
    static UpdateFeed check(String testURL,long installed) throws Exception {
        HttpUrl source=source(testURL);
        try (Response r=fetch(source,12)) {
            okio.BufferedSource body=r.body().source();
            if (body.request(32769)) throw invalid();
            UpdateFeed offer=new UpdateFeed(new JSONObject(body.readString(StandardCharsets.UTF_8)),source);
            return offer.code>installed?offer:null;
        }
    }

    File download(Context context) throws Exception {
        File apk=File.createTempFile("update-",".apk",context.getCacheDir());
        try {
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            try (Response r=fetch(https(url),240);
                 InputStream in=r.body().byteStream(); FileOutputStream out=new FileOutputStream(apk)) {
                if (r.body().contentLength()>MAX_APK) throw invalid();
                byte[] bytes=new byte[65536];
                int total=0;
                for (int n;(n=in.read(bytes))!=-1;) {
                    total+=n;
                    if (total>MAX_APK || Thread.currentThread().isInterrupted()) throw invalid();
                    hash.update(bytes,0,n);
                    out.write(bytes,0,n);
                }
                out.getFD().sync();
            }
            if (!Installer.hex(hash.digest()).equals(sha)) throw new Failure("Sai SHA-256. Đã hủy cập nhật.");
            verify(context,apk);
            return apk;
        } catch (Exception failure) {
            apk.delete();
            throw failure;
        }
    }
    private static Signature signer(PackageInfo p) throws IOException {
        Signature[] certs=p.signingInfo==null?null:p.signingInfo.getApkContentsSigners();
        if (certs==null || certs.length!=1) throw new Failure("Không xác minh được chữ ký APK.");
        return certs[0];
    }
    private void verify(Context context,File apk) throws Exception {
        PackageManager pm=context.getPackageManager();
        PackageInfo current=pm.getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
        // Android 9 only collects archive signing details when the legacy flag is also set.
        // Always compare the actual current signers via SigningInfo, never signing history.
        int flags=PackageManager.GET_SIGNING_CERTIFICATES;
        if (android.os.Build.VERSION.SDK_INT==28) flags|=PackageManager.GET_SIGNATURES;
        PackageInfo next=pm.getPackageArchiveInfo(apk.getAbsolutePath(),flags);
        if (next==null || !current.packageName.equals(next.packageName))
            throw new Failure("APK không thuộc ứng dụng Acloud.");
        if (code!=next.getLongVersionCode() || code<=current.getLongVersionCode() || !name.equals(next.versionName))
            throw new Failure("Phiên bản APK không khớp.");
        if (!signer(current).equals(signer(next))) throw new Failure("Chữ ký APK không khớp với Acloud đã cài.");
    }
}
