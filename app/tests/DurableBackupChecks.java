package local.family.vault;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.*;
import javax.imageio.ImageIO;

/** Production portable codec/stream and encrypted record-store regression; synthetic fixtures only.
 * Host key simulates independent installs, not AndroidKeyStore or SAF. */
public class DurableBackupChecks {
    private static int n;
    static void check(boolean b)throws IOException{if(!b)throw new AssertionError("check "+(n+1));n++;}
    interface Run{void run()throws Exception;}
    static void reject(Run r)throws Exception{
        try{r.run();throw new AssertionError("expected refusal "+(n+1));}
        catch(IOException|java.security.GeneralSecurityException e){n++;}
    }
    static SecretKey key()throws Exception{KeyGenerator g=KeyGenerator.getInstance("AES");g.init(256);return g.generateKey();}
    static CommitToken active(){return new CommitToken(false);}
    static char[] testPass(){return "synthetic fixture recovery phrase".toCharArray();}
    static ArchiveCopy.Receipt read(byte[] b)throws IOException{return ArchiveCopy.stream(new ByteArrayInputStream(b),null,active());}
    static void empty(VaultStore v)throws Exception{check(v.people().isEmpty());check(v.backupRoot().list().length==0);}
    static VaultStore emptyStore(Path work)throws Exception{return new VaultStore(Files.createTempDirectory(work,"empty-").toFile(),key());}
    static byte[] bounded(Path p)throws Exception{try(InputStream in=Files.newInputStream(p)){return Bounded.read(in,Files.size(p),active().cancelled);}}
    static void validate(byte[] d)throws Exception{
        if(d.length>5&&new String(d,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")){
            // Fixture's exact bytes are compared after restore; Android PdfRenderer still requires device.
            if(!new String(d,java.nio.charset.StandardCharsets.ISO_8859_1).contains("%%EOF"))throw new IOException("bad fixture PDF");
        }else if(ImageIO.read(new ByteArrayInputStream(d))==null)throw new IOException("bad fixture image");
    }
    public static void main(String[] a)throws Exception{
        Path work=Files.createTempDirectory(Path.of(a[0]),"durable-");
        Path pdf=Path.of(a[1]), photo=Path.of(a[2]);
        byte[] p=bounded(pdf), i=bounded(photo);validate(p);validate(i);
        check(Arrays.equals(p,Files.readAllBytes(pdf)));check(Arrays.equals(i,Files.readAllBytes(photo)));
        Path srcDir=Files.createDirectory(work.resolve("source"));SecretKey srcKey=key();
        VaultStore original=new VaultStore(srcDir.toFile(),srcKey);
        String profile=original.add("Synthetic Alpha",active()), other=original.add("Synthetic Beta",active());
        String pid=original.save(profile,p,active()), iid=original.save(other,i,active());
        VaultStore reopened=new VaultStore(srcDir.toFile(),srcKey);
        check(reopened.people().size()==2);
        check(FolderListing.collect(reopened,reopened.people(),profile).get(0).id.equals(pid));
        check(FolderListing.collect(reopened,reopened.people(),other).get(0).id.equals(iid));
        check(FolderListing.collect(reopened,reopened.people(),null).size()==2);
        check(!FolderListing.owns(other,pid)&&!FolderListing.owns(profile,iid));
        File encrypted=Files.createTempFile(work,"backup-",".fvb").toFile();
        char[] pass=testPass();PortableBackup.Stats written;
        try{written=PortableBackup.exportFile(reopened,encrypted,pass,active());}finally{Arrays.fill(pass,'\0');}
        check(written.profiles==2&&written.documents==2);
        byte[] archive=Files.readAllBytes(encrypted.toPath());
        String ciphertext=new String(archive,java.nio.charset.StandardCharsets.ISO_8859_1);
        check(!ciphertext.contains("Synthetic Alpha")&&!ciphertext.contains("%PDF-")&&!ciphertext.contains(pid));
        // Simulated provider write / reopen reads the production stream verifier.
        Path provider=work.resolve("provider.fvb");ArchiveCopy.Receipt sent;
        try(InputStream in=Files.newInputStream(encrypted.toPath());OutputStream out=Files.newOutputStream(provider)){
            sent=ArchiveCopy.stream(in,out,active());}
        try(InputStream in=Files.newInputStream(provider)){sent.requireSame(ArchiveCopy.stream(in,null,active()));n++;}
        check(sent.bytes==Files.size(provider)&&Arrays.equals(archive,Files.readAllBytes(provider)));
        byte[] altered=archive.clone();altered[altered.length/2]^=1;
        reject(()->sent.requireSame(read(altered)));
        reject(()->sent.requireSame(read(Arrays.copyOf(archive,archive.length-1))));
        reject(()->sent.requireSame(read(Arrays.copyOf(archive,archive.length+1))));
        reject(()->read(new byte[48]));
        reject(()->ArchiveCopy.stream(new ByteArrayInputStream(archive),null,active(),archive.length-1));
        reject(()->ArchiveCopy.stream(new InputStream(){public int read(){return 0;}public int read(byte[] b,int o,int l){return 0;}},null,active()));
        reject(()->ArchiveCopy.stream(new ByteArrayInputStream(archive),new OutputStream(){
            public void write(int b)throws IOException{throw new IOException("mock provider failed");}},active()));
        CommitToken canceled=active();canceled.cancel();reject(()->ArchiveCopy.stream(new ByteArrayInputStream(archive),null,canceled));
        AtomicLong clock=new AtomicLong(5);CommitToken expires=new CommitToken(false,clock::get,10);
        reject(()->ArchiveCopy.stream(new ByteArrayInputStream(archive),new ByteArrayOutputStream(){
            @Override public synchronized void write(byte[] b,int o,int l){super.write(b,o,l);clock.set(10);}},expires));
        check(Arrays.equals(archive,Files.readAllBytes(encrypted.toPath())));
        // Independent fresh store receives a new key. No original files touched.
        Path destDir=Files.createDirectory(work.resolve("destination"));SecretKey destKey=key();
        VaultStore dest=new VaultStore(destDir.toFile(),destKey);
        char[] restore=testPass();try{PortableBackup.restoreFile(dest,provider.toFile(),restore,active(),DurableBackupChecks::validate);}finally{Arrays.fill(restore,'\0');}
        VaultStore restarted=new VaultStore(destDir.toFile(),destKey);
        check(restarted.people().equals(reopened.people()));
        check(restarted.items(profile).equals(List.of(pid))&&restarted.items(other).equals(List.of(iid)));
        check(Arrays.equals(restarted.open(pid),p));check(Arrays.equals(restarted.open(iid),i));
        check(!Arrays.equals(Files.readAllBytes(srcDir.resolve(pid)),Files.readAllBytes(destDir.resolve(pid))));
        check(!Arrays.equals(Files.readAllBytes(srcDir.resolve(iid)),Files.readAllBytes(destDir.resolve(iid))));
        validate(restarted.open(pid));validate(restarted.open(iid));n+=2;
        Files.write(work.resolve("restored.pdf"),restarted.open(pid));
        Files.write(work.resolve("restored.png"),restarted.open(iid));
        VaultStore wrong=emptyStore(work);
        reject(()->PortableBackup.restoreFile(wrong,provider.toFile(),"incorrect synthetic passphrase".toCharArray(),active(),DurableBackupChecks::validate));empty(wrong);
        VaultStore tampered=emptyStore(work);
        Path bad=Files.write(work.resolve("tampered.fvb"),altered);
        reject(()->PortableBackup.restoreFile(tampered,bad.toFile(),testPass(),active(),DurableBackupChecks::validate));empty(tampered);
        VaultStore validatorFailure=emptyStore(work);
        reject(()->PortableBackup.restoreFile(validatorFailure,provider.toFile(),testPass(),active(),d->{throw new IOException("mock renderer failure");}));empty(validatorFailure);
        reject(()->PortableBackup.restoreFile(restarted,provider.toFile(),testPass(),active(),DurableBackupChecks::validate));
        check(Arrays.equals(restarted.open(pid),p)&&Arrays.equals(restarted.open(iid),i));
        File expiredArchive=Files.createTempFile(work,"expired-",".fvb").toFile();
        reject(()->PortableBackup.exportFile(reopened,expiredArchive,testPass(),new CommitToken(false,()->10L,10L)));check(!expiredArchive.exists());
        check(Arrays.equals(reopened.open(pid),p)&&Arrays.equals(reopened.open(iid),i));
        try(java.util.stream.Stream<Path> walk=Files.list(work)){check(walk.noneMatch(x->x.getFileName().toString().startsWith(".fvb-restore-")));}
        check(Arrays.equals(p,Files.readAllBytes(pdf))&&Arrays.equals(i,Files.readAllBytes(photo)));
        System.out.println(n+" durable backup / provider stream / fresh-key / folder and real synthetic sample checks passed");
        System.out.println("Restored samples: "+work.getFileName()+"/restored.pdf and restored.png; Android SAF, PdfRenderer, Keystore and cloud persistence NOT tested.");
    }
}
