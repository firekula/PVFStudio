package studio.pvf.preview;

import studio.pvf.core.PvfArchive;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Read-only Chapter Two skill, selectable clip and registered powder-pose inventory.
 * Arguments: Script.pvf ImagePacks2 output [job/id@milliseconds ...].
 * PNGs use the desktop draw pipeline with fixed origin, zoom and backdrop on both builds.
 * Run verify_chapter_two_skill_frames.py on the TSVs for the independent source checks.
 */
public final class ChapterTwoSkillPoseAudit {
    private static final List<String> JOBS=List.of("swordman","fighter","gunner","mage","priest");
    private final PrintWriter entries,frames,layers;
    private final Path output;
    private final Set<String> samples;
    private int errors;

    private ChapterTwoSkillPoseAudit(Path output,Set<String> samples,PrintWriter entries,PrintWriter frames,PrintWriter layers){
        this.output=output;
        this.samples=samples;
        this.entries=entries;
        this.frames=frames;
        this.layers=layers;
    }

    public static void main(String[] args)throws Exception{
        if(args.length<3)throw new IllegalArgumentException("Script.pvf ImagePacks2 output [job/id@ms ...]");
        Path out=Path.of(args[2]);
        Files.createDirectories(out);
        try(var archive=PvfArchive.open(Path.of(args[0]));
            var entries=new PrintWriter(Files.newBufferedWriter(out.resolve("skill-entries.tsv")));
            var frames=new PrintWriter(Files.newBufferedWriter(out.resolve("skill-frames.tsv")));
            var layers=new PrintWriter(Files.newBufferedWriter(out.resolve("skill-layers.tsv")))){
            var audit=new ChapterTwoSkillPoseAudit(out,Set.copyOf(Arrays.asList(args).subList(3,args.length)),entries,frames,layers);
            audit.run(archive,NpkResources.scan(Path.of(args[1])));
        }
    }

    private void run(PvfArchive archive,NpkResources npk)throws Exception{
        Set<String> paths=new TreeSet<>(),unlisted=new TreeSet<>();
        archive.entries().forEach(entry->paths.add(entry.path()));
        paths.stream().filter(p->p.endsWith(".skl")).forEach(unlisted::add);
        Map<String,String> cache=new HashMap<>();
        GameScript.Lookup read=path->{
            if(!paths.contains(path))return null;
            String text=cache.get(path);
            if(text==null){
                text=new String(archive.readBytes(path),Charset.forName("x-windows-949"));
                cache.put(path,text);
            }
            return text;
        };
        row(entries,"job","id","skill","type","branch","action","category","duration","frames","notes");
        row(frames,"job","id","skill","branch","frame","ms","visible parts","fx","empty");
        row(layers,"job","id","skill","branch","frame","ms","layer","ani","sourceFrame","img","imgIndex","x","y","trimX","trimY","translateX","translateY");
        for(String job:JOBS){
            String registry="skill/"+job+"skill.lst";
            var records=GameScript.catalog(read.read(registry));
            for(var entry:records.entrySet()){
                String path=ResourceScript.animationCandidates(registry,entry.getValue()).stream().filter(paths::contains).findFirst().orElse("");
                int id=entry.getKey();
                if(path.isEmpty()){
                    row(entries,job,id,entry.getValue(),"","auto","","broken",0,0,"Missing registry target");
                    errors++;
                    continue;
                }
                unlisted.remove(path);
                String text=read.read(path),type=GameScript.flag(GameScript.value(GameScript.fields(text),"type"));
                var options=new GamePreview.Options(job,"waiting motion",Map.of(),1,false,"",true);
                try{
                    var model=GamePreview.load(path,text,read,paths,npk,options);
                    branch(job,id,path,type,"auto",model);
                    for(var choice:model.effects())if(!choice.path().isEmpty()){
                        var selected=GamePreview.load(path,text,read,paths,npk,options.withEffect(choice.key()));
                        branch(job,id,path,type,choice.key(),selected);
                    }
                    if(job.equals("mage")&&(id==4||id==12)){
                        String chr=CharacterAppearance.characterFile(job,paths),action=id==4?"etc motion:29":"etc motion:28";
                        var powder=GamePreview.load(chr,read.read(chr),read,paths,npk,
                                new GamePreview.Options(job,action,Map.of(),1,false,"",true));
                        branch(job,id,path,type,"CHR/"+action,powder);
                        // CHR scrubbing follows only body frames. Check the changing powder effects
                        // between them as well by playing at each body/effect source-frame boundary.
                        List<String> castSources=id==4?List.of("thrustunder","thrustover"):List.of("upperswing");
                        Set<Long> ticks=new TreeSet<>();
                        for(String fx:castSources){
                            String raw=read.read("character/mage/effect/animation/"+fx+".ani");
                            if(raw==null)continue;
                            long at=0;
                            for(var frame:ResourceScript.animation(raw).frames()){
                                if(at<powder.playbackDuration())ticks.add(at);
                                at+=frame.delay();
                            }
                        }
                        for(int i=0;i<powder.frameCount();i++)if(powder.frameStart(i)<powder.playbackDuration()){
                            ticks.add(powder.frameStart(i));
                        }
                        branch(job,id,path,type,"clock/"+action,powder,List.copyOf(ticks));
                    }
                }catch(Exception failure){
                    errors++;
                    row(entries,job,id,path,type,"error","","error",0,0,failure);
                }
            }
            System.out.println(job+" "+records.size());
        }
        Files.write(output.resolve("unlisted-skl.txt"),unlisted);
        if(entries.checkError()||frames.checkError()||layers.checkError())throw new IOException("Cannot write audit tables");
        if(errors>0)throw new IOException(errors+" skill inputs failed, see skill-entries.tsv");
    }

    private void branch(String job,int id,String path,String type,String branch,GamePreview model)throws Exception{
        branch(job,id,path,type,branch,model,null);
    }

    private void branch(String job,int id,String path,String type,String branch,GamePreview model,List<Long> ticks)throws Exception{
        int count=ticks==null?model.frameCount():ticks.size();
        Set<String> actorPaths=new HashSet<>();
        for(var part:model.appearance().parts())actorPaths.add(part.animation());
        boolean actorOnly=model.animationSources().stream().allMatch(actorPaths::contains);
        String category;
        if(!model.unavailableReason().isEmpty())category=type.equals("passive")?"passive":"unresolved";
        else if(!model.boundSkill().isEmpty()&&model.boundSkill().equals(path))category="native";
        else if(actorOnly&&model.warnings().stream().anyMatch(s->s.contains("同名动作")))category="actor";
        else category="clip";
        row(entries,job,id,path,type,branch,model.appearance().action(),category,model.playbackDuration(),
                count,String.join(" | ",model.warnings()));
        for(int index=0;index<count;index++){
            var frame=ticks==null?model.renderFrame(index,false,false,false):model.render(ticks.get(index),false,false,false);
            int actor=0,fx=0;
            for(var draw:frame.draws()){
                var layer=draw.layer();
                if(layer==null)continue;
                if(actorPaths.contains(layer.path()))actor++;else fx++;
                var source=draw.prepared().source();
                var transform=draw.prepared().transform();
                row(layers,job,id,path,branch,index+1,frame.milliseconds(),draw.label(),layer.path(),
                        layer.frameIndex()+1,source.img(),source.requestedFrame(),draw.x(),draw.y(),
                        source.x(),source.y(),transform.getTranslateX(),transform.getTranslateY());
            }
            row(frames,job,id,path,branch,index+1,frame.milliseconds(),actor,fx,frame.draws().isEmpty());
        }
        if(!branch.equals("auto"))return;
        String prefix=job+"/"+id+"@";
        for(String sample:samples)if(sample.startsWith(prefix)){
            long ms=Long.parseLong(sample.substring(prefix.length()));
            var frame=model.render(ms,false,false,false);
            var image=new BufferedImage(512,384,BufferedImage.TYPE_INT_ARGB);
            var g=image.createGraphics();
            try{
                g.setColor(new Color(39,42,47));
                g.fillRect(0,0,512,384);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                for(var draw:frame.draws())draw.paint(g,192,290,1.5);
            }finally{g.dispose();}
            ImageIO.write(image,"png",output.resolve(job+"-"+id+"-"+ms+".png").toFile());
        }
    }

    private static void row(PrintWriter output,Object... values){
        var cells=Arrays.stream(values).map(String::valueOf).map(v->v.replace('\t',' ').replace('\r',' ').replace('\n',' ')).toList();
        output.println(String.join("\t",cells));
    }
}
