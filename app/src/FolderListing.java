package local.family.vault;

import java.util.*;

/** The same actual encrypted record list drives home counts, folder cards and preview routing. */
final class FolderListing {
    static boolean owns(String personId,String id){
        return personId!=null&&id!=null&&BloodIndex.PERSON.matcher(personId).matches()&&
            BloodIndex.ITEM.matcher(id).matches()&&id.startsWith(personId+".");
    }
    static List<DocumentSummary> collect(VaultStore store,Map<String,String> labels,String personId){
        List<DocumentSummary> docs=new ArrayList<>();
        if(personId!=null){
            if(!labels.containsKey(personId))throw new IllegalArgumentException("Unknown profile");
            add(store,labels,personId,docs);
        }else for(String person:labels.keySet())add(store,labels,person,docs);
        DocumentSummary.newest(docs);return docs;
    }
    private static void add(VaultStore store,Map<String,String> labels,String person,List<DocumentSummary> docs){
        for(String id:store.items(person)){
            if(!owns(person,id))throw new IllegalStateException("Unexpected folder record");
            docs.add(new DocumentSummary(person,labels.get(person),id));
        }
    }
}
