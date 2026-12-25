package local.family.vault;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.*;
import java.io.*;

/** Bounded copy of ENCRYPTED archives only. No provider operations under STORE_LOCK. */
final class BackupTransfer {
    final CommitToken token;
    final long deadline;
    final CancellationSignal signal=new CancellationSignal();
    private volatile ParcelFileDescriptor handle;
    BackupTransfer(CommitToken t,long end){token=t;deadline=end;}
    private void check()throws IOException{
        token.requireActive();
        if(SystemClock.elapsedRealtime()>=deadline)throw new InterruptedIOException("Canceled or expired");
    }
    void from(ContentResolver resolver,Uri uri,File target)throws IOException{
        check();
        try(ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,"r",signal)){
            if(fd==null)throw new IOException("No provider stream");
            handle=fd;check();
            try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(fd);FileOutputStream out=new FileOutputStream(target)){
                ArchiveCopy.stream(in,out,token);check();fd.checkError();
                out.getFD().sync();
            }
        }finally{handle=null;}
    }
    void to(ContentResolver resolver,Uri uri,File source)throws IOException{
        check();
        long expected=source.length();
        if(expected<ArchiveCopy.MIN_ARCHIVE||expected>PortableBackup.MAX_ARCHIVE)throw new IOException("Invalid archive size");
        ArchiveCopy.Receipt written;
        // Provider modes differ; even explicit truncation is verified after close.
        try(ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,"wt",signal)){
            if(fd==null)throw new IOException("No destination stream");
            handle=fd;check();
            try(OutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(fd);FileInputStream in=new FileInputStream(source)){
                written=ArchiveCopy.stream(in,out,token);out.flush();check();fd.checkError();
                if(written.bytes!=expected)throw new IOException("Incomplete backup");
            }
        }finally{handle=null;}
        // The writer must be closed before the provider can expose the committed stream.
        check();
        try(ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,"r",signal)){
            if(fd==null)throw new IOException("Provider cannot verify backup");
            handle=fd;check();
            try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(fd)){
                ArchiveCopy.Receipt observed=ArchiveCopy.stream(in,null,token);check();fd.checkError();
                written.requireSame(observed);
            }
        }finally{handle=null;}
        check();
    }
    void cancel(){
        Thread cancel=new Thread(()->{try{signal.cancel();}catch(RuntimeException ignored){}},"backup-provider-cancel");cancel.setDaemon(true);cancel.start();
        Thread close=new Thread(()->{ParcelFileDescriptor fd=handle;if(fd!=null)try{fd.close();}catch(IOException|RuntimeException ignored){}},"backup-provider-close");
        close.setDaemon(true);close.start();
    }
}
