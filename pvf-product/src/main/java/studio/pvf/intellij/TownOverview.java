package studio.pvf.intellij;

import studio.pvf.preview.CompositionChoice;
import studio.pvf.preview.NpkResources;
import studio.pvf.preview.ScenePreview;
import javax.swing.SwingUtilities;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.Executor;

/** Draw each actual room inside its native TWN minimap rectangle. All file and sprite reads run off the EDT. */
final class TownOverview {
    private volatile int generation;
    private RegionDesignPanel active;
    private NpkResources images;
    private String signature="";

    void clear(){
        generation++;
        active=null;
        images=null;
        signature="";
    }
    void show(RegionDesignPanel panel,ResourcePreviewPanel.Source source,NpkResources resources,String revision,Executor worker) {
        if(active==panel && images==resources && signature.equals(revision))return;
        clear();
        int ticket=generation;
        active=panel;
        images=resources;
        signature=revision;
        panel.resetRoomImages();
        if(resources==null)return;
        worker.execute(()->{
            Set<String> seen=new HashSet<>();
            for(var area:CompositionChoice.forSource(source.path(),source.text())){
                if(ticket!=generation)return;
                String map=area.reference();
                if(!seen.add(map))continue;
                try{
                    String text=source.lookup().read(map);
                    if(text==null)continue;
                    var scene=ScenePreview.load(map,text,path->{
                        if(ticket!=generation)throw new IOException("已切换城镇");
                        return source.lookup().read(path);
                    },resources,source.chapterTwo(),0,0).render(0,false,false);
                    if(scene.draws().isEmpty())continue;
                    var image=thumbnail(scene);
                    SwingUtilities.invokeLater(()->{if(ticket==generation)panel.installRoomImage(map,image);});
                } catch(IOException|IllegalArgumentException unavailable){
                    // The rectangle remains selectable. The selected room preview reports the missing asset.
                }
            }
        });
    }
    static BufferedImage thumbnail(ScenePreview.Rendered scene){
        var bounds=scene.bounds();
        double zoom=Math.min(720.0/Math.max(1,bounds.getWidth()),240.0/Math.max(1,bounds.getHeight()));
        int width=Math.max(1,(int)Math.ceil(bounds.getWidth()*zoom));
        int height=Math.max(1,(int)Math.ceil(bounds.getHeight()*zoom));
        var result=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        var g=result.createGraphics();
        try{
            scene.paint(g,new Rectangle(0,0,width,height),-bounds.getX()*zoom,-bounds.getY()*zoom,zoom,0,0,false,false);
        }finally{g.dispose();}
        return result;
    }
}
