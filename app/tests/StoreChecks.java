package local.family.vault;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.SecretKeySpec;
import java.util.*;
public class StoreChecks {
    static int tests;
    static void yes(boolean v){if(!v)throw new AssertionError("Check "+(tests+1));tests++;}
    interface Op{void run()throws Exception;}
    static void rejects(Class<? extends Exception> type,Op action)throws Exception{
        try{action.run();throw new AssertionError("Unexpected success");}
        catch(Exception e){yes(type.isInstance(e));}
    }
    public static void main(String[] args)throws Exception {
        Path root=Files.createTempDirectory(Path.of(args[0]),"dummy-store-");
        KeyGenerator kg=KeyGenerator.getInstance("AES");kg.init(256);
        SecretKey key=kg.generateKey();
        VaultStore store=new VaultStore(root.toFile(),key);
        yes(store.people().isEmpty());
        String a=store.add("Test Mom",new CommitToken(false));
        String b=store.add("Test Dad",new CommitToken(false));
        yes(store.people().size()==2 && "Test Mom".equals(store.people().get(a))&&"Test Dad".equals(store.people().get(b)));
        rejects(IOException.class,()->store.add("test MOM",new CommitToken(false)));
        CommitToken pre=new CommitToken(false);pre.cancel();
        rejects(InterruptedIOException.class,()->store.add("Canceled profile",pre));
        yes(store.people().size()==2);
        byte[] sample="%PDF-1.7\nDUMMY_ONLY_TEST_MOM_NO_REAL_DOCUMENT\n".getBytes(StandardCharsets.UTF_8);
        byte[] photo="DUMMY_ONLY_TEST_DAD_MARKER".getBytes(StandardCharsets.UTF_8);
        CommitToken sa=new CommitToken(true);
        String idA=store.save(a,sample,sa);
        String idB=store.save(b,photo,new CommitToken(true));
        yes(sa.cancel());
        yes(store.items(a).equals(List.of(idA))&&store.items(b).equals(List.of(idB)));
        yes(Arrays.equals(sample,store.open(idA))&&Arrays.equals(photo,store.open(idB)));
        CommitToken cancelled=new CommitToken(true);cancelled.cancel();
        rejects(InterruptedIOException.class,()->store.save(a,photo,cancelled));
        yes(store.items(a).size()==1&&store.items(b).size()==1);
        VaultStore reopened=new VaultStore(root.toFile(),key);
        yes(reopened.people().equals(store.people())&&reopened.items(a).equals(List.of(idA))&&Arrays.equals(sample,reopened.open(idA)));
        byte[] sealedA=Files.readAllBytes(root.resolve(idA));byte[] sealedB=Files.readAllBytes(root.resolve(idB));
        yes(sealedA.length==sample.length+28&&sealedB.length==photo.length+28);
        for(File f:root.toFile().listFiles()){
            String raw=new String(Files.readAllBytes(f.toPath()),StandardCharsets.ISO_8859_1);
            yes(!raw.contains("DUMMY_ONLY")&&!raw.contains("Test Mom")&&!raw.contains("Test Dad"));
        }
        // Same plaintext gets independent IV/ciphertext.
        String idSame=store.save(a,sample,new CommitToken(true));
        byte[] sealedSame=Files.readAllBytes(root.resolve(idSame));
        yes(!Arrays.equals(Arrays.copyOfRange(sealedA,0,12),Arrays.copyOfRange(sealedSame,0,12))&&!Arrays.equals(sealedA,sealedSame));
        // Moving one encrypted record to another ID violates its authenticated additional data.
        Files.write(root.resolve(idA),sealedB);
        rejects(GeneralSecurityException.class,()->reopened.open(idA));
        Files.write(root.resolve(idA),sealedA);sealedA[sealedA.length-1]^=1;
        Files.write(root.resolve(idA),sealedA);
        rejects(GeneralSecurityException.class,()->reopened.open(idA));
        sealedA[sealedA.length-1]^=1;Files.write(root.resolve(idA),sealedA);
        yes(Arrays.equals(sample,reopened.open(idA)));
        VaultStore wrongKey=new VaultStore(root.toFile(),kg.generateKey());
        rejects(GeneralSecurityException.class,wrongKey::people);
        rejects(IOException.class,()->store.open("../outside"));
        rejects(IOException.class,()->store.save("missing",photo,new CommitToken(true)));
        yes(store.items(b).equals(List.of(idB)));
        System.out.println(tests+" storage checks passed: synthetic records, profiles, restart, encryption/AAD and cancellation. Android keystore NOT exercised.");
    }
}
