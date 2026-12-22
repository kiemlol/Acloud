package online.j2mc.acloud;

import java.io.*;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Versioned session envelope. The encryption key stays in AndroidKeyStore. */
final class SessionCodec {
    static byte[] encode(Account account,SecretKey key) throws Exception {
        ByteArrayOutputStream payload=new ByteArrayOutputStream();
        try (DataOutputStream out=new DataOutputStream(payload)) {
            out.writeUTF(account.user); out.writeUTF(account.pin);
            out.writeUTF(account.cookie); out.writeBoolean(account.bedrock); out.writeInt(account.serverLimit);
        }
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key);
        byte[] encrypted=cipher.doFinal(payload.toByteArray()), iv=cipher.getIV();
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        try (DataOutputStream out=new DataOutputStream(buffer)) {
            out.writeInt(1); out.writeInt(iv.length); out.write(iv); out.write(encrypted);
        }
        return buffer.toByteArray();
    }
    static Account decode(byte[] bytes,SecretKey key) throws Exception {
        if (bytes.length>4096) throw new IOException("Phiên đã lưu không hợp lệ.");
        try (DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readInt()!=1 || in.readInt()!=12) throw new IOException("Phiên đã lưu không hợp lệ.");
            byte[] iv=new byte[12]; in.readFully(iv);
            byte[] encrypted=new byte[in.available()]; in.readFully(encrypted);
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,iv));
            try (DataInputStream data=new DataInputStream(new ByteArrayInputStream(cipher.doFinal(encrypted)))) {
                String user=data.readUTF(), pin=data.readUTF(), cookie=data.readUTF();
                boolean bedrock=data.readBoolean();
                int limit=data.available()==4?data.readInt():-1;
                if (data.available()!=0) throw new IOException("Phiên đã lưu không hợp lệ.");
                return new Account(user,pin,cookie,bedrock,limit);
            }
        }
    }
}
