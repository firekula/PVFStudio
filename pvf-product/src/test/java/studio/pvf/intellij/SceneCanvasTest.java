package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import studio.pvf.preview.*;
import studio.pvf.sceneedit.*;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SceneCanvasTest {
    static final String MAP="[tile] `a.til` `a.til` `a.til` `a.til` [/tile]\n[passive object] 1 100 120 5 1 100 120 5 [/passive object]";
    @Test void projectionIsInvertibleAcrossOverviewPanParallaxAndClientCamera() throws Exception {
        SwingUtilities.invokeAndWait(() -> { try {
            SceneCanvas canvas=canvas(); canvas.panX=65; canvas.panY=-17; canvas.freeZoom=1.3;
            for(boolean viewport:List.of(false,true)) {
                canvas.clientViewport=viewport; canvas.camera.set(100,20);
                for(double scroll:List.of(0.,.4,1.,1.7)) {
                    var point=canvas.worldToView(300,235,scroll); var world=canvas.viewToWorld(point,scroll);
                    assertEquals(300,world.getX(),1e-8); assertEquals(235,world.getY(),1e-8);
                }
            }
        } catch(Exception e){throw new RuntimeException(e);} });
    }
    @Test void pausedActorHitTestingUsesFrontmostOpaquePixelAfterPanAndZoom() throws Exception {
        var assets=Map.of("monster/idle.ani","[FRAME000] [IMAGE] `body.img` 12 [DELAY] 100",
                "equipment/hat.equ","[layer] 700 [waiting motion] `hat.ani`",
                "equipment/hat.ani","[FRAME000] [IMAGE] `hat.img` 20 [DELAY] 100");
        var sprites=new ScenePreview.SpriteLookup(){
            public NpkResources.Info info(String path,int frame){return new NpkResources.Info(4,4,0,0,4,4);}
            public NpkResources.Sprite sprite(String path,int frame){
                var img=new java.awt.image.BufferedImage(4,4,java.awt.image.BufferedImage.TYPE_INT_ARGB);
                img.setRGB(1,1,0xffffffff);
                if(path.equals("body.img"))img.setRGB(2,1,0xffffffff);
                return new NpkResources.Sprite(img,0,0,4,4,java.nio.file.Path.of("test"),path,frame,frame);
            }
        };
        String mob="[waiting motion] `idle.ani` [equipment] 1 `hat.equ` [/equipment]";
        var choice=CompositionChoice.forSource("monster/test.mob",mob).get(0);
        var scene=ScenePreview.actor("monster/test.mob",mob,choice,assets::get,sprites);
        var rendered=scene.render(0,false);
        SwingUtilities.invokeAndWait(()->{
            var canvas=new SceneCanvas();
            canvas.scene=rendered;canvas.world=rendered.bounds();canvas.setSize(480,320);
            canvas.panX=38;canvas.panY=-16;canvas.freeZoom=2.5;
            var gear=rendered.draws().getLast();
            assertEquals("equipment/hat.ani",canvas.layerAt(canvas.worldToView(gear.x()+1.5,gear.y()+1.5,1)).path());
            assertEquals("monster/idle.ani",canvas.layerAt(canvas.worldToView(gear.x()+2.5,gear.y()+1.5,1)).path());
            assertNull(canvas.layerAt(canvas.worldToView(gear.x()+3.5,gear.y()+1.5,1)));
        });
    }

    @Test void theSpriteFollowsTheDragBeforeCommitWithNoChangeToTheRenderedSource()throws Exception{
        String map="[tile] `a.til` `a.til` `a.til` `a.til` [/tile]\n[passive object] 1 200 120 5 [/passive object]";
        var files=Map.of("map/a.til","[pass type] "+"0 ".repeat(420),"passiveobject/passiveobject.lst","1 `grass.obj`",
                "passiveobject/grass.obj","[width] 26 16 [pass type] `[do not pass]` [basic motion] `grass.ani`","passiveobject/grass.ani",
                "[FRAME000] [IMAGE] `grass.img` 0 [IMAGE POS] -16 -32 [DELAY] 100 [ATTACK BOX] 0 0 0 32 16 10");
        var sprites=new ScenePreview.SpriteLookup(){
            public NpkResources.Info info(String p,int i){return new NpkResources.Info(32,32,0,0,32,32);}
            public NpkResources.Sprite sprite(String p,int i){
                var image=new java.awt.image.BufferedImage(32,32,2);
                var g=image.createGraphics();g.setColor(Color.MAGENTA);g.fillRect(0,0,32,32);g.dispose();
                return new NpkResources.Sprite(image,0,0,32,32,java.nio.file.Path.of("test"),p,i,i);
            }
        };
        var scene=ScenePreview.load("map/a.map",map,files::get,sprites).render(0,false);
        var model=MapDocument.parse("map/a.map",map);
        SwingUtilities.invokeAndWait(()->{
            var canvas=new SceneCanvas();canvas.setSize(900,650);
            canvas.scene=scene;canvas.world=scene.bounds();canvas.sceneSourcePath=model.path();canvas.sceneSourceText=map;
            canvas.roomOverlay=g->{};canvas.camera=new SceneCamera(scene.cameraLimits());
            var controller=new MapCanvasController(canvas,()->1L,id->{},(stamp,id,x,y,z)->fail("No write during drag"));
            canvas.interaction=controller;controller.install(model,1,true);
            for(boolean client:List.of(false,true)){
                canvas.clientViewport=client;canvas.freeZoom=1.1;canvas.panX=53;canvas.panY=-18;
                var from=canvas.worldToView(200,219,1);var to=canvas.worldToView(300,245,1);
                assertEquals(Color.MAGENTA.getRGB(),pixel(canvas,from),"fixture covers the test pixel");
                controller.press(from,false);
                assertNotNull(controller.selected());
                controller.drag(to);
                assertEquals(Color.MAGENTA.getRGB(),pixel(canvas,to),"move the actual sprite");
                assertNotEquals(Color.MAGENTA.getRGB(),pixel(canvas,from),"no sprite at the old anchor");
                assertSame(scene,canvas.scene);
                assertTrue(scene.collisionAt(200,240).contains("grass.obj"));
                var moved=canvas.displayedScene();
                assertTrue(moved.collisionAt(300,266).contains("grass.obj"),"Hit testing must follow the ground footprint");
                assertFalse(moved.collisionAt(200,240).contains("grass.obj"));
                assertEquals(scene.combatLayers().getFirst().x()+100,moved.combatLayers().getFirst().x());
                assertEquals(scene.combatLayers().getFirst().y()+26,moved.combatLayers().getFirst().y());
                controller.cancel();assertEquals(Color.MAGENTA.getRGB(),pixel(canvas,from));
                canvas.placements.stage(Map.of(controller.selected(),new PlacementPreview.Shift(0,0,15)));
                var raised=canvas.displayedScene();
                assertSame(raised.entities().getFirst().info().spawn(),raised.objectCollisions().getFirst().spawn());
                assertTrue(raised.collisionAt(200,240).contains("grass.obj"),"Raising a sprite must not lift its ground collision");
                assertEquals(scene.combatLayers().getFirst().y()-15,raised.combatLayers().getFirst().y());
                canvas.placements.stage(Map.of());
            }
        });
    }
    private static int pixel(SceneCanvas canvas,Point2D point){
        var buffer=new java.awt.image.BufferedImage(canvas.getWidth(),canvas.getHeight(),2);
        var g=buffer.createGraphics();try{canvas.paint(g);}finally{g.dispose();}
        return buffer.getRGB((int)Math.round(point.getX()),(int)Math.round(point.getY()));
    }
    @Test void duplicateAnchorCycleDragPreservesZAndEscapeOrStaleVersionNeverWrites() throws Exception {
        SwingUtilities.invokeAndWait(() -> { try {
            SceneCanvas canvas=canvas(); var model=MapDocument.parse("map/a.map",MAP); long[] version={7}; List<EntryId> selected=new ArrayList<>(); List<String> result=new ArrayList<>();
            var control=new MapCanvasController(canvas,() -> version[0],selected::add,(stamp,id,x,y,z) -> result.add(model.move(id,x,y,z).applyTo(MAP)));
            control.install(model,7,true); var point=canvas.worldToView(100,235,1);
            control.press(point,false); assertEquals(model.entries().getLast().id(),selected.getLast()); control.cancel();
            control.press(point,true); assertEquals(model.entries().getFirst().id(),selected.getLast());
            var end=canvas.worldToView(110,255,1); control.drag(end); control.release(end);
            var moved=MapDocument.parse("map/a.map",result.getFirst()).entries().getFirst();
            assertEquals(110,moved.x()); assertEquals(140,moved.y()); assertEquals(5,moved.z());
            control.press(point,false); control.drag(end); control.cancel(); assertEquals(1,result.size());
            control.press(point,false); version[0]++; control.release(end); assertEquals(1,result.size());
        } catch(Exception e){throw new RuntimeException(e);} });
    }
    @Test void delayedRendererCannotReuseOldRecordIdsWithANewWritableModel()throws Exception{
        SwingUtilities.invokeAndWait(() -> {try{var canvas=canvas();var old=MapDocument.parse("map/a.map",MAP);var changed=MapDocument.parse("map/a.map",old.remove(old.entries().getFirst().id()).applyTo(MAP));var selected=new ArrayList<EntryId>();var writes=new ArrayList<String>();
            var control=new MapCanvasController(canvas,() -> 8L,selected::add,(stamp,id,x,y,z) -> writes.add(id.toString()));control.install(changed,8,true);var at=canvas.worldToView(100,235,1);control.press(at,false);control.release(canvas.worldToView(110,235,1));assertTrue(selected.isEmpty(),"Old scene ownership must not select a new ordinal");assertTrue(writes.isEmpty());
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    static SceneCanvas canvas() throws Exception {
        var rendered=ScenePreview.load("map/a.map",MAP,path -> path.endsWith(".til")?"[pass type] "+"0 ".repeat(420):null,new ScenePreview.SpriteLookup() {
            public NpkResources.Info info(String p,int i){throw new AssertionError();}
            public NpkResources.Sprite sprite(String p,int i){throw new AssertionError();}
        }).render(0,false);
        var canvas=new SceneCanvas();canvas.sceneSourcePath="map/a.map";canvas.sceneSourceText=MAP; canvas.scene=rendered; canvas.world=rendered.bounds(); canvas.camera=new SceneCamera(rendered.cameraLimits()); canvas.setSize(900,650); return canvas;
    }
}
