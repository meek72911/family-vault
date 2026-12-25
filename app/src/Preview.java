package local.family.vault;

import android.graphics.*;
import android.graphics.pdf.*;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class Preview {
    Bitmap bitmap;
    String mime, extension;
    int pages=1;
    Preview(byte[] data,int index) throws Exception {
        try{
        if(data==null||data.length==0||data.length>Bounded.MAX||index<0)throw new IOException("Invalid preview request");
        if(data.length>5 && new String(data,0,5,StandardCharsets.US_ASCII).equals("%PDF-")){
            mime="application/pdf"; extension=".pdf";
            FileDescriptor fd=Os.memfd_create("preview",0);
            try(FileOutputStream out=new FileOutputStream(fd)){
                out.write(data);
                out.getChannel().position(0);
                ParcelFileDescriptor dup=ParcelFileDescriptor.dup(fd);
                PdfRenderer opened;
                try{opened=new PdfRenderer(dup);}catch(Exception e){dup.close();throw e;}
                try(PdfRenderer renderer=opened){
                    pages=renderer.getPageCount();
                    if(pages<1||index>=pages)throw new IOException("Page unavailable");
                    try(PdfRenderer.Page page=renderer.openPage(index)){
                        if(page.getWidth()<1||page.getHeight()<1)throw new IOException("Invalid page dimensions");
                        double scale=1500.0/Math.max(page.getWidth(),page.getHeight());
                        bitmap=Bitmap.createBitmap(Math.max(1,(int)(page.getWidth()*scale)),
                            Math.max(1,(int)(page.getHeight()*scale)),Bitmap.Config.ARGB_8888);
                        bitmap.eraseColor(Color.WHITE);
                        page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    }
                }
            } finally { if(fd.valid()) Os.close(fd); }
        } else {
            if(index!=0)throw new IOException("Photo has one page");
            BitmapFactory.Options opt=new BitmapFactory.Options();
            opt.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,opt);
            mime=opt.outMimeType;
            if("image/jpeg".equals(mime)) extension=".jpg";
            else if("image/png".equals(mime)) extension=".png";
            else if("image/webp".equals(mime)) extension=".webp";
            else throw new IOException();
            if(opt.outWidth<1 || opt.outHeight<1 || (long)opt.outWidth*opt.outHeight>64000000) throw new IOException();
            opt.inJustDecodeBounds=false;
            opt.inSampleSize=1;
            while(Math.max(opt.outWidth,opt.outHeight)/opt.inSampleSize>1600) opt.inSampleSize*=2;
            bitmap=BitmapFactory.decodeByteArray(data,0,data.length,opt);
            if(bitmap==null) throw new IOException();
        }
        }catch(Exception|OutOfMemoryError e){if(bitmap!=null){bitmap.recycle();bitmap=null;}throw e;}
    }
}
