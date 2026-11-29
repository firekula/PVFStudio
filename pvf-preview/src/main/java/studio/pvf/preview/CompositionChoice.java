package studio.pvf.preview;

import java.util.*;

/** An actual room or motion declared by the document. The ordinal selects the matching equipment motion. */
public record CompositionChoice(String tag, int ordinal, String reference, String label) {
    @Override public String toString() { return label; }

    public static List<CompositionChoice> forSource(String path,String text) {
        var choices=new ArrayList<CompositionChoice>();
        if(path.endsWith(".twn")) {
            for(var s:ResourceScript.sections(text)){
                if(!s.tag().equals("area") || s.values().size()<2)continue;
                String map=s.values().get(1).replace('\\','/').toLowerCase(Locale.ROOT);
                if(!map.endsWith(".map"))continue;
                if(!map.startsWith("map/"))map="map/"+map;
                choices.add(new CompositionChoice("area",choices.size(),map,"区域 "+s.values().get(0)+" · "+map));
            }
            return List.copyOf(choices);
        }
        EntityScript.Kind kind=actorKind(path);
        if(kind==null)return List.of();
        for(var s:ResourceScript.sections(text)){
            if(s.tag().equals("ready action") || s.tag().startsWith("/") || !(s.tag().contains("motion")||s.tag().contains("action")||s.tag().contains("animation")))continue;
            int ordinal=0;
            for(String p:s.values()){
                if(p.isEmpty() && kind==EntityScript.Kind.MONSTER && s.tag().endsWith(" motion")) {
                    ordinal++;
                    continue;
                }
                String lower=p.toLowerCase(Locale.ROOT);
                if(!lower.endsWith(".ani")&&!lower.endsWith(".act"))continue;
                choices.add(new CompositionChoice(s.tag(),ordinal++,p,"组合动作 · ["+s.tag()+"] "+p));
            }
        }
        if(kind==EntityScript.Kind.MONSTER) {
            try {
                for(int attack:EntityScript.preparationEffects(text).keySet()){
                    var matching=choices.stream().filter(c->c.tag().equals("attack motion") && c.ordinal()==attack).findFirst();
                    matching.ifPresent(c->choices.add(new CompositionChoice("ready action",attack,c.reference(),
                            "攻击准备 · "+c.reference()+" · 附加动画")));
                }
            } catch(java.io.IOException invalid) { /* Keep the individually editable resource references available. */ }
        }
        choices.sort(Comparator.comparingInt(c -> c.tag().equals(kind.motion())?0:c.tag().equals(kind.action())?1:2));
        return List.copyOf(choices);
    }

    static EntityScript.Kind actorKind(String path){
        if(path.endsWith(".mob"))return EntityScript.Kind.MONSTER;
        if(path.endsWith(".npc"))return EntityScript.Kind.NPC;
        if(path.endsWith(".obj"))return EntityScript.Kind.PASSIVE;
        return null;
    }
}
