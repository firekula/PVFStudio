package studio.pvf.intellij;

import studio.pvf.preview.GameScript;
import studio.pvf.preview.NpkResources;
import studio.pvf.preview.ResourceScript;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

/** Explicit PVF image references only. Never infer an IMG from a similarly named resource. */
final class ContentImages {
    private ContentImages(){}
    private static final List<String> TAGS=List.of("icon","small face","popup face","face image","big face",
            "cutscene image","field image","image","background animation");

    static ResourceScript.Reference reference(List<GameScript.Field> fields){
        for(String tag:TAGS)for(var field:fields){
            if(!field.tag().equals(tag))continue;
            List<String> values=field.values();
            for(int i=0;i<values.size();i++){
                String path=values.get(i);
                String lower=path.toLowerCase(Locale.ROOT);
                if(path.indexOf('%')>=0)continue; // An unbound variation is not a preview.
                if(tag.equals("background animation")&&lower.endsWith(".ani"))
                    return new ResourceScript.Reference(tag,path,-1,0);
                if(!lower.endsWith(".img")||i+1>=values.size())continue;
                int frame=GameScript.integer(values.get(i+1),-1);
                if(frame>=0)return new ResourceScript.Reference(tag,path,frame,0);
            }
        }
        return null;
    }

    static BufferedImage read(StudioContents.Item item,GameScript.Lookup lookup,NpkResources resources) throws IOException {
        return read(item,lookup,resources,false);
    }
    static BufferedImage read(StudioContents.Item item,GameScript.Lookup lookup,NpkResources resources,boolean chapterTwo)throws IOException{
        if(resources==null)return null;
        if(item.kind()==StudioContents.Kind.MAP){
            String text=lookup.read(item.path());
            if(text==null)return null;
            var scene=studio.pvf.preview.ScenePreview.load(item.path(),text,lookup::read,resources,chapterTwo,0,0).render(0,false,false);
            return scene.draws().isEmpty()?null:TownOverview.thumbnail(scene);
        }
        var ref=item.image();
        if(ref==null&&(item.kind()==StudioContents.Kind.ANIMATION||item.kind()==StudioContents.Kind.TILE))
            ref=fromFile(lookup.read(item.path()));
        if(ref!=null&&ref.animation()){
            String path=GameScript.resolve(item.path(),ref.path(),lookup);
            ref=path==null?null:fromFile(lookup.read(path));
        }
        if(ref==null||ref.animation())return null;
        return resources.sprite(ref.path(),ref.index()).image();
    }
    private static ResourceScript.Reference fromFile(String text){
        return text==null?null:reference(GameScript.fields(text.substring(0,Math.min(65536,text.length()))));
    }

    static boolean transparent(BufferedImage image){
        for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)
            if((image.getRGB(x,y)>>>24)!=0)return false;
        return true;
    }

    /** Retain only thumbnail pixels in the library, not whole cutscenes or the IMG pixel cache. */
    static ImageIcon thumbnail(BufferedImage source,int size){
        if(source==null)return null;
        double ratio=(double)size/Math.max(source.getWidth(),source.getHeight());
        int w=Math.max(1,(int)Math.round(source.getWidth()*ratio)),h=Math.max(1,(int)Math.round(source.getHeight()*ratio));
        var result=new BufferedImage(size,size,BufferedImage.TYPE_INT_ARGB);
        var g=result.createGraphics();
        try{
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,ratio<1
                    ?RenderingHints.VALUE_INTERPOLATION_BILINEAR:RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(source,(size-w)/2,(size-h)/2,w,h,null);
        }finally{g.dispose();}
        return new ImageIcon(result);
    }
}
