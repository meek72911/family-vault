package local.family.vault;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.util.*;
import java.util.regex.Pattern;
import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * FVB v1 portable authenticated archive. The archive contains no device-bound key,
 * clear document names/profile data, or plaintext disk staging. Only this encrypted
 * archive may cross a user-selected provider boundary. Restore into an EMPTY vault.
 * Host tests cannot establish Android Keystore or Drive runtime behavior.
 */
final class PortableBackup {
    static final int MAX_FILES=512, MAX_PROFILES=64, MAX_TOTAL=128*1024*1024;
    static final int MAX_ARCHIVE=MAX_TOTAL + 128*1024;
    private static final int ITERS=600000, TAG=16, HEADER=32, MAX_ID=128;
    private static final byte[] MAGIC={'F','V','B','1',0,0,0,1};
    private static final SecureRandom RANDOM=new SecureRandom();
    private static final String UUID="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final Pattern PERSON=Pattern.compile(UUID+"\\.person");
    private static final Pattern ITEM=Pattern.compile(UUID+"\\.person\\.[0-9]{1,19}\\."+UUID+"\\.item");
    interface DocumentCheck {void validate(byte[] document)throws Exception;}
    static final class Stats {
        final int profiles,documents;
        final long contentBytes;
        Stats(int p,int d,long b){profiles=p;documents=d;contentBytes=b;}
    }

    static Stats exportFile(VaultStore store, File encryptedTemp, char[] pass, CommitToken cancel) throws Exception {
        // Caller creates a private scratch file outside the vault. Do not open any external
        // provider stream while holding the store lock.
        synchronized(VaultStore.STORE_LOCK){
            Path path=encryptedTemp.toPath();
            if(path.toRealPath().startsWith(store.backupRoot().toPath().toRealPath()))throw new IOException("Backup must be outside vault");
            try(FileOutputStream f=new FileOutputStream(encryptedTemp);
                DataOutputStream out=new DataOutputStream(new BufferedOutputStream(f))){
                check(cancel);
                byte[] header=new byte[HEADER];RANDOM.nextBytes(header);System.arraycopy(MAGIC,0,header,0,MAGIC.length);
                SecretKeySpec key=derive(pass,header);
                check(cancel);out.write(header);
                List<String> ids=orderedIds(store.backupRoot());
                State state=new State();
                int seq=0;
                for(String id:ids){
                    check(cancel);byte[] data=store.open(id);
                    try {
                        state.record(id,data,null);
                        byte[] idBytes=id.getBytes(UTF_8);
                        byte[] payload=ByteBuffer.allocate(3+idBytes.length+data.length).put((byte)1)
                            .putShort((short)idBytes.length).put(idBytes).put(data).array();
                        try{writeFrame(out,key,header,seq++,payload);}finally{Arrays.fill(payload,(byte)0);}
                    }finally{Arrays.fill(data,(byte)0);}
                }
                check(cancel);
                if(state.profiles.isEmpty())throw new IOException("No profiles to back up");
                writeFrame(out,key,header,seq,new byte[]{0});
                out.flush();f.getFD().sync();check(cancel);
                return state.stats();
            }catch(Exception e){Files.deleteIfExists(path);throw e;}
        }
    }

    static Stats restoreFile(VaultStore store,File encryptedFile,char[] pass,CommitToken cancel,DocumentCheck documentCheck)throws Exception {
        // Provider must first be copied into a bounded private encrypted temp file.
        // All restored records are encrypted using the new device key before being staged.
        if(documentCheck==null)throw new IllegalArgumentException("Document validator required");
        if(encryptedFile.length()<HEADER+4+TAG+1 || encryptedFile.length()>MAX_ARCHIVE)throw new IOException("Invalid backup size");
        synchronized(VaultStore.STORE_LOCK){
            File root=store.backupRoot();
            ensureEmpty(root);check(cancel);
            Path staging=Files.createTempDirectory(root.getParentFile().toPath(),".fvb-restore-");
            try {
                VaultStore stage=store.backupStage(staging.toFile());
                State state=new State();
                try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(encryptedFile)))){
                    byte[] header=new byte[HEADER];in.readFully(header);
                    for(int i=0;i<MAGIC.length;i++)if(header[i]!=MAGIC[i])throw new IOException("Unsupported backup format");
                    check(cancel);SecretKeySpec key=derive(pass,header);
                    check(cancel);for(int seq=0;;seq++){
                        check(cancel);
                        if(seq>MAX_FILES)throw new IOException("Too many records");
                        byte[] data=readFrame(in,key,header,seq);
                        try{
                            if(data.length==1&&data[0]==0){
                                if(in.read()!=-1)throw new IOException("Trailing data");
                                if(state.profiles.isEmpty())throw new IOException("Missing profiles");
                                ensureEmpty(root);
                                // One commit operation. Existing data must never be overwritten.
                                // If atomic directory replacement is not supported, fail; no fallback.
                                cancel.publish(()->Files.move(staging,root.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING));
                                return state.stats();
                            }
                            if(data.length<4||data[0]!=1)throw new IOException("Invalid record");
                            ByteBuffer b=ByteBuffer.wrap(data);b.get();
                            int n=b.getShort()&0xffff;
                            if(n==0||n>MAX_ID||b.remaining()<=n)throw new IOException("Invalid id");
                            byte[] name=new byte[n];b.get(name);
                            String id=new String(name,UTF_8);
                            byte[] payload=new byte[b.remaining()];b.get(payload);
                            try{
                                state.record(id,payload,documentCheck);
                                check(cancel);
                                stage.backupWrite(id,payload,new CommitToken(false));
                            }finally{Arrays.fill(payload,(byte)0);}
                        }finally{Arrays.fill(data,(byte)0);}
                    }
                }
            }finally{removeStage(staging);}
        }
    }

    // No temp files from the vault's active writer: snapshot under its store lock.
    // Unknown or orphaned records fail rather than silently being omitted.
    private static List<String> orderedIds(File root)throws IOException{
        String[] names=root.list();if(names==null||names.length>MAX_FILES)throw new IOException("Too many records or unavailable vault");
        List<String> a=new ArrayList<>(),b=new ArrayList<>();
        for(String id:names){
            if(!Files.isRegularFile(new File(root,id).toPath(),LinkOption.NOFOLLOW_LINKS))throw new IOException("Unexpected storage entry");
            if(PERSON.matcher(id).matches())a.add(id);
            else if(ITEM.matcher(id).matches())b.add(id);
            else throw new IOException("Unexpected storage record");
        }
        Collections.sort(a);Collections.sort(b);a.addAll(b);return a;
    }
    private static final class State {
        final Set<String> profiles=new HashSet<>(), ids=new HashSet<>();
        final List<String> labels=new ArrayList<>();
        long bytes;
        int docs;
        void record(String id,byte[] payload,DocumentCheck docCheck)throws Exception{
            if(payload.length==0||payload.length>Bounded.MAX||bytes>MAX_TOTAL-payload.length
                ||ids.size()>=MAX_FILES||!ids.add(id))throw new IOException("Invalid or duplicate record");
            bytes+=payload.length;
            if(PERSON.matcher(id).matches()){
                if(profiles.size()>=MAX_PROFILES||payload.length>128)throw new IOException("Too many profiles or invalid label");
                String label=UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(payload)).toString();
                if(label.isEmpty()||label.length()>32||!label.equals(Bounded.clean(label)))throw new IOException("Invalid profile");
                for(String prior:labels)if(prior.equalsIgnoreCase(label))throw new IOException("Duplicate profile");
                labels.add(label);profiles.add(id);
            }else{
                if(!ITEM.matcher(id).matches()||!profiles.contains(id.substring(0,43)))throw new IOException("Unrecognized document owner");
                try{if(Long.parseLong(id.split("\\.")[2])<0)throw new NumberFormatException();}
                catch(NumberFormatException e){throw new IOException("Invalid date");}
                if(docCheck!=null)docCheck.validate(payload);
                docs++;
            }
        }
        Stats stats(){return new Stats(profiles.size(),docs,bytes);}
    }
    private static void check(CommitToken cancel)throws IOException{
        cancel.requireActive();
    }
    private static void ensureEmpty(File root)throws IOException{
        String[] ids=root.list();if(ids==null||ids.length!=0)throw new IOException("Restore requires an empty vault");
    }
    private static void removeStage(Path p)throws IOException{
        if(!Files.exists(p,LinkOption.NOFOLLOW_LINKS))return;
        try(DirectoryStream<Path> files=Files.newDirectoryStream(p)){
            for(Path file:files)Files.deleteIfExists(file);
        }
        Files.deleteIfExists(p);
    }
    private static SecretKeySpec derive(char[] pass,byte[] header)throws GeneralSecurityException{
        if(pass==null||pass.length<12||pass.length>256)throw new GeneralSecurityException("Use a strong recovery passphrase (12–256 characters)");
        byte[] salt=Arrays.copyOfRange(header,8,24);
        PBEKeySpec spec=new PBEKeySpec(pass,salt,ITERS,256);
        byte[] raw=null;
        try{
            raw=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return new SecretKeySpec(raw,"AES");
        }finally{spec.clearPassword();if(raw!=null)Arrays.fill(raw,(byte)0);}
    }
    private static Cipher cipher(int mode,SecretKey key,byte[] header,int seq,int len)throws GeneralSecurityException{
        byte[] nonce=ByteBuffer.allocate(12).put(header,24,8).putInt(seq).array();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode,key,new GCMParameterSpec(128,nonce));
        c.updateAAD(header);
        c.updateAAD(ByteBuffer.allocate(8).putInt(seq).putInt(len).array());
        return c;
    }
    private static void writeFrame(DataOutputStream out,SecretKey key,byte[] header,int seq,byte[] data)throws Exception{
        int len=data.length+TAG;
        byte[] sealed=cipher(Cipher.ENCRYPT_MODE,key,header,seq,len).doFinal(data);
        out.writeInt(len);out.write(sealed);
    }
    private static byte[] readFrame(DataInputStream in,SecretKey key,byte[] header,int seq)throws Exception{
        int n=in.readInt();
        if(n<TAG+1||n>TAG+3+MAX_ID+Bounded.MAX)throw new IOException("Invalid frame length");
        byte[] sealed=new byte[n];in.readFully(sealed);
        return cipher(Cipher.DECRYPT_MODE,key,header,seq,n).doFinal(sealed);
    }
}
