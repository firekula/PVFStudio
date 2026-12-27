import java.nio.file.Path;
import java.nio.charset.Charset;
import java.util.*;
import java.util.regex.*;
import studio.pvf.core.PvfArchive;
import studio.pvf.preview.*;

/** Read-only ACT1 sweep. Run in source-file mode with the product jar and an isolated input directory. */
class MonsterEvents {
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]);
        var pack=NpkResources.scan(root.resolve("ImagePacks2"));
        try(var archive=PvfArchive.open(root.resolve("Script.pvf"))){
            Set<String> paths=new TreeSet<>();
            archive.entries().forEach(e->paths.add(e.path()));
            ScenePreview.TextLookup lookup=p->paths.contains(p)?new String(archive.readBytes(p),Charset.forName("MS949")):null;
            int actions=0,shots=0,placed=0,errors=0;
            for(String path:paths){
                if(!path.startsWith("monster/")||!path.endsWith(".mob"))continue;
                String text=lookup.read(path);
                if(!text.contains("[throw attack]"))continue;
                for(var motion:CompositionChoice.forSource(path,text)){
                    if(!motion.tag().equals("attack motion"))continue;
                    int expected=0;
                    var groups=Pattern.compile("(?s)\\[throw attack](.*?)\\[/throw attack]").matcher(text);
                    while(groups.find()){
                        String group=groups.group(1);
                        if(token(group,"attack index")==motion.ordinal())expected+=token(group,"passive object number");
                    }
                    if(expected==0)continue;
                    var scene=ScenePreview.actor(path,text,motion,lookup,pack);
                    int found=0;
                    var warnings=scene.render(0,false).warnings();
                    if(!warnings.isEmpty())System.out.println(path+" "+warnings);
                    var releases=Pattern.compile("释放帧索引 (\\d+) · (\\d+) ms · (投射物|放置物) #(\\d+)").matcher(scene.actionInfo().details());
                    while(releases.find()){
                        long ms=Long.parseLong(releases.group(2));
                        var before=scene.render(Math.max(0,ms-1),false);
                        var after=scene.render(ms,false);
                        if(after.particleCount()<=before.particleCount())throw new AssertionError(path+" at "+ms);
                        if(releases.group(3).equals("放置物"))placed++;
                        found++;
                    }
                    if(found!=expected){
                        System.out.println(path+" action "+motion.ordinal()+" "+found+"/"+expected+" "+scene.render(0,false).warnings());
                        errors++;
                    }
                    actions++;
                    shots+=found;
                }
            }
            archive.verifyUnchanged();
            System.out.printf("actions=%d spawned=%d placed=%d mismatches=%d%n",actions,shots,placed,errors);
            if(errors>0||shots==0||placed==0)throw new AssertionError("Event coverage");
        }
    }
    private static int token(String record,String key){
        var matcher=Pattern.compile(Pattern.quote("`["+key+"]`")+"\\s+(-?\\d+)").matcher(record);
        return matcher.find()?Integer.parseInt(matcher.group(1)):-1;
    }
}
