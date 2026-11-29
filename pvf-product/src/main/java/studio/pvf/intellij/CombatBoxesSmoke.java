package studio.pvf.intellij;

import studio.pvf.preview.CharacterAppearance;
import studio.pvf.preview.CompositionChoice;
import studio.pvf.preview.CombatDebug;
import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static studio.pvf.intellij.TabWorkbenchSmoke.*;
import static studio.pvf.intellij.VisualDungeonWorkbenchSmoke.named;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.current;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.field;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.rendered;

/** Toggles actual controls and compares only the canvas interior at one frozen authored frame. */
final class CombatBoxesSmoke {
    static void run(Path archive,Path output)throws Exception {
        var frame = ResourceDesignSmoke.open(archive,output.resolve("drafts"));
        var log = new ArrayList<String>();
        try {
            edt(() -> {frame.setSize(1600,900);frame.openEntry("monster/tau/tauarmy.mob");return null;});
            await(() -> !components(frame,ResourcePreviewPanel.class).isEmpty());
            var preview = edt(() -> components(frame,ResourcePreviewPanel.class).getFirst());
            edt(() -> {preview.scan(Path.of(System.getProperty("pvf.preview.npk")));return null;});
            var refresh=(Timer)edt(() -> field(frame,"previewRefresh"));
            await(() -> !(boolean)field(preview,"resourcesLoading") && !refresh.isRunning()
                    && preview.renderedScene()!=null && preview.renderedScene().activeFrames().keySet().stream()
                    .anyMatch(s -> s.endsWith("armyanimation/stay.ani")));
            var canvas = edt(() -> components(preview,SceneCanvas.class).getFirst());
            edt(() -> {
                for(var combo:components(preview,JComboBox.class)) for(int i=0;i<combo.getItemCount();i++)
                    if(combo.getItemAt(i) instanceof CompositionChoice c && c.reference().equalsIgnoreCase("ArmyAnimation/Attack2.ani")) {
                        combo.setSelectedIndex(i);return null;
                    }
                throw new AssertionError("牛头兵 Attack2 动作缺失");
            });
            await(() -> preview.renderedScene()!=null && preview.renderedScene().activeFrames().keySet().stream().anyMatch(s -> s.endsWith("armyanimation/attack2.ani")));
            edt(() -> {slider(preview).setValue(1190);return null;});
            await(() -> preview.renderedScene()!=null && preview.renderedScene().milliseconds()==1190);
            var attackPath = "monster/tau/armyanimation/attack2.ani";
            var layers=edt(() -> preview.renderedScene().combatLayers());
            var body=layers.stream().filter(l -> l.path().equals(attackPath)).findFirst().orElseThrow();
            check(body.volumes(true,false).size()==1 && body.volumes(false,true).size()==3, "牛头兵第 4 帧判定体");
            verify(frame,preview,canvas,"resource","tau",output,log,() -> preview.renderedScene()!=null
                    && preview.renderedScene().milliseconds()==1190 && preview.renderedScene().combatLayers().contains(body));
            edt(() -> {frame.openEntry(attackPath);return null;});
            await(() -> canvas.frameBoxes!=null && attackPath.equals(canvas.frameBoxes.path()) && canvas.prepared!=null);
            edt(() -> {slider(preview).setValue(4);return null;});
            await(() -> canvas.frameBoxes!=null && canvas.prepared!=null && !canvas.frameBoxes.volumes(true,false).isEmpty());
            verify(frame,preview,canvas,"resource","ani",output,log,() -> canvas.prepared!=null && canvas.frameBoxes!=null
                    && canvas.frameBoxes.path().equals(attackPath) && !canvas.frameBoxes.frame().attack().isEmpty());
            var chr = "character/fighter/fighter.chr";
            edt(() -> {frame.openEntry(chr);return null;});
            await(() -> !components(frame,GamePreviewPanel.class).isEmpty());
            var game = edt(() -> components(frame,GamePreviewPanel.class).getFirst());
            await(() -> current(game)!=null && rendered(game)!=null);
            edt(() -> {
                var actions=named(game,"game-action",JComboBox.class);
                var label=CharacterAppearance.actionLabel("jumpattack motion");
                for(int i=0;i<actions.getItemCount();i++) if(actions.getItemAt(i).toString().equals(label)){
                    actions.setSelectedIndex(i);return null;
                }
                throw new AssertionError("缺少 " + label);
            });
            await(() -> current(game)!=null && current(game).appearance().action().equals("jumpattack motion"));
            edt(() -> {button(game,"朝右").doClick();return null;});
            gameAt(frame,game,150,"chr-left",output,log);
            edt(() -> {button(game,"朝左").doClick();frame.openEntry("skill/fighter/blockbuster.skl");return null;});
            await(() -> current(game)!=null && current(game).animationSources().stream().anyMatch(s -> s.endsWith("/blockbuster.ani")));
            gameAt(frame,game,215,"skl-brick",output,log);
            Files.write(output.resolve("verified.txt"),log);
        } catch (Throwable e) {
            edt(() -> {screenshot(frame,output.resolve("failure.png"));return null;});
            throw e;
        } finally { ResourceDesignSmoke.close(frame); }
    }

    private static JSlider slider(Container p) { return components(p,JSlider.class).stream().filter(Component::isShowing).findFirst().orElseThrow(); }

    private static void gameAt(PvfStudioFrame frame,GamePreviewPanel game,int time,String id,Path output,List<String> log)throws Exception {
        edt(() -> {named(game,"game-timeline",JSlider.class).setValue(time);return null;});
        await(() -> rendered(game)!=null && rendered(game).milliseconds()==time);
        var canvas=edt(() -> named(game,"game-canvas",JPanel.class));
        verify(frame,game,canvas,"game",id,output,log,() -> !(boolean)field(game,"renderPending") && rendered(game)!=null && rendered(game).milliseconds()==time
                && named(game,"game-attack-boxes",JCheckBox.class).isSelected()==!CombatDebug.visible(rendered(game).combatVolumes(),true,false).isEmpty()
                && named(game,"game-hurt-boxes",JCheckBox.class).isSelected()==!CombatDebug.visible(rendered(game).combatVolumes(),false,true).isEmpty());
    }

    private static void verify(PvfStudioFrame frame,Container panel,Component canvas,String prefix,String id,Path out,
                               List<String> log,BooleanSupplier hasBoxes)throws Exception {
        var attack = edt(() -> named(panel,prefix+"-attack-boxes",JCheckBox.class));
        var hurt = edt(() -> named(panel,prefix+"-hurt-boxes",JCheckBox.class));
        check(!attack.isSelected()&&!hurt.isSelected(),id+" 默认框开关应关闭");
        var off = edt(() -> capture(canvas,out,id+"-off"));
        edt(() -> {attack.doClick();return null;});
        await(hasBoxes);
        var red = edt(() -> capture(canvas,out,id+"-attack"));
        edt(() -> {attack.doClick();hurt.doClick();return null;});
        await(hasBoxes);
        var target = edt(() -> capture(canvas,out,id+"-hurt"));
        edt(() -> {attack.doClick();return null;});
        await(hasBoxes);
        var both = edt(() -> {screenshot(frame,out.resolve(id+"-desktop.png"));return capture(canvas,out,id+"-both");});
        int redPixels = difference(off,red), hurtPixels = difference(off,target);
        check(redPixels>32 && hurtPixels>32 && difference(red,both)>32 && difference(target,both)>32,id+" 独立框的像素差异不足");
        int attackEdges=changedEdges(off,red,255,114,104);
        int hurtEdges=changedEdges(off,target,255,208,105)+changedEdges(off,target,87,192,255);
        check(attackEdges>4 && hurtEdges>4,id+" 实际画布上缺少攻击或受击框颜色");
        edt(() -> {attack.doClick();hurt.doClick();return null;});
        if(prefix.equals("game"))await(() -> rendered((GamePreviewPanel)panel).combatVolumes().isEmpty());
        check(difference(off,edt(() -> image(canvas)))==0,id+" 关闭判定框后未恢复原始画面");
        log.add(id+" attackPixels="+redPixels+" hurtPixels="+hurtPixels+" bothVsAttack="+difference(red,both)
                +" bothVsHurt="+difference(target,both)+" attackEdges="+attackEdges+" hurtEdges="+hurtEdges+" restored=0");
        Files.write(out.resolve("steps.txt"),log);
    }

    private static BufferedImage image(Component c) {
        // Metadata and progress rows may finish laying out between toggles. Paint the live canvas
        // at one fixed viewport for comparison; the separate full-window screenshot keeps its native layout.
        var actual=c.getSize();
        var img=new BufferedImage(640,480,BufferedImage.TYPE_INT_RGB);
        c.setSize(img.getWidth(),img.getHeight());
        var g=img.createGraphics();
        try { c.printAll(g); } finally { g.dispose(); c.setSize(actual); }
        return img;
    }
    private static BufferedImage capture(Component c,Path out,String name)throws Exception {
        var img=image(c);ImageIO.write(img,"png",out.resolve(name+".png").toFile());return img;
    }
    private static int difference(BufferedImage a,BufferedImage b) {
        check(a.getWidth()==b.getWidth()&&a.getHeight()==b.getHeight(),"画布尺寸改变");
        int count=0;
        // Exclude the legend at the top and the viewport border.
        for(int y=45;y<a.getHeight()-2;y++) for(int x=2;x<a.getWidth()-2;x++)
            if(a.getRGB(x,y)!=b.getRGB(x,y))count++;
        return count;
    }
    private static int changedEdges(BufferedImage base,BufferedImage active,int r,int g,int b) {
        int count=0;
        for(int y=45;y<base.getHeight()-2;y++) for(int x=2;x<base.getWidth()-2;x++) {
            int rgb=active.getRGB(x,y);
            if(rgb!=base.getRGB(x,y) && Math.abs(((rgb>>>16)&255)-r)<15
                    && Math.abs(((rgb>>>8)&255)-g)<15 && Math.abs((rgb&255)-b)<15)count++;
        }
        return count;
    }
}
