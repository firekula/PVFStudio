package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import studio.pvf.preview.DungeonScript.Position;
import studio.pvf.sceneedit.DungeonDocument;
import studio.pvf.sceneedit.SceneCatalog;

import javax.swing.*;
import java.awt.*;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Callable;
import static org.junit.jupiter.api.Assertions.*;
import static studio.pvf.intellij.DungeonEditorPanelTest.find;

class RoomEditingTest {
    static final String DGN = "[maze info] [size] 2 1 [greed] `BBEE` [start map] 0 0 [/start map]";
    static final String MAP = "#PVF_File\r\n[dungeon] 1 2 [/dungeon]\n[type] `[normal]`\r\n"
            + "[NPC] 4 `[left]` 100 200 7 `[right]` 300 400 30 [/NPC]\n// retain this\r\n";
    static final Map<String,String> FILES = Map.of("dungeon/dungeon.lst","1 `x.dgn`",
            "map/map.lst","10 `a.map` 20 `b.map`", "map/a.map",MAP,"map/b.map",MAP.replace("100 200","120 210"),
            "npc/npc.lst","4 `merchant.npc`","npc/merchant.npc","[name] `商人`");
    private static <T> T onUi(Callable<T> action) throws Exception {
        var task=new FutureTask<>(action);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }
    static final class Fixture implements AutoCloseable {
        final CountDownLatch resolved = new CountDownLatch(1);
        final ResourcePreviewPanel preview = new ResourcePreviewPanel();
        final DungeonEditorPanel panel = new DungeonEditorPanel((stamp,change)->fail("Unexpected layout edit"),path->{},()->{},range->{});
        final SceneCanvas canvas;
        Fixture() throws Exception {
            panel.install(DungeonDocument.parse("dungeon/x.dgn",DGN),23,true,"");
            panel.setCatalog(SceneCatalog.build(FILES.keySet(),FILES::get));
            panel.previewHost().add(preview);
            preview.setDungeonEditorSource(new ResourcePreviewPanel.Source("dungeon/x.dgn",DGN,FILES::get),
                    new DungeonEditorPanel.Preview(0,new Position(0,0),10,false),
                    selection->{panel.resolvedChoices(selection);resolved.countDown();},panel);
            canvas=canvas(preview);
            assertNotNull(canvas);
            canvas.setSize(740,375);
        }
        private static SceneCanvas canvas(Container parent) {
            for(Component c:parent.getComponents()){
                if(c instanceof SceneCanvas found)return found;
                if(c instanceof Container container){var nested=canvas(container);if(nested!=null)return nested;}
            }
            return null;
        }
        void await() throws Exception {
            assertTrue(resolved.await(5,TimeUnit.SECONDS));
            onUi(()->{assertNotNull(canvas.interaction,"No art folder should still allow editing real positions");
                assertNotNull(canvas.world);return null;});
        }
        void click(String name){ find(panel,name,AbstractButton.class).doClick(); }
        void drag() {
            canvas.interaction.press(canvas.worldToView(100,320,1),false);
            canvas.interaction.drag(canvas.worldToView(134,325,1));
            canvas.interaction.release(canvas.worldToView(134,325,1));
        }
        @Override public void close() throws Exception { onUi(()->{preview.close();return null;}); }
    }

    private static RoomMapEdit.Target target(String dgn, String map) throws Exception {
        var dungeon=studio.pvf.preview.DungeonPreview.load("dungeon/x.dgn",dgn,FILES::get);
        var selection=DungeonEditorPreview.resolve(dungeon,new DungeonEditorPanel.Preview(0,new Position(0,0),10,false));
        return RoomMapEdit.Target.resolve(dgn,0,selection,map);
    }
    @Test void surfaceReplacementLeavesObjectsAndGridIntact()throws Exception{
        String raw="[tile] `a.til` `b.til` [/tile]\n[background animation] `fog.ani` `[distantback]` `[below]` [/background animation]\n"+MAP;
        var doc=studio.pvf.sceneedit.MapDocument.parse("map/a.map",raw);
        var bg=doc.entries().getFirst();
        var ani=new SceneSurfaces.Slot("远景",bg,0,false,bg.reference());
        assertEquals(raw.replace("fog.ani","sea.ani"),SceneSurfaces.replace(doc,ani,"sea.ani").applyTo(raw));
        assertThrows(java.io.IOException.class,()->doc.move(bg.id(),3,4,0));
        var tile=new SceneSurfaces.Slot("地面",null,1,false,"b.til");
        var changed=SceneSurfaces.replace(doc,tile,"grass.til").applyTo(raw);
        assertEquals(raw.replace("b.til","grass.til"),changed);
        assertThrows(java.io.IOException.class,()->SceneSurfaces.replace(doc,tile,"a.ani"));
    }
    @Test void summaryLinkOpensTheSelectedDefinitionAndProtectsUnappliedFields()throws Exception{
        try(var f=onUi(Fixture::new)){
            f.await();onUi(()->{
                var opened=new java.util.ArrayList<String>();
                f.panel.roomEditor().onOpen(opened::add);
                var link=find(f.panel,"room-object-summary",JLabel.class);
                var click=new java.awt.event.MouseEvent(link,java.awt.event.MouseEvent.MOUSE_CLICKED,1,0,5,5,1,false,1);
                link.dispatchEvent(click);assertEquals(java.util.List.of("npc/merchant.npc"),opened);
                find(f.panel,"room-property-facing",JComboBox.class).setSelectedItem("right");
                assertFalse(f.panel.finishEditing());
                link.dispatchEvent(click);assertEquals(1,opened.size());
                f.click("room-property-reset");assertTrue(f.panel.finishEditing());
                return null;
            });
        }
    }
    @Test void pendingUndoRedoAndGatePositions()throws Exception{
        var src=MAP+"[pathgate pos] 16 216 1104 216 537 176 560 348\n";
        var map=studio.pvf.sceneedit.MapDocument.parse("map/a.map",src);
        var gate=map.entries().stream().filter(e->e.id().section().equals("pathgate pos")).findFirst().orElseThrow();
        assertEquals(src.replace("16 216","32 240"),map.move(gate.id(),32,240,0).applyTo(src));
        assertThrows(java.io.IOException.class,()->map.copy(gate.id()));
        assertThrows(java.io.IOException.class,()->map.remove(gate.id()));
        assertThrows(java.io.IOException.class,()->map.move(gate.id(),32,240,1));
        try(var f=onUi(Fixture::new)){
            f.await();onUi(()->{
                f.drag();var panel=f.panel.roomEditor();
                assertTrue(panel.history(false));assertTrue(panel.finishEditing());
                assertEquals("100",find(f.panel,"room-x",JTextField.class).getText());
                assertTrue(panel.history(true));
                assertEquals("134",find(f.panel,"room-x",JTextField.class).getText());
                f.click("room-cancel");
                return null;
            });
        }
    }
    @Test void aBoundRoomCanBeEditedBeforeConnectingItsDoorsWithoutChangingThePlayableLayout()throws Exception{
        var text="[maze info] [size] 2 1 [greed] `AAAA` [start map] 0 0 [/start map] "
                +"[map specification] 1 0 10 20 [/map specification]";
        var dungeon=studio.pvf.preview.DungeonPreview.load("dungeon/x.dgn",text,FILES::get);
        var room=new Position(1,0);
        var selected=DungeonEditorPreview.resolve(dungeon,new DungeonEditorPanel.Preview(0,room,20,false));
        assertNotNull(selected,"An unconnected explicitly bound room still needs authoring");
        assertEquals(20,selected.map().id());
        assertEquals(0,selected.room().mask());
        assertNull(dungeon.arrange(0,new Position(0,0),null,0).room(room),"Authoring cannot connect a room on its own");
        var empty=studio.pvf.preview.DungeonPreview.load("dungeon/x.dgn",text.substring(0,text.indexOf("[map specification]")),FILES::get);
        assertNull(DungeonEditorPreview.resolve(empty,new DungeonEditorPanel.Preview(0,room,null,false)));
    }

    @Test void releasingDragKeepsEditableCoordinatesAndHitTargetsUntilScopeIsChosen() throws Exception {
        try(var f=onUi(Fixture::new)){
            f.await();
            onUi(()->{
                var changes=new java.util.ArrayList<String>();
                f.panel.roomEditor().onCommit((edit,local)->changes.add(edit.change().applyTo(RoomMapEdit.normalize(MAP))));
                var list=find(f.panel,"room-objects",JComboBox.class);
                var x=find(f.panel,"room-x",JTextField.class);
                var y=find(f.panel,"room-y",JTextField.class);
                f.drag();
                assertNotNull(f.canvas.interaction,"A proposed move must not disable picking");
                assertEquals("134",x.getText());assertEquals("205",y.getText());
                assertTrue(x.isEnabled()&&list.isEnabled());
                assertTrue(find(f.panel,"room-details",JButton.class).isEnabled());
                assertEquals(0,changes.size());
                f.canvas.interaction.press(f.canvas.worldToView(100,320,1),false);
                assertEquals(-1,list.getSelectedIndex(),"The old position must no longer hit");
                f.canvas.interaction.press(f.canvas.worldToView(134,325,1),false);
                assertEquals(0,list.getSelectedIndex(),"Hit test the new position");
                f.canvas.interaction.release(f.canvas.worldToView(150,336,1));
                assertEquals("150",x.getText(),"A second drag starts at the provisional position");
                f.canvas.interaction.press(f.canvas.worldToView(300,490,1),false);
                assertEquals(1,list.getSelectedIndex());
                assertEquals("300",x.getText());
                f.canvas.interaction.release(f.canvas.worldToView(310,488,1));
                assertEquals("310",x.getText());
                list.setSelectedIndex(0);
                assertEquals("150",x.getText());
                assertFalse(f.panel.finishEditing());
                assertTrue(changes.isEmpty());
                f.click("room-shared");
                assertEquals(java.util.List.of(RoomMapEdit.normalize(MAP).replace("100 200","150 216")
                        .replace("300 400","310 398")),changes,"One guarded write for both objects");
                return null;
            });
        }
    }
    @Test void reversingOneOfTwoMovesShowsTheRemainingPlacementAndKeepsTheOthersDetails()throws Exception {
        try(var f=onUi(Fixture::new)){
            f.await();
            onUi(()->{
                var changes=new java.util.ArrayList<String>();
                f.panel.roomEditor().onCommit((edit,local)->changes.add(edit.change().applyTo(RoomMapEdit.normalize(MAP))));
                f.drag();
                f.canvas.interaction.press(f.canvas.worldToView(300,490,1),false);
                f.canvas.interaction.release(f.canvas.worldToView(310,488,1));
                var proposal=find(f.panel,"room-proposal",JLabel.class);
                assertTrue(proposal.getText().contains("2 个对象"));
                f.canvas.interaction.press(f.canvas.worldToView(310,488,1),false);
                f.canvas.interaction.release(f.canvas.worldToView(300,490,1));
                assertTrue(proposal.getText().contains("134, 205, 0"),proposal::getText);
                assertTrue(find(f.panel,"room-object-position",JLabel.class).getText().contains("X 300"));
                assertTrue(find(f.panel,"room-object-properties",JTextArea.class).getText().contains("第 2 个"));
                f.click("room-only");
                assertEquals(java.util.List.of(RoomMapEdit.normalize(MAP).replace("100 200","134 205")),changes);
                return null;
            });
        }
    }
    @Test void escapeAndReverseDragRestoreThePreviewAndReleaseNavigation()throws Exception {
        try(var f=onUi(Fixture::new)){
            f.await();
            onUi(()->{
                f.panel.roomEditor().onCommit((edit,local)->fail("Unconfirmed edit"));
                f.drag();
                var key=KeyStroke.getKeyStroke("ESCAPE");
                var action=f.canvas.getActionMap().get(f.canvas.getInputMap(JComponent.WHEN_FOCUSED).get(key));
                action.actionPerformed(new java.awt.event.ActionEvent(f.canvas,1,"esc"));
                assertTrue(f.panel.finishEditing(),"Escape must release the scope prompt");
                assertEquals("100",find(f.panel,"room-x",JTextField.class).getText());
                f.drag();
                assertFalse(TabWorkbenchSmoke.components(f.panel,JLabel.class).stream().anyMatch(label->
                        label.getText()!=null&&label.getText().startsWith("已取消")),"Stale cancellation message during a new drag");
                f.canvas.interaction.press(f.canvas.worldToView(134,325,1),false);
                f.canvas.interaction.release(f.canvas.worldToView(100,320,1));
                assertTrue(f.panel.finishEditing(),"Moving back to the source should clear an empty pending change");
                return null;
            });
        }
    }
    @Test void roomLabelsResolveReferencesAndDoNotLeakDictionaryKeys()throws Exception {
        var files=new java.util.HashMap<>(FILES);
        files.put("npc/merchant.npc","[name] <8::name_45>");
        files.put("string.lst","8 `npc/npc.chn.str`");
        files.put("npc/npc.chn.str","name_45>商贩\n");
        var doc=studio.pvf.sceneedit.MapDocument.parse("map/a.map",MAP);
        var key=doc.entries().getFirst().id();
        assertEquals("商贩",RoomMapEdit.Target.names(doc,files::get).get(key));
        files.remove("npc/npc.chn.str");
        assertFalse(RoomMapEdit.Target.names(doc,files::get).containsKey(key));
    }
    @Test void aSubmittedScopeCannotRaceARoomSwitch() throws Exception{
        try(var f=onUi(Fixture::new)){
            f.await();
            onUi(()->{
                var changes=new java.util.ArrayList<RoomMapEdit>();
                f.panel.roomEditor().onCommit((edit,local)->changes.add(edit));
                f.drag();f.click("room-only");
                assertEquals(1,changes.size());
                f.panel.selectRoom(new Position(1,0));
                assertEquals(new Position(0,0),f.panel.position());
                f.panel.roomEditor().failed("cancelled");
                f.panel.selectRoom(new Position(1,0));
                assertEquals(new Position(1,0),f.panel.position());
                return null;
            });
        }
    }
    @Test void localCopyKeepsOtherAutomaticCandidatesAndCannotEnterTheNeighborPool() throws Exception {
        var target=target(DGN,MAP);
        assertEquals(2,target.uses().size());
        assertTrue(target.automatic());
        var doc=target.document();
        var move=doc.move(doc.entries().getFirst().id(),145,201,0);
        var edit=new RoomMapEdit(target,23,move);
        assertThrows(java.io.IOException.class,()->edit.privateText(MAP+"// stale"));
        String changed=edit.privateText(MAP);
        assertEquals(MAP.replace("[dungeon] 1 2 [/dungeon]","   ").replace("100 200","145 201"),changed);
        var request=new studio.pvf.sceneedit.MapRegistration.Request(FILES.keySet(),"map/a.map","map/a_local.map",
                new byte[]{1},MAP,FILES.get("map/map.lst"),"dungeon/x.dgn",DGN,0,new Position(0,0),false,null,65535);
        var copy=MapCloneCommand.prepare(request,java.nio.charset.StandardCharsets.UTF_8,new byte[]{1},new byte[]{2},edit);
        assertEquals(changed,copy.documentTexts().get("map/a_local.map"));
        assertFalse(copy.documentTexts().containsKey("map/a.map"));
        var files=new java.util.HashMap<>(FILES);
        files.putAll(copy.documentTexts());
        var dungeon=studio.pvf.preview.DungeonPreview.load("dungeon/x.dgn",files.get("dungeon/x.dgn"),files::get);
        assertEquals(java.util.List.of(copy.registration().mapId(),20),dungeon.definition().mazes().getFirst().maps().get(new Position(0,0)));
        assertEquals(java.util.List.of(10,20),dungeon.candidates(0,new Position(1,0),false).stream().map(m->m.id()).toList());
    }
    @Test void localCopyRejectsUnknownMembershipAndDoesNotGuess() throws Exception {
        String unknown=MAP.replace("1 2 [/dungeon]","1 `unknown` [/dungeon]");
        var target=target(DGN,unknown);
        var doc=target.document();
        var edit=new RoomMapEdit(target,23,doc.remove(doc.entries().getFirst().id()));
        assertThrows(java.io.IOException.class,()->edit.privateText(unknown));
    }
    @Test void copyingBossAndSealRoomsPreservesOtherRolesAndUnusedReferences()throws Exception{
        String dgn="[hell dungeon] 1\n[hit count] 1 2 3 4 5\n"
                +DGN+"\n[boss map] 1 0 [/boss map]\n"
                +"[map specification] 0 0 1 10 [/map specification]\n"
                +"[map specification] 1 0 10 [/map specification]\n"
                +"[boss map specification] 1 0 10 20 [/boss map specification]\n"
                +"[seal door map index] 20\n[seal door pos] 0 0\n";
        var dungeon=studio.pvf.preview.DungeonPreview.load("dungeon/x.dgn",dgn,FILES::get);
        String raw=FILES.get("map/b.map");
        for(boolean seal:java.util.List.of(false,true)){
            var at=new Position(seal?0:1,0);
            var room=DungeonEditorPreview.resolve(dungeon,new DungeonEditorPanel.Preview(0,at,20,seal));
            var target=RoomMapEdit.Target.resolve(dgn,0,room,raw);
            assertEquals(seal,target.hell());
            assertEquals(!seal,target.boss());
            var doc=target.document();
            var edit=new RoomMapEdit(target,23,doc.move(doc.entries().getFirst().id(),177,220,0));
            var request=new studio.pvf.sceneedit.MapRegistration.Request(FILES.keySet(),"map/b.map","map/b_local.map",
                    new byte[]{1},raw,FILES.get("map/map.lst"),"dungeon/x.dgn",dgn,0,at,!seal,null,65535,seal);
            var prepared=edit.preparePrivate(request);
            assertEquals(2,prepared.mapId(),"ID 1 is still referenced by a different room even though the index lacks it");
            String expected=seal?dgn.replace("map index] 20","map index] 2"):dgn.replace("1 0 10 20","1 0 10 2");
            assertEquals(expected,prepared.dungeonEdit().applyTo(dgn));
            assertTrue(prepared.mapText().contains("177 220"));
        }
    }
    @Test void roomCanvasUsesRealCoordinatesWithoutArtAndCancellingOrPreviewingNeverWrites() throws Exception {
        try(var f=onUi(Fixture::new)){
            f.await();
            onUi(()->{
                assertEquals(2,find(f.panel,"room-objects",JComboBox.class).getItemCount());
                assertTrue(find(f.panel,"room-objects",JComboBox.class).getItemAt(0).toString().contains("商人"));
                assertTrue(find(f.panel,"room-objects",JComboBox.class).getItemAt(1).toString().contains("#7"));
                assertEquals(10,f.panel.preview().mapId());
                f.drag();
                var summary=find(f.panel,"room-proposal",JLabel.class).getText();
                assertTrue(summary.contains("商人")&&summary.contains("134, 205, 0"),summary);
                assertTrue(find(f.panel,"room-only",JButton.class).isVisible());
                assertFalse(f.panel.finishEditing(),"A scope choice must be explicit");
                f.click("room-cancel");
                assertTrue(f.panel.finishEditing());
                f.click("room-preview");
                if(f.canvas.interaction!=null)f.drag();
                assertTrue(f.panel.finishEditing());
                f.click("room-neighbor-right");
                assertEquals(new Position(1,0),f.panel.position());
                return null;
            });
        }
    }
    @Test void refreshPreservesInputOnlyOnTheExactSameRoomSnapshotAndAnErrorNeverLocksNavigation() throws Exception {
        try(var f=onUi(Fixture::new)){
            f.await();
            var data=studio.pvf.preview.DungeonPreview.load("dungeon/x.dgn",DGN,FILES::get);
            var room=DungeonEditorPreview.resolve(data,new DungeonEditorPanel.Preview(0,new Position(0,0),10,false));
            onUi(()->{
                var editor=f.panel.roomEditor();
                var field=find(f.panel,"room-x",JTextField.class);
                field.setText("178");
                editor.suspend("刷新中");
                editor.attach(f.canvas,room,target(DGN,MAP),23,true);
                assertEquals("178",field.getText());
                assertFalse(editor.finishEditing());
                editor.suspend("刷新中");
                editor.attach(f.canvas,room,target(DGN,MAP.replace("100 200","111 222")),23,true);
                assertEquals("111",field.getText());
                assertTrue(editor.finishEditing());
                field.setText("115");
                f.click("room-apply");
                assertFalse(editor.finishEditing());
                editor.detach("没有地图");
                assertTrue(editor.finishEditing(),"An invisible proposal cannot trap the user");
                return null;
            });
        }
    }
    @Test void creatingOrCopyingAnObjectSelectsTheNewPlacement() throws Exception{
        for(boolean copy:java.util.List.of(false,true)){
            try(var f=onUi(Fixture::new)){
                f.await();
                var data=studio.pvf.preview.DungeonPreview.load("dungeon/x.dgn",DGN,FILES::get);
                var room=DungeonEditorPreview.resolve(data,new DungeonEditorPanel.Preview(0,new Position(0,0),10,false));
                onUi(()->{
                    var editor=f.panel.roomEditor();
                    editor.onCommit((change,local)->{
                        var result=change.change().applyTo(RoomMapEdit.normalize(MAP));
                        editor.applied(change,10,"map/a.map",false);
                        editor.attach(f.canvas,room,target(DGN,result),23,true);
                    });
                    if(copy)f.click("room-copy");
                    else{
                        editor.place(studio.pvf.preview.EntityScript.Kind.NPC,4);
                        f.canvas.interaction.press(f.canvas.worldToView(355,433,1),false);
                    }
                    f.click("room-shared");
                    assertEquals(copy?1:2,find(f.panel,"room-objects",JComboBox.class).getSelectedIndex());
                    assertEquals(copy?"100":"355",find(f.panel,"room-x",JTextField.class).getText());
                    return null;
                });
            }
        }
    }
    @Test void movingBetweenRoomsReusesOnlyTheUnchangedDungeonIndex()throws Exception{
        try(var f=onUi(Fixture::new)){
            f.await();
            var indexReads=new java.util.concurrent.atomic.AtomicInteger();
            var activeMapReads=new java.util.concurrent.atomic.AtomicInteger();
            var source=new ResourcePreviewPanel.Source("dungeon/x.dgn",DGN,path->{
                if(path.equals("map/map.lst"))indexReads.incrementAndGet();
                if(path.equals("map/a.map"))activeMapReads.incrementAndGet();
                return FILES.get(path);
            });
            for(int step=0;step<4;step++){
                var at=new Position(step%2,0);
                var revision=new ResourcePreviewPanel.RoomRevision(step==3?2:1,
                        Map.of("dungeon/x.dgn",23L,"map/a.map",step>=2?7L:6L));
                var loaded=new CountDownLatch(1);
                onUi(()->{
                    f.panel.selectRoom(at);
                    f.preview.setDungeonEditorSource(source,new DungeonEditorPanel.Preview(0,at,10,false),
                            selection->{f.panel.resolvedChoices(selection);loaded.countDown();},f.panel,revision);
                    return null;
                });
                assertTrue(loaded.await(5,TimeUnit.SECONDS));
                assertEquals(Math.max(1,step),indexReads.get(),"Unexpected index reads at step "+step);
                assertEquals(indexReads.get()+step+1,activeMapReads.get(),"Always re-read the displayed MAP");
            }
        }
    }
    @Test void switchingRoomsRetiresThePreviousCanvasBeforeTheAsynchronousLoadStarts() throws Exception{
        try(var f=onUi(Fixture::new)){
            f.await();
            onUi(()->{
                f.panel.selectRoom(new Position(1,0));
                assertNull(f.canvas.interaction);
                assertNull(f.canvas.roomOverlay);
                var image=new java.awt.image.BufferedImage(740,375,java.awt.image.BufferedImage.TYPE_INT_RGB);
                var graphics=image.createGraphics();
                try{
                    f.canvas.paint(graphics);
                    assertEquals(image.getRGB(6,6),image.getRGB(22,6),"Keep the room backdrop instead of flashing the sprite checkerboard");
                    f.preview.setSource(null);
                    f.canvas.paint(graphics);
                    assertNotEquals(image.getRGB(6,6),image.getRGB(22,6),"Ordinary asset previews retain their checkerboard");
                }finally{graphics.dispose();}
                return null;
            });
        }
    }
    @Test void choosingScopeAppliesOnlyTheProposedPlacementUsingMapCoordinates() throws Exception {
        for(String command:java.util.List.of("drag","add","coordinates","copy","delete")){
            try(var f=onUi(Fixture::new)){
                f.await();
                onUi(()->{
                    var changes=new java.util.ArrayList<String>();
                    f.panel.roomEditor().onCommit((edit,local)->{
                        assertEquals(command.equals("coordinates"),local);
                        assertEquals(23,edit.version());
                        assertEquals(10,edit.target().id());
                        changes.add(edit.change().applyTo(RoomMapEdit.normalize(MAP)));
                    });
                    switch(command){
                        case "drag"->f.drag();
                        case "add"->{
                            f.panel.roomEditor().place(studio.pvf.preview.EntityScript.Kind.NPC,4);
                            f.canvas.interaction.press(f.canvas.worldToView(400,275,1),false);
                        }
                        case "coordinates"->{
                            find(f.panel,"room-x",JTextField.class).setText("164");
                            assertFalse(f.panel.finishEditing());
                            f.click("room-apply");
                        }
                        default->f.click("room-"+command);
                    }
                    assertTrue(changes.isEmpty());
                    assertFalse(f.panel.finishEditing(),command);
                    f.click(command.equals("coordinates")?"room-only":"room-shared");
                    assertEquals(1,changes.size());
                    var entries=studio.pvf.sceneedit.MapDocument.parse("map/a.map",changes.getFirst()).entries();
                    switch(command){
                        case "drag"->{assertEquals(134,entries.getFirst().x());assertEquals(205,entries.getFirst().y());}
                        case "add"->{assertEquals(3,entries.size());assertEquals(400,entries.getLast().x());assertEquals(155,entries.getLast().y());}
                        case "coordinates"->assertEquals(164,entries.getFirst().x());
                        case "copy"->assertEquals(3,entries.size());
                        default->assertEquals(1,entries.size());
                    }
                    return null;
                });
            }
        }
    }
}
