package studio.pvf.intellij;

import studio.pvf.preview.*;
import javax.swing.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;

/** Isolated desktop verification against Chapter Two's original archive and image packs. */
final class MonsterStageSmoke {
    static void run(Path archive, Path output) throws Exception {
        var frame=ResourceDesignSmoke.open(archive,output.resolve("drafts"));
        var panel=edt(()->components(frame,ResourcePreviewPanel.class).getFirst());
        var lines=new ArrayList<String>();
        try {
            edt(()->{frame.setSize(1460,900);frame.openEntry("monster/soldier/axeexpeller.mob");return null;});
            awaitFrame(()->has(panel,"axeexpellerleg.img"),"斧之驱逐者完整装备");
            for(var stage:MonsterAppearance.values()){
                edt(()->{for(var cb:components(panel,JComboBox.class))if("monster-appearance".equals(cb.getName()))cb.setSelectedItem(stage);return null;});
                awaitFrame(()->has(panel,"axeexpellerleftarm.img") &&
                        has(panel,"axeexpellerhead.img")== (stage==MonsterAppearance.FULL) &&
                        has(panel,"axeexpellerrightarm.img")== (stage==MonsterAppearance.FULL||stage==MonsterAppearance.HEAD) &&
                        has(panel,"axeexpellerleg.img")== (stage!=MonsterAppearance.LEGS),stage.toString());
                capture(frame,panel,output,stage.name(),lines);
            }
            edt(()->{frame.openEntry("monster/bantu/bantuamazones.mob");return null;});
            awaitFrame(()->has(panel,"bantuamazones.img"),"班图女战士身体");
            edt(()->{for(var cb:components(panel,JComboBox.class))for(int i=0;i<cb.getItemCount();i++){
                if(cb.getItemAt(i) instanceof CompositionChoice c && c.reference().toLowerCase(Locale.ROOT).endsWith("icebreath.ani")){
                    cb.setSelectedIndex(i);return null;
                }
            }throw new AssertionError("缺少冰息攻击");});
            awaitFrame(()->panel.renderedScene()!=null && panel.renderedScene().activeFrames().keySet().stream().anyMatch(p->p.endsWith("/icebreath.ani")),"选中冰息攻击");
            for(int ms:new int[]{240,460}){
                edt(()->{for(var s:components(panel,JSlider.class))if(s.isShowing()){s.setValue(ms);return null;}
                    throw new AssertionError("找不到场景时间轴");});
                awaitFrame(()->panel.renderedScene()!=null && panel.renderedScene().milliseconds()==ms, "冰息时间 "+ms);
                if((panel.renderedScene().draws().stream().anyMatch(d->d.prepared().source().img().toLowerCase(Locale.ROOT).contains("icebreath")))!=(ms>=260))
                    throw new AssertionError("冰息释放时机/像素错误 " + ms+" "+panel.renderedScene().warnings()+" "+panel.renderedScene().draws().stream().map(d->d.prepared().source().img()).toList());
                if(ms>=260){
                    var rendered=panel.renderedScene();
                    var view=rendered.bounds();
                    boolean inView=rendered.draws().stream().filter(d->d.prepared().source().img().toLowerCase(Locale.ROOT).contains("icebreath"))
                            .allMatch(d->{var image=d.prepared().bounds(d.mirrored());return view.contains(d.x()+image.getCenterX(),d.y()+image.getCenterY());});
                    if(!inView)throw new AssertionError("投射物超出预览取景 "+view);
                }
                capture(frame,panel,output,"icebreath-"+ms,lines);
            }
            edt(()->{frame.openEntry("monster/headlessknight/headlessknight.mob");return null;});
            awaitFrame(()->panel.renderedScene()!=null && panel.renderedScene().activeFrames().keySet().stream().anyMatch(p->p.endsWith("knight_animation/stay.ani")),"无头骑士待机");
            edt(()->{for(var cb:components(panel,JComboBox.class))for(int i=0;i<cb.getItemCount();i++){
                if(cb.getItemAt(i) instanceof CompositionChoice c && c.tag().equals("ready action") && c.ordinal()==2){
                    cb.setSelectedIndex(i);return null;
                }
            }throw new AssertionError("找不到旋风准备动作");});
            awaitFrame(()->panel.renderedScene()!=null && panel.renderedScene().activeFrames().keySet().stream().anyMatch(p->p.endsWith("/typhoondust3.ani")),"准备动作四层");
            edt(()->{for(var slider:components(panel,JSlider.class))if(slider.isShowing()){slider.setValue(160);break;}return null;});
            awaitFrame(()->panel.renderedScene()!=null && panel.renderedScene().milliseconds()==160,"准备动作时间");
            var active=panel.renderedScene().activeFrames().keySet();
            for(String leaf:List.of("/whirl_attack.ani","/magic_effect.ani","/typhoondust1.ani","/typhoondust2.ani","/typhoondust3.ani"))
                if(active.stream().noneMatch(p->p.endsWith(leaf)))throw new AssertionError("缺少准备动作图层 "+leaf);
            capture(frame,panel,output,"knight-ready",lines);
            Files.write(output.resolve("monster-states.tsv"),lines);
        } finally {ResourceDesignSmoke.close(frame);}
    }

    private static boolean has(ResourcePreviewPanel p,String suffix){
        return p.renderedScene()!=null && p.renderedScene().draws().stream()
                .anyMatch(d->d.prepared().source().img().toLowerCase(Locale.ROOT).endsWith(suffix));
    }
    private static void capture(PvfStudioFrame frame,ResourcePreviewPanel p,Path out,String label,List<String> lines)throws Exception{
        edt(()->{screenshot(frame,out.resolve(label+".png"));var result=p.renderedScene();
            lines.add(label+"\t"+result.milliseconds()+"\t"+result.draws().stream().map(d->d.prepared().source().img()).toList()+"\t"+result.warnings());
            return null;});
    }
    private static void awaitFrame(BooleanSupplier condition,String label)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(60);
        while(System.nanoTime()<end){if(edt(condition::getAsBoolean))return;Thread.sleep(100);}
        throw new AssertionError(label);
    }
}