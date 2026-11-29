package studio.pvf.intellij;

import studio.pvf.preview.AnimationLayer;
import studio.pvf.preview.CharacterAppearance;
import studio.pvf.preview.CompositionChoice;
import studio.pvf.preview.GamePreview;
import studio.pvf.preview.NpkResources;
import studio.pvf.preview.ScenePreview;

import javax.swing.*;
import java.awt.Container;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.current;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.field;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.rendered;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;
import static studio.pvf.intellij.VisualDungeonWorkbenchSmoke.named;

/** Original Chapter Two resources, real transport, layer picker, tab navigation and editable ANI cells. */
final class LayerEditSmoke {
    private record Sample(String key,String owner,String ani,int position,int ordinal,int time,int oldX,int newX) {
        boolean monster(){return owner.endsWith(".mob");}
        boolean skill(){return owner.endsWith(".skl");}
        String prefix(){return monster()?"resource":"game";}
        boolean matches(AnimationLayer layer){return layer!=null && layer.path().equals(ani) && layer.frameIndex()==ordinal-1;}
    }
    private static final List<Sample> SAMPLES=List.of(
            new Sample("monster-gear","monster/headlessknight/headlessknight.mob",
                    "equipment/monster/headlessknight/headlessknightani/move.ani",4,4,240,-197,-177),
            new Sample("character-body","character/fighter/fighter.chr",
                    "character/fighter/animation/jumpattack.ani",3,3,140,-248,-230),
            new Sample("skill-effect","skill/fighter/blockbuster.skl",
                    "character/fighter/effect/animation/blockbusterglow.ani",7,6,400,-64,-37));

    static void run(Path archive,Path output)throws Exception{
        Path npk=Path.of(System.getProperty("pvf.preview.npk"));
        var rows=new ArrayList<String>();
        var frame=ResourceDesignSmoke.open(archive,output.resolve("source-workspace"));
        try {
            var resource=(ResourcePreviewPanel)edt(()->field(frame,"preview"));
            var game=(GamePreviewPanel)edt(()->field(frame,"gamePreview"));
            var tabs=edt(()->components(frame,EditorTabs.class).getFirst());
            // Exercise the callback for an already-loaded source as well as newly opened ANI tabs.
            edt(()->{frame.setSize(1500,930);resource.scan(npk);frame.openEntry(SAMPLES.getLast().ani());return null;});
            waitFor(()->resource.resources()!=null && !(boolean)field(resource,"resourcesLoading")
                    && !((Timer)field(frame,"previewRefresh")).isRunning() && table(frame)!=null,"initial ANI and NPK");
            for(var sample:SAMPLES){
                edit(frame,tabs,resource,game,sample,output,rows);
            }
            ResourceDesignSmoke.export(frame,output.resolve("edited.pvf"));
        } catch(Exception | AssertionError failure) {
            edt(()->{
                screenshot(frame,output.resolve("failure.png"));
                var diagnostic=new ArrayList<>(rows);
                diagnostic.add(failure.toString());
                var tabs=components(frame,EditorTabs.class).getFirst();
                diagnostic.add("tab\t"+tabs.getToolTipTextAt(tabs.getSelectedIndex()));
                for(var slider:components(frame,JSlider.class))if(slider.isShowing())
                    diagnostic.add(slider.getName()+"\t"+slider.getValue()+" / "+slider.getMaximum());
                for(var combo:components(frame,JComboBox.class))if(combo.isShowing()&&combo.getName()!=null)
                    diagnostic.add(combo.getName()+"\t"+combo.getSelectedItem());
                var table=table(frame);
                if(table!=null)diagnostic.add("ANI selected row\t"+table.getSelectedRow());
                Files.write(output.resolve("failure.txt"),diagnostic);
                return null;
            });
            throw failure;
        } finally {ResourceDesignSmoke.close(frame);}
        var reopened=ResourceDesignSmoke.open(output.resolve("edited.pvf"),output.resolve("independent-workspace"));
        try{
            for(var s:SAMPLES){
                edt(()->{reopened.openEntry(s.ani());return null;});
                waitFor(()->selectedPath(components(reopened,EditorTabs.class).getFirst(),s.ani())
                        && valueAt(reopened,s).equals(String.valueOf(s.newX())),"reopened "+s.ani());
                rows.add("reopened\t"+s.ani()+"\t"+s.ordinal()+"\tX="+s.newX());
            }
        }finally{ResourceDesignSmoke.close(reopened);}
        Files.write(output.resolve("layer-edits.tsv"),rows);
    }

    private static void edit(PvfStudioFrame frame,EditorTabs tabs,ResourcePreviewPanel resource,GamePreviewPanel game,
                             Sample s,Path output,List<String> rows)throws Exception{
        edt(()->{frame.openEntry(s.owner());return null;});
        Container panel=s.monster()?resource:game;
        waitFor(()->selectedPath(tabs,s.owner()) && panel.isShowing() && button(frame,"打开 PVF…").isEnabled()
                && (s.monster()?resource.renderedScene()!=null:current(game)!=null&&rendered(game)!=null),s.key()+" load");
        var bar=edt(()->named(panel,s.prefix()+"-timeline",JSlider.class));
        var play=edt(()->named(panel,s.prefix()+"-play",JButton.class));
        edt(()->{
            if(s.monster()){
                choose(resource,x->x instanceof CompositionChoice c && c.reference().equalsIgnoreCase("Knight_Animation/Move.ani"));
            }else if(!s.skill()){
                choose(named(game,"game-action",JComboBox.class),x->CharacterAppearance.actionLabel("jumpattack motion").equals(x.toString()));
            }
            return null;
        });
        waitFor(()->s.monster()?resource.renderedScene()!=null && resource.renderedScene().activeFrames().keySet().stream()
                .anyMatch(k->k.endsWith("knight_animation/move.ani")):current(game)!=null && (s.skill()?current(game).boundSkill().equals(s.owner()):
                current(game).appearance().action().equals("jumpattack motion")),"load action "+s.owner());
        if(s.skill()){
            edt(()->{
                var auto=named(game,"game-autoplay",JCheckBox.class);
                if(!auto.isSelected())auto.doClick();
                return null;
            });
            waitFor(()->"暂停".equals(play.getText()),"skill playing before layer pickup");
        }
        edt(()->{if(s.skill())bar.setValue(1);bar.setValue(s.position());return null;});
        waitFor(()->atPose(s,bar,play,resource,game),"paused pose "+s.key());
        if(s.skill())checkBrickFrames(game,resource,bar,rows);
        var layers=edt(()->named(panel,s.prefix()+"-layers",JComboBox.class));
        waitFor(()->layers.isShowing()&&layers.isEnabled()&&findLayer(layers,s)!=null,"selectable source "+s.ani());
        edt(()->{
            if(s.skill())clickSkillEffect(game,layers,s);
            else layers.setSelectedItem(findLayer(layers,s));
            return null;
        });
        waitFor(()->layers.getSelectedItem() instanceof AnimationLayer layer && s.matches(layer),"layer selected "+s.key());
        double before=edt(()->xAt(s,resource,game));
        check(Double.isFinite(before),"Missing prepared sprite "+s.key());
        edt(()->{screenshot(frame,output.resolve(s.key()+"-before.png"));named(panel,s.prefix()+"-edit-layer",JButton.class).doClick();return null;});
        waitFor(()->selectedPath(tabs,s.ani()) && table(frame)!=null && table(frame).getSelectedRow()==s.ordinal()-1
                && valueAt(frame,s).equals(String.valueOf(s.oldX())),"jump to ANI frame "+s.ordinal()+" "+s.ani());
        boolean returnWhileTyping=!s.monster()&&!s.skill();
        edt(()->{
            JTable timeline=table(frame);
            int col=timeline.getColumnModel().getColumnIndex("X");
            screenshot(frame,output.resolve(s.key()+"-editor.png"));
            check(timeline.editCellAt(s.ordinal()-1,col),"Current frame X is not editable");
            var input=(JTextField)timeline.getEditorComponent();
            input.setText(Integer.toString(s.newX()));
            if(!returnWhileTyping)input.postActionEvent();
            return null;
        });
        if(returnWhileTyping){
            waitFor(()->table(frame)!=null && table(frame).isEditing(),"pending ANI cell edit");
        }else{
            waitFor(()->table(frame)!=null && !table(frame).isEditing() && valueAt(frame,s).equals(String.valueOf(s.newX())),"unsaved ANI edit "+s.ani());
        }
        edt(()->{
            if(s.monster())tabs.setSelectedIndex(indexOf(tabs,s.owner()));
            else named((Container)tabs.getSelectedComponent(),"animation-return-composition",JButton.class).doClick();
            return null;
        });
        double expected=before+s.newX()-s.oldX();
        waitFor(()->selectedPath(tabs,s.owner()) && atPose(s,bar,play,resource,game)
                && Math.abs(xAt(s,resource,game)-expected)<.001,"restored frame and moved layer "+s.key());
        if(s.skill())verifyBrickPose(edt(()->rendered(game)),resource.resources(),BRICK_STARTS.length-1);
        edt(()->{screenshot(frame,output.resolve(s.key()+"-after.png"));return null;});
        rows.add(String.join("\t",s.key(),s.owner(),"composition frame "+s.position(),s.time()+" ms",s.ani(),
                "ANI frame "+s.ordinal(),"X "+s.oldX()+" -> "+s.newX(),"draw X "+before+" -> "+expected));
        // Explicitly save only after proving the composite consumes the unsaved ANI editor document.
        edt(()->{tabs.setSelectedIndex(indexOf(tabs,s.ani()));return null;});
        waitFor(()->selectedPath(tabs,s.ani()) && button(frame,"保存草稿").isEnabled(),"unsaved target tab");
        edt(()->{button(frame,"保存草稿").doClick();return null;});
        waitFor(()->button(frame,"打开 PVF…").isEnabled()&&!tabs.getTitleAt(indexOf(tabs,s.ani())).startsWith("*"),"save "+s.ani());
    }

    // Stock Chapter Two brick strike ANI files use a common -248,-380 canvas anchor.
    // NPK requested frame IDs intentionally skip 124. Link-resolved IDs can differ per IMG.
    private static final int[] BRICK_STARTS={0,60,140,200,280,360,400};
    private static final int[] BRICK_IMAGES={120,121,122,123,125,126,127};
    private static final Set<String> BRICK_PARTS=Set.of("ft_body0000.img","ft_hair0000d.img","glove0000b.img",
            "ft_pants0000d.img","ft_shoes0000b.img","ft_shoes0000a.img","ft_coat0000a.img","ft_hair0000a.img","glove0000c.img");

    private static void checkBrickFrames(GamePreviewPanel game,ResourcePreviewPanel resource,JSlider slider,List<String> rows)throws Exception{
        for(int i=0;i<BRICK_STARTS.length;i++){
            int ordinal=i+1,ms=BRICK_STARTS[i];
            edt(()->{slider.setValue(ordinal);return null;});
            waitFor(()->rendered(game)!=null && rendered(game).milliseconds()==ms && slider.getValue()==ordinal,
                    "brick strike pose "+ordinal+" at "+ms+" ms");
            var pose=edt(()->rendered(game));
            verifyBrickPose(pose,resource.resources(),i);
            rows.add("blockbuster pose\t"+ordinal+"/"+edt(slider::getMaximum)+"\t"+ms+" ms\t9 actor layers\tIMG "
                    +BRICK_IMAGES[i]+"\tNPK reference pixel difference 0");
        }
    }

    private static void verifyBrickPose(GamePreview.Rendered pose,NpkResources npk,int index)throws Exception{
        var actual=new BufferedImage(500,500,BufferedImage.TYPE_INT_ARGB);
        var reference=new BufferedImage(500,500,BufferedImage.TYPE_INT_ARGB);
        var rendered=actual.createGraphics();
        var expected=reference.createGraphics();
        var parts=new HashSet<String>();
        try{
            for(var draw:pose.draws()){
                var sprite=draw.prepared().source();
                if(!sprite.img().startsWith("sprite/character/fighter/equipment/"))continue;
                String img=sprite.img().substring(sprite.img().lastIndexOf('/')+1);
                check(parts.add(img),"Duplicate brick strike part "+img);
                check(draw.layer()!=null && draw.layer().frameIndex()==index && sprite.requestedFrame()==BRICK_IMAGES[index],
                        "Brick strike "+pose.milliseconds()+" ms, "+img+" shows "+draw.layer()+" / IMG "
                                +sprite.requestedFrame()+", expected ANI "+(index+1)+" / IMG "+BRICK_IMAGES[index]);
                var matrix=draw.prepared().transform();
                check(draw.x()+matrix.getTranslateX()-sprite.x()==-248 && draw.y()+matrix.getTranslateY()-sprite.y()==-380,
                        "Unexpected brick strike ANI origin: "+img);
                draw.paint(rendered,248,380,1);
                // Composite the matching NPK pose at the authored origin, independently of the
                // preview's ANI sampling, transforms and bitmap preparation.
                var raw=npk.sprite(sprite.img(),BRICK_IMAGES[index]);
                expected.drawImage(raw.image(),raw.x(),raw.y(),null);
            }
        }finally{rendered.dispose();expected.dispose();}
        check(parts.equals(BRICK_PARTS),"Incorrect stock outfit layers: "+parts);
        int[] expectedPixels=reference.getRGB(0,0,500,500,null,0,500);
        check(Arrays.stream(expectedPixels).anyMatch(pixel->(pixel>>>24)!=0),"Empty NPK reference");
        check(Arrays.equals(expectedPixels,actual.getRGB(0,0,500,500,null,0,500)),"Brick strike pixels differ at "+pose.milliseconds()+" ms");
    }

    private static boolean atPose(Sample s,JSlider bar,JButton play,ResourcePreviewPanel resource,GamePreviewPanel game){
        if(bar.getValue()!=s.position()||!"播放".equals(play.getText()))return false;
        if(s.monster())return resource.renderedScene()!=null && resource.renderedScene().milliseconds()==s.time();
        return rendered(game)!=null&&rendered(game).milliseconds()==s.time();
    }
    private static double xAt(Sample s,ResourcePreviewPanel resource,GamePreviewPanel game){
        if(s.monster()){
            var scene=resource.renderedScene();
            if(scene!=null)for(ScenePreview.Draw draw:scene.draws())if(s.matches(draw.layer()))return draw.x()+draw.prepared().transform().getTranslateX();
        }else{
            var scene=rendered(game);
            if(scene!=null)for(GamePreview.Draw draw:scene.draws())if(s.matches(draw.layer()))return draw.x()+draw.prepared().transform().getTranslateX();
        }
        return Double.NaN;
    }

    private static void clickSkillEffect(GamePreviewPanel game,JComboBox<?> layers,Sample s){
        choose(game,x->x.equals("100%"));
        for(int i=0;i<layers.getItemCount();i++)if(layers.getItemAt(i) instanceof AnimationLayer layer&&!s.matches(layer)){
            layers.setSelectedIndex(i);break;
        }
        var canvas=named(game,"game-canvas",JPanel.class);
        var imageFrame=rendered(game);
        var target=imageFrame.draws().stream().filter(d->s.matches(d.layer())).findFirst().orElseThrow();
        check(!target.mirrored(),"Default fixture facing unexpectedly changed");
        var prepared=target.prepared();
        double originX=canvas.getWidth()/2.0-imageFrame.bounds().getCenterX();
        double originY=canvas.getHeight()/2.0-imageFrame.bounds().getCenterY();
        var image=prepared.image();
        int clickX=-1,clickY=-1,bestAlpha=0;
        for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){
            int alpha=image.getRGB(x,y)>>>24;
            if(alpha<=bestAlpha)continue;
            var local=prepared.transform().transform(new Point2D.Double(x+.5,y+.5),null);
            int sx=(int)Math.floor(originX+target.x()+local.getX());
            int sy=(int)Math.floor(originY+target.y()+local.getY());
            if(!canvas.contains(sx,sy)||!target.contains(sx-originX,sy-originY))continue;
            boolean covered=false;
            for(int i=imageFrame.draws().indexOf(target)+1;i<imageFrame.draws().size();i++){
                var above=imageFrame.draws().get(i);
                if(above.layer()!=null && above.contains(sx-originX,sy-originY)){covered=true;break;}
            }
            if(covered)continue;
            bestAlpha=alpha;clickX=sx;clickY=sy;
        }
        check(bestAlpha>0,"No visible skill effect pixels");
        canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_PRESSED,0,MouseEvent.BUTTON1_DOWN_MASK,clickX,clickY,1,false,MouseEvent.BUTTON1));
        canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_RELEASED,0,0,clickX,clickY,1,false,MouseEvent.BUTTON1));
    }
    private static AnimationLayer findLayer(JComboBox<?> combo,Sample s){
        for(int i=0;i<combo.getItemCount();i++)if(combo.getItemAt(i) instanceof AnimationLayer layer&&s.matches(layer))return layer;
        return null;
    }
    private static JTable table(PvfStudioFrame frame){
        for(var ani:components(frame,AnimationDesignPanel.class))if(ani.isShowing())
            for(var t:components(ani,JTable.class))if(t.isShowing()&&"resource-values".equals(t.getName()))return t;
        return null;
    }
    private static String valueAt(PvfStudioFrame frame,Sample s){
        var table=table(frame);
        if(table==null||table.getRowCount()<s.ordinal())return "";
        return String.valueOf(table.getValueAt(s.ordinal()-1,table.getColumnModel().getColumnIndex("X")));
    }
    private static int indexOf(EditorTabs tabs,String path){
        for(int i=0;i<tabs.getTabCount();i++)if(String.valueOf(tabs.getToolTipTextAt(i)).startsWith(path+" ["))return i;
        return -1;
    }
    private static boolean selectedPath(EditorTabs tabs,String path){
        return tabs.getSelectedIndex()>=0&&tabs.getSelectedIndex()==indexOf(tabs,path);
    }
    @SuppressWarnings("rawtypes")
    private static void choose(Container root,Predicate<Object> match){
        for(var combo:components(root,JComboBox.class))if(combo.isShowing()){
            for(int i=0;i<combo.getItemCount();i++)if(match.test(combo.getItemAt(i))){
                combo.setSelectedIndex(i);return;
            }
        }
        throw new AssertionError("No matching option");
    }
    private static void choose(JComboBox<?> combo,Predicate<Object> match){
        for(int i=0;i<combo.getItemCount();i++)if(match.test(combo.getItemAt(i))){
            combo.setSelectedIndex(i);return;
        }
        throw new AssertionError("No matching action");
    }
    private static void waitFor(BooleanSupplier predicate,String description)throws Exception{
        try{await(predicate);}catch(AssertionError timeout){throw new AssertionError(description,timeout);}
    }
}
