package local.family.vault;
import android.content.Context;
import android.security.keystore.*;
import java.io.*;
import java.security.*;
import javax.crypto.*;
import static android.security.keystore.KeyProperties.*;

/** Production store: only the AndroidKeyStore authentication-required key is used. */
final class Vault extends VaultStore {
    private static final String ALIAS="family-v1";
    Vault(Context context) throws Exception {
        super(context.getNoBackupFilesDir(),loadKey(context.getNoBackupFilesDir()));
    }
    private static Key loadKey(File root) throws Exception {
        synchronized(STORE_LOCK){
            KeyStore ks=KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            Key key;
            if(!ks.containsAlias(ALIAS)){
                String[] files=root.list();
                if(files==null||files.length!=0)throw new IOException("Missing storage key");
                KeyGenerator kg=KeyGenerator.getInstance(KEY_ALGORITHM_AES,"AndroidKeyStore");
                kg.init(new KeyGenParameterSpec.Builder(ALIAS,PURPOSE_ENCRYPT|PURPOSE_DECRYPT)
                    .setBlockModes(BLOCK_MODE_GCM).setEncryptionPaddings(ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).setUserAuthenticationRequired(true)
                    .setUserAuthenticationParameters(300,AUTH_DEVICE_CREDENTIAL|AUTH_BIOMETRIC_STRONG).build());
                key=kg.generateKey();
            }else key=ks.getKey(ALIAS,null);
            if(key==null)throw new IOException("Storage key unavailable");
            return key;
        }
    }
}
