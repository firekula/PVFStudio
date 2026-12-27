package studio.pvf.intellij;

import studio.pvf.preview.*;
import studio.pvf.sceneedit.EntryId;
import java.awt.geom.Rectangle2D;
import java.util.*;
import static studio.pvf.preview.ScenePreview.*;

/** Non-destructive placement deltas, relative to the MAP snapshot. Never moves the camera or edits a sprite. */
final class PlacementPreview {
    record Shift(double x,double y,double z) {
        static final Shift ZERO=new Shift(0,0,0);
        double screenY(){return y-z;}
        boolean moved(){return x!=0||y!=0||z!=0;}
        EntityScript.Spawn move(EntityScript.Spawn spawn) {
            return new EntityScript.Spawn(spawn.kind(),spawn.id(),spawn.x()+x,spawn.y()+y,spawn.z()+z,spawn.mirrored(),
                    spawn.conditional(),spawn.special(),spawn.line(),spawn.source());
        }
    }
    private Map<EntryId,Shift> staged=Map.of();
    private EntryId dragging;
    private Shift drag;
    private Rendered original,preview;

    void stage(Map<EntryId,Shift> moves){
        staged=Map.copyOf(moves);
        endDrag();
    }
    void drag(EntryId id,double x,double y){
        var prior=staged.getOrDefault(id,Shift.ZERO);
        dragging=id;
        drag=new Shift(prior.x()+x,prior.y()+y,prior.z());
        original=preview=null;
    }
    void endDrag(){
        dragging=null;drag=null;original=preview=null;
    }
    Shift shift(EntryId id) {
        if(id==null)return Shift.ZERO;
        return id.equals(dragging)?drag:staged.getOrDefault(id,Shift.ZERO);
    }
    private Shift offset(SceneSource source){return shift(SceneHitIndex.id(source));}

    Rendered display(Rendered frame) {
        if(frame==null||dragging==null&&staged.isEmpty())return frame;
        if(frame==original)return preview;
        var draws=new ArrayList<Draw>(frame.draws().size());
        for(var d:frame.draws()){
            Shift s=offset(d.source());
            draws.add(!s.moved()?d:new Draw(d.prepared(),d.x()+s.x(),d.y()+s.screenY(),d.scroll(),d.repeat(),
                    d.scaleX(),d.scaleY(),d.mirrored(),d.opacity(),d.stage(),d.depth()+s.y(),d.order(),d.repeatPeriod(),d.source(),d.layer()));
        }
        draws.sort(Comparator.comparingInt(Draw::stage).thenComparingDouble(d->SceneScript.sortDepth(d.stage(),d.depth()))
                .thenComparingInt(Draw::order));
        // collisionAt identifies visible spawns by reference. A footprint and its sprite must share the translated spawn.
        var translated=new IdentityHashMap<EntityScript.Spawn,EntityScript.Spawn>();
        var entities=frame.entities().stream().map(entity->{
            var info=entity.info();var s=offset(info.spawn().source());
            if(!s.moved())return entity;
            var b=entity.bounds();
            return new EntityView(new EntityInfo(translated.computeIfAbsent(info.spawn(),s::move),info.definition(),info.animations(),info.problem()),
                    new Rectangle2D.Double(b.getX()+s.x(),b.getY()+s.screenY(),b.getWidth(),b.getHeight()),entity.problem());
        }).toList();
        var collisions=frame.objectCollisions().stream().map(c->{
            var s=offset(c.spawn().source());
            return !s.moved()?c:new ObjectCollision(c.entity(),c.path(),translated.computeIfAbsent(c.spawn(),s::move),c.width(),c.depth(),c.pass());
        }).toList();
        var combat=frame.combatLayers().stream().map(layer->{
            var s=offset(layer.source());
            return !s.moved()?layer:new CombatDebug.Layer(layer.frame(),layer.hurtKind(),layer.path(),layer.x()+s.x(),
                    layer.y()+s.screenY(),layer.mirrored(),layer.scroll(),layer.source());
        }).toList();
        preview=new Rendered(List.copyOf(draws),frame.collisions(),frame.movable(),frame.bounds(),frame.milliseconds(),
                frame.activeFrames(),frame.warnings(),frame.tileCount(),frame.trackCount(),entities,frame.conditionalCount(),
                collisions,frame.emitterCount(),frame.particleCount(),frame.cameraLimits(),frame.town(),combat,frame.sourceParticles());
        original=frame;
        return preview;
    }
}
