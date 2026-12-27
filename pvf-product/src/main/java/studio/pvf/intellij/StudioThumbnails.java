package studio.pvf.intellij;

import studio.pvf.preview.NpkResources;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bounded, shared EDT cache. Only visible filmstrip frames and portraits request pixels. */
final class StudioThumbnails implements AutoCloseable {
    private record Key(String path,int index,int edge){}
    record Result(Icon icon,String note){}
    private static final Result WAITING=new Result(null,"读取中");
    private final Map<Key,Result> cache=new LinkedHashMap<>(128,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<Key,Result> eldest){return size()>160;}
    };
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{
        var thread=new Thread(r,"pvf-frame-thumbnails"); thread.setDaemon(true); return thread;
    });
    private NpkResources resources;
    private volatile long revision;
    private boolean closed;
    private int pending;
    private final JComponent repaintRoot;

    StudioThumbnails(JComponent repaintRoot){this.repaintRoot=repaintRoot;}

    void mount(NpkResources next){
        if(resources==next)return;
        resources=next;revision++;pending=0;cache.clear();repaintRoot.repaint();
    }
    Result image(String path,int index,int size,int... variants){
        if(path.indexOf('%')>=0){
            try{path=NpkResources.substitute(path,variants);}
            catch(IOException|IllegalArgumentException invalid){return new Result(null,"检查外观参数");}
        }
        if(path.isBlank())return new Result(null,"空帧");
        if(index<0)return new Result(null,"无图号");
        if(resources==null||closed)return new Result(null,"未载入贴图");
        var key=new Key(path,index,size);
        var current=cache.get(key);
        if(current!=null)return current;
        if(pending>=28)return WAITING;
        var source=resources;
        long ticket=revision;
        cache.put(key,WAITING);pending++;
        worker.execute(()->{
            if(ticket!=revision)return;
            var result=read(source,key);
            SwingUtilities.invokeLater(()->{
                if(ticket!=revision)return;
                pending--;cache.put(key,result);repaintRoot.repaint();
            });
        });
        return WAITING;
    }
    private static Result read(NpkResources source,Key key){
        try{
            var sprite=source.sprite(key.path(),key.index());
            if(ContentImages.transparent(sprite.image()))return new Result(null,"透明帧");
            return new Result(ContentImages.thumbnail(sprite.image(),key.edge()),"");
        }catch(IOException|RuntimeException failure){
            return new Result(null,"缺图");
        }
    }
    @Override public void close(){
        closed=true;revision++;worker.shutdown();cache.clear();resources=null;
    }
}
