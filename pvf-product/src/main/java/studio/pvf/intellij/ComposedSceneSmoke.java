package studio.pvf.intellij;

import studio.pvf.preview.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.concurrent.TimeUnit;
import javax.swing.*;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;

/** Checks the actual desktop file-open path and selected motions against Chapter Two PVF and NPKs. */
final class ComposedSceneSmoke {
    static void run(Path archive,Path out)throws Exception {
        var frame=ResourceDesignSmoke.open(archive,out.resolve("drafts"));
        var field=PvfStudioFrame.class.getDeclaredField("preview");field.setAccessible(true);
        var panel=(ResourcePreviewPanel)field.get(frame);
        var log=new ArrayList<String>();
        try{
            edt(()->{frame.setSize(1344,836);panel.scan(Path.of(System.getProperty("pvf.preview.npk")));return null;});
            open(frame,"ui/test/testbutton.ui");
            waitFor(()->panel.renderedScene()!=null&&panel.renderedScene().draws().size()>=7,"testbutton UI");
            capture(frame,panel,out,"ui-controls",log);
            if(panel.renderedScene().draws().stream().noneMatch(d->d.prepared().source().img().contains("正在连接服务器")))
                throw new AssertionError("未绘制编号 135 的客户端文字");
            open(frame,"ui/expertjob/enchanttoolforenchanter.ui");
            waitFor(()->panel.renderedScene()!=null&&panel.renderedScene().draws().stream()
                    .anyMatch(d->d.prepared().source().img().contains("正在输入手续费")),"附魔界面实际文字");
            capture(frame,panel,out,"ui-enchant",log);
            open(frame,"town/hendonmyre.twn");
            waitFor(()->panel.renderedScene()!=null&&panel.renderedScene().town(),"Hendon");
            choose(panel,"map/hendonmyre/hendon_auction.map");
            waitFor(()->panel.renderedScene()!=null&&panel.previewDetails().contains("hendon_auction.map"),"Hendon auction");
            capture(frame,panel,out,"town-auction",log);
            open(frame,"map/amon/e1602.map");
            waitFor(()->panel.renderedScene()!=null&&panel.previewDetails().contains("map/amon/e1602.map"),"Amon");
            capture(frame,panel,out,"map-entities",log);
            for(var entity:panel.renderedScene().entities())if(!entity.problem().isEmpty())
                throw new AssertionError(entity.info().spawn().label()+" "+entity.problem());
            captureMapViewport(frame,panel,out,log);
            open(frame,"monster/tau/tauarmy.mob");
            waitFor(()->panel.renderedScene()!=null && panel.renderedScene().activeFrames().keySet().stream().anyMatch(p->p.endsWith("armyanimation/stay.ani")),"Tau idle");
            capture(frame,panel,out,"tau-idle",log);
            int idle=panel.renderedScene().draws().size();
            if(idle<4)throw new AssertionError("牛头兵身体与三件装备未全部绘制");
            choose(panel,"ArmyAnimation/Attack1.ani");
            waitFor(()->hasFrame(panel,"armyanimation/attack1.ani"),"attack 1");
            capture(frame,panel,out,"tau-attack1",log);
            if(!panel.previewDetails().contains("[cut] [blood]"))throw new AssertionError("牛头兵攻击 1 命中配置");
            if(panel.renderedScene().draws().size()!=idle*9)throw new AssertionError("怪物攻击配置应激活组合霸体");
            choose(panel,"ArmyAnimation/Attack2.ani");
            waitFor(()->hasFrame(panel,"armyanimation/attack2.ani"),"attack 2");
            edt(()->{for(var slider:components(panel,JSlider.class))if(slider.isShowing()){slider.setValue(150);break;}return null;});
            waitFor(()->panel.renderedScene()!=null&&panel.renderedScene().milliseconds()==150,"attack time");
            capture(frame,panel,out,"tau-attack2-superarmor",log);
            if(panel.renderedScene().draws().stream().filter(d->d.prepared().source().img().equals("组合霸体轮廓")).count()!=idle*8)
                throw new AssertionError("第二次攻击的组合霸体轮廓不完整");
            if(!panel.previewDetails().contains("[blow] [no blood]")||!panel.previewDetails().contains("30%"))
                throw new AssertionError("牛头兵攻击 2 命中配置和眩晕概率");
            edt(()->{for(var slider:components(panel,JSlider.class))if(slider.isShowing()){slider.setValue(600);break;}return null;});
            waitFor(()->components(panel,JLabel.class).stream().anyMatch(l->l.getText()!=null&&l.getText().contains("UNBREAKABLE")),"无敌帧状态");
            edt(()->{button(panel,"眩晕样片").doClick();return null;});
            waitFor(()->hasFrame(panel,"stun1.ani")&&hasFrame(panel,"stun2.ani"),"命中触发的双层眩晕动画");
            capture(frame,panel,out,"heading-stun-result",log);
            edt(()->{
                for(var box:components(panel,JComboBox.class))if("actor-source-files".equals(box.getName())){
                    for(int j=0;j<box.getItemCount();j++)if(box.getItemAt(j) instanceof ActorActionInfo.Link l && l.path().endsWith("heading.atk")){
                        box.setSelectedIndex(j);button(panel,"打开资源").doClick();return null;}
                }throw new AssertionError("未列出 Heading.atk");
            });
            waitFor(()->components(frame,EditorTabs.class).getFirst().getTitleAt(components(frame,EditorTabs.class).getFirst().getSelectedIndex()).toLowerCase(Locale.ROOT).contains("heading.atk"),"跳转攻击配置");
            open(frame,"monster/headlessknight/headlessknight.mob");
            waitFor(()->hasFrame(panel,"knight_animation/stay.ani"),"无头骑士");
            for(int ms:new int[]{0,150,400,500,700}){
                edt(()->{for(var slider:components(panel,JSlider.class))if(slider.isShowing()){slider.setValue(ms);break;}return null;});
                waitFor(()->panel.renderedScene()!=null&&panel.renderedScene().milliseconds()==ms,"骑士轮廓 "+ms);
                capture(frame,panel,out,"headless-armor-"+ms,log);
            }
            if(panel.renderedScene().draws().size()<10)throw new AssertionError("无头骑士缺少霸体或装备");
            edt(()->{for(var box:components(panel,JComboBox.class))if("monster-armor-mode".equals(box.getName()))
                box.setSelectedItem(ScenePreview.ArmorMode.OFF);return null;});
            waitFor(()->panel.renderedScene()!=null && panel.renderedScene().draws().size()==2,"无头骑士解除霸体");
            capture(frame,panel,out,"headless-no-armor",log);
            choose(panel,"Knight_Animation/Move.ani");
            waitFor(()->hasFrame(panel,"knight_animation/move.ani"),"无头骑士移动动作");
            edt(()->{for(var spinner:components(panel,JSpinner.class))if("actor-motion-percent".equals(spinner.getName()))
                spinner.setValue(91);return null;});
            // This point aligns the independent 480 ms native stride and 1000 ms color cycle with video frame 153.
            int start=37_815;
            seek(panel,start);
            edt(()->{for(var box:components(panel,JComboBox.class))if("monster-armor-mode".equals(box.getName()))
                box.setSelectedItem(ScenePreview.ArmorMode.FORCE);return null;});
            waitFor(()->panel.renderedScene()!=null&&panel.renderedScene().draws().size()==18 &&
                    panel.renderedScene().draws().getFirst().scaleX()==1,"保持色相时钟，重新触发霸体");
            int[] elapsedTimes={0,150,400,500,700,733};
            int[] horseImages={12,13,10,11,8,8};
            for(int i=0;i<elapsedTimes.length;i++){
                int elapsed=elapsedTimes[i];seek(panel,start+elapsed);
                int actual=panel.renderedScene().draws().stream().map(d->d.prepared().source())
                        .filter(img->img.img().toLowerCase(Locale.ROOT).endsWith("horseman.img")).findFirst().orElseThrow().requestedFrame();
                if(actual!=horseImages[i])throw new AssertionError("移动动作 "+elapsed+"ms 的马身贴图为 "+actual);
                capture(frame,panel,out,"headless-video-"+elapsed,log);
            }
            seek(panel,40_000);
            edt(()->{button(panel,"模拟受击").doClick();return null;});
            seek(panel,40_080);
            waitFor(()->hasFrame(panel,"superarmordamage.ani")&&panel.renderedScene().particleCount()>0,"原生霸体受击闪光和粒子");
            capture(frame,panel,out,"headless-hit-80ms",log);
            seek(panel,40_601);
            waitFor(()->panel.renderedScene().particleCount()==0 && panel.renderedScene().draws().size()==18,"受击结束恢复当前帧描边");
            capture(frame,panel,out,"headless-hit-ended",log);
            edt(()->{button(panel,"模拟受击").doClick();return null;});
            seek(panel,40_641);waitFor(()->hasFrame(panel,"superarmordamage.ani"),"再次模拟受击");
            capture(frame,panel,out,"headless-hit-replayed",log);
            verifyPriestArmor(frame,out,log);
            var control=new ResourceDesignSmoke.Case("ui","ui/test/testbutton.ui","@X",2,"0","21","");
            ResourceDesignSmoke.editCase(frame,control,false,true,new ArrayList<>(),false);
            waitFor(()->panel.renderedScene()!=null && panel.renderedScene().draws().stream().anyMatch(d->d.x()==21&&d.y()==0),"编辑后组合预览");
            var town=new ResourceDesignSmoke.Case("town","town/hendonmyre.twn","@地图路径",2,"HendonMyre/Hendon.map","HendonMyre/Hendon_Auction.map","");
            ResourceDesignSmoke.editCase(frame,town,false,true,new ArrayList<>(),false);
            var exported=out.resolve("composed-edit.pvf");
            ResourceDesignSmoke.export(frame,exported);
            var fresh=ResourceDesignSmoke.open(exported,out.resolve("reopened-drafts"));
            try{
                var preview=(ResourcePreviewPanel)field.get(fresh);
                edt(()->{fresh.setSize(1344,836);preview.scan(Path.of(System.getProperty("pvf.preview.npk")));return null;});
                open(fresh,control.path());
                waitFor(()->preview.renderedScene()!=null && preview.renderedScene().draws().stream().anyMatch(d->d.x()==21&&d.y()==0),"导出后控件坐标");
                capture(fresh,preview,out,"ui-edited-reopened",log);
                open(fresh,town.path());
                waitFor(()->preview.renderedScene()!=null && preview.previewDetails().contains("hendon_auction.map"),"导出后区域 0 关联拍卖场");
                capture(fresh,preview,out,"town-edited-reopened",log);
            }finally{ResourceDesignSmoke.close(fresh);}
            Files.write(out.resolve("verified.txt"),log);
        }catch(Exception|AssertionError failure){
            edt(()->{screenshot(frame,out.resolve("failure.png"));Files.writeString(out.resolve("failure.txt"),panel.previewDetails()+"\n"+failure);return null;});throw failure;
        }finally{ResourceDesignSmoke.close(frame);}
    }
    private static void captureMapViewport(PvfStudioFrame frame,ResourcePreviewPanel panel,Path out,List<String> log)throws Exception{
        edt(()->{
            var canvas=components(panel,SceneCanvas.class).stream().filter(SceneCanvas::isShowing).findFirst().orElseThrow();
            var toggle=components(panel,JCheckBox.class).stream().filter(box->box.getText().equals("客户端视口")).findFirst().orElseThrow();
            if(!toggle.isSelected())toggle.doClick();
            check(canvas.usingClient(),"Actual map viewport is inactive");
            var scene=panel.renderedScene();
            var monster=scene.entities().stream().map(e->e.info().spawn()).filter(s->s.kind()==EntityScript.Kind.MONSTER && s.id()==50)
                    .max(Comparator.comparingDouble(EntityScript.Spawn::x)).orElseThrow();
            var box=scene.entities().stream().map(e->e.info().spawn()).filter(s->s.kind()==EntityScript.Kind.PASSIVE && s.id()==235)
                    .min(Comparator.comparingDouble(EntityScript.Spawn::x)).orElseThrow();
            canvas.camera.set((monster.x()+box.x()-SceneCamera.WIDTH)/2,0);
            canvas.markers=false;canvas.overlay=false;canvas.repaint();
            var camera=canvas.camera.position();
            var image=renderMapViewport(scene,camera);
            for(var kind:List.of(EntityScript.Kind.MONSTER,EntityScript.Kind.PASSIVE)){
                var sources=new HashSet<SceneSource>();
                for(var entity:scene.entities())if(entity.info().spawn().kind()==kind && !entity.info().animations().isEmpty())
                    sources.add(Objects.requireNonNull(entity.info().spawn().source()));
                var kept=scene.draws().stream().filter(draw->!sources.contains(draw.source()) ||
                        !draw.prepared().source().img().toLowerCase(Locale.ROOT).endsWith(".img")).toList();
                check(kept.size()<scene.draws().size(),"Missing native IMG draws for "+kind);
                // Identical scene, positions, camera and markers. Omit only this kind's native IMG draws.
                var control=new ScenePreview.Rendered(kept,scene.collisions(),scene.movable(),scene.bounds(),scene.milliseconds(),
                        scene.activeFrames(),scene.warnings(),scene.tileCount(),scene.trackCount(),scene.entities(),scene.conditionalCount(),
                        scene.objectCollisions(),scene.emitterCount(),scene.particleCount(),scene.cameraLimits(),scene.town());
                var reference=renderMapViewport(control,camera);int visible=0;
                for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)
                    if(image.getRGB(x,y)!=reference.getRGB(x,y))visible++;
                check(visible>=300,"Fewer than 300 visible "+kind+" sprite pixels in the native viewport: "+visible);
                log.add("map-client-entities\t"+kind+"\t"+visible+" visible pixels\tcamera "+camera.x+","+camera.y);
            }
            javax.imageio.ImageIO.write(image,"png",out.resolve("map-client-entities-640x480.png").toFile());
            screenshot(frame,out.resolve("map-client-entities-desktop.png"));Files.write(out.resolve("steps.txt"),log);
            return null;
        });
    }
    private static java.awt.image.BufferedImage renderMapViewport(ScenePreview.Rendered scene,java.awt.Point camera){
        var image=new java.awt.image.BufferedImage(SceneCamera.WIDTH,SceneCamera.HEIGHT,java.awt.image.BufferedImage.TYPE_INT_RGB);
        var graphics=image.createGraphics();
        try{scene.paintClient(graphics,new java.awt.Rectangle(0,0,image.getWidth(),image.getHeight()),1,camera,false,false);}
        finally{graphics.dispose();}
        return image;
    }
    private static void verifyPriestArmor(PvfStudioFrame frame,Path out,List<String> log)throws Exception {
        for(String ext:List.of("chr","skl")){
            String path=ext.equals("chr")?"character/priest/priest.chr":"skill/priest/choppinghammer.skl";
            open(frame,path);
            waitFor(()->components(frame,GamePreviewPanel.class).stream().anyMatch(c->c.isShowing() &&
                    GamePreviewWorkbenchSmoke.current(c)!=null),"圣职者游戏预览 "+path);
            var game=edt(()->components(frame,GamePreviewPanel.class).stream().filter(GamePreviewPanel::isShowing).findFirst().orElseThrow());
            if(ext.equals("chr"))edt(()->{
                var motions=VisualDungeonWorkbenchSmoke.named(game,"game-action",JComboBox.class);
                for(int i=0;i<motions.getItemCount();i++)if(motions.getItemAt(i).toString().toLowerCase(Locale.ROOT).contains("choppinghammer.ani")){
                    motions.setSelectedIndex(i);return null;
                }
                throw new AssertionError("圣职者 CHR 中未找到 ChoppingHammer 动作");
            });
            waitFor(()->GamePreviewWorkbenchSmoke.current(game)!=null && GamePreviewWorkbenchSmoke.current(game).animationSources()
                    .contains("character/priest/animation/choppinghammer.ani"),"实际圣职者 ChoppingHammer 身体动作");
            for(int ms:new int[]{50,220}){
                edt(()->{VisualDungeonWorkbenchSmoke.named(game,"game-timeline",JSlider.class).setValue(ms);return null;});
                waitFor(()->GamePreviewWorkbenchSmoke.rendered(game)!=null && GamePreviewWorkbenchSmoke.rendered(game).milliseconds()==ms,"圣职者动作时钟 "+ms);
                var layers=GamePreviewWorkbenchSmoke.rendered(game).draws().stream().filter(GamePreview.Draw::armorOutline).count();
                if((ms==50)!=(layers>0))throw new AssertionError(path+" "+ms+"ms 霸体层数 "+layers);
                String id="priest-"+ext+"-armor-"+ms;
                edt(()->{screenshot(frame,out.resolve(id+".png"));return null;});
                log.add(id+"\t"+layers+" 霸体层\t"+path);
            }
        }
    }
    private static void seek(ResourcePreviewPanel panel,int ms)throws Exception{
        edt(()->{for(var slider:components(panel,JSlider.class))if(slider.isShowing()){slider.setValue(ms);break;}return null;});
        waitFor(()->panel.renderedScene()!=null&&panel.renderedScene().milliseconds()==ms,"跳转："+ms);
    }
    private static boolean hasFrame(ResourcePreviewPanel panel,String suffix){
        return panel.renderedScene()!=null&&panel.renderedScene().activeFrames().keySet().stream().anyMatch(p->p.endsWith(suffix));
    }
    private static void open(PvfStudioFrame frame,String path)throws Exception{edt(()->{frame.openEntry(path);return null;});}
    private static void choose(ResourcePreviewPanel panel,String reference)throws Exception{
        edt(()->{for(var combo:components(panel,JComboBox.class))for(int i=0;i<combo.getItemCount();i++){
            if(combo.getItemAt(i) instanceof CompositionChoice c && reference.equalsIgnoreCase(c.reference())){
                combo.setSelectedIndex(i);return null;}
        }throw new AssertionError(reference);});
    }
    private static void capture(PvfStudioFrame frame,ResourcePreviewPanel panel,Path out,String id,List<String> log)throws Exception{
        edt(()->{screenshot(frame,out.resolve(id+".png"));var rendered=panel.renderedScene();
            if(id.startsWith("headless") || id.startsWith("tau-")){
                // Fixed world-to-output transform, independent of the editor's zoom, armor state or active ANI.
                var view=new java.awt.image.BufferedImage(324,330,java.awt.image.BufferedImage.TYPE_INT_RGB);
                var g=view.createGraphics();
                try{rendered.paint(g,new java.awt.Rectangle(0,0,324,330),140,296,1.25,0,0,false);}
                finally{g.dispose();}
                javax.imageio.ImageIO.write(view,"png",out.resolve(id+"-sprite.png").toFile());
            }
            log.add(id+"\t"+rendered.draws().size()+" sprites\t"+rendered.entities().size()+" entities\t"+rendered.activeFrames()+"\t"+rendered.warnings());
            Files.write(out.resolve("steps.txt"),log);return null;});
    }
    private static void waitFor(BooleanSupplier condition,String label)throws Exception{
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(75);
        while(System.nanoTime()<until){if(edt(condition::getAsBoolean))return;Thread.sleep(80);}
        throw new AssertionError(label);
    }
}
