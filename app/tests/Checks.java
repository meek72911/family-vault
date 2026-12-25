package local.family.vault;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;
public class Checks {
    static int tests;
    static void check(int size,long length,boolean cancel,boolean ok)throws Exception{
        boolean success;
        try{
            byte[] b=Bounded.read(new ByteArrayInputStream(new byte[size]),length,new AtomicBoolean(cancel));
            success=b.length==size;
        }catch(IOException e){success=false;}
        if(success!=ok)throw new AssertionError();
        tests++;
    }
    public static void main(String[] args)throws Exception{
        check(0,-1,false,false);
        check(1,1,false,true);
        check(4,9,false,false);
        check(3,-1,true,false);
        check(Bounded.MAX,-1,false,true);
        check(Bounded.MAX+1,-1,false,false);
        check(1,Bounded.MAX+1,false,false);
        if(!"A B".equals(Bounded.clean("  A/\u202e B   ")))throw new AssertionError();
        System.out.println((tests+1)+" synthetic checks passed");
    }
}
