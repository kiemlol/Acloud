package online.j2mc.acloud;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.json.JSONObject;

/** The password is never retained. Only the session is saved by AccountStore. */
final class Account {
    static final String ORIGIN="https://panel.j2mc.online";
    static final OkHttpClient HTTP=new OkHttpClient.Builder().followRedirects(false)
        .pingInterval(20,TimeUnit.SECONDS).build();
    final String user, pin;
    final Request socket;
    final boolean bedrock;
    final int serverLimit;
    final String cookie;

    Account(String user,String pin,String cookie,boolean bedrock) { this(user,pin,cookie,bedrock,-1); }
    Account(String user,String pin,String cookie,boolean bedrock,int serverLimit) {
        if (!user.matches("[a-z0-9_-]{1,48}") || !pin.matches("[a-f0-9]{64}") ||
                !cookie.matches("__Host-acloud=[a-f0-9]{64}"))
            throw new IllegalArgumentException("Phiên đăng nhập không hợp lệ.");
        this.bedrock=bedrock;
        this.serverLimit=serverLimit>0?serverLimit:-1;
        this.user=user;
        this.pin=pin;
        this.cookie=cookie;
        socket=base("/relay/ws?user="+user).header("Cookie",cookie).build();
    }
    private static Request.Builder base(String path) {
        return new Request.Builder().url(ORIGIN+path).header("Origin",ORIGIN);
    }
    static Account login(String username,String password) throws Exception {
        return login(HTTP,username,password);
    }
    static Account login(OkHttpClient http,String username,String password) throws Exception {
        String json=new JSONObject().put("user",username).put("password",password).put("remember",true).toString();
        String cookie;
        try (Response r=http.newCall(base("/auth/login").post(RequestBody.create(MediaType.parse("application/json"),json)).build()).execute()) {
            if (!r.isSuccessful()) throw new IOException(r.code()==401 ? "Tên đăng nhập hoặc mật khẩu không đúng." :
                "Không đăng nhập được · HTTP "+r.code());
            cookie=r.header("Set-Cookie","").split(";",2)[0];
            if (!cookie.matches("__Host-acloud=[a-f0-9]{64}")) throw new IOException("Phiên đăng nhập không hợp lệ.");
        }
        return configuration(http,username,cookie);
    }
    Account refresh() throws Exception { return refresh(HTTP); }
    Account refresh(OkHttpClient http) throws Exception { return configuration(http,user,cookie); }
    static final class Expired extends IOException {
        Expired() { super("Phiên đăng nhập đã hết hạn hoặc bị thu hồi. Dừng máy chủ và đăng nhập lại."); }
    }
    private static Account configuration(OkHttpClient http,String username,String cookie) throws Exception {
        try (Response r=http.newCall(base("/relay/config").header("Cookie",cookie).build()).execute()) {
            if (r.code()==401) throw new Expired();
            if (!r.isSuccessful()) throw new IOException("Không lấy được cấu hình relay.");
            JSONObject config=new JSONObject(r.body().string());
            String pin=config.getString("fingerprint");
            if (!username.equals(config.getString("user")) || !pin.matches("[a-f0-9]{64}"))
                throw new IOException("Cấu hình relay không hợp lệ.");
            return new Account(username,pin,cookie,config.optBoolean("bedrock",false),config.optInt("perUser",-1));
        }
    }
    Account changePassword(String current,String next) throws Exception {
        return changePassword(HTTP,current,next);
    }
    Account changePassword(OkHttpClient http,String current,String next) throws Exception {
        int length=next.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        if (next.length()<12 || length>256) throw new IOException("Mật khẩu mới cần ít nhất 12 ký tự và tối đa 256 byte.");
        JSONObject body=new JSONObject().put("user",user).put("password",current).put("next",next);
        try (Response response=post(http,"password",body)) {
            requireSuccess(response);
            String rotated=response.header("Set-Cookie","").split(";",2)[0];
            if (!rotated.matches("__Host-acloud=[a-f0-9]{64}"))
                throw new IOException("Mật khẩu có thể đã đổi nhưng chưa nhận được phiên mới. Hãy đăng nhập lại bằng mật khẩu mới.");
            return new Account(user,pin,rotated,bedrock,serverLimit);
        }
    }
    void logoutOthers() throws Exception { logoutOthers(HTTP); }
    void logoutOthers(OkHttpClient http) throws Exception {
        try (Response response=post(http,"others",new JSONObject().put("user",user))) { requireSuccess(response); }
    }
    private Response post(OkHttpClient http,String action,JSONObject body) throws IOException {
        return http.newCall(base("/auth/"+action).header("Cookie",cookie)
            .post(RequestBody.create(MediaType.parse("application/json"),body.toString())).build()).execute();
    }
    private static void requireSuccess(Response response) throws IOException {
        if (response.isSuccessful()) return;
        if (response.code()==401) throw new IOException("Phiên đã hết hạn hoặc mật khẩu hiện tại chưa đúng.");
        if (response.code()==429) throw new IOException("Thao tác quá nhanh. Hãy thử lại sau.");
        throw new IOException("Không thực hiện được yêu cầu tài khoản · HTTP "+response.code());
    }
    void logout() throws IOException {
        // The panel checks both the session cookie and its owner's name.
        String body="{\"user\":"+JSONObject.quote(user)+"}";
        try (Response response=HTTP.newCall(base("/auth/logout").header("Cookie",cookie)
                .post(RequestBody.create(MediaType.parse("application/json"),body)).build()).execute()) {
            if (!response.isSuccessful() && response.code()!=401) throw new IOException("Không thể thu hồi phiên.");
        }
    }
}
