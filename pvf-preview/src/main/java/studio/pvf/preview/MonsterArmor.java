package studio.pvf.preview;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** One silhouette for the complete living actor, including the weapon, mount and equipped parts. */
final class MonsterArmor {
    // The moving rider in the supplied recording keeps its preceding hoof pose for 1–2 recorded frames.
    static final int POSE_DELAY_MS=24;
    record State(boolean permanent,boolean onAttack) {
        static State read(String text) {
            boolean permanent=false,onAttack=false;
            for(var s:ResourceScript.sections(text)){
                if(s.tag().equals("category"))permanent=s.values().stream().anyMatch(v->SceneScript.flag(v).equals("full-superarmor"));
                if(s.tag().equals("superarmor on attack")&&!s.values().isEmpty())onAttack=!s.values().get(0).equals("0");
            }
            return new State(permanent,onAttack);
        }
    }
    private final List<ScenePreview.Draw> layers=new ArrayList<>();
    private final double originX,originY;
    private final long elapsed;
    private Rectangle2D bounds;
    MonsterArmor(double x,double y,long elapsed){originX=x;originY=y;this.elapsed=elapsed;}
    void add(ScenePreview.Draw draw,Rectangle2D region){
        if(region.isEmpty())return;
        Rectangle2D rect=new Rectangle2D.Double(draw.x()+region.getX(),draw.y()+region.getY(),region.getWidth(),region.getHeight());
        bounds=bounds==null?rect:bounds.createUnion(rect);
        layers.add(draw);
    }
    // Measured on the submitted reference: the silhouette shrinks to the actor over half a second.
    static double scale(long elapsed){return 1+Math.max(0,1-Math.max(0,elapsed)/500d);}
    static Color color(long milliseconds) {
        int phase=(int)Math.floorMod(milliseconds,1000L);
        return new Color(255,Math.min(255,Math.round(Math.min(phase,1000-phase)*255/500f)),0);
    }
    long bytes(){
        if(bounds==null)return 0;
        Rectangle b=bounds.getBounds();
        return (long)b.width*b.height*4;
    }
    void emit(List<ScenePreview.Draw> draws,long time)throws IOException{
        if(layers.isEmpty())return;
        Rectangle box=bounds.getBounds();
        if(box.isEmpty())return;
        if((long)box.width*box.height>4_000_000)throw new IOException("霸体组合像素超过上限");
        var silhouette=new BufferedImage(box.width,box.height,BufferedImage.TYPE_INT_ARGB);
        var g=silhouette.createGraphics();
        try{
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            for(var layer:layers){
                var p=layer.prepared();
                AffineTransform transform=AffineTransform.getTranslateInstance(layer.x()-box.x,layer.y()-box.y);
                transform.concatenate(layer.mirrored()?p.mirroredTransform():p.transform());
                g.drawImage(p.image(),transform,null);
            }
            g.setComposite(AlphaComposite.SrcIn);
            g.setColor(color(time));
            g.fillRect(0,0,box.width,box.height);
        }finally{g.dispose();}
        var first=layers.get(0);
        var sprite=new NpkResources.Sprite(silhouette,0,0,box.width,box.height,first.prepared().source().pack(),
                "组合霸体轮廓",0,0);
        double scale=scale(elapsed);
        var prepared=PreviewRenderer.prepare(ResourceScript.Frame.still(sprite.img(),0).scaled(scale),sprite);
        double x=originX+(box.x-originX)*scale,y=originY+(box.y-originY)*scale;
        for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++)if(dx!=0||dy!=0)
            draws.add(new ScenePreview.Draw(prepared,x+dx,y+dy,first.scroll(),false,scale,scale,false,
                    1,first.stage(),first.depth(),first.order(),0,first.source()));
    }
}
