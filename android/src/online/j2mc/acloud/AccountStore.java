package online.j2mc.acloud;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.*;
import java.security.KeyStore;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/** Device-local session storage, excluded from backup and world exports. */
final class AccountStore {
    private static final String ALIAS="acloud.panel.session.v1";
    private final AtomicFile file;

    AccountStore(Context context) {
        file=new AtomicFile(new File(context.getNoBackupFilesDir(),"panel-session"));
    }
    private SecretKey key() throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS)) return (SecretKey)store.getKey(ALIAS,null);
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
    synchronized void save(Account account) throws Exception {
        byte[] bytes=SessionCodec.encode(account,key());
        FileOutputStream stream=file.startWrite();
        try {
            stream.write(bytes);
            file.finishWrite(stream);
        } catch (Exception e) { file.failWrite(stream); throw e; }
    }
    synchronized Account load() throws Exception {
        byte[] bytes;
        try { bytes=file.readFully(); }
        catch (FileNotFoundException e) { return null; }
        return SessionCodec.decode(bytes,key());
    }
    synchronized void clear() { file.delete(); }
}
