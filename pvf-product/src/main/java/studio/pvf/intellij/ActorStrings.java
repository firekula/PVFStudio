package studio.pvf.intellij;

import studio.pvf.preview.GameScript;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

record ActorStrings(Map<String,List<Option>> choices,Map<String,String> labels) {
    record Option(String raw,String label){
        public String toString(){return label+"   ·   "+raw;}
    }
    static final ActorStrings EMPTY=new ActorStrings(Map.of(),Map.of());
    static final Pattern LINK=Pattern.compile("<([0-9]+)::([^<> ]+)>");
    static String family(String key){return key.replaceFirst("[0-9]+$","");}
    static Map<String,String> table(String text){
        var result=new LinkedHashMap<String,String>();
        if(text!=null)for(String line:text.lines().toList()){
            int n=line.indexOf('>');
            if(n>0&&!line.stripLeading().startsWith("//"))result.putIfAbsent(line.substring(0,n).trim(),line.substring(n+1).strip());
        }
        return result;
    }
    static String fallback(String key,String value,Map<String,String> other){
        String alt=other.getOrDefault(key,"");
        return (value.equals(key)||value.isBlank())&&!alt.isBlank()&&!alt.equals(key)?alt+" 〔韩文 STR〕":value;
    }
    static ActorStrings read(ScriptPropertyDocument doc,GameScript.Lookup lookup)throws IOException{
        var catalog=GameScript.catalog(lookup.read("string.lst"));
        var groups=new HashMap<String,List<Option>>();
        var labels=new HashMap<String,String>();
        var loaded=new HashSet<String>();
        var choices=new HashMap<String,List<Option>>();
        for(var cell:doc.cells()){
            String raw=cell.value();var match=LINK.matcher(raw);if(!match.matches())continue;
            String id=match.group(1),key=match.group(2);
            String path=catalog.get(GameScript.integer(id,-1));if(path==null)continue;
            if(loaded.add(id)){
                var dict=table(lookup.read(path));
                Map<String,String> alt=Map.of();
                if(path.endsWith(".chn.str")&&dict.entrySet().stream().anyMatch(e->e.getKey().equals(e.getValue())))
                    try{alt=table(lookup.read(path.replace(".chn.str",".kor.str")));}catch(IOException missing){}
                for(var entry:dict.entrySet()){
                    String k=entry.getKey(),ref="<"+id+"::"+k+">";
                    if(!LINK.matcher(ref).matches())continue;
                    String label=fallback(k,entry.getValue(),alt);
                    groups.computeIfAbsent(id+":"+family(k),x->new ArrayList<>()).add(new Option(ref,label));
                    labels.put(ref,label);
                }
            }
            var options=groups.get(id+":"+family(key));
            if(options!=null&&labels.containsKey(raw))choices.put(raw,options);
        }
        labels.keySet().retainAll(choices.keySet());
        return new ActorStrings(choices,labels);
    }
}
