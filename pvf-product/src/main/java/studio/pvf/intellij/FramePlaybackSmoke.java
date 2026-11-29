package studio.pvf.intellij;

import studio.pvf.preview.CharacterAppearance;
import studio.pvf.preview.CompositionChoice;
import studio.pvf.preview.EntityScript;

import javax.swing.*;
import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.current;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.rendered;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;
import static studio.pvf.intellij.VisualDungeonWorkbenchSmoke.named;

/** Read-only desktop playback checks on the original Chapter Two PVF and NPK. */
final class FramePlaybackSmoke {
    private static final String ATTACK = "monster/tau/armyanimation/attack2.ani";
    private static final int[] TAU_STARTS = {0, 250, 500, 790, 1190, 1270};
    private static final int[] TAU_SPRITES = {28, 0, 13, 14, 14, 13};
    private static final int[] JUMP_STARTS = {0, 20, 140, 190};
    private static final int[] JUMP_SPRITES = {54, 55, 56, 57};

    private record Controls(JSlider bar, JLabel label, JButton previous, JButton next,
                            JButton play, JCheckBox auto, JCheckBox loop) {
        static Controls find(Container panel,String prefix) {
            return new Controls(named(panel,prefix+"-timeline",JSlider.class), named(panel,prefix+"-frame-label",JLabel.class),
                    named(panel,prefix+"-previous",JButton.class), named(panel,prefix+"-next",JButton.class),
                    named(panel,prefix+"-play",JButton.class), named(panel,prefix+"-autoplay",JCheckBox.class),
                    named(panel,prefix+"-loop",JCheckBox.class));
        }
        boolean playing(){return play.getText().equals("暂停");}
        void options(boolean autoplay,boolean looping){
            if(auto.isSelected()!=autoplay)auto.doClick();
            if(loop.isSelected()!=looping)loop.doClick();
        }
        boolean at(int number,int count){
            return bar.getMinimum()==1 && bar.getMaximum()==count && bar.getValue()==number
                    && label.getText().matches(".*"+number+"\\s*/\\s*"+count+"(?:\\D.*|$)");
        }
    }

    static void run(Path archive,Path output)throws Exception {
        var window=ResourceDesignSmoke.open(archive,output.resolve("drafts"));
        var rows=new ArrayList<String>();
        try {
            var preview=edt(()->components(window,ResourcePreviewPanel.class).getFirst());
            edt(()->{window.setSize(1450,900);window.openEntry("monster/tau/tauarmy.mob");
                preview.scan(Path.of(System.getProperty("pvf.preview.npk")));return null;});
            var ui=edt(()->Controls.find(preview,"resource"));
            var refresh=(Timer)edt(()->GamePreviewWorkbenchSmoke.field(window,"previewRefresh"));
            waitFor(()->hasBody(preview,"armyanimation/stay.ani")&&ui.auto().isShowing()&&!refresh.isRunning()
                    && !(boolean)GamePreviewWorkbenchSmoke.field(preview,"resourcesLoading"),"monster default action");
            edt(()->{
                check(!ui.auto().isSelected(),"Automatic playback must start disabled in this fresh workspace");
                ui.options(false,false);
                return null;
            });
            // Scanning NPKs can refresh references after the initial stay pose was already visible.
            Predicate<Object> attack2=x->x instanceof CompositionChoice c && c.reference().equalsIgnoreCase("ArmyAnimation/Attack2.ani");
            waitFor(()->!refresh.isRunning() && !(boolean)GamePreviewWorkbenchSmoke.field(preview,"resourcesLoading")
                            && components(preview,JComboBox.class).stream().anyMatch(combo->tryChoose(combo,attack2)),
                    "select loaded monster Attack2");
            waitFor(()->hasBody(preview,ATTACK)&&ui.at(1,6)&&!ui.playing(),"fresh action paused on 1/6");
            for(int index=0;index<TAU_STARTS.length;index++){
                int frame=index+1,ms=TAU_STARTS[index];
                edt(()->{ui.bar().setValue(frame);return null;});
                waitFor(()->ui.at(frame,6)&&sceneFrame(preview)==frame-1&&preview.renderedScene().milliseconds()==ms,
                        "Attack2 frame "+frame+" at "+ms);
                rows.add("monster Attack2\t"+frame+"/6\t"+ms+" ms");
            }
            edt(()->{screenshot(window,output.resolve("monster-last.png"));ui.previous().doClick();return null;});
            waitFor(()->ui.at(5,6)&&sceneFrame(preview)==4&&preview.renderedScene().milliseconds()==1190,"monster previous frame");
            edt(()->{ui.next().doClick();return null;});
            waitFor(()->ui.at(6,6)&&sceneFrame(preview)==5&&preview.renderedScene().milliseconds()==1270,"monster next frame");
            edt(()->{ui.bar().setValue(5);ui.play().doClick();return null;});
            waitFor(()->ui.at(6,6)&&!ui.playing()&&sceneFrame(preview)==5,"play once and hold final pose");
            rows.add("monster autoplay off, loop off\tmanual play stops on 6/6");
            edt(()->{ui.options(false,true);ui.bar().setValue(5);ui.play().doClick();return null;});
            waitFor(()->ui.playing()&&ui.bar().getValue()==6,"loop reaches last frame");
            waitFor(()->ui.playing()&&ui.bar().getValue()<=2,"loop returns to first frames");
            edt(()->{ui.play().doClick();ui.options(true,false);
                choose(preview,x->x instanceof CompositionChoice c && c.reference().equalsIgnoreCase("ArmyAnimation/Attack1.ani"));return null;});
            waitFor(()->hasBody(preview,"armyanimation/attack1.ani")&&ui.bar().getMaximum()==7&&ui.playing(),"autoplay selected seven-frame Attack1");
            waitFor(()->ui.at(7,7)&&!ui.playing(),"autoplay with loop off stops on 7/7");
            rows.add("monster autoplay off, loop on\tmanual play wraps 6 -> 1");
            rows.add("monster autoplay on, loop off\tnew action starts, stops on 7/7");
            edt(()->{ui.options(true,true);window.openEntry(ATTACK);return null;});
            var canvas=edt(()->components(preview,SceneCanvas.class).getFirst());
            waitFor(()->canvas.frameBoxes!=null&&canvas.frameBoxes.path().equals(ATTACK)&&ui.playing()
                    &&ui.bar().getMaximum()==6,"autoplay on standalone ANI");
            edt(()->{ui.options(false,false);if(ui.playing())ui.play().doClick();return null;});
            for(int i=0;i<TAU_SPRITES.length;i++){
                int fr=i+1, sprite=TAU_SPRITES[i];
                edt(()->{ui.bar().setValue(fr);return null;});
                waitFor(()->ui.at(fr,6)&&canvas.prepared!=null&&canvas.prepared.source().requestedFrame()==sprite,
                        "ANI frame "+fr+" / IMG #"+sprite);
            }
            rows.add("standalone ANI\t6/6\t28,0,13,14,14,13");
            String zeroTail="monster/tau/tangasanimation/ef_earthquakestrong.ani";
            edt(()->{screenshot(window,output.resolve("ani-last.png"));window.openEntry(zeroTail);return null;});
            waitFor(()->canvas.frameBoxes!=null&&canvas.frameBoxes.path().equals(zeroTail)&&ui.at(1,14),"14 authored frames including a zero-delay final frame");
            edt(()->{ui.bar().setValue(14);return null;});
            waitFor(()->ui.at(14,14)&&canvas.prepared!=null&&canvas.prepared.source().requestedFrame()==12,"zero-delay final ANI frame");
            rows.add("standalone earthquake ANI\t14/14\tzero delay\tIMG #12");
            edt(()->{screenshot(window,output.resolve("zero-delay-last.png"));window.openEntry("character/fighter/fighter.chr");return null;});
            var game=edt(()->(GamePreviewPanel)GamePreviewWorkbenchSmoke.field(window,"gamePreview"));
            var player=edt(()->Controls.find(game,"game"));
            waitFor(()->current(game)!=null&&current(game).appearance().job().equals("fighter")&&player.play().isShowing(),"fighter character");
            edt(()->{player.options(false,false);
                choose(named(game,"game-action",JComboBox.class),x->x.toString().equals(CharacterAppearance.actionLabel("jumpattack motion")));return null;});
            for(int i=0;i<JUMP_STARTS.length;i++){
                int fr=i+1,ms=JUMP_STARTS[i],sprite=JUMP_SPRITES[i];
                waitFor(()->current(game)!=null&&current(game).appearance().action().equals("jumpattack motion")&&player.bar().getMaximum()==4,"four-frame jump");
                edt(()->{player.bar().setValue(fr);return null;});
                waitFor(()->player.at(fr,4)&&rendered(game)!=null&&rendered(game).milliseconds()==ms&&bodySprite(game)==sprite,
                        "jump frame "+fr+" / "+ms+" ms / IMG #"+sprite);
                rows.add("fighter jump attack\t"+fr+"/4\t"+ms+" ms\tIMG #"+sprite);
            }
            edt(()->{screenshot(window,output.resolve("fighter-last.png"));player.previous().doClick();return null;});
            waitFor(()->player.at(3,4)&&rendered(game).milliseconds()==140,"fighter previous frame");
            edt(()->{player.next().doClick();return null;});
            waitFor(()->player.at(4,4)&&rendered(game).milliseconds()==190,"fighter next frame");
            edt(()->{player.options(true,true);window.openEntry("skill/fighter/blockbuster.skl");return null;});
            waitFor(()->current(game)!=null&&current(game).boundSkill().equals("skill/fighter/blockbuster.skl")
                    &&player.playing()&&player.bar().getMaximum()==7,"autoplay the seven aligned brick poses");
            waitFor(()->player.playing()&&player.bar().getValue()>=6,"bound skill near end");
            waitFor(()->player.playing()&&player.bar().getValue()<=3,"bound skill loops");
            edt(()->{player.options(false,false);if(player.playing())player.play().doClick();return null;});
            waitFor(()->!player.playing() && !(boolean)GamePreviewWorkbenchSmoke.field(game,"renderPending"),"settled paused skill");
            edt(()->{player.bar().setValue(player.bar().getMaximum());return null;});
            waitFor(()->bodySprite(game)==127,"seek away from the first skill frame");
            edt(()->{player.bar().setValue(1);return null;});
            waitFor(()->rendered(game)!=null&&rendered(game).milliseconds()==0&&bodySprite(game)==120,"bound skill first body sprite");
            edt(()->{player.bar().setValue(player.bar().getMaximum());return null;});
            waitFor(()->player.at(7,7)&&rendered(game)!=null&&rendered(game).milliseconds()==400&&bodySprite(game)==127,
                    "brick ends on the seventh pose at 400 ms");
            edt(()->{screenshot(window,output.resolve("skill-last.png"));rows.add("blockbuster\t"+player.label().getText()+"\t400 ms\tIMG #127");return null;});
            edt(()->{window.openEntry("skill/swordman/hardattack.skl");return null;});
            waitFor(()->current(game)!=null && current(game).boundSkill().equals("skill/swordman/hardattack.skl"),"normal Ghost Slash");
            edt(()->{game.seekMilliseconds(150);return null;});
            waitFor(()->rendered(game)!=null && rendered(game).milliseconds()==150
                    && rendered(game).draws().stream().filter(d->d.label().matches("hardattack[12]")).count()==2,
                    "both Ghost Slash arcs at 150 ms");
            edt(()->{screenshot(window,output.resolve("ghost-slash-150.png"));return null;});
            rows.add("鬼斩\t150 ms\t两层刀光");

            for(boolean boss:List.of(true,false)){
                String mob=boss?"monster/new_golem/platany.mob":"monster/golem/goldgolem.mob";
                String animation=boss?"animation_platany":"animation_goldgolem";
                int bodyFrame=boss?2:4; // Both cases use the same elapsed 300 ms.
                var expected=goldGolemAnimations(boss,"move.ani");
                edt(()->{window.openEntry(mob);return null;});
                Predicate<Object> move=x->x instanceof CompositionChoice c && c.tag().equals("move motion")
                        && c.reference().equalsIgnoreCase(animation+"/move.ani");
                waitFor(()->hasBody(preview,animation+"/stay.ani") && !refresh.isRunning()
                        && components(preview,JComboBox.class).stream().anyMatch(combo->tryChoose(combo,move)),
                        "select movement for "+mob);
                waitFor(()->hasBody(preview,animation+"/move.ani"),"movement ready for "+mob);
                edt(()->{ui.options(false,false);if(ui.playing())ui.play().doClick();ui.bar().setValue(bodyFrame);return null;});
                waitFor(()->preview.renderedScene()!=null && preview.renderedScene().milliseconds()==300
                        && preview.renderedScene().activeFrames().size()==expected.size()
                        && expected.stream().allMatch(ani->preview.renderedScene().activeFrames().entrySet().stream()
                                .anyMatch(e->e.getKey().endsWith(":"+ani) && e.getValue()==bodyFrame-1)),
                        "native motion and attachment sources for "+mob);
                edt(()->{screenshot(window,output.resolve(boss?"platany-3001-300ms.png":"gold-golem-35-300ms.png"));return null;});
                rows.add(mob+"\t300 ms\t"+expected);
            }
            edt(()->{window.openEntry("monster/goblin/bombkagelland.mob");return null;});
            waitFor(()->hasBody(preview,"animation_bombkagel/stay.ani")
                    && preview.renderedScene().draws().stream().filter(d->d.layer()!=null
                        && d.layer().path().startsWith("equipment/monster/goblin/skycastle/")).count()==5,
                    "ground Bomb Kagel's five visible equipment layers");
            edt(()->{screenshot(window,output.resolve("bomb-kagel-64.png"));return null;});
            rows.add("monster/goblin/bombkagelland.mob\t1/1\tbody and five equipped layers");

            edt(()->{window.openEntry("monster/wraith/wraithlilith.mob");return null;});
            Predicate<Object> fireFlower=x->x instanceof CompositionChoice c && c.tag().equals("attack motion") && c.ordinal()==5;
            waitFor(()->hasBody(preview,"wraithlilithani/stay.ani") && !refresh.isRunning()
                    && components(preview,JComboBox.class).stream().anyMatch(combo->tryChoose(combo,fireFlower)), "select Lilith FireFlower");
            waitFor(()->hasBody(preview,"wraithlilithani/fireflower.ani") && preview.renderedScene().milliseconds()==0
                    && preview.renderedScene().draws().stream().anyMatch(d->d.layer()!=null
                        && d.layer().path().endsWith("/ef_glow.ani")), "visible Lilith FireFlower glow at 0 ms");
            edt(()->{screenshot(window,output.resolve("lilith-50077-fireflower.png"));return null;});
            rows.add("monster/wraith/wraithlilith.mob\tattack[5] frame 1 at 0 ms\tEF_Glow");

            edt(()->{window.openEntry("monster/lotus/lotus.mob");return null;});
            waitFor(()->hasBody(preview,"lotusani/stay.ani") && ui.at(1,4)
                    && preview.renderedScene().draws().stream().filter(d->d.layer()!=null
                        && d.layer().path().startsWith("monster/lotus/lotusani/")).count()==9,
                    "Lotus nest and four tentacles at the start of its idle cycle");
            edt(()->{screenshot(window,output.resolve("lotus-3002-idle.png"));ui.bar().setValue(2);return null;});
            waitFor(()->ui.at(2,4) && preview.renderedScene().milliseconds()==100
                    && preview.renderedScene().draws().stream().filter(d->d.layer()!=null
                        && d.layer().path().matches(".*/leg[1-4]ready\\.ani") && d.layer().frameIndex()==1).count()==4,
                    "Lotus tentacles on the second composed frame");
            rows.add("monster/lotus/lotus.mob\twait 1/4 and 2/4\tfive nest layers and four moving tentacles");

            edt(()->{window.openEntry("monster/starfish/starfishking.mob");return null;});
            Predicate<Object> rolling=x->x instanceof CompositionChoice c && c.tag().equals("attack motion") && c.ordinal()==5
                    && c.reference().endsWith("CrazyLandRollingReady.ani");
            waitFor(()->!refresh.isRunning() && components(preview,JComboBox.class).stream().anyMatch(combo->tryChoose(combo,rolling)),
                    "select StarFishKing rolling attack");
            waitFor(()->ui.at(1,170) && hasBody(preview,"greatanimation/crazylandrollingready.ani"),"charge starts on the first body");
            edt(()->{ui.bar().setValue(28);return null;});
            waitFor(()->ui.at(28,170) && preview.renderedScene().milliseconds()==2000
                    && preview.renderedScene().draws().stream().anyMatch(d->d.layer()!=null && d.layer().frameIndex()==0
                        && d.layer().path().endsWith("/crazylandrollingdoing.ani")),
                    "first frame of the rolling ANI after the two second charge");
            edt(()->{screenshot(window,output.resolve("starfish-251-roll-2000ms.png"));return null;});
            rows.add("monster/starfish/starfishking.mob\tattack[5] 28/170 at 2000 ms\trolling ANI frame 1");
            edt(()->{window.openEntry("monster/nugol/nugol.mob");return null;});
            Predicate<Object> spines=x->x instanceof CompositionChoice c && c.tag().equals("attack motion") && c.ordinal()==1
                    && c.reference().equalsIgnoreCase("Nugol_Animation/SpineOut.ani");
            waitFor(()->!refresh.isRunning() && components(preview,JComboBox.class).stream().anyMatch(combo->tryChoose(combo,spines)),
                    "select the adult Nugol spine attack");
            waitFor(()->ui.at(1,48) && hasBody(preview,"/spineout.ani"),"Nugol extends its spines");
            edt(()->{ui.bar().setValue(6);return null;});
            waitFor(()->ui.at(6,48) && preview.renderedScene().milliseconds()==820 && hasBody(preview,"/spinespin.ani")
                    && preview.renderedScene().draws().stream().anyMatch(d->d.layer()!=null && d.layer().path().endsWith("/spinespinbackground.ani")),
                    "Nugol spin and attached effect at 820 ms");
            edt(()->{screenshot(window,output.resolve("nugol-1084-spin-820ms.png"));ui.bar().setValue(44);return null;});
            waitFor(()->ui.at(44,48) && preview.renderedScene().milliseconds()==3820 && hasBody(preview,"/spinein.ani")
                    && preview.renderedScene().draws().stream().noneMatch(d->d.layer()!=null && d.layer().path().endsWith("/spinespinbackground.ani")),
                    "Nugol retracts its spines and releases the effect at 3820 ms");
            rows.add("monster/nugol/nugol.mob\tattack[1] 6/48 at 820 ms and 44/48 at 3820 ms\tspin effect lifetime");
            edt(()->{window.openEntry("map/2ndbackbone/b4001.map");return null;});
            waitFor(()->preview.renderedScene()!=null && preview.renderedScene().entities().stream()
                    .map(e->e.info()).anyMatch(e->e.spawn().id()==3002 && e.animations().size()==10)
                    && preview.renderedScene().draws().stream().filter(d->d.prepared().source().img().startsWith("sprite/monster/lotus/")).count()>=9,
                    "Lotus composition loaded from a real Second Spine room");
            rows.add("map/2ndbackbone/b4001.map\t3002\tnest and tentacles present");
            edt(()->{window.openEntry("map/ocean/b2401.map");return null;});
            for(int id:List.of(3001,35)){
                var expected=goldGolemAnimations(id==3001,"stay.ani");
                waitFor(()->preview.renderedScene()!=null && preview.renderedScene().entities().stream()
                        .map(e->e.info()).anyMatch(e->e.spawn().kind()==EntityScript.Kind.MONSTER
                                && e.spawn().id()==id && e.animations().size()==expected.size() && expected.containsAll(e.animations())),
                        "map/ocean/b2401.map golem "+id);
                rows.add("map/ocean/b2401.map\t"+id+"\t"+expected);
            }
            edt(()->{screenshot(window,output.resolve("b2401-golems.png"));return null;});
            Files.write(output.resolve("frame-playback.tsv"),rows);
        } catch (Exception | AssertionError e) {
            edt(()->{screenshot(window,output.resolve("failure.png"));return null;});throw e;
        } finally {
            ResourceDesignSmoke.close(window);
        }
    }

    private static List<String> goldGolemAnimations(boolean boss,String motion){
        if(boss)return List.of("monster/new_golem/animation_platany/"+motion,
                "equipment/monster/golem/light/pl_lightanimation/"+motion);
        String gear="equipment/monster/golem/gd/";
        return List.of("monster/golem/animation_goldgolem/"+motion,gear+"stheadanimation/"+motion,
                gear+"stleftarmanimation/"+motion,gear+"strightarmanimation/"+motion,gear+"stleganimation/"+motion);
    }

    private static void choose(Container panel,Predicate<Object> match){
        for(var combo:components(panel,JComboBox.class))if(tryChoose(combo,match))return;
        throw new AssertionError("Missing action in "+panel.getName());
    }
    private static void choose(JComboBox<?> combo,Predicate<Object> match){
        if(!tryChoose(combo,match))throw new AssertionError("Missing action in "+combo.getName());
    }
    private static boolean tryChoose(JComboBox<?> combo,Predicate<Object> match){
        for(int i=0;i<combo.getItemCount();i++)if(match.test(combo.getItemAt(i))){combo.setSelectedIndex(i);return true;}
        return false;
    }
    private static boolean hasBody(ResourcePreviewPanel panel,String suffix){
        return panel.renderedScene()!=null&&panel.renderedScene().activeFrames().keySet().stream().anyMatch(s->s.endsWith(suffix));
    }
    private static int sceneFrame(ResourcePreviewPanel panel){
        if(panel.renderedScene()==null)return -1;
        return panel.renderedScene().activeFrames().entrySet().stream().filter(e->e.getKey().endsWith(ATTACK))
                .mapToInt(java.util.Map.Entry::getValue).findFirst().orElse(-1);
    }
    private static int bodySprite(GamePreviewPanel panel){
        if(rendered(panel)==null)return -1;
        return rendered(panel).draws().stream().filter(d->d.label().equals("body"))
                .mapToInt(d->d.prepared().source().requestedFrame()).findFirst().orElse(-1);
    }
    private static void waitFor(BooleanSupplier condition,String description)throws Exception{
        try{await(condition);}catch(AssertionError timeout){throw new AssertionError(description,timeout);}
    }
}
