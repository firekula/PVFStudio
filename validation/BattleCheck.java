import java.nio.file.Path;
import java.nio.charset.Charset;
import java.util.*;
import java.util.regex.*;
import studio.pvf.core.PvfArchive;
import studio.pvf.preview.*;

/** Read-only ACT1 sweep. Run in source-file mode with the product jar and an isolated input directory. */
class BattleCheck {
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]);
        var pack=NpkResources.scan(root.resolve("ImagePacks2"));
        try(var archive=PvfArchive.open(root.resolve("Script.pvf"))){
            Set<String> paths=new TreeSet<>();
            archive.entries().forEach(e->paths.add(e.path()));
            ScenePreview.TextLookup lookup=p->paths.contains(p)?new String(archive.readBytes(p),Charset.forName("MS949")):null;
            checkDuel(lookup,pack);
            if(args.length>1){
                int total=0,started=0,attacked=0,early=0,configured=0;
                for(String ref:EntityScript.catalog(lookup.read("monster/monster.lst")).values()){
                    String path="monster/"+ref.toLowerCase(Locale.ROOT).replace((char)92,'/');
                    total++;
                    try{
                        var text=lookup.read(path);
                        boolean hasAttack=!GameScript.values(GameScript.fields(text),"attack kind").isEmpty();
                        if(hasAttack)configured++;
                        var battle=new Battle(path,text,lookup,pack,42,false);
                        var frame=battle.step();
                        while(frame.time()<8000&&frame.attacks()==0)frame=battle.step();
                        if(frame.attacks()>0)early++;
                        while(frame.time()<30000&&frame.attacks()==0)frame=battle.step();
                        started++;
                        if(frame.attacks()>0)attacked++;
                        else System.out.println("No attack "+path+" "+hasAttack+" "+frame.log());
                    }catch(Exception ex){System.out.println("Error "+path+" "+ex);}
                }
                archive.verifyUnchanged();
                System.out.println("Total "+total+" configured "+configured+" started "+started+" by8s "+early+" by30s "+attacked);
                if(started!=total)throw new AssertionError("Some monsters failed");
                return;
            }
            for(String name:List.of("cosmofiend/overgrowth","cosmofiend/darksteel","cosmofiend/vapor",
                    "cosmofiend/braze","goblin/goblinhodor","bantu/bantuamazones","monsterflower/overgrowthauxo")){
                String path="monster/"+name+".mob";
                var fight=new Battle(path,lookup.read(path),lookup,pack,42,true);
                var state=fight.step();
                while(state.time()<30000)state=fight.step();
                int childAttacks=fight.summonedAttacks();
                if(state.attacks()==0)throw new AssertionError("No attack "+name);
                if(name.endsWith("/overgrowth") && (state.summons()==0||childAttacks==0))
                    throw new AssertionError("No autonomous summon");
                if((name.endsWith("/darksteel")||name.endsWith("/vapor"))&&state.strikes()<2)
                    throw new AssertionError("No repeated lightning "+name);
                if(name.endsWith("/bantuamazones")&&state.hits()==0)throw new AssertionError("No hits");
                System.out.println(name+" attacks="+state.attacks()+" hits="+state.hits()+" summons="+state.summons()
                        +" child="+childAttacks+" strikes="+state.strikes()+" switches="+state.switches());
            }
            archive.verifyUnchanged();
        }
    }
    static void checkDuel(ScenePreview.TextLookup lookup,NpkResources pack)throws Exception{
        String hero="monster/cosmofiend/darksteel.mob",guard="monster/tau/tauguard.mob";
        var fight=new Battle(hero,lookup.read(hero),lookup,pack,42,true,guard);
        var frame=fight.step();
        boolean rising=false,hover=false,layers=false,falling=false,landed=false,afterLandingHit=false,rain=false,landingEffect=false;
        long hoverStart=-1,fallStart=-1,landStart=-1;
        int attacksAtLand=-1;
        var hurt=new HashMap<String,Boolean>();
        var countered=new HashMap<String,Boolean>();
        while(frame.time()<30000){
            frame=fight.step();
            int fallers=(int)frame.poses().stream().filter(p->p.action().startsWith("field:30496")).count();
            if(fallers==8)rain=true;
            if(frame.poses().stream().anyMatch(p->p.action().startsWith("field:30495")))landingEffect=true;
            for(var p:frame.poses()){
                if(p.label().isEmpty())continue;
                if(p.team()==0){
                    if(p.action().contains("Jump.ani")){
                        if(!p.grounded()&&p.z()>0&&p.z()<600)rising=true;
                        if(p.z()>=599.9&&hoverStart<0){hover=true;hoverStart=frame.time();}
                    }
                    if(hover&&p.action().contains("Attack_ShootingStar.ani")){
                        if(fallStart<0)fallStart=frame.time();
                        falling|=p.z()<600;
                        layers|=p.picture().draws().stream().anyMatch(d->d.layer()!=null&&d.layer().path().endsWith("shootingstarback.ani"))
                                &&p.picture().draws().stream().anyMatch(d->d.layer()!=null&&d.layer().path().endsWith("shootingstarfront.ani"));
                    }
                    if(falling&&landStart<0&&p.action().contains("Stay.ani")&&p.z()==0&&p.grounded()){
                        landStart=frame.time();attacksAtLand=frame.attacks();landed=true;
                    }
                    if(landed&&frame.attacks()>attacksAtLand&&p.action().contains("Jump.ani"))afterLandingHit=true;
                }else{
                    boolean down=p.action().contains("Down.ani")||p.action().contains("Damage1.ani");
                    if(down)hurt.put(p.label(),true);
                    if(Boolean.TRUE.equals(hurt.get(p.label()))&&p.action().contains("Attack1.ani"))
                        countered.put(p.label(),true);
                }
            }
        }
        if(!rising||!hover||!falling||!layers||!landed||!afterLandingHit||!rain||!landingEffect)
            throw new AssertionError("Incomplete jump phase: rising="+rising+" hover="+hover+" falling="+falling
                    +" layers="+layers+" landed="+landed+" again="+afterLandingHit+" rain="+rain+" landingEffect="+landingEffect);
        if(fallStart-hoverStart<2992||landStart<=fallStart)
            throw new AssertionError("Invalid jump timing hover="+hoverStart+" fall="+fallStart+" land="+landStart);
        if(hurt.size()<2||!countered.keySet().containsAll(hurt.keySet()))
            throw new AssertionError("Both guards must recover and counterattack: hurt="+hurt+" countered="+countered);
        if(frame.hits()<4||frame.attacks()<10)
            throw new AssertionError("Continuous duel stalled: attacks="+frame.attacks()+" hits="+frame.hits());
        System.out.println("Duel "+hero+" vs "+guard+" attacks="+frame.attacks()+" hits="+frame.hits()
                +" hover="+hoverStart+" fall="+fallStart+" land="+landStart+" switches="+frame.switches());
    }
}
