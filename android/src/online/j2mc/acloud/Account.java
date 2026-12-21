package online.j2mc.acloud;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.json.JSONObject;

/** Credentials stay in memory and never enter the Paper process, arguments or files. */
final class Account {
    static final String ORIGIN="https://panel.j2mc.online";
    static final OkHttpClient HTTP=new OkHttpClient.Builder().followRedirects(false)
        .pingInterval(20,TimeUnit.SECONDS).build();
    final String user, pin;
    final Request socket;
    final boolean bedrock;
    private final String cookie;

    private Account(String user,String pin,String cookie,boolean bedrock) {
        this.bedrock=bedrock;
        this.user=user;
        this.pin=pin;
        this.cookie=cookie;
        socket=base("/relay/ws?user="+user).header("Cookie",cookie).build();
    }
    private static Request.Builder base(String path) {
        return new Request.Builder().url(ORIGIN+path).header("Origin",ORIGIN);
    }
    static Account login(String username,String password) throws Exception {
        String json=new JSONObject().put("user",username).put("password",password).put("remember",false).toString();
        String cookie;
        try (Response r=HTTP.newCall(base("/auth/login").post(RequestBody.create(MediaType.parse("application/json"),json)).build()).execute()) {
            if (!r.isSuccessful()) throw new IOException(r.code()==401 ? "Tên đăng nhập hoặc mật khẩu không đúng." :
                "Không đăng nhập được · HTTP "+r.code());
            cookie=r.header("Set-Cookie","").split(";",2)[0];
            if (!cookie.matches("__Host-acloud=[a-f0-9]{64}")) throw new IOException("Phiên đăng nhập không hợp lệ.");
        }
        try (Response r=HTTP.newCall(base("/relay/config").header("Cookie",cookie).build()).execute()) {
            if (!r.isSuccessful()) throw new IOException("Không lấy được cấu hình relay.");
            JSONObject config=new JSONObject(r.body().string());
            String pin=config.getString("fingerprint");
            if (!username.equals(config.getString("user")) || !pin.matches("[a-f0-9]{64}"))
                throw new IOException("Cấu hình relay không hợp lệ.");
            return new Account(username,pin,cookie,config.optBoolean("bedrock",false));
        }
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
