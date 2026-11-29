package studio.pvf.preview;

import java.io.IOException;
import java.util.*;

/** Uses the selected attack's native ordinal to locate the ATK and its conditional victim effects. */
public final class ActorActionInfo {
    public record Link(String label,String path){@Override public String toString(){return label+" · "+path;}}
    static final String STUN_BACK="common/activestatus/animation/stun1.ani", STUN_FRONT="common/activestatus/animation/stun2.ani";
    private final List<Link> links;
    private final String details;
    private final boolean stun;
    private final int shadow;
    private ActorActionInfo(List<Link> links,String details,boolean stun,int shadow){
        this.links=List.copyOf(links);this.details=details;this.stun=stun;this.shadow=shadow;
    }
    public List<Link> links(){return links;}
    ActorActionInfo withProjectile(List<Link> more, String description) {
        var combined=new LinkedHashSet<>(links);
        combined.addAll(more);
        return new ActorActionInfo(List.copyOf(combined), details + description, stun, shadow);
    }
    public boolean hasStun(){return stun;}
    public String details(){return details;}
    public int shadow(){return shadow;}

    static ActorActionInfo read(String path,String text,CompositionChoice action,List<String> animations,String body,
                               ScenePreview.TextLookup lookup)throws IOException{
        var sources=new ArrayList<Link>();var output=new StringBuilder();
        for(String link:animations)sources.add(new Link(link.equals(body)?"身体 ANI":"部件 ANI",link));
        int shadow=-1;
        if(!body.isEmpty()){
            String ani=lookup.read(body);
            if(ani!=null)for(var s:ResourceScript.sections(ani))if(s.tag().equals("shadow")&&!s.values().isEmpty())
                shadow=EntityScript.integer(s.values(),0);
        }
        boolean stun=false;
        if(action.tag().equals("attack motion") || action.tag().equals("attack action"))
            for(var s:ResourceScript.sections(text)){
                if(!s.tag().equals("attack info") || s.values().size()<=action.ordinal())continue;
                String ref=s.values().get(action.ordinal());
                if(!ref.toLowerCase(Locale.ROOT).endsWith(".atk"))continue;
                for(String at:ResourceScript.animationCandidates(path,ref)){
                    String atk=lookup.read(at);
                    if(atk==null)continue;
                    sources.add(new Link("攻击配置",at));output.append(at).append('\n');
                    for(var f:ResourceScript.sections(atk)){
                        var v=f.values();if(v.isEmpty())continue;
                        switch(f.tag()){
                            case "hit info" -> output.append("命中表现 ").append(String.join(" ",v)).append('\n');
                            case "active status" -> {
                                output.append("命中异常 ").append(v.get(0));
                                if(v.size()>1)output.append(" · 触发概率 ").append(v.get(1)).append('%');
                                if(v.size()>2)output.append(" · 原始参数 ").append(String.join(" ",v.subList(2,v.size())));
                                output.append('\n');
                                if(SceneScript.flag(v.get(0)).equals("stun"))stun=true;
                            }
                            case "hit wav" -> output.append("命中音效 ").append(v.get(0)).append('\n');
                            case "push aside","lift up","attack direction","damage reaction" ->
                                output.append('[').append(f.tag()).append("] ").append(String.join(" ",v)).append('\n');
                        }
                    }
                    break;
                }
                break;
            }
        if(stun){
            for(String layer:List.of(STUN_BACK,STUN_FRONT)){
                if(lookup.read(layer)!=null)sources.add(new Link("眩晕效果 ANI",layer));
            }
        }
        return new ActorActionInfo(sources,output.toString(),stun,shadow);
    }
}
