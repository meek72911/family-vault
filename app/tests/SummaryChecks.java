package local.family.vault;
import java.util.*;
public final class SummaryChecks {
    static int checks=0;
    static void check(boolean ok){if(!ok)throw new AssertionError("Check "+checks);checks++;}
    public static void main(String[] args){
        String p="11111111-1111-1111-1111-111111111111.person";
        DocumentSummary a=new DocumentSummary(p,"Example",p+".1000.12345678-0000-0000-0000-000000000000.item");
        DocumentSummary b=new DocumentSummary(p,"Other",p+".2000.ffffffff-0000-0000-0000-000000000000.item");
        check(a.matches(" example "));check(!a.matches("Other"));check(a.matches("document 1234"));
        check(a.label().equals("Document 1234"));check(a.time==1000);check(b.time==2000);
        check(a.matches(""));check(a.matches(a.date()));check(!a.date().isEmpty());
        List<DocumentSummary> items=new ArrayList<>(Arrays.asList(a,b));DocumentSummary.newest(items);check(items.get(0)==b);
        check(DocumentSummary.initial("  example").equals("E"));check(DocumentSummary.initial(" ").equals("?"));
        check(DocumentSummary.initial("😀").equals("😀"));check(DocumentSummary.count(1).equals("1 document"));
        check(DocumentSummary.count(0).equals("0 documents"));check(DocumentSummary.size(512).equals("512 B"));
        check(DocumentSummary.size(1024).equals("1.0 KB"));check(DocumentSummary.size(1048576).equals("1.0 MB"));
        DocumentSummary invalid=new DocumentSummary(p,"Test",p+".9999999999999999999.00000000-0000-0000-0000-000000000000.item");
        check(invalid.time==0);check(invalid.date().equals("Date unavailable"));
        System.out.println("Document summary "+checks+" checks passed");
    }
}
