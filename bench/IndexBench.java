package local.family.vault;
import java.util.*;
public final class IndexBench {
  private static volatile int sink;
  static final String[] PROFILES=new String[24];
  static String id(int i) { return String.format(Locale.ROOT,"%08x-1234-abcd-0123-%012x",i,i); }
  static {
    for(int i=0;i<PROFILES.length;i++)PROFILES[i]=id(i)+".person";
  }
  static String[] fixture(int n) {
    String[] rows=new String[n]; Random rng=new Random(584119);
    for(int i=0;i<n;i++){
      String p=PROFILES[rng.nextInt(PROFILES.length)], item=p+"."+(1700000000000L+i)+"."+id(i)+".item";
      switch(i%11){
      case 0: rows[i]=p; break;
      case 1: rows[i]=item.replace(".item",".tmp");break;
      case 2: rows[i]=item.toUpperCase(Locale.ROOT);break;
      case 3: rows[i]=p+".12345678901234567890."+id(i)+".item";break;
      case 4: rows[i]=p+"."+i+".01234567-89ab-cdef-0123-456789abcdeé.item";break;
      default: rows[i]=item; break;
      }
    }
    Collections.shuffle(Arrays.asList(rows),rng);
    return rows;
  }
  // Same prefix and length optimization in a pure Java implementation.
  static List<String> optimizedJava(String[] rows,String profile){
    List<String> out=new ArrayList<>();
    String prefix=profile==null?null:profile+".";
    for(String id:rows){
      int n=id.length();
      if(profile==null?n==43&&BloodIndex.PERSON.matcher(id).matches():
         n>=87&&n<=105&&id.startsWith(prefix)&&BloodIndex.ITEM.matcher(id).matches())out.add(id);
    }
    if(profile!=null)Collections.sort(out,Collections.reverseOrder());
    return out;
  }
  static void same(String[] list,String p){
    List<String> a=BloodIndex.baseline(list,p),b=BloodIndex.nativeSelect(list,p);
    if(!a.equals(optimizedJava(list,p)))throw new AssertionError("optimized Java mismatch");
    if(!a.equals(b))throw new AssertionError("filter mismatch; Java="+a.size()+" Blood="+b.size()+" profile="+p);
    sink^=b.size();
  }
  static long time(String[] rows,int method,int reps){
    long start=System.nanoTime();
    for(int i=0;i<reps;i++){
      String p=i%7==0 ? null : PROFILES[i%PROFILES.length];
      List<String> out=method==2?BloodIndex.nativeSelect(rows,p):method==1?optimizedJava(rows,p):BloodIndex.baseline(rows,p);
      sink^=out.size();
      if(!out.isEmpty())sink^=out.get(0).hashCode();
    }
    return System.nanoTime()-start;
  }
  static double median(double[] t){Arrays.sort(t);return t[t.length/2];}
  public static void main(String[] args){
    if(!BloodIndex.AVAILABLE)throw new AssertionError("JNI native library unavailable");
    int checked=0;
    same(new String[0],null); checked++;
    for(int n:new int[]{50,100,1000,10000}){
      String[] rows=fixture(n);
      same(rows,null); checked++;
      for(String p:PROFILES){same(rows,p);checked++;}
      // warm both paths on the same fixture before measuring; alternate order.
      int reps=n<=100?400:n<=1000?100:25;
      for(int i=0;i<3;i++){for(int j=0;j<3;j++)time(rows,j,reps);}
      double[][] times=new double[3][7];
      for(int i=0;i<7;i++){
        for(int k=0;k<3;k++){
          int j=(i+k)%3;
          times[j][i]=(double)time(rows,j,reps)/reps/1000;
        }
      }
      double ja=median(times[0]), opt=median(times[1]), bl=median(times[2]);
      System.out.printf(Locale.ROOT,"rows=%d reps=%d paired_samples=7 Java_original_us=%.3f Java_optimized_us=%.3f Blood_hybrid_us=%.3f original_over_hybrid=%.3f optimized_over_hybrid=%.3f%n",n,reps,ja,opt,bl,ja/bl,opt/bl);
    }
    System.out.println("equivalence_cases="+checked+" PASS sink="+sink);
  }
}
