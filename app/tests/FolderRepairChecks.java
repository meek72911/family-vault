package local.family.vault;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.crypto.KeyGenerator;

/** Dummy record fixture reproduces a profile with exactly one stored document, not any user's files. */
public final class FolderRepairChecks {
    static int count;
    static void yes(boolean ok){if(!ok)throw new AssertionError("Check "+(count+1));count++;}
    public static void main(String[] a)throws Exception{
        Path root=Files.createTempDirectory(Path.of(a[0]),"one-document-");
        KeyGenerator kg=KeyGenerator.getInstance("AES");kg.init(256);java.security.Key key=kg.generateKey();
        byte[] dummy="%PDF-1.7\nSYNTHETIC ONLY".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        VaultStore s=new VaultStore(root.toFile(),key);
        String profile=s.add("Vaishali",new CommitToken(false));
        String other=s.add("Synthetic Other",new CommitToken(false));
        String id=s.save(profile,dummy,new CommitToken(false));
        String unrelated=s.save(other,new byte[]{1,2,3},new CommitToken(false));
        Map<String,String> labels=s.people();
        List<DocumentSummary> home=FolderListing.collect(s,labels,null);
        List<DocumentSummary> folder=FolderListing.collect(s,labels,profile);
        yes(home.size()==2);yes(home.stream().filter(x->x.personId.equals(profile)).count()==1);
        yes(folder.size()==1);yes(folder.get(0).id.equals(id));yes(folder.get(0).person.equals("Vaishali"));
        yes(FolderListing.owns(profile,id));yes(!FolderListing.owns(profile,unrelated));yes(!FolderListing.owns(profile,"../outside"));
        yes(Arrays.equals(s.open(folder.get(0).id),dummy));
        yes(FolderListing.collect(s,labels,other).get(0).id.equals(unrelated));
        VaultStore reopened=new VaultStore(root.toFile(),key);
        yes(FolderListing.collect(reopened,reopened.people(),profile).size()==1);
        yes(FolderListing.collect(reopened,reopened.people(),profile).get(0).id.equals(id));
        // Simulate a native implementation silently omitting the accepted record.
        String[] names=root.toFile().list();
        List<String> authoritative=BloodIndex.baseline(names,profile);
        yes(authoritative.equals(List.of(id)));
        yes(BloodIndex.checked(List.of(),authoritative).equals(List.of(id)));
        yes(BloodIndex.checked(List.of(unrelated),authoritative).equals(List.of(id)));
        yes(BloodIndex.select(names,profile).equals(authoritative));
        // Boundary timestamps, valid pre-existing record IDs, and wrong-profile protection.
        String earlier=profile+".1.11111111-1111-1111-1111-111111111111.item";
        String later=profile+".1234567890123456789.22222222-2222-2222-2222-222222222222.item";
        reopened.backupWrite(earlier,dummy,new CommitToken(false));reopened.backupWrite(later,dummy,new CommitToken(false));
        List<DocumentSummary> list=FolderListing.collect(reopened,reopened.people(),profile);
        yes(list.size()==3);yes(list.get(0).id.equals(later));yes(list.get(1).id.equals(id));yes(list.get(2).id.equals(earlier));
        yes(FolderListing.collect(reopened,reopened.people(),other).size()==1);
        // One initial launch prompt; do not prompt before focus/resume, twice, or while picker/auth/session is active.
        LaunchUnlock gate=new LaunchUnlock();gate.arm(false);
        yes(!gate.take(false,true,false,false,false,false,false));yes(gate.pending());
        yes(!gate.take(true,false,false,false,false,false,false));yes(!gate.take(true,true,true,false,false,false,false));
        yes(!gate.take(true,true,false,true,false,false,false));yes(!gate.take(true,true,false,false,true,false,false));
        yes(!gate.take(true,true,false,false,false,true,false));yes(!gate.take(true,true,false,false,false,false,true));
        yes(gate.take(true,true,false,false,false,false,false));yes(!gate.pending());
        yes(!gate.take(true,true,false,false,false,false,false));
        gate.arm(true);yes(!gate.take(true,true,false,false,false,false,false));
        gate.arm(false);gate.cancel();yes(!gate.take(true,true,false,false,false,false,false));
        // Screenshot policy: unlocked foreground allows, protected states deny.
        yes(!LaunchUnlock.protectCapture(false,true,false,true,true));
        yes(LaunchUnlock.protectCapture(true,true,false,true,true));
        yes(LaunchUnlock.protectCapture(false,false,false,true,true));
        yes(LaunchUnlock.protectCapture(false,true,true,true,true));
        yes(LaunchUnlock.protectCapture(false,true,false,false,true));
        yes(LaunchUnlock.protectCapture(false,true,false,true,false));
        System.out.println(count+" folder recovery, owner routing, launch and screenshot policy checks passed");
    }
}
