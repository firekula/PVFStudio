package studio.pvf.intellij;

import studio.pvf.preview.AnimationLayer;
import studio.pvf.preview.GameScript;
import studio.pvf.workspace.PvfWorkspace;
import javax.swing.*;
import java.awt.Container;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static studio.pvf.intellij.TabWorkbenchSmoke.*;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.current;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.field;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.rendered;
import static studio.pvf.intellij.VisualDungeonWorkbenchSmoke.named;

/** Read-only ACT1 UI check. The caller supplies its own archive and matching image packs. */
final class ContentLibrarySmoke {
    private static final String SKILL="skill/fighter/aimvitalpoint.skl",SAMPLE="sample/skillsample.skl",
            ITEM="equipment/character/common/amulet/brch_crystal.equ";
    private final Path output;
    private final PvfStudioFrame frame;
    private final StudioNavigator library;
    private final ResourcePreviewPanel preview;
    private final GamePreviewPanel game;
    private final EditorTabs tabs;
    private final JList<?> contents;
    private final StringBuilder proof=new StringBuilder();
    private ContentLibrarySmoke(Path archive,Path output){
        this.output=output;
        frame=new PvfStudioFrame(output.resolve("workspaces"),false);
        frame.setAutoRequestFocus(false);frame.setSize(1280,820);frame.setLocation(-4800,0);frame.setVisible(true);
        preview=(ResourcePreviewPanel)field(frame,"preview");
        game=(GamePreviewPanel)field(frame,"gamePreview");
        library=(StudioNavigator)field(frame,"navigator");
        tabs=components(frame,EditorTabs.class).getFirst();
        contents=named(library,"studio-content-list",JList.class);
        frame.openArchive(archive);
    }
    static void run(Path archive,Path output)throws Exception{
        var test=edt(()->new ContentLibrarySmoke(archive,output));
        try{
            test.exercise();
        }catch(Throwable failure){
            Files.writeString(output.resolve("failure.txt"),test.proof+"\n"+failure+"\n"+java.util.Arrays.toString(failure.getStackTrace()));
            edt(()->{test.capture("failure");return null;});
            throw failure;
        }finally{
            edt(()->{test.frame.dispatchEvent(new WindowEvent(test.frame,WindowEvent.WINDOW_CLOSING));return null;});
            await(()->!test.frame.isDisplayable());
        }
        Files.writeString(output.resolve("verified.txt"),test.proof+"PVF_STUDIO_CONTENT_OK\n");
    }
    private void capture(String name)throws Exception{
        frame.validate();screenshot(frame,output.resolve(name+".png"));
    }
    private boolean ready(){return !(boolean)field(frame,"busy");}
    private boolean selected(String path){
        return ready()&&tabs.getSelectedIndex()>=0&&tabs.getToolTipTextAt(tabs.getSelectedIndex()).startsWith(path+" [");
    }
    private String heading(){return named((Container)tabs.getSelectedComponent(),"studio-content-title",JLabel.class).getText();}
    private void page(String title){
        var inspector=named(game,"game-inspector",JTabbedPane.class);
        inspector.setSelectedIndex(inspector.indexOfTab(title));frame.validate();
    }
    private void click(String name){
        var button=named(game,name,AbstractButton.class);
        check(button.isEnabled()&&button.isShowing(),"Unavailable "+name);
        button.doClick(0);frame.validate();
    }
    private static void rowClick(JList<?> list,int row){
        var rect=list.getCellBounds(row,row);
        list.dispatchEvent(new MouseEvent(list,MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,
                rect.x+32,rect.y+rect.height/2,1,false,MouseEvent.BUTTON1));
    }
    private void select(String path,StudioContents.Kind category,String name,boolean art)throws Exception{
        int index=edt(()->{
            library.browse(category);
            for(int i=0;i<contents.getModel().getSize();i++){
                if(path.equals(contents.getModel().getElementAt(i))){
                    contents.ensureIndexIsVisible(i);return i;
                }
            }
            throw new AssertionError("Missing "+path);
        });
        await(()->library.item(path).title().equals(name)&&(!art||library.image(path)!=null));
        edt(()->{
            if(art){
                var ref=library.item(path).image();
                var sprite=preview.resources().sprite(ref.path(),ref.index());
                var expected=ContentImages.thumbnail(sprite.image(),34);
                var actual=(ImageIcon)library.image(path);
                check(pixels(expected).length>0&&java.util.Arrays.equals(pixels(expected),pixels(actual)),"Wrong library icon "+path);
                proof.append(path).append("  ").append(name).append("  ").append(ref.path()).append(" #").append(ref.index()).append('\n');
            }
            rowClick(contents,index);return null;
        });
        await(()->selected(path)&&game.isShowing()&&current(game)!=null&&heading().equals(name));
        edt(()->{
            check(path.equals(contents.getModel().getElementAt(index))&&contents.getSelectedIndex()==index,"Selection reordered the list");
            check(name.equals(library.item(path).title()),"Unstable selected item");
            return null;
        });
    }
    private static int[] pixels(ImageIcon icon){
        BufferedImage img=(BufferedImage)icon.getImage();
        return img.getRGB(0,0,img.getWidth(),img.getHeight(),null,0,img.getWidth());
    }
    private void exercise()throws Exception{
        await(()->ready()&&library.item(SKILL)!=null);
        var workspace=edt(()->(PvfWorkspace)field(frame,"workspace"));
        var paths=workspace.paths();
        check(paths.containsAll(Set.of(SKILL,SAMPLE,ITEM)),"Requires a matching ACT1 sample");
        edt(()->{
            check(contents.getModel().getSize()==paths.size(),"Content omitted archive files");
            check(named(library,"studio-category",JComboBox.class).getItemCount()>=15,"Missing categories");
            check(library.item(SAMPLE).kind()==StudioContents.Kind.SAMPLE,"Authoring sample in live skills");
            proof.append("All entries ").append(paths.size()).append('\n');
            Path packs=Path.of(System.getProperty("pvf.preview.npk"));
            if(!packs.equals(workspace.archive().sourcePath().getParent().resolve("ImagePacks2")))preview.scan(packs);
            return null;
        });
        await(()->preview.resources()!=null);
        await(()->library.image(String.valueOf(contents.getModel().getElementAt(0)))!=null);
        await(()->StudioContents.SHORTCUTS.stream().allMatch(kind->named(frame,
                "studio-browse-"+kind.name().toLowerCase(java.util.Locale.ROOT),JButton.class).getIcon()!=null));
        edt(()->{capture("library");return null;});
        verifyThumbnail("dungeon/act1/grakkarak.dgn",StudioContents.Kind.DUNGEON,"dungeons");
        verifyThumbnail("map/mirkwoodfrost/b1401.map",StudioContents.Kind.MAP,"maps");
        verifyThumbnail("npc/mintai.npc",StudioContents.Kind.NPC,"npcs");
        verifyThumbnail("monster/magma/goliath.mob",StudioContents.Kind.MONSTER,"monsters");
        select(SKILL,StudioContents.Kind.SKILL,"弱点感知",true);
        await(()->rendered(game)!=null&&current(game).frameCount()>=17);
        edt(()->{
            var ref=library.item(SKILL).image();
            check(ref.index()==82&&GameScript.normalize(ref.path()).equals("character/fighter/effect/skillicon.img"),"Wrong skill icon coordinates");
            check(contents.getModel().getSize()==paths.stream().filter(p->p.endsWith(".skl")&&!p.startsWith("sample/")).count(),"Truncated category");
            named(game,"game-timeline",JSlider.class).setValue(17);return null;
        });
        await(()->game.layerBookmark()!=null&&game.layerBookmark().frame()==16);
        edt(()->{
            capture("skill");
            page("游戏说明");capture("skill-info");
            var info=named(game,"game-item-info",GameTooltipPanel.class);
            check(info.item().tooltip().lines().stream().anyMatch(line->line.left().contains("操作指令：↑→")),"Incorrect command");
            var canvas=named(game,"game-canvas",JPanel.class);
            int x=canvas.getWidth()/2,y=canvas.getHeight()/2;
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_PRESSED,1,MouseEvent.BUTTON1_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_DRAGGED,2,MouseEvent.BUTTON1_DOWN_MASK,x+54,y-66,0,false,MouseEvent.NOBUTTON));
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_RELEASED,3,0,x+54,y-66,1,false,MouseEvent.BUTTON1));
            check((double)field(canvas,"panY")==-66&&(double)field(canvas,"panX")==54,"Drag did not change view");
            capture("skill-pan");
            canvas.dispatchEvent(new MouseWheelEvent(canvas,MouseEvent.MOUSE_WHEEL,4,0,x+54,y-66,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,3,3));
            check((double)field(canvas,"freeZoom")>0,"Wheel zoom not applied");
            capture("skill-zoom");
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_CLICKED,5,0,x,y,2,false,MouseEvent.BUTTON1));
            check((double)field(canvas,"freeZoom")==0&&(double)field(canvas,"panY")==0,"Reset failed");
            proof.append("Skill frame 17, description, pan, zoom, reset\n");
            page("资源");click("game-resource-layers");return null;
        });
        layerJump();
        select(ITEM,StudioContents.Kind.EQUIPMENT,"不使用",true);
        edt(()->{
            check(library.item(ITEM).subtitle().contains("Crystal Brooch"),"Duplicate placeholder names require their alias");
            page("游戏说明");capture("item-info");page("资源");click("game-resource-files");return null;
        });
        var browser=edt(()->named(game,"game-resource-details",GameResourcePanel.class));
        await(()->!((java.util.Map<?,?>)field(browser,"images")).isEmpty());
        edt(()->{capture("item-files");return null;});
        select(SAMPLE,StudioContents.Kind.SAMPLE,"Big Fish Punch",false);
        edt(()->{
            check(library.image(SAMPLE)==null,"An unavailable sample image must not inherit the prior item's icon");
            page("游戏说明");
            var info=named(game,"game-item-info",GameTooltipPanel.class);
            check(info.item().name().equals("어류겐"),"Incorrect source name or charset");
            String required=info.item().explanation()+info.item().name()+"→ ← ⓩ";
            required.codePoints().filter(c->!Character.isWhitespace(c)).forEach(c->
                    check(GameTooltipPanel.glyphFont(info.getFont(),c).canDisplay(c),"Font missing U+"+Integer.toHexString(c)));
            capture("sample-info");frame.setSize(1024,720);return null;
        });
        edt(()->{capture("sample-small");page("资源");return null;});
        await(()->!((java.util.Map<?,?>)field(browser,"images")).isEmpty());
        edt(()->{
            capture("sample-files");
            proof.append("Korean source retained, English title, supported font coverage\n");
            library.browse(null);named(library,"studio-search",JTextField.class).setText("#39 弱点感知");return null;
        });
        await(()->contents.getModel().getSize()==1&&SKILL.equals(contents.getModel().getElementAt(0)));
        edt(()->{capture("exact-search");return null;});
        long start=System.nanoTime();
        edt(()->{named(library,"studio-search",JTextField.class).setText("Crystal Brooch");return null;});
        await(()->((String)field(library,"query")).equals("Crystal Brooch")
                &&((java.util.Deque<?>)field(library,"scan")).isEmpty()&&!(boolean)field(library,"reading"));
        edt(()->{
            boolean found=false;
            for(int i=0;i<contents.getModel().getSize();i++)if(ITEM.equals(contents.getModel().getElementAt(i)))found=true;
            check(found,"Alternate name did not match");
            proof.append("Full-text name lookup (ms) ").append((System.nanoTime()-start)/1_000_000).append('\n');
            capture("alias-search");return null;
        });
        equipmentColors();
        mediaEditors();
        otherEditors();
        roomPlacement();
        characterAndTown();
        content27();
        check(workspace.dirtyPaths().isEmpty(),"Preview dirtied the archive");
        workspace.archive().verifyUnchanged();
        proof.append("Name and ID search, original verified, no staged entries\n");
    }
    @SuppressWarnings("unchecked")
    private int rowColor(String path,int row,boolean selected){
        var list=(JList<String>)contents;
        var cell=(Container)list.getCellRenderer().getListCellRendererComponent(list,path,row,selected,false);
        var item=library.item(path);
        var label=components(cell,JLabel.class).stream().filter(l->item.title().equals(l.getText())).findFirst().orElseThrow();
        return label.getForeground().getRGB()&0xffffff;
    }
    private void equipmentColors()throws Exception{
        edt(()->{
            frame.setSize(1280,820);
            library.browse(StudioContents.Kind.EQUIPMENT);
            var rows=new StringBuilder("path\trgb\n");
            for(int i=0;i<contents.getModel().getSize();i++){
                var path=(String)contents.getModel().getElementAt(i);
                int rgb=rowColor(path,i,false);
                check(rowColor(path,i,true)==rgb,"Selection replaced the item color "+path);
                rows.append(path).append('\t').append(String.format("%06x",rgb)).append('\n');
            }
            Files.writeString(output.resolve("equipment-colors.tsv"),rows.toString());
            proof.append("Equipment rows checked in both states ").append(contents.getModel().getSize()).append('\n');
            return null;
        });
        checkEquipment("equipment/character/common/jacket/cloth/coat_windy.equ","梵风衣",0xff00f0,"item-grade-unique");
        checkEquipment("equipment/character/common/amulet/lgcy_bneck_fate.equ","传承 : 神圣的斗魔命运胸坠",0x78ff1e,"item-grade-set");
    }
    private void checkEquipment(String path,String name,int expected,String image)throws Exception{
        select(path,StudioContents.Kind.EQUIPMENT,name,true);
        edt(()->{
            page("游戏说明");
            var title=named(active(),"studio-content-title",JLabel.class);
            var info=named(game,"game-item-info",GameTooltipPanel.class);
            check(rowColor(path,contents.getSelectedIndex(),true)==expected
                    &&(title.getForeground().getRGB()&0xffffff)==expected&&info.item().nameRgb()==expected,
                    "Catalog, title and game description must match "+path);
            capture(image);return null;
        });
    }
    private static java.awt.Point visiblePoint(SceneCanvas canvas,RoomMapEdit.Target target,studio.pvf.sceneedit.MapEntry entry){
        var hit=new SceneHitIndex(target.document(),canvas.displayedScene());
        var shift=canvas.placements.shift(entry.id());
        var origin=point(canvas,entry.x()+shift.x(),entry.y()+shift.y());
        for(int y=-10;y<=6;y+=2)for(int x=-5;x<=5;x++){
            var p=new java.awt.Point(origin.x+x,origin.y+y);
            var hits=hit.hits(canvas,p);
            if(!hits.isEmpty()&&entry.id().equals(hits.getFirst()))return p;
        }
        throw new AssertionError("No visible hit on "+entry.id()+" at "+origin);
    }
    private static int coordinate(DungeonEditorPanel panel,String axis){
        var field=named(panel,"room-"+axis,JTextField.class);
        check(field.isShowing()&&field.isEnabled(),"Unavailable coordinate "+axis);
        return Integer.parseInt(field.getText());
    }
    private void roomPlacement()throws Exception{
        String dgn="dungeon/act1/grakkarak.dgn";
        edt(()->{library.browse(StudioContents.Kind.DUNGEON);frame.openEntry(dgn);return null;});
        await(()->selected(dgn)&&components(active(),DungeonEditorPanel.class).stream()
                .anyMatch(d->d.isShowing()&&field(d,"model")!=null));
        var panel=edt(()->components(active(),DungeonEditorPanel.class).getFirst());
        var canvas=edt(()->components(preview,ResourcePreviewPanel.Canvas.class).getFirst());
        edt(()->{panel.selectRoom(new studio.pvf.preview.DungeonScript.Position(1,2));return null;});
        var maps=edt(()->named(panel,"dgn-preview-map",JComboBox.class));
        await(()->{
            for(int i=0;i<maps.getItemCount();i++)if(Integer.valueOf(1003).equals(maps.getItemAt(i)))return true;
            return false;
        });
        edt(()->{maps.setSelectedItem(1003);return null;});
        await(()->canvas.isShowing()&&canvas.scene!=null&&canvas.interaction!=null&&"map/grakkarak/s1003.map".equals(canvas.sceneSourcePath));
        edt(()->{
            if(!named(panel,"room-inspector",RoomObjectDetails.class).isShowing())named(panel,"room-details",JButton.class).doClick(0);
            if(!(boolean)field(preview,"playing"))named(panel,"resource-play",AbstractButton.class).doClick(0);
            capture("room-grass");return null;
        });
        try{
            var target=edt(()->(RoomMapEdit.Target)field(panel.roomEditor(),"target"));
            var grass=target.document().entries().stream().filter(e->e.definitionId()==249).toList();
            var first=grass.stream().filter(e->e.x()==574&&e.y()==244).findFirst().orElseThrow();
            var second=grass.stream().filter(e->e.x()==219&&e.y()==176).findFirst().orElseThrow();
            long released=edt(()->{
                var from=point(canvas,574,244);
                var to=point(canvas,412,234);
                gesture(canvas,visiblePoint(canvas,target,first),to.x-from.x,to.y-from.y);
                capture("room-moved");
                check(canvas.interaction!=null&&Math.abs(coordinate(panel,"x")-412)<=2,"Drag reverted on release");
                return canvas.scene.milliseconds();
            });
            await(()->canvas.scene!=null&&canvas.scene.milliseconds()>=released+250);
            edt(()->{
                capture("room-playback");
                proof.append("Map replay after drag (ms) ").append(canvas.scene.milliseconds()-released).append('\n');
                int x=coordinate(panel,"x"),y=coordinate(panel,"y");
                var name=named(panel,"room-object-name",JLabel.class);
                var path=named(panel,"room-object-resource",JTextArea.class);
                check(canvas.interaction!=null&&Math.abs(x-412)<=2&&Math.abs(y-234)<=2&&coordinate(panel,"z")==0,
                        "Lost dragged placement on release "+x+","+y);
                check(name.isShowing()&&"大型草".equals(name.getText())&&path.isShowing()&&path.getText().endsWith("largegrassgrakkarak.obj"),
                        "Missing object details "+name.getText()+" "+path.getText());
                check(named(panel,"room-object-original",JLabel.class).getText().contains("574"),"Missing original position");
                var source=canvas.scene.draws().stream().filter(d->first.id().equals(SceneHitIndex.id(d.source()))).findFirst().orElseThrow();
                var shown=canvas.displayedScene().draws().stream().filter(d->first.id().equals(SceneHitIndex.id(d.source()))).findFirst().orElseThrow();
                check(shown.x()-source.x()==x-574&&shown.y()-source.y()==y-244,"Draw and fields disagree after release");
                var other=canvas.scene.draws().stream().filter(d->second.id().equals(SceneHitIndex.id(d.source()))).findFirst().orElseThrow();
                check(canvas.displayedScene().draws().contains(other),"Different instance of 249 shifted during playback");
                gesture(canvas,visiblePoint(canvas,target,second),0,0);
                int otherX=coordinate(panel,"x"),otherY=coordinate(panel,"y");
                check(otherX==219&&otherY==176&&named(panel,"room-proposal",JLabel.class).isShowing(),"Same-id selection stuck");
                capture("room-reselect");
                gesture(canvas,visiblePoint(canvas,target,first),0,0);
                check(coordinate(panel,"x")==x&&coordinate(panel,"y")==y,"Moved object no longer selectable at its new location");
                capture("room-return");
                frame.setSize(1024,720);
                Files.writeString(output.resolve("room-placement.tsv"),
                        "map\tresource\tid\tname\toldX\toldY\tnewX\tnewY\totherX\totherY\n"+
                        target.path()+"\t"+path.getText()+"\t249\t"+name.getText()+"\t574\t244\t"+x+"\t"+y+"\t"+otherX+"\t"+otherY+"\n");
                return null;
            });
            edt(()->{
                capture("room-narrow");
                check(named(panel,"room-only",JButton.class).isShowing()&&named(panel,"room-cancel",JButton.class).isShowing(),
                        "Scope choice unavailable in narrow window");
                var details=named(panel,"room-details",JButton.class);
                var inspector=named(panel,"room-inspector",RoomObjectDetails.class);
                if(inspector.isShowing())details.doClick(0);
                frame.validate();
                check(!inspector.isShowing()&&details.isEnabled(),"Cannot hide inspector");
                details.doClick(0);frame.validate();
                check(inspector.isShowing()&&canvas.interaction!=null,"Lost interaction reopening the inspector");
                canvas.getActionMap().get("cancel-gesture").actionPerformed(null);
                check(panel.finishEditing()&&coordinate(panel,"x")==574&&coordinate(panel,"y")==244
                        &&canvas.displayedScene()==canvas.scene,"Cancel did not restore native position");
                frame.setSize(1280,820);return null;
            });
            edt(()->{
                capture("room-cancelled");
                var rows=named(panel,"room-object-list",JList.class);
                check(rows.isShowing(),"No hierarchy");
                for(int i=0;i<rows.getModel().getSize();i++){
                    var entry=(studio.pvf.sceneedit.MapEntry)rows.getModel().getElementAt(i);
                    if(entry.type()==studio.pvf.sceneedit.MapEntry.Type.MONSTER&&entry.definitionId()==5001){
                        rows.setSelectedIndex(i);
                        check(named(panel,"room-property-level",JTextField.class).getText().equals("12"),"Monster level");
                        capture("room-monster");
                    }
                    if(entry.type()!=studio.pvf.sceneedit.MapEntry.Type.GATE||entry.id().recordOrdinal()>1)continue;
                    int side=entry.id().recordOrdinal();
                    var draw=canvas.scene.draws().stream().filter(d->entry.id().equals(SceneHitIndex.id(d.source()))).findFirst().orElseThrow();
                    gesture(canvas,visiblePoint(canvas,target,entry),side==0?20:-20,3);
                    check(rows.getSelectedIndex()==i&&coordinate(panel,"x")!=entry.x(),"Gate not picked");
                    check(canvas.displayedScene().draws().stream().anyMatch(d->entry.id().equals(SceneHitIndex.id(d.source()))&&d.x()!=draw.x()),"Wall graphics unmoved");
                    capture("room-side-"+side);
                    check(panel.roomEditor().history(false)&&coordinate(panel,"x")==entry.x(),"Gate undo");
                }
                gesture(canvas,visiblePoint(canvas,target,first),0,0);
                var link=named(panel,"room-object-resource",JTextArea.class);
                check(link.isEnabled()&&link.getText().endsWith("largegrassgrakkarak.obj"),"Resource link unavailable");
                link.dispatchEvent(new MouseEvent(link,MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,4,4,1,false,MouseEvent.BUTTON1));
                return null;
            });
            await(()->selected("passiveobject/mapobject/breakableobject/largegrassgrakkarak.obj"));
            edt(()->{capture("room-linked-resource");return null;});
            proof.append("Grakkarak (1,2) map 1003, object 249, moved, selected another instance, returned, cancelled\n");
        }finally{
            edt(()->{
                var cancel=named(panel,"room-cancel",JButton.class);
                if(cancel.isShowing())cancel.doClick(0);
                return null;
            });
        }
    }
    private Container active(){return (Container)tabs.getSelectedComponent();}
    private void checkAttack(String actor,int slot,String motion,int ms,String shot)throws Exception{
        openMedia("monster/cosmofiend/"+actor+".mob");
        await(()->preview.renderedScene()!=null);
        edt(()->{
            var refs=(JComboBox<?>)field(preview,"references");
            for(int i=0;i<refs.getItemCount();i++){
                if(refs.getItemAt(i) instanceof studio.pvf.preview.CompositionChoice c
                        &&c.tag().equals("attack motion")&&c.ordinal()==slot){
                    refs.setSelectedIndex(i);
                    return null;
                }
            }
            throw new AssertionError("No attack "+motion);
        });
        await(()->preview.renderedScene()!=null&&preview.renderedScene().activeFrames().keySet().stream()
                .anyMatch(k->k.endsWith("/"+motion+".ani")));
        edt(()->{preview.seekMilliseconds(ms);return null;});
        await(()->preview.renderedScene()!=null&&preview.renderedScene().milliseconds()==ms);
        edt(()->{
            var view=preview.renderedScene();
            check(view.draws().stream().anyMatch(d->d.layer()!=null && d.layer().path().contains(switch(shot){
                case "monster-summon" -> "/monsterflower/animation/stay.ani";
                case "monster-cloud" -> "/cloud_loop.ani";
                default -> "/fireballloop.ani";
            })),"Missing attack layer "+shot+" "+view.warnings());
            capture(shot);return null;
        });
    }

    private BattleDialog.Stage battleStage(){
        for(var window:frame.getOwnedWindows())
            if(window instanceof BattleDialog dialog&&dialog.isShowing())
                return components(dialog,BattleDialog.Stage.class).getFirst();
        return null;
    }
    private void captureBattle(String name)throws Exception{
        for(var window:frame.getOwnedWindows())if(window instanceof BattleDialog dialog&&dialog.isShowing()){
            screenshot(window,output.resolve(name+".png"));return;
        }
        throw new AssertionError("Battle dialog closed before "+name);
    }
    private void exerciseBattlePhases()throws Exception{
        edt(()->{
            BattleDialog dialog=null;
            for(var window:frame.getOwnedWindows())if(window instanceof BattleDialog open&&open.isShowing())dialog=open;
            check(dialog!=null,"Battle dialog not open");
            var opponents=(JComboBox<?>)field(dialog,"opponents");
            int selected=-1;
            for(int i=0;i<opponents.getItemCount();i++)
                if(opponents.getItemAt(i).toString().startsWith("#14 ")){selected=i;break;}
            check(selected>=0,"Opponent list missing #14 tauguard");
            opponents.setSelectedIndex(selected);
            var extra=(JCheckBox)field(dialog,"extra");
            if(!extra.isSelected())extra.doClick(0);
            ((JSlider)field(dialog,"speed")).setValue(4);
            return null;
        });
        try{
        await(()->{
            var stage=battleStage();
            if(stage==null||stage.frame==null)return false;
            var hero=stage.frame.poses().stream().filter(p->p.team()==0&&!p.label().isEmpty()).findFirst().orElse(null);
            return hero!=null&&hero.action().contains("Jump.ani")&&hero.z()>=599.9
                    &&stage.frame.poses().stream().filter(p->p.team()==1&&!p.label().isEmpty()).count()==2;
        });
        edt(()->{
            var stage=battleStage();var hero=stage.frame.poses().stream().filter(p->p.team()==0&&!p.label().isEmpty()).findFirst().orElseThrow();
            check(hero.z()<=600.01&&!hero.grounded()&&hero.frame()==2,"Unexpected hover pose "+hero.z()+" frame "+hero.frame());
            captureBattle("monster-battle-hover");
            proof.append("Battle extra guards=2\nBattle hover Z=").append(Math.round(hero.z()))
                    .append(" frame=").append(hero.frame()).append(" time=").append(stage.frame.time()).append('\n');
            return null;
        });
        final long[] landingTime={-1};
        final int[] attacksAtLanding={-1};
        await(()->{
            var stage=battleStage();
            if(stage==null||stage.frame==null)return false;
            var frame=stage.frame;
            var hero=frame.poses().stream().filter(p->p.team()==0&&!p.label().isEmpty()).findFirst().orElse(null);
            if(hero==null||!hero.grounded()||hero.z()!=0)return false;
            boolean impact=frame.poses().stream().anyMatch(p->p.action().startsWith("field:30495"));
            boolean cleared=frame.poses().stream().noneMatch(p->p.action().startsWith("field:30496"));
            if(impact&&cleared){landingTime[0]=frame.time();attacksAtLanding[0]=frame.attacks();return true;}
            return false;
        });
        edt(()->{
            captureBattle("monster-battle-landing");
            proof.append("Battle landing time=").append(landingTime[0]).append(" impact=30495 fallers cleared\n");
            return null;
        });
        final boolean[] heroReattacked={false},guardCountered={false};
        final long[] counterTime={-1},reattackTime={-1};
        final String[] reattackAction={""};
        await(()->{
            var stage=battleStage();
            if(stage==null||stage.frame==null||stage.frame.time()<=landingTime[0])return false;
            var frame=stage.frame;
            if(frame.attacks()>attacksAtLanding[0]){
                if(!heroReattacked[0]){
                    var action=frame.poses().stream().filter(
                            p->p.team()==0&&!p.label().isEmpty()&&p.action().contains("attack motion"))
                            .map(p->p.action()).findFirst().orElse(null);
                    if(action!=null){heroReattacked[0]=true;reattackTime[0]=frame.time();reattackAction[0]=action;}
                }
                if(!guardCountered[0]&&frame.poses().stream().anyMatch(
                        p->p.team()==1&&!p.label().isEmpty()&&p.action().contains("Attack1.ani"))){
                    guardCountered[0]=true;counterTime[0]=frame.time();
                }
            }
            return heroReattacked[0]&&guardCountered[0];
        });
        edt(()->{
            proof.append("Battle guard counter time=").append(counterTime[0]).append('\n');
            proof.append("Battle hero reattack time=").append(reattackTime[0]).append(" action=").append(reattackAction[0]).append('\n');
            return null;
        });
        }catch(Throwable failure){
            try{
                edt(()->{
                    BattleDialog dialog=null;
                    for(var window:frame.getOwnedWindows())if(window instanceof BattleDialog open&&open.isShowing())dialog=open;
                    if(dialog==null){proof.append("Battle diagnostics: dialog closed\n");return null;}
                    proof.append("Battle diagnostics stats=").append(((JLabel)field(dialog,"stats")).getText()).append('\n');
                    var stage=battleStage();
                    if(stage!=null&&stage.frame!=null){
                        proof.append("Battle diagnostics time=").append(stage.frame.time()).append(" attacks=").append(stage.frame.attacks())
                                .append(" hits=").append(stage.frame.hits()).append('\n');
                        for(var pose:stage.frame.poses())if(!pose.label().isEmpty())
                            proof.append("Battle diagnostics ").append(pose.team()).append(' ').append(pose.label()).append(' ')
                                    .append(pose.action()).append(" z=").append(Math.round(pose.z())).append('\n');
                        for(var line:stage.frame.log())proof.append("Battle log ").append(line).append('\n');
                    }
                    captureBattle("monster-battle-timeout");
                    return null;
                });
            }catch(Throwable ignored){}
            throw failure;
        }
    }

    private void openMedia(String path)throws Exception{
        edt(()->{frame.openEntry(path);return null;});
        await(()->selected(path)&&preview.isShowing()&&field(preview,"source") instanceof ResourcePreviewPanel.Source s&&s.path().equals(path));
        edt(()->{
            check(SwingUtilities.isDescendingFrom(preview,active()),"Detached preview "+path);
            check(named(active(),"studio-content-title",JLabel.class).isShowing(),"Missing editor heading "+path);
            return null;
        });
    }
    private boolean portraitReady(String id){
        var button=named(active(),id,JButton.class);
        var icon=button.getIcon();
        if(icon==null)return false;
        var image=new BufferedImage(icon.getIconWidth(),icon.getIconHeight(),BufferedImage.TYPE_INT_ARGB);
        var graphics=image.createGraphics();
        try{icon.paintIcon(button,graphics,0,0);}finally{graphics.dispose();}
        return !ContentImages.transparent(image);
    }
    private void content27()throws Exception{
        String item="stackable/ade_mana.stk";
        edt(()->{frame.openEntry(item);return null;});
        await(()->selected(item)&&components(game,ItemStage.class).stream().anyMatch(ItemStage::isShowing));
        edt(()->{page("游戏说明");capture("item-drop");return null;});
        for(String use:List.of("stackable/susia_beer.stk","stackable/throw/flask_oil1.stk")){
            edt(()->{frame.openEntry(use);return null;});
            await(()->selected(use)&&components(game,ItemStage.class).stream().anyMatch(ItemStage::isShowing)&&
                !((ItemStage.Data)field(field(game,"drop"),"data")).clips().isEmpty());
            edt(()->{((JButton)field(field(game,"drop"),"use")).doClick(0);return null;});
            Thread.sleep(190);
            edt(()->{capture(use.contains("throw")?"item-throw":"item-heal");return null;});
        }
        openMedia("npc/rothon.npc");
        await(()->named(active(),"npc-relations",JList.class).getModel().getSize()>3);
        edt(()->{named(active(),"npc-pages",JTabbedPane.class).setSelectedIndex(2);frame.validate();capture("npc-services");
            var links=named(active(),"npc-relations",JList.class);
            boolean goods=false;int first=-1;
            for(int i=0;i<links.getModel().getSize();i++){
                var entry=(NpcLinks.Link)links.getModel().getElementAt(i);
                if(entry.label().contains("商品"))goods=true;
                if(first<0&&entry.path().endsWith(".qst"))first=i;
            }
            check(goods&&first>=0,"NPC shop or quests missing");
            links.setSelectedIndex(first);return null;});
        await(()->ready()&&tabs.getToolTipTextAt(tabs.getSelectedIndex()).contains(".qst"));
        String hunt="quest/epic job/ms-2.qst";
        edt(()->{frame.openEntry(hunt);return null;});
        await(()->ready()&&selected(hunt)&&named(active(),"quest-giver",JButton.class).isEnabled());
        edt(()->{
            var rewards=named(active(),"resource-values",JTable.class);
            var label=(JLabel)rewards.prepareRenderer(rewards.getCellRenderer(0,1),0,1);
            check(label.getText().contains("#1089")&&!label.getText().contains("未解析"),"Missing item: "+label.getText());
            capture("quest-reward");
            var targets=named(active(),"quest-conditions",JTable.class);
            var pane=(JTabbedPane)SwingUtilities.getAncestorOfClass(JTabbedPane.class,targets);
            pane.setSelectedIndex(1);
            boolean monster=false;
            for(int r=0;r<targets.getRowCount();r++){
                var cell=(JLabel)targets.prepareRenderer(targets.getCellRenderer(r,2),r,2);
                if(cell.getText().contains("#711")&&!cell.getText().contains("未解析"))monster=true;
            }
            check(monster,"Missing monster");
            capture("quest-target");
            pane.setSelectedIndex(2);
            var setup=named(active(),"quest-setup",JTable.class);
            check(setup.editCellAt(0,2)&&setup.getEditorComponent() instanceof JComboBox,"Missing grade choices");
            setup.getCellEditor().cancelCellEditing();
            capture("quest-options");
            return null;
        });
        openMedia("character/gunner/effect/particle/flamethrower.ptl");
        await(()->preview.renderedScene()!=null&&preview.renderedScene().emitterCount()>0);
        edt(()->{preview.seekMilliseconds(2303);return null;});
        await(()->preview.renderedScene()!=null&&preview.renderedScene().milliseconds()==2303&&preview.renderedScene().particleCount()==30);
        edt(()->{capture("flame");return null;});
        openMedia("monster/bantu/bantuamazones.mob");
        await(()->preview.renderedScene()!=null);
        edt(()->{
            var refs=(JComboBox<?>)field(preview,"references");
            for(int i=0;i<refs.getItemCount();i++)if(refs.getItemAt(i) instanceof studio.pvf.preview.CompositionChoice c&&c.tag().equals("attack motion")&&c.ordinal()==3){refs.setSelectedIndex(i);break;}
            return null;
        });
        await(()->preview.renderedScene()!=null&&preview.renderedScene().activeFrames().keySet().stream().anyMatch(k->k.endsWith("/icebreath.ani")));
        for(int ms:new int[]{339,340,460}){
            edt(()->{preview.seekMilliseconds(ms);return null;});
            await(()->preview.renderedScene()!=null&&preview.renderedScene().milliseconds()==ms);
            edt(()->{
                var current=preview.renderedScene();
                boolean visible=current.draws().stream().anyMatch(d->d.prepared().source().img().toLowerCase(java.util.Locale.ROOT).contains("icebreath"));
                check(visible==(ms>=340),"ice trigger "+ms+" "+current.warnings());
                return null;
            });
        }
        edt(()->{capture("monster-projectile");return null;});
        checkAttack("overgrowth",1,"summonmonsterflower",720,"monster-summon");
        checkAttack("braze",3,"attack_fireball",1250,"monster-fireball");
        checkAttack("darksteel",3,"attack_shout_darkcloud",720,"monster-cloud");
        edt(()->{
            var button=named(preview,"monster-auto-battle",JButton.class);
            check(button.isShowing(),"No battle action");
            SwingUtilities.invokeLater(()->button.doClick(0));
            return null;
        });
        try{
            await(()->{
                for(var window:frame.getOwnedWindows())if(window instanceof BattleDialog dialog&&dialog.isShowing()){
                    var stage=components(dialog,BattleDialog.Stage.class).getFirst();
                    if(stage.frame!=null && stage.frame.attacks()>0 && stage.frame.time()>2000){
                        return true;
                    }
                }
                return false;
            });
            edt(()->{for(var window:frame.getOwnedWindows())if(window instanceof BattleDialog && window.isShowing())
                screenshot(window,output.resolve("monster-battle.png"));return null;});
            exerciseBattlePhases();
        }finally{
            edt(()->{for(var window:frame.getOwnedWindows())if(window instanceof BattleDialog)window.dispose();return null;});
        }
        String pet="creature/bronzepig/bronzepig.cre";
        edt(()->{frame.openEntry(pet);return null;});
        await(()->selected(pet)&&components(active(),ActorDesignPanel.class).stream().anyMatch(a->!a.strings.choices().isEmpty()));
        edt(()->{
            var table=named(active(),"resource-values",JTable.class);
            check(table.editCellAt(0,2)&&table.getEditorComponent() instanceof JComboBox<?> picker&&picker.getItemCount()>1,"Missing STR selector");
            capture("pet-name");table.getCellEditor().cancelCellEditing();return null;
        });
        String map="map/1stbackbone/b3801(2,2).map";
        edt(()->{frame.openEntry(map);return null;});
        await(()->selected(map)&&preview.renderedScene()!=null&&field(preview,"source") instanceof ResourcePreviewPanel.Source s&&s.path().equals(map));
        edt(()->{capture("backbone");return null;});
        String dgn="dungeon/act6/astraythief.dgn";
        edt(()->{frame.openEntry(dgn);return null;});
        var canvas=edt(()->components(preview,ResourcePreviewPanel.Canvas.class).getFirst());
        await(()->selected(dgn)&&canvas.scene!=null&&canvas.interaction!=null&&canvas.sceneSourcePath.contains("astraythief/"));
        var panel=edt(()->components(active(),DungeonEditorPanel.class).getFirst());
        var maps=edt(()->named(panel,"dgn-preview-map",JComboBox.class));
        edt(()->{panel.selectRoom(new studio.pvf.preview.DungeonScript.Position(3,0));return null;});
        await(()->canvas.scene!=null&&maps.getItemCount()>0);
        if(maps.getItemCount()==1){
            edt(()->{panel.selectRoom(new studio.pvf.preview.DungeonScript.Position(2,1));return null;});
            await(()->canvas.scene!=null&&canvas.sceneSourcePath.endsWith("/n6201.map"));
            edt(()->{canvas.panX=4000;canvas.panY=3000;canvas.freeZoom=2;panel.selectRoom(new studio.pvf.preview.DungeonScript.Position(3,0));return null;});
        }else{
        int alternate=edt(()->(Integer)maps.getItemAt(Integer.valueOf(6201).equals(maps.getItemAt(0))?1:0));
        edt(()->{maps.setSelectedItem(alternate);return null;});
        await(()->canvas.scene!=null&&canvas.sceneSourcePath.contains("astraythief/")&&!canvas.sceneSourcePath.endsWith("/s6201.map")&&Integer.valueOf(alternate).equals(maps.getSelectedItem()));
        edt(()->{canvas.panX=4000;canvas.panY=3000;canvas.freeZoom=2;maps.setSelectedItem(6201);return null;});
        }
        await(()->canvas.scene!=null&&canvas.sceneSourcePath.equals("map/astraythief/s6201.map"));
        edt(()->{check(canvas.panX==0&&canvas.panY==0&&canvas.freeZoom==0&&canvas.world.getHeight()<1000,"Map camera or bounds include offscreen spawns");capture("room-fit");return null;});
    }
    private void characterAndTown()throws Exception{
        String chr="character/fighter/fighter.chr";
        edt(()->{frame.openEntry(chr);return null;});
        await(()->selected(chr)&&game.isShowing()&&current(game)!=null&&current(game).appearance().job().equals("fighter"));
        edt(()->{
            page("职业档案");
            var table=named(game,"character-growth",JTable.class);
            check(table.getColumnCount()==7&&table.isShowing()&&table.getColumnName(2).equals("格斗家")&&table.getColumnName(6).equals("柔道家")&&table.getValueAt(0,1).equals("200.0"),"Missing fighter growth columns");
            check(!current(game).appearance().wearing().isEmpty(),"Missing default avatar");
            capture("character");
            named(game,"character-appearance",JComboBox.class).setSelectedIndex(1);
            return null;
        });
        await(()->current(game)!=null&&current(game).appearance().wearing().isEmpty()&&current(game).appearance().parts().size()==1);
        edt(()->{capture("character-body");return null;});
        String town="town/alfhlyra.twn";
        edt(()->{frame.openEntry(town);return null;});
        await(()->selected(town)&&components(active(),RegionDesignPanel.class).stream().anyMatch(panel->panel.roomImageCount()>=3));
        edt(()->{capture("town-fit");return null;});
    }

    private void otherEditors()throws Exception{
        edt(()->{library.showContent(false);return null;});
        for(String path:List.of("passiveobject/character/fighter/blockbustersub.obj","quest/epic/1-6.qst",
                "monster/dendroid/attackinfo/rodattack1.atk","itemshop/equipmentshop10.shp",
                "map/mirkwoodfrost/tile/forestover.til","town/elvengard.twn")){
            String type=path.substring(path.lastIndexOf('.')+1);
            edt(()->{frame.openEntry(path);return null;});
            await(()->selected(path));
            await(()->{
                var session=((java.util.Map<?,?>)field(frame,"sessions")).get(path);
                var bridge=(SceneDocumentBridge<?>)field(session,"bridge");
                return bridge!=null && bridge.state().model()!=null;
            });
            if(type.equals("qst"))await(()->named(active(),"quest-receiver",JButton.class).isEnabled()
                    && named(active(),"quest-objective",JLabel.class).getText().contains("去找赛丽亚")
                    && portraitReady("quest-giver") && portraitReady("quest-receiver"));
            if(type.equals("twn") || type.equals("til") || type.equals("obj"))
                await(()->preview.renderedScene()!=null && field(preview,"source") instanceof ResourcePreviewPanel.Source s && path.equals(s.path()));
            if(type.equals("shp"))await(()->named(active(),"shop-description",JTextArea.class).getText().contains(".equ"));
            edt(()->{
                check(!heading().isBlank() && named(active(),"studio-content-title",JLabel.class).isShowing(),"Missing title "+path);
                check(components(active(),ResourceWorkspace.class).stream().anyMatch(ResourceWorkspace::isShowing),"Old layout "+path);
                capture("other-"+type);
                proof.append("Workspace ").append(path).append(' ').append(heading()).append('\n');
                if(type.equals("qst"))named(active(),"quest-receiver",JButton.class).doClick(0);
                if(type.equals("obj")){
                    check(named(active(),"resource-canvas",SceneCanvas.class).frameHint().contains("无贴图"),"Unexplained blank frame");
                    named(active(),"resource-next",JButton.class).doClick(0);
                }
                return null;
            });
            if(type.equals("qst"))await(()->selected("npc/seria.npc") && preview.renderedScene()!=null);
            if(type.equals("obj")){
                await(()->named(active(),"resource-canvas",SceneCanvas.class).frameHint().contains("攻击框"));
                edt(()->{
                    var boxes=named(active(),"resource-attack-boxes",JCheckBox.class);
                    boxes.doClick(0);
                    check(named(active(),"resource-canvas",SceneCanvas.class).frameHint().isBlank(),"Hitbox obscured");
                    capture("other-obj-attack");boxes.doClick(0);return null;
                });
            }
        }
    }
    private void mediaEditors()throws Exception{
        edt(()->{frame.setSize(1280,820);library.showContent(false);return null;});
        String npc="npc/birken.npc",ani="npc/animation/automat.ani";
        openMedia(npc);
        await(()->"博肯".equals(heading())&&preview.renderedScene()!=null&&
                components(active(),JButton.class).stream().anyMatch(b->"npc-motion".equals(b.getName())&&b.isEnabled()));
        edt(()->{
            for(int i=0;i<3;i++){
                var face=named(active(),"npc-portrait-"+i,JButton.class);
                check(face.isShowing()&&face.getWidth()>=75,"Portrait clipped");
            }
            capture("npc");
            named(active(),"npc-portrait-1",JButton.class).doClick(0);
            return null;
        });
        await(()->preview.hasPreparedFrame()&&preview.previewDetails().contains("#26"));
        edt(()->{
            var caption=named(active(),"resource-frame-label",JLabel.class).getText();
            check(!named(active(),"resource-play",JButton.class).isShowing() && !named(active(),"resource-timeline",JSlider.class).isShowing()
                    && caption.contains("#26") && caption.contains("×"),"Portrait presented as fake animation");
            capture("npc-face");
            named(active(),"npc-motion",JButton.class).doClick(0);
            return null;
        });
        await(()->preview.renderedScene()!=null);
        int stageHeight=edt(()->{
            frame.validate();
            int height=named(active(),"resource-canvas",SceneCanvas.class).getHeight();
            named(active(),"resource-play",JButton.class).doClick(0);
            return height;
        });
        await(()->preview.renderedScene().milliseconds()>0);
        edt(()->{
            frame.validate();
            check(named(active(),"resource-canvas",SceneCanvas.class).getHeight()==stageHeight,"Stage jumped during playback");
            named(active(),"resource-play",JButton.class).doClick(0);
            var pages=named(active(),"npc-pages",JTabbedPane.class);
            pages.setSelectedIndex(1);frame.validate();
            check(named(active(),"npc-line-1",JTextArea.class).getText().contains("我不会轻易透露"),"NPC dialogue did not resolve");
            capture("npc-lines");proof.append("博肯, three portraits, face #26 and Chinese dialogue\n");
            named(active(),"npc-source-1",JButton.class).doClick(0);
            return null;
        });
        String dictionary="npc/npc.chn.str";
        await(()->selected(dictionary));
        await(()->{
            var opened=((java.util.Map<?,?>)field(frame,"sessions")).get(dictionary);
            var editor=(com.intellij.openapi.editor.Editor)field(opened,"editor");
            String selection=editor.getSelectionModel().getSelectedText();
            return selection!=null && selection.startsWith("我不会轻易透露")
                    && editor.getScrollingModel().getVisibleArea().contains(editor.offsetToXY(editor.getCaretModel().getOffset()));
        });
        edt(()->{capture("npc-text");return null;});
        openMedia(npc);
        await(()->named(active(),"npc-edit-motion",JButton.class).isEnabled());
        edt(()->{
            named(active(),"npc-pages",JTabbedPane.class).setSelectedIndex(0);
            named(active(),"npc-edit-motion",JButton.class).doClick(0);
            return null;
        });
        await(()->selected("npc/animation/npc_bk.ani") && preview.frameCount()==4 && preview.hasPreparedFrame());
        edt(()->{
            check(named(active(),"animation-filmstrip",JList.class).isShowing(),"NPC to ANI did not open frame editing");
            capture("npc-motion");proof.append("NPC source text selected and bound scene animation opened\n");return null;
        });
        openMedia(ani);
        await(()->preview.frameCount()==4&&preview.hasPreparedFrame());
        edt(()->{
            check(named(active(),"animation-summary",JLabel.class).getText().contains("480 ms"),"Incorrect animation length");
            var strip=named(active(),"animation-filmstrip",JList.class);
            check(strip.isShowing()&&strip.getModel().getSize()==4,"Missing frame thumbnails");
            strip.setSelectedIndex(2);
            return null;
        });
        await(()->preview.hasPreparedFrame()&&preview.previewDetails().contains("#2"));
        edt(()->{
            capture("ani");
            int width=preview.getWidth();
            var expand=named(active(),"resource-expand",JButton.class);
            expand.doClick(0);frame.validate();
            check(preview.getWidth()>width && !named(active(),"animation-filmstrip",JList.class).isShowing(),"Expansion lost");
            var alpha=named(active(),"resource-alpha",JCheckBox.class);
            alpha.doClick(0);capture("ani-expanded");
            check(named(active(),"resource-canvas",SceneCanvas.class).inspectAlpha,"No transparent background");
            alpha.doClick(0);expand.doClick(0);frame.validate();
            check(named(active(),"animation-filmstrip",JList.class).isShowing(),"Frame list not restored");
            named(active(),"resource-previous",JButton.class).doClick(0);return null;
        });
        await(()->preview.hasPreparedFrame()&&preview.previewDetails().contains("#1")
                &&named(active(),"animation-filmstrip",JList.class).getSelectedIndex()==1);
        edt(()->{
            named(active(),"animation-frame-view",AbstractButton.class).doClick(0);capture("ani-attributes");
            named(active(),"animation-global-fields",AbstractButton.class).doClick(0);capture("ani-global");
            named(active(),"animation-list-view",AbstractButton.class).doClick(0);
            frame.setSize(1024,720);return null;
        });
        edt(()->{
            capture("ani-small");check(preview.getWidth()>=260,"Narrow layout lost the preview");
            proof.append("automat.ani 4 frames, 480 ms, filmstrip and preview seek both ways\n");
            frame.setSize(1280,820);return null;
        });
        openMedia("monster/magma/goliath.mob");
        await(()->preview.renderedScene()!=null);
        edt(()->{
            capture("monster");
            var settings=named(active(),"preview-options",JToggleButton.class);
            settings.doClick(0);capture("monster-settings");
            check(named(active(),"resource-autoplay",JCheckBox.class).isShowing(),"Missing playback options");
            settings.doClick(0);return null;
        });
        openMedia("passiveobject/character/fighter/particle/blockbusterpiece.ptl");
        await(()->preview.renderedScene()!=null);
        edt(()->{
            var timeline=named(active(),"resource-timeline",JSlider.class);
            check(timeline.getMaximum()==234 && timeline.getValue()==78,"Wrong burst length or initial time");
            check(named(active(),"resource-loop",JCheckBox.class).isEnabled(),"No burst looping");
            named(active(),"particle-time",JSlider.class).setValue(86);return null;
        });
        await(()->preview.renderedScene()!=null&&preview.renderedScene().milliseconds()==86);
        edt(()->{named(active(),"resource-timeline",JSlider.class).setValue(75);return null;});
        await(()->preview.renderedScene()!=null&&preview.renderedScene().milliseconds()==75);
        edt(()->{
            check(named(active(),"particle-time",JSlider.class).getValue()==75,"Plot did not follow scene");
            check(named(active(),"particle-count",JLabel.class).getText().contains(preview.renderedScene().particleCount()+" 颗"),"Particle samples differ");
            capture("particles");
            proof.append("Particle view at 75 ms, active ").append(preview.renderedScene().particleCount()).append('\n');
            var loop=named(active(),"resource-loop",JCheckBox.class);
            loop.setSelected(false);
            named(active(),"resource-play",JButton.class).doClick(0);
            return null;
        });
        await(()->preview.renderedScene().milliseconds()==234 && !((boolean)field(preview,"playing")));
        edt(()->{
            named(active(),"resource-loop",JCheckBox.class).setSelected(true);
            named(active(),"resource-play",JButton.class).doClick(0);return null;
        });
        await(()->preview.renderedScene().milliseconds()<234 && ((boolean)field(preview,"playing")));
        edt(()->{
            named(active(),"resource-play",JButton.class).doClick(0);
            proof.append("PTL two-way seek, end stop and replay\n");
            library.showContent(true);return null;
        });
        select("skill/fighter/blockbuster.skl",StudioContents.Kind.SKILL,"砖袭",true);
        edt(()->{page("游戏说明");named(game,"game-timeline",JSlider.class).setValue(17);return null;});
        await(()->game.layerBookmark()!=null&&game.layerBookmark().frame()==16);
        edt(()->{
            var draws=rendered(game).draws();
            var pieces=draws.stream().filter(d->d.label().equals("砖袭 · 碎片")).toList();
            var glow=draws.stream().filter(d->d.label().equals("砖袭 · 碎片光效")).toList();
            check(pieces.size()>=8&&pieces.size()==glow.size(),"Missing paired pieces");
            var turns=new java.util.HashSet<Long>();
            var samples=new StringBuilder("x\ty\tdx\tdy\tglow_x\tglow_y\tglow_dx\tglow_dy\n");
            for(int i=0;i<pieces.size();i++){
                var a=pieces.get(i);var b=glow.get(i);
                var t=a.prepared().transform();var u=b.prepared().transform();
                check(a.x()==b.x()&&a.y()==b.y()&&t.getScaleX()==u.getScaleX()&&t.getShearY()==u.getShearY(),"Unpaired brick and glow");
                turns.add(Math.round(Math.atan2(t.getShearY(),t.getScaleX())*1000));
                samples.append(a.x()).append('\t').append(a.y()).append('\t').append(t.getScaleX()).append('\t').append(t.getShearY())
                        .append('\t').append(b.x()).append('\t').append(b.y()).append('\t').append(u.getScaleX()).append('\t').append(u.getShearY()).append('\n');
            }
            Files.writeString(output.resolve("brick-trails.tsv"),samples);
            check(turns.size()>=8,"Parallel trails");
            proof.append("Brick frame 17, pairs ").append(glow.size()).append(", trail directions ").append(turns.size())
                    .append(", time ").append(rendered(game).milliseconds()).append(" ms\n");
            capture("brick-17");return null;
        });
        var headings = new StringBuilder("skill\temitter\ttime\tseq\tx\ty\tdx\tdy\n");
        particleHeadings(headings,"fighter/throwsand","抛沙","throwsandparticle1",400);
        particleHeadings(headings,"gunner/robotrx78","RX-78追击者","rx78_boom",1508);
        particleHeadings(headings,"swordman/outragebreak","崩山裂地斩","outragebreak_stone_part",1460);
        particleHeadings(headings,"mage/chaserlaunch","炫纹发射","chaserdefault2",750);
        Files.writeString(output.resolve("particle-directions.tsv"),headings);
    }
    private void particleHeadings(StringBuilder headings,String skill,String name,String emitter,long time)throws Exception {
        String path="skill/"+skill+".skl";
        select(path,StudioContents.Kind.SKILL,name,true);
        int index=edt(()->{
            page("游戏说明");
            int at=current(game).frameAtTime(time);
            check(at>=0&&current(game).frameStart(at)==time,"Missing timeline step "+path);
            named(game,"game-timeline",JSlider.class).setValue(at+1);
            return at;
        });
        await(()->game.layerBookmark()!=null&&game.layerBookmark().frame()==index
                &&rendered(game)!=null&&rendered(game).milliseconds()==time);
        edt(()->{
            var turns=new java.util.HashSet<Long>();
            for(var d:rendered(game).draws()){
                if(d.layer()==null||!d.layer().key().contains("/"+emitter+".ptl@"))continue;
                var t=d.prepared().transform();
                turns.add(Math.round(Math.atan2(t.getShearY(),t.getScaleX())*10000));
                headings.append(path).append('\t').append(emitter).append('\t').append(time).append('\t')
                        .append(d.layer().key()).append('\t').append(d.x()).append('\t').append(d.y()).append('\t')
                        .append(t.getScaleX()).append('\t').append(t.getShearY()).append('\n');
            }
            check(turns.size()>=10,"Parallel fragments "+path);
            proof.append(path).append(" at ").append(time).append(" ms, headings ").append(turns.size()).append('\n');
            capture("burst-"+emitter); return null;
        });
    }
    private void verifyThumbnail(String path,StudioContents.Kind kind,String captureName)throws Exception{
        edt(()->{
            library.browse(kind);
            contents.setSelectedValue(path,true);
            check(path.equals(contents.getSelectedValue()),"Missing category entry "+path);
            return null;
        });
        await(()->library.image(path)!=null);
        edt(()->{
            proof.append("Thumbnail ").append(path).append("  ").append(library.item(path).image().path()).append('\n');
            capture(captureName);return null;
        });
    }
    private void layerJump()throws Exception{
        var list=edt(()->named(game,"game-resource-list",JList.class));
        await(()->list.isShowing()&&list.getModel().getSize()>0);
        AnimationLayer target=edt(()->{
            capture("layers");
            var layer=((GameResourcePanel.Row)list.getModel().getElementAt(0)).layer();
            proof.append("Visible layer rows ").append(list.getModel().getSize()).append(" from ").append(rendered(game).draws().size()).append(" draw calls\n");
            rowClick(list,0);return layer;
        });
        await(()->selected(target.path())&&components(frame,AnimationDesignPanel.class).stream().filter(JPanel::isShowing)
                .flatMap(panel->components(panel,JTable.class).stream()).anyMatch(table->"resource-values".equals(table.getName())
                        &&table.isShowing()&&table.getSelectedRow()==target.frameIndex()));
        edt(()->{
            proof.append("Layer jump ").append(target.path()).append(" frame ").append(target.frameIndex()+1).append('\n');
            capture("source-frame");
            named((Container)tabs.getSelectedComponent(),"animation-return-composition",JButton.class).doClick(0);return null;
        });
        await(()->selected(SKILL)&&game.layerBookmark()!=null&&game.layerBookmark().frame()==16);
        edt(()->{
            check(list.isShowing()&&list.getSelectedIndex()==0,"Return should restore the active resource row");
            boolean wardrobe=false;
            for(int i=0;i<list.getModel().getSize();i++){
                var row=(GameResourcePanel.Row)list.getModel().getElementAt(i);
                if(row.target().path().equals("character/fighter/animation/stay.ani")){
                    check(row.target().owner().endsWith(".chr")&&!row.target().variation().isEmpty(),"Lost later pose context");
                    wardrobe=true;
                }
            }
            check(wardrobe,"No standing pose from this phase");
            capture("return");click("game-resource-files");return null;
        });
        var browser=edt(()->named(game,"game-resource-details",GameResourcePanel.class));
        await(()->!((java.util.Map<?,?>)field(browser,"images")).isEmpty());
        int icon=edt(()->{
            capture("files");
            for(int i=0;i<list.getModel().getSize();i++){
                var file=((GameResourcePanel.Row)list.getModel().getElementAt(i)).target();
                if(file.imageIndex()==82){list.ensureIndexIsVisible(i);return i;}
            }
            throw new AssertionError("Missing icon link");
        });
        edt(()->{rowClick(list,icon);return null;});
        await(()->named(game,"game-resource-image",JLabel.class).getIcon()!=null);
        edt(()->{capture("icon");click("game-resource-back");click("game-resource-layers");return null;});
        String owner=edt(()->{
            for(int i=0;i<list.getModel().getSize();i++){
                var layer=(GameResourcePanel.Row)list.getModel().getElementAt(i);
                if(!layer.target().owner().endsWith(".equ"))continue;
                list.ensureIndexIsVisible(i);
                var rect=list.getCellBounds(i,i);
                list.dispatchEvent(new MouseEvent(list,MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,
                        list.getWidth()-36,rect.y+rect.height/2,1,false,MouseEvent.BUTTON1));
                return layer.target().owner();
            }
            throw new AssertionError("Missing equipment navigation");
        });
        await(()->selected(owner)&&game.isShowing()&&current(game)!=null);
        edt(()->{capture("owner");return null;});
        proof.append("Costume source ").append(owner).append('\n');
        proof.append("Returned at frame 17 and inspected NPK sprite\n");
    }
}
