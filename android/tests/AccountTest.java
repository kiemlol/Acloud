package online.j2mc.acloud;

import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import okhttp3.*;
import org.json.JSONObject;

public final class AccountTest {
    private static void check(boolean condition) { if (!condition) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        String cookie="__Host-acloud="+new String(new char[64]).replace('\0','a');
        String pin=new String(new char[64]).replace('\0','b');
        AtomicInteger code=new AtomicInteger(200);
        OkHttpClient http=new OkHttpClient.Builder().addInterceptor(chain->{
            Request request=chain.request();
            String payload;
            if (request.url().encodedPath().equals("/auth/login")) {
                okio.Buffer body=new okio.Buffer(); request.body().writeTo(body);
                JSONObject login=new JSONObject(body.readUtf8());
                check(login.getBoolean("remember"));
                check(login.getString("password").equals("temporary-password"));
                payload="{}";
            } else {
                check(cookie.equals(request.header("Cookie")));
                if (code.get()==0) throw new IOException("offline");
                payload="{\"user\":\"alice\",\"fingerprint\":\""+pin+"\",\"bedrock\":true}";
            }
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(code.get()).message("test").header("Set-Cookie",cookie+"; Secure; HttpOnly")
                .body(ResponseBody.create(MediaType.parse("application/json"),payload)).build();
        }).build();
        Account original=Account.login(http,"alice","temporary-password");
        check(original.bedrock && original.user.equals("alice"));
        KeyGenerator generator=KeyGenerator.getInstance("AES"); generator.init(256);
        SecretKey key=generator.generateKey();
        Path file=Files.createTempFile(Paths.get(args[0]),"session-",".bin");
        try {
            byte[] encrypted=SessionCodec.encode(original,key);
            check(!new String(encrypted,java.nio.charset.StandardCharsets.ISO_8859_1).contains(cookie));
            Files.write(file,encrypted);
            Account restored=SessionCodec.decode(Files.readAllBytes(file),key);
            check(restored!=original && restored.user.equals(original.user) && restored.pin.equals(pin));
            check(restored.socket.header("Cookie").equals(cookie) && restored.bedrock);
            check(restored.refresh(http).cookie.equals(cookie));
            code.set(0);
            try { restored.refresh(http); throw new AssertionError(); }
            catch(Account.Expired wrong) { throw new AssertionError("Network loss must preserve login",wrong); }
            catch(IOException expected) {}
            check(SessionCodec.decode(Files.readAllBytes(file),key).cookie.equals(cookie));
            code.set(401);
            try { restored.refresh(http); throw new AssertionError(); }
            catch(Account.Expired expected) {}
            code.set(503);
            try { restored.refresh(http); throw new AssertionError(); }
            catch(Account.Expired wrong) { throw new AssertionError("Server failure must preserve login",wrong); }
            catch(IOException expected) {}
            byte[] damaged=Arrays.copyOf(encrypted,encrypted.length); damaged[damaged.length-1]^=1;
            try { SessionCodec.decode(damaged,key); throw new AssertionError(); }
            catch(javax.crypto.AEADBadTagException expected) {}
            try { SessionCodec.decode(encrypted,generator.generateKey()); throw new AssertionError(); }
            catch(javax.crypto.AEADBadTagException expected) {}
            try { SessionCodec.decode(new byte[4097],key); throw new AssertionError(); }
            catch(IOException expected) {}
            System.out.println("Remembered login, encrypted session reopen, expiry and network failure handling OK");
        } finally { Files.deleteIfExists(file); }
    }
}
