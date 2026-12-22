package online.j2mc.acloud;

import java.io.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.*;
import okhttp3.*;
import org.json.JSONObject;

public final class AccountActionsTest {
    private static void check(boolean condition) {if (!condition) throw new AssertionError();}
    public static void main(String[] args) throws Exception {
        String old="__Host-acloud="+new String(new char[64]).replace('\0','a');
        String rotated="__Host-acloud="+new String(new char[64]).replace('\0','c');
        String pin=new String(new char[64]).replace('\0','b');
        AtomicInteger status=new AtomicInteger(200), calls=new AtomicInteger();
        OkHttpClient http=new OkHttpClient.Builder().addInterceptor(chain->{
            Request r=chain.request();calls.incrementAndGet();
            check(r.header("Origin").equals(Account.ORIGIN));
            String path=r.url().encodedPath(), payload="{}";
            Response.Builder response=new Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(status.get()).message("test");
            if (path.equals("/auth/password")) {
                check(r.method().equals("POST") && r.header("Cookie").equals(old));
                okio.Buffer bytes=new okio.Buffer();r.body().writeTo(bytes);JSONObject body=new JSONObject(bytes.readUtf8());
                check(body.getString("user").equals("alice") && body.getString("password").equals("current"));
                check(body.getString("next").equals("a-new-password-123"));response.header("Set-Cookie",rotated+"; Secure; HttpOnly");
            } else if (path.equals("/auth/others")) {
                check(r.header("Cookie").equals(rotated));
                okio.Buffer bytes=new okio.Buffer();r.body().writeTo(bytes);check(new JSONObject(bytes.readUtf8()).getString("user").equals("alice"));
            } else if (path.equals("/relay/config")) {
                payload="{\"user\":\"alice\",\"fingerprint\":\""+pin+"\",\"bedrock\":true,\"perUser\":4}";
            } else throw new AssertionError(path);
            return response.body(ResponseBody.create(MediaType.parse("application/json"),payload)).build();
        }).build();
        Account original=new Account("alice",pin,old,true);
        Account fresh=original.refresh(http);check(fresh.serverLimit==4);
        Account updated=fresh.changePassword(http,"current","a-new-password-123");
        check(updated.cookie.equals(rotated) && updated.serverLimit==4 && original.cookie.equals(old));
        updated.logoutOthers(http);
        KeyGenerator generator=KeyGenerator.getInstance("AES");SecretKey key=generator.generateKey();
        Account stored=SessionCodec.decode(SessionCodec.encode(updated,key),key);
        check(stored.cookie.equals(rotated) && stored.serverLimit==4);
        ByteArrayOutputStream plain=new ByteArrayOutputStream();DataOutputStream data=new DataOutputStream(plain);
        data.writeUTF("alice");data.writeUTF(pin);data.writeUTF(old);data.writeBoolean(true);data.flush();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key);
        byte[] encrypted=cipher.doFinal(plain.toByteArray());
        ByteArrayOutputStream legacy=new ByteArrayOutputStream();DataOutputStream envelope=new DataOutputStream(legacy);
        envelope.writeInt(1);envelope.writeInt(cipher.getIV().length);envelope.write(cipher.getIV());envelope.write(encrypted);envelope.flush();
        Account migrated=SessionCodec.decode(legacy.toByteArray(),key);
        check(migrated.cookie.equals(old) && migrated.serverLimit==-1);
        int before=calls.get();
        try {fresh.changePassword(http,"current","short");throw new AssertionError();}catch(IOException expected) {}
        check(calls.get()==before);
        status.set(401);
        try {fresh.changePassword(http,"current","a-new-password-123");throw new AssertionError();}catch(IOException expected) {}
        check(original.cookie.equals(old));
        System.out.println("Account password cookie rotation, other-session revocation and pre-0.3.4 session migration OK");
    }
}
