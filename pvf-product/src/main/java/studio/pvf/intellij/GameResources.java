package studio.pvf.intellij;

import studio.pvf.preview.*;
import javax.swing.*;
import java.io.IOException;
import java.util.*;

/** A snapshot of the resolved outfit and selected branch. No file-system paths are opened by the UI. */
record GameResources(List<Target> files,Map<String,Target> parts,List<String> notes,
                     GameScript.Lookup lookup,NpkResources sprites){
    record Target(String label,String path,String owner,Integer depth,List<Integer> variation,int imageIndex){
        boolean image(){return imageIndex>=0;}
        String filename(){return path.substring(path.lastIndexOf('/')+1);}
        String parameters(){
            if(image())return "图片 #"+imageIndex;
            return (depth==null?"":"图层 "+depth)+(variation.isEmpty()?"":"  ·  外观 "+variation);
        }
    }
    record Thumbnail(Icon icon,String message){}

    static GameResources collect(String path,String text,GamePreview preview,GamePreview.Options options,
                                 Set<String> paths,GameScript.Lookup lookup,NpkResources sprites,
                                 List<String> animations,List<String> warnings,String iconWarning){
        var files=new LinkedHashSet<Target>();
        var wardrobe=new LinkedHashSet<Target>();
        var parts=new LinkedHashMap<String,Target>();
        var notes=new LinkedHashSet<>(warnings);
        if(!iconWarning.isBlank())notes.add(iconWarning);
        if(sprites==null)notes.add("选择匹配的客户端资源目录可显示图像。包内的关联文件仍可直接打开。");
        if(preview!=null){
            notes.addAll(preview.warnings());
            if(!preview.unavailableReason().isBlank())notes.add(preview.unavailableReason());
        }
        if(!path.endsWith(".stk"))try{
            var appearance=preview==null?CharacterAppearance.load(path,text,lookup,paths,options.job(),options.action(),
                    options.outfit(),options.chapterTwo()):preview.appearance();
            if(preview==null)notes.addAll(appearance.warnings());
            var actorParts=new LinkedHashSet<>(appearance.parts());
            if(preview!=null)actorParts.addAll(preview.trackedParts().values());
            var resolved=new HashMap<CharacterAppearance.Part,Target>();
            for(var part:actorParts){
                if(part.animation()==null||part.animation().isEmpty())continue;
                String owner=paths.contains(part.owner())&&!path.equals(part.owner())?part.owner():"";
                var target=new Target(GamePreview.layerLabel(part.slot()),part.animation(),owner,part.layer(),part.variation(),-1);
                if(paths.contains(target.path())){
                    wardrobe.add(target);
                    resolved.put(part,target);
                }else notes.add("包内找不到动画  "+target.path());
            }
            if(preview!=null)preview.trackedParts().forEach((key,part)->{
                var target=resolved.get(part);
                if(target!=null)parts.put(key,target);
            });
        }catch(IOException|RuntimeException invalid){notes.add("无法展开穿戴资源  "+invalid.getMessage());}
        var sources=new LinkedHashSet<>(animations);
        if(preview!=null)sources.addAll(preview.animationSources());
        try{
            for(var ref:ResourceScript.references(text)){
                if(ref.animation()||ref.particle()){
                    String target=ResourceScript.animationCandidates(path,ref.path()).stream().filter(paths::contains).findFirst().orElse(null);
                    if(target!=null)sources.add(target);
                    else notes.add("未解析引用  "+ref.path());
                }else if(ref.index()>=0){
                    String label=switch(ref.tag()){
                        case "icon" -> "图标";
                        case "field image" -> "掉落外观";
                        default -> "图片";
                    };
                    files.add(new Target(label,ref.path(),"",null,List.of(),ref.index()));
                }
            }
        }catch(IOException|RuntimeException invalid){notes.add("无法读取图片引用  "+invalid.getMessage());}
        for(var target:wardrobe)sources.remove(target.path());
        for(String target:sources)if(paths.contains(target)&&!target.equals(path))
            files.add(new Target(target.endsWith(".ptl")?"粒子":"关联动画",target,"",null,List.of(),-1));
        files.addAll(wardrobe);
        return new GameResources(List.copyOf(files),Map.copyOf(parts),List.copyOf(notes),lookup,sprites);
    }

    // Called off the event thread for visible rows only. The current pose itself needs no further reads.
    Thumbnail thumbnail(Target target){
        if(sprites==null)return new Thumbnail(null,"未选择贴图目录");
        try{
            if(target.image()){
                var sprite=sprites.sprite(target.path(),target.imageIndex());
                return new Thumbnail(ContentImages.thumbnail(sprite.image(),64),sprite.img());
            }
            if(!target.path().endsWith(".ani"))return new Thumbnail(null,"打开来源文件查看");
            String script=lookup.read(target.path());
            if(script==null)return new Thumbnail(null,"找不到动画");
            var animation=ResourceScript.animation(script);
            int[] variants=target.variation().stream().mapToInt(Integer::intValue).toArray();
            int attempts=0;
            for(var frame:animation.frames()){
                if(frame.image().isBlank()||frame.index()<0||frame.a()==0)continue;
                if(++attempts>12)return new Thumbnail(null,"前 12 个图像帧透明");
                var sprite=sprites.sprite(NpkResources.substitute(frame.image(),variants),frame.index());
                var icon=ContentImages.thumbnail(sprite.image(),56);
                if(ContentImages.transparent((java.awt.image.BufferedImage)icon.getImage()))continue;
                return new Thumbnail(icon,sprite.img()+"  #"+sprite.requestedFrame());
            }
            return new Thumbnail(null,"无可见图像");
        }catch(IOException|RuntimeException unavailable){
            return new Thumbnail(null,Objects.toString(unavailable.getMessage(),"资源不可用"));
        }
    }
}
