package local.family.vault;
import java.io.*;
import java.nio.file.*;
import javax.crypto.*;
import java.util.*;
import java.security.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public class BackupChecks {
    static int checks;
    static char[] pass="random horse mountain orchard lake".toCharArray();
    static void yes(boolean condition){if(!condition)throw new AssertionError("Check "+(checks+1));checks++;}
    interface Op {void run()throws Exception;}
    static void rejects(Op op)throws Exception{try{op.run();throw new AssertionError("Expected failure");}catch(Exception good){checks++;}}
    static SecretKey key()throws Exception{KeyGenerator k=KeyGenerator.getInstance("AES");k.init(256);return k.generateKey();}
    static CommitToken token(){return new CommitToken(false);}
    static void doc(byte[] bytes)throws Exception {
        if(bytes.length<5||!new String(bytes,0,5,UTF_8).equals("%PDF-"))throw new IOException("Invalid dummy document");
    }
    static VaultStore fresh(Path root)throws Exception{return new VaultStore(Files.createTempDirectory(root,"empty-").toFile(),key());}
    static void noChange(VaultStore s)throws Exception{yes(s.people().isEmpty());yes(s.backupRoot().list().length==0);}
    static File file(Path root,String name,byte[] data)throws Exception{return Files.write(root.resolve(name),data).toFile();}
    // Authenticated adversarial fixtures: legitimate passphrase holder can still craft
    // a malformed archive. Format validation must reject it without publishing anything.
    static File fixture(Path root,String name,String[] ids,byte[][] docs)throws Exception{
        byte[] header=new byte[32];new SecureRandom().nextBytes(header);
        byte[] magic={'F','V','B','1',0,0,0,1};System.arraycopy(magic,0,header,0,8);
        javax.crypto.spec.PBEKeySpec spec=new javax.crypto.spec.PBEKeySpec(pass,Arrays.copyOfRange(header,8,24),600000,256);
        SecretKey key=new javax.crypto.spec.SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(),"AES");
        spec.clearPassword();
        File file=root.resolve(name).toFile();
        try(DataOutputStream out=new DataOutputStream(new FileOutputStream(file))){
            out.write(header);
            for(int i=0;i<=ids.length;i++){
                byte[] payload;
                if(i==ids.length)payload=new byte[]{0};
                else{byte[] id=ids[i].getBytes(UTF_8);payload=java.nio.ByteBuffer.allocate(3+id.length+docs[i].length).put((byte)1).putShort((short)id.length).put(id).put(docs[i]).array();}
                int len=payload.length+16;
                Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE,key,new javax.crypto.spec.GCMParameterSpec(128,java.nio.ByteBuffer.allocate(12).put(header,24,8).putInt(i).array()));
                cipher.updateAAD(header);cipher.updateAAD(java.nio.ByteBuffer.allocate(8).putInt(i).putInt(len).array());
                out.writeInt(len);out.write(cipher.doFinal(payload));Arrays.fill(payload,(byte)0);
            }
        }
        return file;
    }
    public static void main(String[] args)throws Exception{
        Path work=Files.createTempDirectory(Path.of(args[0]),"backup-checks-");
        VaultStore src=fresh(work);
        String a=src.add("Sample Mom",token()), b=src.add("Sample Dad",token());
        byte[] first="%PDF-DUMMY-FIRST".getBytes(UTF_8),second="%PDF-DUMMY-SECOND".getBytes(UTF_8);
        String p=src.save(a,first,token()),q=src.save(b,second,token());
        File backup=Files.createTempFile(work,"archive",".fvb").toFile();
        PortableBackup.Stats written=PortableBackup.exportFile(src,backup,pass,token());
        yes(written.profiles==2&&written.documents==2);
        byte[] blob=Files.readAllBytes(backup.toPath());String binary=new String(blob,java.nio.charset.StandardCharsets.ISO_8859_1);
        yes(!binary.contains("Sample Mom")&&!binary.contains("DUMMY")&&!binary.contains(a));
        File other=Files.createTempFile(work,"archive2",".fvb").toFile();
        PortableBackup.exportFile(src,other,pass,token());
        yes(!Arrays.equals(blob,Files.readAllBytes(other.toPath())));
        VaultStore dest=fresh(work);
        PortableBackup.Stats restored=PortableBackup.restoreFile(dest,backup,pass,token(),BackupChecks::doc);
        yes(restored.profiles==2&&restored.documents==2&&restored.contentBytes==written.contentBytes);
        yes(dest.people().equals(src.people()));yes(dest.items(a).equals(List.of(p)));yes(dest.items(b).equals(List.of(q)));
        yes(Arrays.equals(dest.open(p),first));yes(Arrays.equals(dest.open(q),second));
        yes(!Arrays.equals(Files.readAllBytes(src.backupRoot().toPath().resolve(p)),Files.readAllBytes(dest.backupRoot().toPath().resolve(p))));
        rejects(()->PortableBackup.restoreFile(dest,backup,pass,token(),BackupChecks::doc));
        yes(Arrays.equals(dest.open(p),first));yes(dest.people().size()==2);
        VaultStore wrong=fresh(work);
        rejects(()->PortableBackup.restoreFile(wrong,backup,"wrong strong password".toCharArray(),token(),BackupChecks::doc));noChange(wrong);
        byte[] tampered=blob.clone();tampered[tampered.length/2]^=1;
        VaultStore bad=fresh(work);rejects(()->PortableBackup.restoreFile(bad,file(work,"tampered.fvb",tampered),pass,token(),BackupChecks::doc));noChange(bad);
        VaultStore trunc=fresh(work);rejects(()->PortableBackup.restoreFile(trunc,file(work,"truncated.fvb",Arrays.copyOf(blob,blob.length-1)),pass,token(),BackupChecks::doc));noChange(trunc);
        VaultStore trailing=fresh(work);rejects(()->PortableBackup.restoreFile(trailing,file(work,"trailing.fvb",Arrays.copyOf(blob,blob.length+1)),pass,token(),BackupChecks::doc));noChange(trailing);
        byte[] badHeader=blob.clone();badHeader[0]^=1;
        VaultStore header=fresh(work);rejects(()->PortableBackup.restoreFile(header,file(work,"header.fvb",badHeader),pass,token(),BackupChecks::doc));noChange(header);
        byte[] oversized=blob.clone();Arrays.fill(oversized,32,36,(byte)0x7f);
        VaultStore large=fresh(work);rejects(()->PortableBackup.restoreFile(large,file(work,"length.fvb",oversized),pass,token(),BackupChecks::doc));noChange(large);
        CommitToken cancelled=token();cancelled.cancel();VaultStore cancel=fresh(work);
        rejects(()->PortableBackup.restoreFile(cancel,backup,pass,cancelled,BackupChecks::doc));noChange(cancel);
        VaultStore deadline=fresh(work);
        rejects(()->PortableBackup.restoreFile(deadline,backup,pass,new CommitToken(false,()->100L,100L),BackupChecks::doc));noChange(deadline);
        VaultStore invalid=fresh(work);rejects(()->PortableBackup.restoreFile(invalid,backup,pass,token(),bytes->{throw new IOException("Rejected document");}));noChange(invalid);
        File shortPass=Files.createTempFile(work,"short",".fvb").toFile();
        rejects(()->PortableBackup.exportFile(src,shortPass,"short".toCharArray(),token()));yes(!shortPass.exists());
        VaultStore duplicate=fresh(work);
        File dup=fixture(work,"duplicate.fvb",new String[]{a,p,p},new byte[][]{"Sample Mom".getBytes(UTF_8),first,first});
        rejects(()->PortableBackup.restoreFile(duplicate,dup,pass,token(),BackupChecks::doc));noChange(duplicate);
        VaultStore owner=fresh(work);
        File orphan=fixture(work,"orphan.fvb",new String[]{a,q},new byte[][]{"Sample Mom".getBytes(UTF_8),second});
        rejects(()->PortableBackup.restoreFile(owner,orphan,pass,token(),BackupChecks::doc));noChange(owner);
        VaultStore ordering=fresh(work);
        File order=fixture(work,"order.fvb",new String[]{p,a},new byte[][]{first,"Sample Mom".getBytes(UTF_8)});
        rejects(()->PortableBackup.restoreFile(ordering,order,pass,token(),BackupChecks::doc));noChange(ordering);
        VaultStore names=fresh(work);
        File dupname=fixture(work,"dupname.fvb",new String[]{a,b},new byte[][]{"Sample Mom".getBytes(UTF_8),"SAMPLE MOM".getBytes(UTF_8)});
        rejects(()->PortableBackup.restoreFile(names,dupname,pass,token(),BackupChecks::doc));noChange(names);
        VaultStore path=fresh(work);
        File traversal=fixture(work,"traversal.fvb",new String[]{"../escape"},new byte[][]{first});
        rejects(()->PortableBackup.restoreFile(path,traversal,pass,token(),BackupChecks::doc));noChange(path);
        VaultStore finalTag=fresh(work);byte[] corruptEnd=blob.clone();corruptEnd[corruptEnd.length-1]^=1;
        rejects(()->PortableBackup.restoreFile(finalTag,file(work,"badend.fvb",corruptEnd),pass,token(),BackupChecks::doc));noChange(finalTag);
        // An orphan record or unknown file cannot silently disappear from backup.
        Files.write(src.backupRoot().toPath().resolve("unknown"),new byte[]{1});
        File unknown=Files.createTempFile(work,"unknown",".fvb").toFile();
        rejects(()->PortableBackup.exportFile(src,unknown,pass,token()));yes(!unknown.exists());
        Files.delete(src.backupRoot().toPath().resolve("unknown"));
        // Direct archive writes cannot overwrite encrypted vault records.
        rejects(()->PortableBackup.exportFile(src,src.backupRoot().toPath().resolve(p).toFile(),pass,token()));
        yes(Arrays.equals(src.open(p),first));
        try(java.util.stream.Stream<Path> all=Files.list(work)){yes(all.noneMatch(x->x.getFileName().toString().startsWith(".fvb-restore-")));}
        System.out.println(checks+" backup checks passed; host AES-GCM and atomic empty-directory replacement only. Android / Drive runtime unverified.");
    }
}
