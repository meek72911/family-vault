package local.family.vault;
import java.util.*;
import java.util.regex.Pattern;

/** Native pilot: only opaque random record IDs and timestamps cross JNI. */
final class BloodIndex {
    private static final int STRIDE=106, MAX_ROWS=100000;
    static final String UUID_PART="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    static final Pattern PERSON=Pattern.compile(UUID_PART+"\\.person");
    static final Pattern ITEM=Pattern.compile(UUID_PART+"\\.person\\.[0-9]{1,19}\\."+UUID_PART+"\\.item");
    static final boolean AVAILABLE;
    private static volatile boolean ranNative;
    private static volatile boolean fallback;
    static String status() { return !AVAILABLE?"Java fallback (Blood unavailable)":fallback?"Blood index fallback: Java verified listing":ranNative?"Blood native index active · verified":"Blood native index ready"; }
    static {
        boolean ok=false;
        try { System.loadLibrary("vaultblood"); System.loadLibrary("familyindex"); ok=true; }
        catch (LinkageError e) { ok=false; }
        AVAILABLE=ok;
    }
    private static native int nativeFilter(byte[] rows, byte[] profile, byte[] mask);

    static List<String> baseline(String[] ids, String profile) {
        List<String> out=new ArrayList<>();
        for (String id:ids) {
            if (profile==null ? PERSON.matcher(id).matches() : id.startsWith(profile+".") && ITEM.matcher(id).matches()) out.add(id);
        }
        if (profile!=null) Collections.sort(out,Collections.reverseOrder());
        return out;
    }

    /** Validate the complete native selection, including omitted positives. Native results are
     * experimental and must never hide a correctly named encrypted record from a folder. */
    static List<String> checked(List<String> nativeIds,List<String> expected){
        if(!expected.equals(nativeIds)){fallback=true;return expected;}
        return nativeIds;
    }

    static List<String> select(String[] ids, String profile) {
        List<String> expected=baseline(ids,profile);
        if(!AVAILABLE || ids.length>MAX_ROWS) { fallback=true; return expected; }
        try { return checked(nativeSelect(ids,profile),expected); }
        catch (RuntimeException | LinkageError e) { fallback=true; return expected; }
    }

    static List<String> nativeSelect(String[] ids,String profile) {
        if(ids.length>MAX_ROWS || (!AVAILABLE)) throw new IllegalStateException("Native unavailable");
        if(ids.length==0) return new ArrayList<>();
        if(profile!=null && !PERSON.matcher(profile).matches()) return baseline(ids,profile);
        // Cheap equivalent prefix and length rejection before allocating JNI buffers.
        // Strict UUID/timestamp parsing still runs in Blood for every candidate.
        String prefix=profile==null?null:profile+".";
        List<String> candidates=new ArrayList<>();
        for(String id:ids){
            int n=id.length();
            if(profile==null?n==43:n>=87&&n<=105&&id.startsWith(prefix)) candidates.add(id);
        }
        if(candidates.isEmpty())return new ArrayList<>();
        byte[] rows=new byte[candidates.size() * STRIDE];
        for(int i=0;i<candidates.size();i++){
            String id=candidates.get(i); int len=id.length(), at=i*STRIDE;
            boolean ascii=true;
            for(int j=0;j<len;j++){
                char c=id.charAt(j);
                if(c>127){ascii=false;break;}
                rows[at+1+j]=(byte)c;
            }
            if(ascii) rows[at]=(byte)len;
        }
        byte[] p=profile==null?new byte[0]:profile.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] result=new byte[candidates.size()];
        int count=nativeFilter(rows,p,result);
        if(count<0||count>candidates.size()) throw new IllegalStateException("Native filter error");
        List<String> out=new ArrayList<>(count);
        for(int i=0;i<candidates.size();i++){
            if(result[i]==1){
                String id=candidates.get(i);
                // Java validates every native accepted ID before path access.
                if(!(profile==null?PERSON.matcher(id).matches():id.startsWith(profile+".")&&ITEM.matcher(id).matches()))
                    throw new IllegalStateException("Native filter mismatch");
                out.add(id);
            }else if(result[i]!=0) throw new IllegalStateException("Native filter malformed");
        }
        if(out.size()!=count) throw new IllegalStateException("Native count mismatch");
        ranNative=true;
        if(profile!=null) Collections.sort(out,Collections.reverseOrder());
        return out;
    }
}
