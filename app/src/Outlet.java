package local.family.vault;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.UUID;

// One random, read-only capability. No disk paths or persistent plaintext.
public final class Outlet extends ContentProvider {
    private static volatile Outlet active;
    private volatile Uri ticket;
    private volatile byte[] data;
    private String type, label;
    private long until;
    public boolean onCreate(){ active=this; return true; }
    static Uri issue(byte[] bytes,String mime,String name) {
        return active.prepare(bytes,mime,name);
    }
    private synchronized Uri prepare(byte[] bytes,String mime,String name) {
        revoke();
        data=bytes; type=mime; label=name;
        Uri uri=Uri.parse("content://"+getContext().getPackageName()+".out/"+UUID.randomUUID());
        until=SystemClock.elapsedRealtime()+120000;
        ticket=uri;
        new Handler(Looper.getMainLooper()).postDelayed(()->{ if(uri.equals(ticket)) revoke(); },120000);
        return uri;
    }
    static boolean hasLink(){return active!=null && active.live();}
    private synchronized boolean live(){return ticket!=null && valid(ticket);}
    static void stop(){ if(active!=null) active.revoke(); }
    private synchronized void revoke(){
        Uri old=ticket;
        ticket=null; if(data!=null)java.util.Arrays.fill(data,(byte)0);data=null;type=null;label=null;
        if(old!=null) getContext().revokeUriPermission(old,Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }
    private boolean valid(Uri u){return u.equals(ticket) && SystemClock.elapsedRealtime()<until;}
    public synchronized String getType(Uri u){return valid(u)?type:null;}
    public synchronized Cursor query(Uri u,String[] projection,String where,String[] args,String order){
        if(!valid(u)) return null;
        String[] cols=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
        MatrixCursor c=new MatrixCursor(cols);
        MatrixCursor.RowBuilder row=c.newRow();
        for(String col:cols) {
            if(OpenableColumns.DISPLAY_NAME.equals(col)) row.add(label);
            else if(OpenableColumns.SIZE.equals(col)) row.add(data.length);
            else row.add(null);
        }
        return c;
    }
    public synchronized ParcelFileDescriptor openFile(Uri u,String mode) throws FileNotFoundException {
        if(!valid(u)||!"r".equals(mode)) throw new FileNotFoundException();
        return openPipeHelper(u,type,null,u,(fd,uri,mime,opt,current)->{
            byte[] chunk=new byte[16384];
            try(OutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(fd)){
                int pos=0;
                for(;;){
                    int n;
                    synchronized(Outlet.this){
                        if(data==null || !valid(current) || pos>=data.length)break;
                        n=Math.min(chunk.length,data.length-pos);
                        System.arraycopy(data,pos,chunk,0,n);
                    }
                    if(!valid(current))break;
                    out.write(chunk,0,n);pos+=n;
                }
            } catch(IOException ignored){}finally{java.util.Arrays.fill(chunk,(byte)0);}
        });
    }
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String w,String[] a){throw new UnsupportedOperationException();}
    public int delete(Uri u,String w,String[] a){throw new UnsupportedOperationException();}
}
