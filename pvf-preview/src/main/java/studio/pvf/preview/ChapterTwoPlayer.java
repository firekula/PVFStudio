package studio.pvf.preview;

import java.io.IOException;
import java.util.*;

/** Job and motion dispatch in the Chapter Two client. Resolve its numeric slots through the mounted PVF. */
final class ChapterTwoPlayer {
    private ChapterTwoPlayer() {}
    // 0x4B40D0 selects the default item number for a job and equipment slot (weapon = 9).
    private static final Map<String,List<Integer>> DEFAULT_ITEMS=Map.of(
            "swordman",List.of(39400,40600,41000,41800,42200,27900),
            "fighter",List.of(43400,44600,45000,45800,46200,29000),
            "gunner",List.of(47400,48600,49000,49800,50200,31300),
            "mage",List.of(51400,52600,53000,53800,54200,33300),
            "priest",List.of(55400,55820,56600,57000,57800,58200,35000));

    static Map<String,String> outfit(String job,GameScript.Lookup lookup,Set<String> paths,
                                     Map<String,String> overrides) throws IOException {
        List<Integer> defaults=DEFAULT_ITEMS.get(job);
        if(defaults==null)return overrides;
        String registry="equipment/equipment.lst";
        var items=GameScript.catalog(lookup.read(registry));
        var wearing=new LinkedHashMap<String,String>();
        for(int id:defaults){
            String value=items.get(id);
            if(value==null)continue;
            var entry=ResourceScript.animationCandidates(registry,value).stream().filter(paths::contains).findFirst();
            if(entry.isEmpty())continue;
            String equipment=lookup.read(entry.get());
            if(equipment==null)continue;
            String slot=CharacterAppearance.slot(equipment);
            if(!slot.isEmpty())wearing.put(slot,entry.get());
        }
        wearing.putAll(overrides);
        return wearing;
    }

    record Clip(String file, int priority) {}
    record Skill(String job,int id,int motion,List<Clip> clips) {
        String action(){return "etc motion:"+motion;}
    }
    record Binding(String path,Skill skill,GameEffectRecipes.AttachedCast cast,List<Integer> copiedDelays,
                   String bodyChildPath,double effectScale) {}
    private static Clip clip(String path,int priority){return new Clip(path,priority);}
    private static final List<Skill> SKILLS=List.of(
            // Normal Ghost Slash selects CHR slot 1 at 0x6E2128. The two sword arcs are scaled and attached at 0x6E28E0..0x6E2905.
            new Skill("swordman",5,1,List.of(clip("hardattack1",1),clip("hardattack2",2))),
            // Fighter 0x66B60B, 0x66B627, 0x66B723..0x66B786.
            new Skill("fighter",60,19,List.of(clip("blockbusterblock2",-1),clip("blockbusterblock1",1),clip("blockbusterglow",2))),
            // 0x6722EE..0x6724F5 and 0x672596..0x672695.
            new Skill("fighter",52,35,List.of(clip("throwweblineardodge",1),clip("throwwebnormal",2))),
            new Skill("fighter",75,36,List.of(clip("hiddenstingpin",1))),
            // Gunner 0x689D4A uses motion 41. 0x689DF6..0x689E41 attaches the hand switch
            // at 0x867 and copies overlapping frame delays from the current body via 0x4B50A0.
            new Skill("gunner",67,41,List.of(clip("gaebolgpunch",0x867))),
            // Dragon Fang reads skill 4 at 0x6A5E77 and selects CHR slot 1 or 29 at 0x6A5F71.
            new Skill("mage",4,1,List.of(clip("thrustunder",-1),clip("thrustover",1))),
            new Skill("mage",4,29,List.of(clip("thrustunder",-1),clip("thrustover",1))),
            // Mage 0x6A86DB..0x6A894B. The basic and powder poses share the UpperSwing overlay.
            new Skill("mage",12,2,List.of(clip("upperswing",1))),
            new Skill("mage",12,28,List.of(clip("upperswing",1))),
            // Mage 0x6A8BD9 checks skill 20, selects motion 5 and attaches the whip at 0x6A8CDC.
            new Skill("mage",20,5,List.of(clip("whiptomonsterswing",1))),
            // Priest 0x6C4325 selects skill 31 and motion 19. Attach the combination at 0x6C449A.
            new Skill("priest",31,19,List.of(clip("gorgeouscombination",1))),
            // Priest 0x6C44D5..0x6C4699.
            new Skill("priest",33,20,List.of(clip("choppinghammer",1))),
            // Priest 0x6C4F60..0x6C4FF6, swordman 0x6E5480..0x6E55BF.
            new Skill("priest",43,25,List.of(clip("bladeofpurewhite/cast1",1),clip("bladeofpurewhite/cast2",2))),
            new Skill("swordman",64,25,List.of(clip("gorecross/slash1",1),clip("gorecross/slash2",2))));

    // 0x6A604C..0x6A61BF: the tip is five units inside the furthest attack box on frame 5
    // across the equipped motions and the body, including the weapon selected in the preview.
    static int thrustTipX(CharacterAppearance.Model appearance,GameScript.Lookup lookup) throws IOException {
        int reach=0;
        for(var part:appearance.parts()){
            String text=lookup.read(part.animation());
            if(text==null)continue;
            var frames=ResourceScript.animation(text).frames();
            if(frames.size()<=5)continue;
            for(var box:frames.get(5).combat().attack()){
                reach=Math.max(reach,(int)(box.x()+box.width()));
            }
        }
        return reach-5;
    }

    static Binding binding(String character,String source,String job,String action,Map<String,String> actions,
                           GameScript.Lookup lookup,Set<String> paths) throws IOException {
        boolean fromCharacter=source.endsWith(".chr");
        if(!fromCharacter&&!source.endsWith(".skl"))return null;
        String registry="skill/"+job+"skill.lst";
        var entries=GameScript.catalog(lookup.read(registry));
        for(var skill:SKILLS){
            if(!skill.job.equals(job)||fromCharacter&&!skill.action().equals(action))continue;
            String entry=entries.get(skill.id);
            if(entry==null)continue;
            var target=ResourceScript.animationCandidates(registry,entry).stream().filter(paths::contains).findFirst();
            if(target.isEmpty()||!fromCharacter&&!target.get().equals(source))continue;
            String motion=actions.get(skill.action());
            if(motion==null)continue;
            String motionPath=GameScript.resolve(character,motion,lookup);
            if(motionPath==null)continue;
            var body=ResourceScript.animation(lookup.read(motionPath));
            var timeline=new AnimationTimeline(body);
            long end=timeline.duration();
            boolean bodyChild=skill.job.equals("gunner") && skill.id==67;
            var delays=bodyChild
                    ? body.frames().stream().map(ResourceScript.Frame::delay).toList() : List.<Integer>of();
            var clips=new ArrayList<GameEffectRecipes.Attachment>();
            for(var clip:skill.clips){
                String asset="character/"+job+"/effect/animation/"+clip.file+".ani";
                clips.add(new GameEffectRecipes.Attachment(asset,clip.file,clip.priority,0,end,0,0));
            }
            String bodyChildPath=bodyChild?clips.get(0).path():"";
            if(bodyChild && timeline.frameCount()>4){
                // 0x6831D9..0x683385 starts a separate animation at the actor's location on body ordinal 4.
                String click="character/gunner/effect/animation/gaebolgpunchclick.ani";
                clips.add(new GameEffectRecipes.Attachment(click,"开关闪光",1,timeline.frameStart(4),-1,0,0));
            }
            double effectScale=1;
            if(skill.job.equals("swordman") && skill.id==5){
                String percent=GameScript.value(GameScript.fields(lookup.read(target.get())),"static data");
                effectScale=GameScript.integer(percent,100)/100.0;
            }
            var cast=new GameEffectRecipes.AttachedCast(skill.action(),List.copyOf(clips),
                    "第二章技能 "+skill.id+" · "+target.get()+" · "+motion);
            return new Binding(target.get(),skill,cast,delays,bodyChildPath,effectScale);
        }
        return null;
    }
}
