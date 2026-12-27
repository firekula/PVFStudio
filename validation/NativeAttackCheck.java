import java.nio.file.Path;
import java.nio.charset.Charset;
import java.util.*;
import java.util.regex.*;
import studio.pvf.core.PvfArchive;
import studio.pvf.preview.*;

/** Read-only ACT1 sweep. Run in source-file mode with the product jar and an isolated input directory. */
class NativeAttackCheck {
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]);
        var pack=NpkResources.scan(root.resolve("ImagePacks2"));
        try(var archive=PvfArchive.open(root.resolve("Script.pvf"))){
            Set<String> paths=new TreeSet<>();
            archive.entries().forEach(e->paths.add(e.path()));
            ScenePreview.TextLookup lookup=p->paths.contains(p)?new String(archive.readBytes(p),Charset.forName("MS949")):null;
            var table=new LinkedHashMap<String,Integer>();
            try(var stream=ScenePreview.class.getResourceAsStream("act1-attack-events.tsv")){
                for(String line:new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).lines().toList()){
                    String[] r=line.split("\\t",-1);
                    if(r[0].equals("EVENT"))table.merge(r[2]+" "+r[3],1,Integer::sum);
                }
            }
            int total=0;
            for(var row:table.entrySet()){
                String path=row.getKey().split(" ")[0];int index=Integer.parseInt(row.getKey().split(" ")[1]);
                var text=lookup.read(path);
                var motion=CompositionChoice.forSource(path,text).stream()
                    .filter(m->m.tag().equals("attack motion")&&m.ordinal()==index).findFirst().orElseThrow();
                var scene=ScenePreview.actor(path,text,motion,lookup,pack);
                long duration=scene.lastProjectileTime(100);
                System.out.println(row.getKey()+" "+scene.nativeEventCount()+"/"+row.getValue()+" "+duration+" "+scene.render(0,false).warnings());
                total+=scene.nativeEventCount();
                for(long t=0;t<=Math.min(duration,5000);t+=40){
                    var view=scene.render(t,false);
                    if(!view.warnings().isEmpty())throw new AssertionError(row+" "+view.warnings());
                }
                var timeline=scene.playbackTimeline();
                if(path.endsWith("/overgrowth.mob") && index==1){
                    for(int rate:new int[]{100,200}){
                        long at=timeline.frameStart(2)*100/rate+480;
                        onset(scene,"/monsterflower/animation/stay.ani",at,240,0,rate);
                    }
                }
                if(path.endsWith("/braze.mob") && index==3){
                    onset(scene,"/fireballloop.ani",timeline.frameStart(2)+80,80,-110,100);
                    require(scene,"/fireballloop.ani",720,190,-110,100,true);
                    require(scene,"/fireballloop.ani",720,115,-110,100,true);
                }
                if(path.endsWith("/darksteel.mob") && index==1){
                    for(int i=0;i<3;i++)onset(scene,"/darksteelshockwave.ani",timeline.frameStart(3+i),160+80*i,0,100);
                }
                if(path.endsWith("/darksteel.mob") && index==3){
                    require(scene,"/cloud_loop.ani",720,0,-250,100,true);
                    require(scene,"/cloud_loop_dodge.ani",720,0,-250,100,true);
                }
            }
            archive.verifyUnchanged();
            System.out.println("Native motions "+table.size()+", events "+total);
            if(total!=table.values().stream().mapToInt(x->x).sum())throw new AssertionError("Incomplete events");
        }
    }

    static void onset(ScenePreview scene,String suffix,long t,double x,double y,int rate)throws Exception{
        require(scene,suffix,t-1,x,y,rate,false);
        require(scene,suffix,t,x,y,rate,true);
    }
    static void require(ScenePreview scene,String suffix,long t,double x,double y,int rate,boolean expected)throws Exception{
        var view=scene.render(t,false,false,ScenePreview.ArmorMode.OFF,0,rate);
        boolean found=view.draws().stream().anyMatch(d->d.layer()!=null&&d.layer().path().endsWith(suffix)
                &&Math.abs(d.x()-x)<0.01&&Math.abs(d.y()-y)<0.01);
        if(found!=expected)throw new AssertionError(suffix+" at "+t+" ms, speed "+rate+", expected "+expected);
    }
}
