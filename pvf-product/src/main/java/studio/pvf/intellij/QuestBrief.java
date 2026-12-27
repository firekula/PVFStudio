package studio.pvf.intellij;

import studio.pvf.preview.GameScript;
import studio.pvf.preview.ResourceScript;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Localized, read-only information for the quest header. IDs and text tokens stay in the source model. */
record QuestBrief(Person start,Person end,String objective,Map<String,String> messages,Map<String,String> names,
                  java.util.List<CatalogFieldsPanel.Option> people,Map<String,java.util.List<CatalogFieldsPanel.Option>> growth) {
    record Person(int id,String name,String path,ResourceScript.Reference portrait) {
        static Person missing(int id){return new Person(id,id>=0?"NPC #"+id:"未指定","",null);}
    }

    static QuestBrief read(QuestDesignPanel.Quest model,GameScript.Lookup lookup) throws IOException {
        var strings=new GameScript.Strings(lookup,new ArrayList<>());
        var catalog=GameScript.catalog(lookup.read("npc/npc.lst"));
        int from=contact(model,"npc index");
        int to=model.source().sections("complete npc index").isEmpty()?from:contact(model,"complete npc index");
        var start=person(from,catalog,strings,lookup);
        var end=from==to?start:person(to,catalog,strings,lookup);
        var labels=new LinkedHashMap<String,String>();
        String goal="";
        for(var field:model.messages()){
            String token=field.token().value();
            String text=strings.resolve(token).strip();
            if(!text.isBlank())labels.put(token,text);
            if(field.section().equals("condition message") && goal.isBlank() && !text.startsWith("<"))goal=text;
        }
        var values=new QuestValues(lookup,strings);
        var names=new LinkedHashMap<String,String>();
        for(var reward:model.rewards()){
            String id=reward.item().value();
            names.computeIfAbsent("item:"+id,k->values.resolve("item",id));
        }
        for(var field:model.conditions()){
            String category=QuestValues.category(field),raw=field.token().value();
            if(!category.isBlank())names.computeIfAbsent(category+":"+raw,k->values.resolve(category,raw));
        }
        return new QuestBrief(start,end,goal,Map.copyOf(labels),Map.copyOf(names),values.people(),values.growth());
    }

    private static int contact(QuestDesignPanel.Quest model,String tag) {
        var sections=model.source().sections(tag);
        if(sections.size()!=1 || sections.getFirst().values().size()!=1)return -1;
        return GameScript.integer(sections.getFirst().values().getFirst().value(),-1);
    }

    private static Person person(int id,Map<Integer,String> catalog,GameScript.Strings strings,GameScript.Lookup lookup) {
        String ref=catalog.get(id);
        if(ref==null || !ref.endsWith(".npc"))return Person.missing(id);
        try{
            String path=GameScript.resolve("npc/npc.lst",ref,lookup);
            if(path==null)return Person.missing(id);
            var fields=GameScript.fields(lookup.read(path));
            String name=strings.resolve(GameScript.value(fields,"name")).strip();
            if(name.isBlank() || name.startsWith("<"))name="NPC #"+id;
            return new Person(id,name,path,ContentImages.reference(fields));
        }catch(IOException invalid){return Person.missing(id);}
    }
}
