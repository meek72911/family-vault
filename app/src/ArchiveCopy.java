package local.family.vault;
import java.io.*;
import java.security.*;
import java.util.Arrays;

/** Stream only encrypted archives; exact count + SHA-256 detects partial or altered provider writes.
 * Readback proves bytes visible from that provider now, not cloud persistence or a device restore.
 * No credentials, plaintext, provider ID or digest are logged. */
final class ArchiveCopy {
    static final long MIN_ARCHIVE=32+4+16+1;
    static final class Receipt {
        final long bytes;
        private final byte[] digest;
        Receipt(long n,byte[] d){bytes=n;digest=d;}
        void requireSame(Receipt other)throws IOException {
            if(bytes!=other.bytes||!MessageDigest.isEqual(digest,other.digest))
                throw new IOException("Encrypted backup readback differs");
        }
    }
    static Receipt stream(InputStream in,OutputStream out,CommitToken token)throws IOException {
        return stream(in,out,token,PortableBackup.MAX_ARCHIVE);
    }
    // Smaller bound permits portable adversarial stream tests without allocating large buffers.
    static Receipt stream(InputStream in,OutputStream out,CommitToken token,long limit)throws IOException {
        if(in==null||limit<MIN_ARCHIVE||limit>PortableBackup.MAX_ARCHIVE)throw new IOException("Invalid archive stream");
        MessageDigest digest;
        try{digest=MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException e){throw new IOException("SHA-256 unavailable",e);}
        byte[] buf=new byte[32*1024];long total=0;
        try{
            for(;;){
                token.requireActive();int n=in.read(buf);
                if(n==-1)break;
                if(n<=0||n>buf.length||n>limit-total)throw new IOException("Invalid archive length");
                token.requireActive();digest.update(buf,0,n);
                if(out!=null)out.write(buf,0,n);
                total+=n;
            }
            token.requireActive();
            if(total<MIN_ARCHIVE)throw new IOException("Incomplete encrypted archive");
            return new Receipt(total,digest.digest());
        }finally{Arrays.fill(buf,(byte)0);}
    }
}
