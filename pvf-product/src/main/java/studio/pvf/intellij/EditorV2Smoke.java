package studio.pvf.intellij;

import com.intellij.openapi.command.undo.UndoManager;
import com.intellij.openapi.fileEditor.impl.text.TextEditorProvider;
import studio.pvf.preview.DungeonScript.Position;
import studio.pvf.workspace.PvfWorkspace;
import javax.swing.*;
import java.awt.Container;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static studio.pvf.intellij.TabWorkbenchSmoke.*;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.current;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.field;
import static studio.pvf.intellij.GamePreviewWorkbenchSmoke.rendered;
import static studio.pvf.intellij.VisualDungeonWorkbenchSmoke.named;

/** Native desktop regression using only validation/editor_v2.py's isolated test data. */
final class EditorV2Smoke {
    private static final String DGN="dungeon/harbor.dgn", MAP="map/harbor.map", COPY="map/harbor_room_1_0_0.map";
    private static final String ITEM="equipment/character/gunner/comet.equ", SKILL="skill/gunner/ripple.skl";
    private static final Charset GBK=Charset.forName("GBK");
    private final PvfStudioFrame frame;
    private final Path output;
    private final ResourcePreviewPanel preview;
    private final GamePreviewPanel game;
    private final EditorTabs tabs;
    private PvfWorkspace workspace;
    static void run(Path archive,Path output)throws Exception{
        var run=edt(()->new EditorV2Smoke(archive,output));
        try{
            run.exercise();
        }catch(Exception|AssertionError failure){
            edt(()->{run.capture("failure");System.out.println("Status: "+((JLabel)field(run.frame,"status")).getText());
                for(var button:components(run.frame,JButton.class))if(button.isShowing()&&"room-cancel".equals(button.getName()))button.doClick(0);
                System.out.println("Scene: "+run.preview.previewDetails());System.out.println("Player: "+((JLabel)field(run.game,"message")).getText());return null;});
            throw failure;
        }finally{
            edt(()->{respond("放弃未保存编辑");run.frame.dispatchEvent(new WindowEvent(run.frame,WindowEvent.WINDOW_CLOSING));return null;});
            await(()->!run.frame.isDisplayable());
        }
        run.reopen(archive);
        Files.writeString(output.resolve("verified.txt"),
                "PVF_STUDIO_EDITOR_V2_OK\nContent search, file tree, equipment, skill, typed attribute restore, DGN shared and local edits, direct MAP edits, review, undo, export and restored session passed.\n");
    }
    private void reopen(Path archive)throws Exception{
        System.out.println("Reopen saved MAP session");
        var next=edt(()->{
            var window=new PvfStudioFrame(output.resolve("workspaces"),false);
            window.setAutoRequestFocus(false);window.setSize(1440,900);window.setLocation(-4800,0);
            window.setVisible(true);window.openArchive(archive);return window;
        });
        try{
            var opened=edt(()->components(next,EditorTabs.class).getFirst());
            await(()->!(boolean)field(next,"busy")&&opened.getSelectedIndex()>=0&&opened.getToolTipTextAt(opened.getSelectedIndex()).startsWith(MAP+" ["));
            await(()->components(next,MapEditorPanel.class).stream().anyMatch(m->m.isShowing()&&m.selection()!=null)
                    &&components(next,ResourcePreviewPanel.Canvas.class).stream().anyMatch(c->c.isShowing()&&c.roomOverlay!=null));
            edt(()->{
                var selected=(Container)opened.getSelectedComponent();
                check(named(next,"studio-source",JButton.class).isShowing(),"Missing archive selector after session restore");
                check(named(next,"studio-content",JToggleButton.class).isSelected(),"File tab leaked between launches");
                check(named(selected,"map-quick-edit",JPanel.class).isShowing(),"Missing restored MAP controls");
                check(!named(selected,"map-inspector",JScrollPane.class).isShowing(),"Stale MAP inspector");
                check(editor(selected).getDocument().getText().contains("191 220"),"Wrong MAP draft after restoration");
                next.validate();screenshot(next,output.resolve("map-reopened.png"));return null;
            });
        }finally{
            edt(()->{respond("放弃未保存编辑");next.dispatchEvent(new WindowEvent(next,WindowEvent.WINDOW_CLOSING));return null;});
            await(()->!next.isDisplayable());
        }
    }
    private EditorV2Smoke(Path archive,Path output){
        this.output=output;
        frame=new PvfStudioFrame(output.resolve("workspaces"),false);
        frame.setAutoRequestFocus(false);frame.setSize(1280,820);frame.setLocation(-4800,0);frame.setVisible(true);
        preview=(ResourcePreviewPanel)field(frame,"preview");
        game=(GamePreviewPanel)field(frame,"gamePreview");
        tabs=components(frame,EditorTabs.class).getFirst();
        try{capture("start");}catch(Exception failure){throw new AssertionError(failure);}
        frame.openArchive(archive);
    }
    private boolean ready(){return !(boolean)field(frame,"busy");}
    private void capture(String name)throws Exception{
        frame.validate();
        screenshot(frame,output.resolve(name+".png"));
    }
    private void open(String path)throws Exception{
        System.out.println("Open "+path);
        edt(()->{frame.openEntry(path);return null;});
        await(()->ready()&&tabs.getSelectedIndex()>=0&&tabs.getToolTipTextAt(tabs.getSelectedIndex()).startsWith(path+" ["));
    }
    private void click(Container parent,String name){
        AbstractButton b=named(parent,name,AbstractButton.class);
        check(b.isEnabled()&&b.isShowing(),name+" unavailable");b.doClick(0);
    }
    private void checkPlaybackWidth(){
        var play=named(game,"game-play",JButton.class);
        check(play.getWidth()>=play.getPreferredSize().width,"Play label clipped at "+play.getWidth()+" px");
    }
    private void exercise()throws Exception{
        await(this::ready);
        workspace=edt(()->(PvfWorkspace)field(frame,"workspace"));
        check(workspace.paths().containsAll(Set.of(DGN,ITEM,SKILL,MAP)),"Wrong archive");
        await(()->named(frame,"studio-browse-dungeon",JButton.class).isEnabled());
        edt(()->{
            capture("library");
            check(frame.getTitle().contains("V2")&&frame.getTitle().contains("0.15.27")&&!frame.getIconImages().isEmpty()
                    &&named(frame,"studio-source",JButton.class).isShowing(),"Missing archive selector");
            check(named(frame,"studio-content",JToggleButton.class).isSelected(),"Content navigation must be the default");
            check(named(frame,"studio-select-art",JButton.class).isShowing(),"Missing direct resource chooser without artwork");
            named(frame,"studio-search",JTextField.class).setText("星港 #1");
            return null;
        });
        await(()->named(frame,"studio-content-list",JList.class).getModel().getSize()==1);
        edt(()->{
            capture("library-search");named(frame,"studio-search",JTextField.class).postActionEvent();
            named(frame,"studio-search",JTextField.class).setText("");return null;
        });
        await(()->ready()&&tabs.getTabCount()==1&&tabs.getToolTipTextAt(0).startsWith(DGN+" ["));
        var rooms=edt(()->components(frame,DungeonEditorPanel.class).getFirst());
        await(()->ready()&&x(rooms).equals("166")&&named(rooms,"room-add",JButton.class).isEnabled());
        edt(()->{
            check(preview.renderedScene()==null,"Expected a diagram before choosing assets");
            check(components(preview,ResourcePreviewPanel.Canvas.class).getFirst().roomOverlay!=null,"Missing room diagram");
            capture("room-diagram");return null;
        });
        open(ITEM);
        await(()->game.isShowing()&&named(game,"game-item-info",GameTooltipPanel.class).item()!=null);
        edt(()->{
            check(!named(game,"game-canvas",JPanel.class).isShowing(),"An empty player hides the fields");
            check(named(game,"resource-values",JTable.class).isShowing(),"Equipment sheet missing");
            check(named((Container)tabs.getSelectedComponent(),"studio-content-title",JLabel.class).getText().contains("流星之环"),"Show the item name with the editor");
            check(named(frame.getJMenuBar(),"studio-save",JButton.class).isShowing(),"A visible draft action is required");
            capture("equipment-without-art");
            preview.scan(Path.of(System.getProperty("pvf.preview.npk")));return null;
        });
        await(()->preview.resources()!=null&&current(game)!=null&&rendered(game)!=null);
        edt(()->{
            check(!named(frame,"studio-select-art",JButton.class).isShowing(),"Artwork status did not refresh after indexing");
            return null;
        });
        testEquipment();
        testSkill();
        check(workspace.dirtyPaths().isEmpty(),"The preview changed draft files");
        testRooms();
        testStandaloneMap();
        workspace.export(output.resolve("edited.pvf"));
    }
    private void testStandaloneMap() throws Exception{
        System.out.println("Open MAP directly in the main workbench");
        edt(()->{frame.setSize(2560,1400);click(frame,"studio-files");return null;});
        edt(()->{
            var tree=(JTree)field(frame,"tree");
            check(tree.isShowing(),"File tab lost the tree");
            for(int i=0;i<tree.getRowCount();i++){
                var path=tree.getPathForRow(i);var name=path.getLastPathComponent().toString();
                if(name.equals("map"))tree.expandRow(i);
                if(name.equals("harbor.map")){
                    tree.setSelectionPath(path);tree.scrollPathToVisible(path);
                    tree.getActionMap().get("pvf-open").actionPerformed(new java.awt.event.ActionEvent(tree,0,"open"));
                    return null;
                }
            }
            throw new AssertionError("Cannot reach harbor.map in file tree");
        });
        await(()->ready()&&tabs.getToolTipTextAt(tabs.getSelectedIndex()).startsWith(MAP+" ["));
        var map=edt(()->components((Container)tabs.getSelectedComponent(),MapEditorPanel.class).getFirst());
        await(()->ready()&&preview.renderedScene()!=null&&map.isShowing()&&map.selection()!=null);
        var document=edt(()->editor(tabs.getSelectedComponent()).getDocument());
        String original=edt(document::getText);
        edt(()->{
            capture("map-files-wide");click(frame,"studio-content");
            var canvas=components(preview,ResourcePreviewPanel.Canvas.class).getFirst();
            check(canvas.roomOverlay!=null&&canvas.interaction!=null,"The standalone room has no edit overlay");
            check(named(map,"map-object-list",JList.class).isShowing()&&canvas.getWidth()+188>map.getWidth()*.90,"The standalone stage still lost its width to empty sidebars");
            check(named(map,"map-quick-edit",JPanel.class).isShowing(),"Object shelf missing");
            check(!named(map,"map-library",JPanel.class).isShowing(),"Raw asset library is visible by default");
            check(!named(map,"map-inspector",JScrollPane.class).isShowing(),"Inspector is visible by default");
            check(named((Container)tabs.getSelectedComponent(),"studio-content-title",JLabel.class).isShowing(),"Missing direct MAP heading");
            frame.setSize(1440,900);return null;
        });
        await(()->map.getWidth()<1400);
        edt(()->{
            capture("map");
            click(map,"map-show-assets");return null;
        });
        await(()->named(map,"map-asset-list",JList.class).isShowing());
        edt(()->{capture("map-assets");click(map,"map-show-properties");return null;});
        await(()->named(map,"map-inspector",JScrollPane.class).isShowing());
        edt(()->{
            capture("map-inspector");click(map,"map-scene");click(map,"map-preview");
            check(components(preview,ResourcePreviewPanel.Canvas.class).getFirst().interaction==null,"Preview is still writable");
            return null;
        });
        await(()->!named(map,"map-quick-edit",JPanel.class).isShowing());
        edt(()->{capture("map-preview");click(map,"map-preview");frame.setSize(1024,720);return null;});
        await(()->map.getWidth()<840&&named(map,"map-quick-edit",JPanel.class).isShowing());
        edt(()->{
            capture("map-small");
            check(document.getText().equals(original),"Viewing a MAP changed the source");
            var input=named(map,"map-prop-x",JTextField.class);
            check(input.isShowing()&&input.getText().equals("191"),"Missing direct coordinates");
            input.setText("204");
            click(frame.getJMenuBar(),"studio-save");
            check(ready()&&document.getText().equals(original),"Unapplied MAP input escaped to the draft");
            click(map,"map-apply-properties");return null;
        });
        await(()->ready()&&document.getText().contains("204 220")&&named(frame.getJMenuBar(),"studio-undo",JButton.class).isEnabled());
        edt(()->{click(frame.getJMenuBar(),"studio-export");return null;});
        await(()->ready()&&components(frame,StudioReview.class).stream().anyMatch(StudioReview::isShowing));
        edt(()->{
            capture("review");
            var list=named(frame,"studio-review-list",JList.class);
            check(list.getModel().getSize()==4,"Review lost a dependent file");
            check(named(frame,"studio-confirm-export",JButton.class).isEnabled(),"Export unavailable in review");
            click(frame,"studio-back");click(frame.getJMenuBar(),"studio-undo");
            return null;
        });
        await(()->ready()&&document.getText().equals(original)&&preview.renderedScene()!=null);
        check(workspace.readText(MAP,GBK).contains("191 220"),"Review wrote the pending edit to disk");
        var canvas=edt(()->components(preview,ResourcePreviewPanel.Canvas.class).getFirst());
        await(()->canvas.interaction!=null&&original.equals(canvas.sceneSourceText));
        System.out.println("Drag a placed NPC in the standalone MAP and undo it");
        edt(()->{
            var p=canvas.worldToView(191,300,1);
            int x=(int)Math.round(p.getX()),y=(int)Math.round(p.getY());
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),
                    MouseEvent.BUTTON1_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_DRAGGED,System.currentTimeMillis(),
                    MouseEvent.BUTTON1_DOWN_MASK,x+50,y+11,0,false,MouseEvent.NOBUTTON));
            capture("map-drag");
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),
                    0,x+50,y+11,1,false,MouseEvent.BUTTON1));return null;
        });
        await(()->!document.getText().equals(original)&&document.getText().equals(canvas.sceneSourceText));
        edt(()->{
            check(document.getText().contains("454 204 0"),"Moving one object changed a different object");
            click(frame.getJMenuBar(),"studio-undo");return null;
        });
        await(()->ready()&&document.getText().equals(original)&&original.equals(canvas.sceneSourceText));
    }
    private void recordPlayer(String name,int expected,int restore)throws Exception{
        if(!Boolean.getBoolean("pvf.smoke.recordFrames"))return;
        var folder=Files.createDirectory(output.resolve(name+"-frames"));
        check(edt(()->current(game).frameCount())==expected,"Unexpected frame count for "+name);
        for(int i=0;i<=expected;i++){
            int index=i<expected?i:restore;
            edt(()->{named(game,"game-timeline",JSlider.class).setValue(index+1);return null;});
            await(()->rendered(game)!=null&&rendered(game).milliseconds()==index*110L);
            if(i<expected)edt(()->{
                frame.validate();
                screenshot(named(game,"game-stage",JPanel.class),folder.resolve("%02d.png".formatted(index)));
                return null;
            });
        }
    }
    private void testEquipment()throws Exception{
        System.out.println("Compare equipped and unequipped poses");
        var doc=edt(()->editor(tabs.getSelectedComponent()).getDocument());
        String before=edt(doc::getText);
        edt(()->{
            check(current(game).frameCount()>=2,"Expected multiple animation frames");
            check(rendered(game).draws().stream().anyMatch(d->d.label().equals("weapon")),"Missing equipment");
            click(game,"game-next");return null;
        });
        await(()->rendered(game)!=null&&rendered(game).milliseconds()==110);
        recordPlayer("equipment",8,1);
        edt(()->{
            capture("equipment");
            click(game,"game-expand");return null;
        });
        await(()->named(game,"game-canvas",JPanel.class).getWidth()>600);
        edt(()->{
            check(rendered(game).milliseconds()==110,"Zoom lost current pose");
            capture("equipment-expanded");click(game,"game-expand");click(game,"game-wear");return null;
        });
        await(()->current(game)!=null&&rendered(game)!=null&&rendered(game).draws().stream().noneMatch(d->d.label().equals("weapon")));
        edt(()->{
            check(rendered(game).milliseconds()==110,"Unequipping lost pose");
            capture("equipment-unequipped");
            click(game,"game-wear");return null;
        });
        await(()->current(game)!=null&&rendered(game)!=null&&rendered(game).draws().stream().anyMatch(d->d.label().equals("weapon")));
        edt(()->{
            var actions=named(game,"game-action",JComboBox.class);check(actions.getItemCount()>=2,"Missing motion");
            actions.setSelectedIndex(1);return null;
        });
        await(()->current(game)!=null&&rendered(game)!=null&&rendered(game).milliseconds()==0);
        edt(()->{click(game,"game-play");return null;});
        await(()->rendered(game).milliseconds()>=110);
        edt(()->{
            click(game,"game-play");
            check(doc.getText().equals(before),"Animated comparison wrote to equipment");
            frame.setSize(1024,720);return null;
        });
        await(()->frame.getWidth()==1024&&game.getWidth()<820);
        edt(()->{capture("equipment-small");return null;});
        testOriginal("25","20",before,"equipment-change");
    }
    private void testOriginal(String from,String to,String before,String captureName)throws Exception{
        var grid=edt(()->named(game,"resource-values",JTable.class));
        var document=edt(()->editor(tabs.getSelectedComponent()).getDocument());
        int row=edt(()->{
            for(int i=0;i<grid.getRowCount();i++)if(from.equals(grid.getValueAt(i,2)))return i;
            throw new AssertionError("No test attribute for "+from);
        });
        await(()->grid.getColumnCount()==4&&from.equals(grid.getValueAt(row,3))&&grid.isCellEditable(row,2));
        edt(()->{
            check(grid.editCellAt(row,2),"Cannot edit value");
            var control=grid.getEditorComponent();
            if(control instanceof JComboBox<?> choices&&choices.isEditable())control=choices.getEditor().getEditorComponent();
            ((JTextField)control).setText(to);
            check(grid.getCellEditor().stopCellEditing(),"Value rejected");return null;
        });
        await(()->to.equals(grid.getValueAt(row,2))&&grid.isCellEditable(row,2));
        edt(()->{
            capture(captureName);
            check(from.equals(grid.getValueAt(row,3)),"Original value was replaced by the edit");
            var rect=grid.getCellRect(row,3,true);
            grid.dispatchEvent(new MouseEvent(grid,MouseEvent.MOUSE_CLICKED,System.currentTimeMillis(),0,
                    rect.x+rect.width-12,rect.y+rect.height/2,1,false,MouseEvent.BUTTON1));return null;
        });
        await(()->document.getText().equals(before)&&from.equals(grid.getValueAt(row,2)));
    }
    private void testSkill()throws Exception{
        open(SKILL);await(()->current(game)!=null&&rendered(game)!=null&&current(game).info().name().contains("涟漪"));
        var doc=edt(()->editor(tabs.getSelectedComponent()).getDocument());String before=edt(doc::getText);
        edt(()->{
            check(current(game).frameCount()==12,"Skill timeline mismatch");
            named(game,"skill-preview-level",JSlider.class).setValue(10);return null;
        });
        await(()->current(game)!=null&&rendered(game)!=null&&current(game).info().rows().stream().anyMatch(r->r.label().equals("预览等级")&&r.value().startsWith("10")));
        edt(()->{
            check(named(game,"skill-cost-at-level",JLabel.class).getText().contains("38 MP"),"Skill curve mismatch");
            named(game,"game-timeline",JSlider.class).setValue(6);return null;
        });
        await(()->rendered(game)!=null&&rendered(game).milliseconds()==550);
        edt(()->{capture("skill-small");checkPlaybackWidth();frame.setSize(1280,820);return null;});
        await(()->game.getWidth()>820);
        recordPlayer("skill",12,5);
        edt(()->{
            capture("skill");checkPlaybackWidth();click(game,"game-play");return null;
        });
        await(()->rendered(game).milliseconds()>625);
        edt(()->{
            click(game,"game-play");check(before.equals(doc.getText()),"Preview wrote to skill");return null;
        });
        testOriginal("1800","2400",before,"skill-change");
        open("skill/gunner/unlinked.skl");
        await(()->current(game)!=null&&current(game).info().name().contains("无关联"));
        edt(()->{
            check(!named(game,"game-play",JButton.class).isEnabled(),"Unlinked skill should not masquerade as another skill");
            capture("skill-unlinked");return null;
        });
    }
    private static String x(DungeonEditorPanel panel){
        var field=named(panel,"room-x",JTextField.class);
        return field.isShowing()&&field.isEnabled()?field.getText():"";
    }
    private void dragAndCancel(DungeonEditorPanel panel,SceneCanvas canvas)throws Exception{
        // Start inside the NPC sprite, away from the eight-pixel anchor hit circle.
        var p=canvas.worldToView(166,300,1);
        int x=(int)Math.round(p.getX()),y=(int)Math.round(p.getY());
        canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),
                MouseEvent.BUTTON1_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
        canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_DRAGGED,System.currentTimeMillis(),
                MouseEvent.BUTTON1_DOWN_MASK,x+45,y+12,0,false,MouseEvent.NOBUTTON));
        capture("room-drag");
        canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),
                0,x+45,y+12,1,false,MouseEvent.BUTTON1));
        var prompt=named(panel,"room-proposal",JLabel.class);
        check(prompt.isShowing()&&prompt.getText().contains("NPC")&&prompt.getText().contains("→"),"Drag did not identify its destination");
        var chosen=named(panel,"room-objects",JComboBox.class);
        check(chosen.isShowing()&&chosen.isEnabled()&&!x(panel).equals("166")&&!x(panel).isBlank(),
                "Scope choice hid coordinates or reverted the selected object");
        check(canvas.interaction!=null&&named(panel,"room-details",AbstractButton.class).isShowing(),"Room edit controls unavailable");
        String proposed=x(panel);
        chosen.setSelectedIndex(1);
        check(chosen.getSelectedIndex()==1&&prompt.isShowing(),"Selection during proposal");
        chosen.setSelectedIndex(0);
        check(x(panel).equals(proposed),"Reselecting the first object discarded the proposed move");
        capture("room-drag-release");
        click(panel,"room-cancel");
        check(x(panel).equals("166")&&workspace.dirtyPaths().isEmpty()&&panel.finishEditing(),"Cancel left a pending move");
    }
    private void testRooms()throws Exception{
        open(DGN);
        var panel=edt(()->components(frame,DungeonEditorPanel.class).getFirst());
        var original=edt(()->editor(tabs.getSelectedComponent()));
        var file=edt(()->TextEditorProvider.getInstance().getTextEditor(original));
        String baseline=edt(()->original.getDocument().getText());
        await(()->ready()&&preview.renderedScene()!=null&&x(panel).equals("166")&&named(panel,"room-add",JButton.class).isEnabled());
        edt(()->{
            capture("room");
            var canvas=components(preview,ResourcePreviewPanel.Canvas.class).getFirst();
            check(canvas.getHeight()>350,"Initial room canvas height is only "+canvas.getHeight());
            check(named(panel,"room-object-list",JList.class).isShowing(),"No room hierarchy");
            click(panel,"room-list-toggle");frame.validate();
            check(canvas.getWidth()>780,"Collapsed list must release the full workspace");
            click(panel,"room-list-toggle");frame.validate();
            check(named(panel,"room-objects",JComboBox.class).getItemCount()==5,"Room objects missing");
            check(named(panel,"room-objects",JComboBox.class).getItemAt(0).toString().contains("引路星"),"Missing NPC name");
            dragAndCancel(panel,canvas);
            named(panel,"dgn-preview-map",JComboBox.class).setSelectedItem(20);return null;
        });
        await(()->x(panel).equals("260")&&preview.renderedScene()!=null&&panel.preview().mapId()==20);
        System.out.println("Keep the edited alternative selected on undo and redo");
        String alternative="map/moon_room_1_0_0.map";
        var moved=edt(()->{
            check(original.getDocument().getText().equals(baseline),"Previewing a candidate changed the binding");
            var canvas=components(preview,ResourcePreviewPanel.Canvas.class).getFirst();
            var objects=named(panel,"room-objects",JComboBox.class);
            var y=named(panel,"room-y",JTextField.class);
            gesture(canvas,point(canvas,260,190),18,9);
            String npc=x(panel),npcY=y.getText();
            check(objects.getSelectedIndex()==0&&Integer.parseInt(npc)>260&&Integer.parseInt(npcY)>190,"Moving first object");
            gesture(canvas,point(canvas,454,204),-20,-10);
            String mob=x(panel),mobY=y.getText();
            check(objects.getSelectedIndex()==1&&Integer.parseInt(mob)<454&&Integer.parseInt(mobY)<204,"Moving second object");
            check(named(panel,"room-proposal",JLabel.class).getText().contains("2 个对象"),"Only one placement pending");
            objects.setSelectedIndex(0);
            check(x(panel).equals(npc)&&y.getText().equals(npcY),"First placement lost before confirming");
            capture("room-two-moves");
            return java.util.List.of(npc,npcY,mob,mobY);
        });
        await(()->named(frame.getJMenuBar(),"studio-undo",JButton.class).isEnabled());
        edt(()->{click(frame.getJMenuBar(),"studio-undo");check(x(panel).equals("454"),"Undo pending drag");return null;});
        await(()->named(frame.getJMenuBar(),"studio-redo",JButton.class).isEnabled());
        edt(()->{
            click(frame.getJMenuBar(),"studio-redo");
            check(x(panel).equals(moved.get(2)),"Redo pending drag");
            named(panel,"room-property-level",JTextField.class).setText("17");click(panel,"room-property-apply");
            var rows=named(panel,"room-object-list",JList.class);
            rows.setSelectedIndex(3);check(x(panel).equals("48"),"Left gate missing");
            named(panel,"room-x",JTextField.class).setText("63");click(panel,"room-apply");
            rows.setSelectedIndex(0);
            var facing=named(panel,"room-property-facing",JComboBox.class);facing.setSelectedItem("left");click(panel,"room-property-apply");
            capture("room-properties");
            click(panel,"room-only");return null;
        });
        await(()->ready()&&workspace.paths().contains(alternative)&&x(panel).equals(moved.getFirst())&&preview.renderedScene()!=null);
        var privateMap=workspace.readText(alternative,GBK);
        check(privateMap.contains(moved.get(0)+" "+moved.get(1)+" 0 [/NPC]")&&privateMap.contains("63 215 630 215")&&privateMap.contains("51 1 17 "+moved.get(2)+" "+moved.get(3)+" 0"),
                "Confirmed MAP does not match the proposed placements");
        Files.writeString(output.resolve("room-before-undo.map"),privateMap,GBK);
        edt(()->{UndoManager.getGlobalInstance().undo(file);return null;});
        await(()->ready()&&!workspace.paths().contains(alternative)&&preview.renderedScene()!=null&&named(panel,"room-x",JTextField.class).isShowing());
        edt(()->{
            check(x(panel).equals("260")&&panel.preview().mapId()==20,"Undo lost the selected second candidate");
            UndoManager.getGlobalInstance().redo(file);return null;
        });
        await(()->ready()&&workspace.paths().contains(alternative)&&preview.renderedScene()!=null&&named(panel,"room-x",JTextField.class).isShowing());
        edt(()->{
            check(x(panel).equals(moved.getFirst())&&workspace.readText(alternative,GBK).equals(privateMap),
                    "Redo did not restore both placements on the copied candidate");
            UndoManager.getGlobalInstance().undo(file);return null;
        });
        await(()->ready()&&!workspace.paths().contains(alternative)&&x(panel).equals("260")&&preview.renderedScene()!=null);
        edt(()->{
            named(panel,"dgn-preview-map",JComboBox.class).setSelectedItem(10);return null;
        });
        await(()->x(panel).equals("166")&&preview.renderedScene()!=null&&panel.preview().mapId()==10);
        edt(()->{
            check(original.getDocument().getText().equals(baseline),"Previewing a candidate changed the binding");
            click(panel,"room-preview");click(panel,"room-neighbor-right");return null;
        });
        await(()->panel.position().equals(new Position(1,0))&&preview.renderedScene()!=null&&named(panel,"room-preview",JToggleButton.class).isShowing());
        edt(()->{
            capture("room-preview");click(panel,"room-neighbor-left");return null;
        });
        await(()->panel.position().equals(new Position(0,0))&&preview.renderedScene()!=null&&named(panel,"room-preview",JToggleButton.class).isShowing());
        edt(()->{
            click(panel,"room-preview");click(panel,"dgn-binding-page");return null;
        });
        await(()->named(panel,"dgn-room-maps",MultiSelectDropdown.class).isShowing());
        edt(()->{
            capture("room-bindings");click(panel,"dgn-room-page");
            check(original.getDocument().getText().equals(baseline),"Navigation changed DGN");
            named(panel,"room-x",JTextField.class).setText("191");click(panel,"room-apply");
            return null;
        });
        System.out.println("Apply to shared map");
        edt(()->{capture("room-scope");click(panel,"room-shared");return null;});
        await(()->ready()&&x(panel).equals("191")&&preview.renderedScene()!=null&&tabs.getTabCount()>=5);
        edt(()->{
            check(editor(tabs.getSelectedComponent())==original,"Shared editing stole focus");
            check(UndoManager.getGlobalInstance().isUndoAvailable(file),"Shared edit is absent from DGN undo");
            UndoManager.getGlobalInstance().undo(file);return null;
        });
        await(()->preview.renderedScene()!=null&&x(panel).equals("166"));
        edt(()->{UndoManager.getGlobalInstance().redo(file);return null;});
        await(()->preview.renderedScene()!=null&&x(panel).equals("191"));
        edt(()->{click(frame.getJMenuBar(),"studio-save");return null;});
        await(()->ready()&&workspace.dirtyPaths().contains(MAP));
        check(workspace.readText(MAP,GBK).contains("191 220"),"Ctrl+S missed the room map");
        System.out.println("Undo after an explicit save");
        edt(()->{UndoManager.getGlobalInstance().undo(file);return null;});
        await(()->ready()&&x(panel).equals("166")&&preview.renderedScene()!=null);
        edt(()->{click(frame.getJMenuBar(),"studio-save");return null;});
        await(this::ready);
        check(workspace.readText(MAP,GBK).contains("166 220"),"A saved inline edit lost its linked save after undo");
        edt(()->{UndoManager.getGlobalInstance().redo(file);return null;});
        await(()->ready()&&x(panel).equals("191")&&preview.renderedScene()!=null);
        edt(()->{click(frame.getJMenuBar(),"studio-save");return null;});
        await(this::ready);
        check(workspace.readText(MAP,GBK).contains("191 220"),"Redo missed its linked save");
        edt(()->{panel.selectRoom(new Position(1,0));return null;});
        await(()->named(panel,"room-x",JTextField.class).isShowing()&&x(panel).equals("191")&&preview.renderedScene()!=null);
        edt(()->{panel.selectRoom(new Position(0,0));return null;});
        await(()->named(panel,"room-x",JTextField.class).isShowing()&&x(panel).equals("191")&&preview.renderedScene()!=null);
        System.out.println("Copy and bind just this room");
        edt(()->{
            named(panel,"room-x",JTextField.class).setText("238");click(panel,"room-apply");click(panel,"room-only");return null;
        });
        await(()->ready()&&workspace.paths().contains(COPY)&&x(panel).equals("238")&&preview.renderedScene()!=null);
        check(workspace.readText(MAP,GBK).contains("191 220"),"Original MAP changed while copying");
        check(workspace.readText(COPY,GBK).contains("238 220"),"Copy missed placement");
        System.out.println("Continue editing the independent room");
        edt(()->{
            capture("room-local");click(panel,"room-copy");return null;
        });
        await(()->ready()&&preview.renderedScene()!=null&&named(panel,"room-objects",JComboBox.class).getItemCount()==6);
        edt(()->{
            var objects=named(panel,"room-objects",JComboBox.class);
            check(objects.getSelectedIndex()==1,"The copy must be selected, got "+objects.getSelectedItem()+" at "+objects.getSelectedIndex());
            named(panel,"room-x",JTextField.class).setText("290");click(panel,"room-apply");return null;
        });
        await(()->ready()&&preview.renderedScene()!=null&&x(panel).equals("290"));
        edt(()->{
            check(named(panel,"room-scope",JButton.class).getText().contains("独立"),"Scope changed mid-edit");
            UndoManager.getGlobalInstance().undo(file);return null;
        });
        await(()->ready()&&preview.renderedScene()!=null&&x(panel).equals("238"));
        edt(()->{UndoManager.getGlobalInstance().undo(file);return null;});
        await(()->ready()&&preview.renderedScene()!=null&&named(panel,"room-objects",JComboBox.class).getItemCount()==5);
        edt(()->{
            check(workspace.readText(MAP,GBK).contains("191 220"),"Editing a copy reached the source MAP");
            UndoManager.getGlobalInstance().undo(file);return null;
        });
        await(()->ready()&&!workspace.paths().contains(COPY)&&original.getDocument().getText().equals(baseline));
        edt(()->{UndoManager.getGlobalInstance().redo(file);return null;});
        await(()->ready()&&workspace.paths().contains(COPY)&&preview.renderedScene()!=null);
        edt(()->{panel.selectRoom(new Position(1,0));frame.setSize(1024,720);return null;});
        await(()->x(panel).equals("191")&&preview.renderedScene()!=null&&named(panel,"room-x",JTextField.class).isShowing());
        edt(()->{capture("room-small");check(components(preview,ResourcePreviewPanel.Canvas.class).getFirst().getHeight()>260,"Small room preview collapsed");return null;});
    }
}
