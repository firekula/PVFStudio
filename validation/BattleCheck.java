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
}
