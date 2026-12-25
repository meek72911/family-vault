package local.family.vault;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.util.*;
import java.util.regex.Pattern;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Portable encrypted record store. Android production code supplies an auth-bound AndroidKeyStore key. */
class VaultStore {
    static final Object STORE_LOCK=new Object();
    private static final String UUID_PART="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final Pattern PERSON=Pattern.compile(UUID_PART+"\\.person");
    private static final Pattern ITEM=Pattern.compile(UUID_PART+"\\.person\\.[0-9]{1,19}\\."+UUID_PART+"\\.item");
    private final File root;
    private final Key key;
    VaultStore(File root,Key key) throws IOException {
        this.root=root;this.key=Objects.requireNonNull(key);
        synchronized(STORE_LOCK){
            for(String f:names()) if(f.endsWith(".tmp")) new File(root,f).delete();
        }
    }
    private String[] names() throws IOException {String[] names=root.list();if(names==null)throw new IOException("Storage unavailable");return names;}
    Map<String,String> people() throws Exception {
        Map<String,String> result=new LinkedHashMap<>();
        for(String id:BloodIndex.select(names(),null))
            {byte[] raw=open(id);try{result.put(id,new String(raw,UTF_8));}finally{Arrays.fill(raw,(byte)0);}}
        return result;
    }
    String add(String name,CommitToken token) throws Exception {
        synchronized(STORE_LOCK){
        if(token.cancelled.get())throw new InterruptedIOException();
        for(String other:people().values()) if(other.equalsIgnoreCase(name)) throw new IOException();
        String id=UUID.randomUUID()+".person";
        byte[] bytes=name.getBytes(UTF_8);
        try{write(id,bytes,token);return id;}finally{Arrays.fill(bytes,(byte)0);}
        }
    }
    List<String> items(String person) {
        String[] names=root.list();
        if(names==null)throw new IllegalStateException("Storage unavailable");
        return BloodIndex.select(names,person);
    }
    String save(String person,byte[] data,CommitToken token) throws Exception {
        synchronized(STORE_LOCK){
        if(token.cancelled.get())throw new InterruptedIOException();
        if(!PERSON.matcher(person).matches())throw new IOException("Invalid profile identifier");
        Arrays.fill(open(person),(byte)0);
        String id=person+"."+System.currentTimeMillis()+"."+UUID.randomUUID()+".item";
        write(id,data,token);
        return id;
        }
    }
    // Internal portable-backup staging only; never expose the device-bound key.
    File backupRoot(){return root;}
    VaultStore backupStage(File directory)throws IOException{return new VaultStore(directory,key);}
    void backupWrite(String id,byte[] data,CommitToken token)throws Exception {
        if(!PERSON.matcher(id).matches()&&!ITEM.matcher(id).matches())throw new IOException("Invalid backup record");
        if(new File(root,id).exists())throw new IOException("Duplicate backup record");
        write(id,data,token);
    }
    private void write(String id,byte[] bytes,CommitToken token) throws Exception {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key);
        c.updateAAD(id.getBytes(UTF_8));
        byte[] sealed=c.doFinal(bytes);
        if(c.getIV().length!=12) throw new IOException();
        File temp=File.createTempFile("new",".tmp",root);
        try {
            try(FileOutputStream out=new FileOutputStream(temp)) {
                out.write(c.getIV());
                out.write(sealed);
                out.getFD().sync();
            }
            token.publish(()->Files.move(temp.toPath(),new File(root,id).toPath(),StandardCopyOption.ATOMIC_MOVE));
        } finally { temp.delete(); }
    }
    byte[] open(String id) throws Exception {
        if(!PERSON.matcher(id).matches()&&!ITEM.matcher(id).matches()) throw new IOException("Invalid file identifier");
        File file=new File(root,id);
        if(file.length()>Bounded.MAX+28 || file.length()<29) throw new IOException();
        byte[] bytes=Files.readAllBytes(file.toPath());
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,bytes,0,12));
        c.updateAAD(id.getBytes(UTF_8));
        return c.doFinal(bytes,12,bytes.length-12);
    }
}
