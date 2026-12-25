package local.family.vault;

import java.text.SimpleDateFormat;
import java.util.*;

/** Presentation of existing opaque IDs. No plaintext metadata is persisted. */
final class DocumentSummary {
    final String personId, person, id;
    final long time;
    DocumentSummary(String personId,String person,String id){
        this.personId=personId;this.person=person;this.id=id;
        long t=0;
        try{t=Long.parseLong(id.split("\\.")[2]);}catch(RuntimeException ignored){}
        time=t;
    }
    String label(){
        String[] p=id.split("\\.");
        return "Document "+(p.length>3?p[3].substring(0,Math.min(4,p[3].length())).toUpperCase(Locale.ROOT):"");
    }
    String date(){
        return time>0?new SimpleDateFormat("dd MMM yyyy · HH:mm",Locale.getDefault()).format(new Date(time)):"Date unavailable";
    }
    boolean matches(String query){
        String q=query.trim().toLowerCase(Locale.ROOT);
        return q.isEmpty()||(person+" "+label()+" "+date()).toLowerCase(Locale.ROOT).contains(q);
    }
    static void newest(List<DocumentSummary> docs){
        docs.sort(Comparator.comparingLong((DocumentSummary d)->d.time).reversed().thenComparing(d->d.id));
    }
    static String initial(String name){
        String n=name.trim();
        if(n.isEmpty())return "?";
        return new String(Character.toChars(n.codePointAt(0))).toUpperCase(Locale.ROOT);
    }
    static String count(int n){return n+(n==1?" document":" documents");}
    static String size(long bytes){
        return bytes<1024?bytes+" B":bytes<1024*1024?String.format(Locale.ROOT,"%.1f KB",bytes/1024.0):
            String.format(Locale.ROOT,"%.1f MB",bytes/(1024.0*1024.0));
    }
}
