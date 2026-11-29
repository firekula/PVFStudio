package studio.pvf.preview;

import studio.pvf.core.PvfArchive;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/** Read-only Chapter Two CHR/default-EQU audit against independent motion tables and the mounted NPK frames.
 * Run with the PVF, matching ImagePacks2 and an output directory. Use --record-baseline only to retain a known failing run. */
public final class ChapterTwoCharacterPoseAudit {
    static final Map<String,int[]> JOBS=Map.of(
        "swordman",new int[]{39400,40600,41000,41800,42200,27900},
        "fighter",new int[]{43400,44600,45000,45800,46200,29000},
        "gunner",new int[]{47400,48600,49000,49800,50200,31300},
        "mage",new int[]{51400,52600,53000,53800,54200,33300},
        "priest",new int[]{55400,55820,56600,57000,57800,58200,35000});
    static final Pattern HEADER=Pattern.compile("(?m)^\\s*\\[([^]\\r\\n]+)]");
    static final Pattern QUOTED=Pattern.compile("\u0060([^\u0060]*)\u0060");
    static final Pattern INCLUDE=Pattern.compile("(?is)\\[layer variation]\\s+(-?\\d+)\\s+\u0060([^\u0060]+)\u0060\\s*<include>\\s*\u0060([^\u0060]+)\u0060");
    final PvfArchive pvf;
    final NpkResources npk;
    final Set<String> paths=new HashSet<>();
    final Map<String,String> cache=new HashMap<>();
    final Path output;
    final List<String> selections=new ArrayList<>(List.of("job\tprofile\tslot\tnative_subtype\titem_id\tequ_path\tvariation"));
    int failures;
    final List<String> details=new ArrayList<>(),motions=new ArrayList<>(),summary=new ArrayList<>();
    ChapterTwoCharacterPoseAudit(PvfArchive pvf,NpkResources npk,Path out){
        this.pvf=pvf;this.npk=npk;this.output=out;
        for(var e:pvf.entries())paths.add(e.path());
        details.add("profile\tjob\taction\tbody_frame_1based\ttime_ms\tmode\tleft\tchecked_layers\tmissing_input\tmismatches");
        motions.add("profile\tjob\taction\tbody_ani\tauthored_frames\tbody_ms\tdeclared_wearable_layers\tsampled_views\tbad_views\tinput_gaps");
        summary.add("profile\tjob\tmotions\tbody_frames\tsampled_views\tverified_layer_draws\tmismatching_views\tviews_missing_input");
    }
    String read(String path)throws IOException{
        if(!paths.contains(path))return null;
        var text=cache.get(path);
        if(text==null){text=new String(pvf.readBytes(path),Charset.forName("x-windows-949"));cache.put(path,text);}
        return text;
    }
    static String relative(String owner,String ref){
        return owner.substring(0,owner.lastIndexOf('/')+1)+ref.replace('\\','/').toLowerCase(Locale.ROOT);
    }
    static Map<String,String> motionTable(String source) {
        var values=new LinkedHashMap<String,String>();var header=HEADER.matcher(source);
        String name="";int start=0;
        while(header.find()){
            addMotion(values,name,source.substring(start,header.start()));
            name=header.group(1).strip().toLowerCase(Locale.ROOT);start=header.end();
        }
        addMotion(values,name,source.substring(start));return values;
    }
    static void addMotion(Map<String,String> out,String tag,String contents){
        if(tag.startsWith("/")||!tag.contains("motion"))return;
        var refs=QUOTED.matcher(contents).results().map(m->m.group(1)).toList();
        for(int i=0;i<refs.size();i++)if(refs.get(i).toLowerCase(Locale.ROOT).endsWith(".ani"))
            out.put(refs.size()==1?tag:tag+":"+i,refs.get(i));
    }
    record Wear(String owner,int priority,String name,Map<String,String> actions,int[] variation){}
    record Part(String path,int priority,int[] variation,ResourceScript.Animation animation){}
    List<Wear> clothing(String job,Map<String,String> overrides)throws IOException{
        var catalog=GameScript.catalog(read("equipment/equipment.lst"));var result=new ArrayList<Wear>();
        var worn=new LinkedHashMap<String,String>();
        for(int id:JOBS.get(job)){
            String path=relative("equipment/equipment.lst",Objects.requireNonNull(catalog.get(id)));
            worn.put(CharacterAppearance.slot(read(path)),path);
        }
        worn.putAll(overrides);
        var hidden=new HashMap<Integer,Set<String>>();
        for(String path:worn.values()){
            var text=Objects.requireNonNull(read(path));var fields=GameScript.fields(text);
            for(String n:GameScript.values(fields,"hide layer"))hidden.computeIfAbsent(Integer.parseInt(n),x->new HashSet<>()).add(path);
            int[] variants=GameScript.values(fields,"variation").stream().mapToInt(Integer::parseInt).toArray();
            var includes=INCLUDE.matcher(text);
            while(includes.find())result.add(new Wear(path,Integer.parseInt(includes.group(1)),includes.group(2),
                    motionTable(Objects.requireNonNull(read(includes.group(3).toLowerCase(Locale.ROOT)))),variants));
        }
        result.removeIf(w->hidden.getOrDefault(w.priority,Set.of()).stream().anyMatch(p->!p.equals(w.owner)));
        return result;
    }
    static int sample(List<ResourceScript.Frame> frames,List<ResourceScript.Frame> body,long clock,boolean loop){
        long total=0;
        for(int i=0;i<frames.size();i++)total+=Math.max(0,i<body.size()?body.get(i).delay():frames.get(i).delay());
        if(total<=0)return frames.size()-1;
        long time=loop?clock%total:clock;
        for(int i=0;i<frames.size();i++){
            time-=Math.max(0,i<body.size()?body.get(i).delay():frames.get(i).delay());
            if(time<0)return i;
        }
        return frames.size()-1;
    }
    static AffineTransform affine(List<ResourceScript.Frame> frames,List<ResourceScript.Frame> body,int index,
                                  NpkResources.Info info,boolean left,boolean pinned,boolean loop,long time){
        var f=frames.get(index);
        double t=0;
        if(!pinned && f.interpolation() && (loop || index+1<frames.size())){
            long start=0,total=0,delay=0;
            for(int i=0;i<frames.size();i++){
                int d=Math.max(0,(i<body.size()?body:frames).get(i).delay());
                if(i<index)start+=d;
                if(i==index)delay=d;
                total+=d;
            }
            if(delay>0)t=Math.clamp(((loop?time%total:time)-start)/(double)delay,0,1);
        }
        var next=frames.get((index+1)%frames.size());
        double rotation=mix(f.rotation(),next.rotation(),t),sx=mix(f.scaleX(),next.scaleX(),t),sy=mix(f.scaleY(),next.scaleY(),t);
        var matrix=AffineTransform.getRotateInstance(rotation);
        matrix.scale(left?-sx:sx,sy);
        matrix.translate(mix(f.x(),next.x(),t)+info.x(),mix(f.y(),next.y(),t)+info.y());
        return matrix;
    }
    static double mix(double from,double to,double f){return from+(to-from)*f;}
    record Result(int count,Set<String> missing,List<String> mismatches){}
    Result compare(GamePreview.Rendered actual,List<Part> parts,List<ResourceScript.Frame> body,long time,int pinned,boolean left)throws IOException{
        var chosen=new LinkedHashMap<String,GamePreview.Draw>();var errors=new ArrayList<String>();
        var pathsExpected=new HashSet<String>();for(var p:parts)pathsExpected.add(p.path());
        for(var d:actual.draws())if(d.layer()!=null){
            var source=d.layer().path();
            if(pathsExpected.contains(source)){
                if(chosen.put(source,d)!=null)errors.add("duplicate actor layer "+source);
            }else if(d.label().equals("body")||source.startsWith("equipment/character/"))errors.add("unexpected actor layer "+source);
        }
        var order=new ArrayList<String>();var missing=new TreeSet<String>();int checked=0;
        for(var p:parts){
            if(p.animation()==null||p.animation().frames().isEmpty()){missing.add(p.path());continue;}
            var frames=p.animation().frames();
            int index=pinned>=0&&pinned<frames.size()?pinned:sample(frames,body,time,p.animation().loop());
            var expected=frames.get(index);var draw=chosen.get(p.path());
            if(expected.image().isEmpty()){
                if(draw!=null)errors.add("unexpected draw "+p.path());continue;
            }
            String image=NpkResources.substitute(expected.image(),p.variation());
            NpkResources.Info info;
            try{info=npk.info(image,expected.index());}catch(IOException|IllegalArgumentException e){missing.add(p.path()+" => "+image+"#"+expected.index());if(draw!=null)errors.add("unexpected substitute "+p.path());continue;}
            order.add(p.path());
            if(draw==null){errors.add("missing draw "+p.path());continue;}
            var s=draw.prepared().source();
            if(draw.layer().frameIndex()!=index||s.requestedFrame()!=expected.index()||!s.img().equals(NpkResources.normalize(image)))
                errors.add("wrong frame "+p.path()+" expected="+index+"/"+expected.index()+" actual="+draw.layer().frameIndex()+"/"+s.requestedFrame());
            var transform=left?draw.prepared().mirroredTransform():draw.prepared().transform();
            if(draw.x()!=0||draw.y()!=0||draw.mirrored()!=left||!transform.equals(affine(frames,body,index,info,left,pinned>=0,p.animation().loop(),time)))
                errors.add("wrong transform "+p.path());
            checked++;
        }
        if(!new ArrayList<>(chosen.keySet()).equals(order)&&errors.isEmpty()&&missing.isEmpty())errors.add("wrong paint order "+chosen.keySet()+" != "+order);
        return new Result(checked,missing,errors);
    }
    void audit(String job,String profile,Map<String,String> overrides)throws Exception {
        String owner="character/"+job+"/"+job+".chr";var text=read(owner);var actions=motionTable(text);var wear=clothing(job,overrides);
        int allFrames=0,allViews=0,allLayers=0,badViews=0,gapViews=0;
        for(var action:actions.entrySet()){
            String key=action.getKey(),bodyPath=relative(owner,action.getValue()),bodyText=read(bodyPath);
            var parts=new ArrayList<Part>();var missing=new TreeSet<String>();
            var body=bodyText==null?null:ResourceScript.animation(bodyText);parts.add(new Part(bodyPath,0,new int[]{0},body));
            for(var w:wear){String ref=w.actions.get(key);if(ref==null)continue;
                String path=relative(w.owner,ref.replace("%s",w.name));String source=read(path);
                parts.add(new Part(path,w.priority,w.variation,source==null?null:ResourceScript.animation(source)));
            }
            parts.sort(Comparator.comparingInt(Part::priority));
            if(body==null||body.frames().isEmpty()){failures++;motions.add(profile+"\t"+job+"\t"+key+"\t"+bodyPath+"\t0\t0\t"+(parts.size()-1)+"\t0\t0\tmissing body");continue;}
            // The Chapter Two loader sets the simple movement animation to 120% at 0x494D3B.
            var bodyClock=key.equals("simple move motion")?body.frames().stream().map(f->f.withDelay((int)(f.delay()*100L/120))).toList():body.frames();
            var preview=GamePreview.load(owner,text,this::read,paths,npk,new GamePreview.Options(job,key,overrides,1,false,"",true));
            long time=0;int views=0,errors=0;
            for(int i=0;i<body.frames().size();i++){
                int delay=Math.max(0,bodyClock.get(i).delay());
                for(boolean paused:List.of(true,false))for(boolean left:List.of(false,true)){
                    long at=paused?time:time+Math.max(0,(delay-1)/2);
                    GamePreview.Rendered draw=paused && i<preview.frameCount()?preview.renderFrame(i,left,false,false):preview.render(at,left,false,false,false);
                    var check=compare(draw,parts,bodyClock,at,paused?i:-1,left);
                    if(!preview.appearance().action().equals(key))check.mismatches.add("requested action unavailable");
                    if(paused && i>=preview.frameCount())check.mismatches.add("missing scrub position");
                    if(paused && draw.milliseconds()!=time)check.mismatches.add("scrubbed to "+draw.milliseconds());
                    if(!check.mismatches.isEmpty()){errors++;badViews++;}
                    if(!check.missing.isEmpty()){gapViews++;missing.addAll(check.missing);}
                    views++;allViews++;allLayers+=check.count;
                    details.add(String.join("\t",profile,job,key,""+(i+1),""+at,paused?"scrub":"clock",""+left,""+check.count,String.join(" | ",check.missing),String.join(" | ",check.mismatches)));
                    if(profile.equals("default")&&!left&&paused&&i==0&&key.equals("simple move motion"))save(job+"-simple-move-frame1.png",draw);
                }
                time+=delay;
            }
            allFrames+=body.frames().size();
            motions.add(String.join("\t",profile,job,key,bodyPath,""+body.frames().size(),""+time,""+(parts.size()-1),""+views,""+errors,String.join(" | ",missing)));
        }
        summary.add(String.join("\t",profile,job,""+actions.size(),""+allFrames,""+allViews,""+allLayers,""+badViews,""+gapViews));
        failures+=badViews+gapViews;
        System.out.println(summary.getLast());
    }
    void save(String filename,GamePreview.Rendered pose)throws IOException{
        var image=new BufferedImage(420,330,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
        g.setColor(new Color(40,45,52));g.fillRect(0,0,420,330);
        for(var d:pose.draws())d.paint(g,210,254,1.5);g.dispose();ImageIO.write(image,"png",output.resolve(filename).toFile());
    }
    void write()throws IOException{
        Files.write(output.resolve("actions.tsv"),motions);Files.write(output.resolve("frames.tsv"),details);
        Files.write(output.resolve("summary.tsv"),summary);
    }
    record Item(int id,String slot,int subtype,String path,String variation){}
    void samples(String job,boolean requireDeclaredImages)throws Exception{
        var catalog=new TreeMap<>(GameScript.catalog(read("equipment/equipment.lst")));
        var excluded=new HashSet<Integer>();var defaultVariations=new HashMap<String,String>();
        for(int id:JOBS.get(job)){
            excluded.add(id);
            var text=read(relative("equipment/equipment.lst",catalog.get(id)));
            defaultVariations.put(CharacterAppearance.slot(text),String.join(" ",GameScript.values(GameScript.fields(text),"variation")));
        }
        var weapons=new TreeMap<Integer,Item>();var costume=new TreeMap<String,Item>();
        var wantedSlots=Set.of("hair avatar","coat avatar","pants avatar","shoes avatar");
        for(var entry:catalog.entrySet()){
            String path=relative("equipment/equipment.lst",entry.getValue());
            if(excluded.contains(entry.getKey())||!path.startsWith("equipment/character/"+job+"/"))continue;
            boolean weapon=path.contains("/weapon/");
            if(!weapon && !path.contains("/avatar/"))continue;
            String text=read(path);if(text==null||!INCLUDE.matcher(text).find())continue;
            var fields=GameScript.fields(text);String slot=CharacterAppearance.slot(text);
            String variation=String.join(" ",GameScript.values(fields,"variation"));
            if(variation.isEmpty()||variation.equals(defaultVariations.get(slot)))continue;
            int subtype=GameScript.integer(GameScript.value(fields,"sub type"),-1);
            var item=new Item(entry.getKey(),slot,subtype,path,variation);
            if(weapon && slot.equals("weapon") && subtype>=0)weapons.putIfAbsent(subtype,item);
            else if(wantedSlots.contains(slot) && !costume.containsKey(slot) && (!requireDeclaredImages || allDeclaredImagesAvailable(fields)))costume.put(slot,item);
        }
        if(weapons.size()!=5||costume.size()!=wantedSlots.size())throw new IOException("Incomplete sample for "+job+": weapons "+weapons.keySet()+" outfit "+costume.keySet());
        for(var entry:weapons.entrySet()){
            var item=entry.getValue();String profile="weapon-"+entry.getKey();
            recordChoice(job,profile,item);audit(job,profile,Map.of("weapon",item.path));
        }
        var overrides=new TreeMap<String,String>();
        for(var item:costume.values()){recordChoice(job,"alternate-outfit",item);overrides.put(item.slot,item.path);}
        audit(job,"alternate-outfit",overrides);
    }
    boolean allDeclaredImagesAvailable(List<GameScript.Field> fields)throws IOException{
        for(var path:GameScript.values(fields,"image packs")){
            if(!path.toLowerCase(Locale.ROOT).endsWith(".img"))continue;
            try{npk.info(path,0);}catch(IOException e){if(e.getMessage().startsWith("找不到 IMG"))return false;throw e;}
        }
        return true;
    }
    void recordChoice(String job,String profile,Item i){
        selections.add(String.join("\t",job,profile,i.slot,""+i.subtype,""+i.id,i.path,i.variation));
    }
    public static void main(String[] args)throws Exception{
        Path out=Path.of(args[2]);Files.createDirectories(out);
        try(var pvf=PvfArchive.open(Path.of(args[0]))){
            var audit=new ChapterTwoCharacterPoseAudit(pvf,NpkResources.scan(Path.of(args[1])),out);
            boolean firstSamples=args.length==4 && args[3].equals("--first-samples");
            boolean samples=firstSamples || args.length==4 && args[3].equals("--samples");
            for(var job:JOBS.keySet().stream().sorted().toList()){
                if(samples)audit.samples(job,!firstSamples);else audit.audit(job,"default",Map.of());
            }
            audit.write();
            if(samples)Files.write(out.resolve("samples.tsv"),audit.selections);
            pvf.verifyUnchanged();
            if(audit.failures>0 && !(args.length==4 && args[3].equals("--record-baseline")))
                throw new AssertionError("Character pose audit found "+audit.failures+" mismatched views or resource gaps; see the TSV reports");
        }
    }
}
