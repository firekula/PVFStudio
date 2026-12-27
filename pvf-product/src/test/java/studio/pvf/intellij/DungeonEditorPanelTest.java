package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import studio.pvf.sceneedit.*;
import studio.pvf.preview.DungeonScript.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class DungeonEditorPanelTest {
    static final String SOURCE = "[hell dungeon] 1\n[hit count] 1 2 3 4 5\n[maze info]\n[size] 3 1\n[greed] `BBEEAA`\n"
            + "[map specification] 0 0 10 [/map specification]\n[map specification] 1 0 11 [/map specification]\n"
            + "[start map] 0 0 [/start map]\n[boss map] 1 0 [/boss map]\n[seal door map index] 20\n[seal door pos] 0 0\n"
            + "[maze info]\n[size] 1 1\n[greed] `AA`\n[start map] 0 0 [/start map]\n[escape hell] 1\n";
    static class Harness {
        String text = SOURCE; DungeonEditorPanel panel; List<String> opened = new ArrayList<>();
        Harness() throws Exception {
            panel = new DungeonEditorPanel((version, edit) -> { text = edit.applyTo(text); install(); }, opened::add, () -> {}, range -> {});
            panel.setCatalog(SceneCatalog.build(Set.of("map/map.lst", "map/a.map", "map/b.map", "map/hell.map"),
                    path -> path.equals("map/map.lst") ? "10 `a.map`\n11 `b.map`\n20 `hell.map`" : null)); install();
        }
        void install() throws Exception { panel.install(DungeonDocument.parse("dungeon/x.dgn", text), 1, true, ""); }
        DungeonDocument document() throws Exception { return DungeonDocument.parse("dungeon/x.dgn",text); }
        void click(String name) { find(panel, name, AbstractButton.class).doClick(); }
        void value(String name,String value) {
            if(name.equals("dgn-room-maps")||name.equals("dgn-room-boss-maps")) {
                var field=find(panel,name,MultiSelectDropdown.class);
                for(Object id:List.copyOf(field.selected()))field.toggle(id);
                if(!value.isBlank())for(String id:value.split(","))field.toggle(Integer.valueOf(id.trim()));
            } else find(panel,name,JTextField.class).setText(value);
        }
    }
    @Test void pendingCandidateChangesMustBeAppliedOrDiscardedBeforeMovingRooms() throws Exception {
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();
            h.value("dgn-room-maps","10,11");
            h.panel.selectRoom(new Position(1,0));
            assertEquals(new Position(0,0),h.panel.position());
            assertEquals(List.of(10,11),find(h.panel,"dgn-room-maps",MultiSelectDropdown.class).selected());
            find(h.panel,"dgn-editor-maze",JComboBox.class).setSelectedIndex(1);
            assertEquals(0,h.panel.preview().maze());
            h.click("dgn-discard-maps");
            h.panel.selectRoom(new Position(1,0));
            assertEquals(new Position(1,0),h.panel.position());
            assertEquals(SOURCE,h.text);
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void opensAtAUsableStartingRoomAndKeepsDeliberatelySelectedEmptyCells() throws Exception {
        SwingUtilities.invokeAndWait(() -> {try{
            var panel=new DungeonEditorPanel((stamp,edit)->{}, path->{}, ()->{}, range->{});
            String src="[maze info] [size] 3 1 [greed] `AABBEE` [start map] 1 0 [/start map]";
            var doc=DungeonDocument.parse("dungeon/entry.dgn",src);
            panel.install(doc,1,true,"");
            assertEquals(new Position(1,0),panel.position());
            panel.selectRoom(new Position(0,0));
            panel.install(doc,1,true,"");
            assertEquals(new Position(0,0),panel.position());
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void emptyClickCreatesRoomConnectsBothWaysAndNavigatesActualMap() throws Exception {
        SwingUtilities.invokeAndWait(() -> { try {
            var h = new Harness(); JComponent grid = find(h.panel,"dgn-editor-grid",JComponent.class);
            grid.dispatchEvent(new MouseEvent(grid, MouseEvent.MOUSE_PRESSED,0,0,2*64+32,32,1,false));
            assertEquals(new Position(2,0), h.panel.position());
            h.value("dgn-room-maps","10, 11");h.value("dgn-room-boss-maps","20"); h.click("dgn-apply-maps");
            assertEquals(List.of(10,11),h.document().mazes().getFirst().layout().maps().get(new Position(2,0)));
            assertEquals(List.of(20),h.document().mazes().getFirst().layout().bossMaps().get(new Position(2,0)));
            h.click("dgn-connect-left"); assertTrue(h.document().mazes().getFirst().layout().connected(new Position(2,0),Direction.LEFT));
            h.click("dgn-open-map"); assertEquals(List.of("map/a.map"),h.opened);
            h.click("dgn-start"); h.click("dgn-boss");
            assertEquals(2,h.document().mazes().getFirst().layout().starts().size());
            assertEquals(new Position(0,0),h.document().hell(0).position());
            h.click("dgn-delete-room"); assertFalse(h.document().mazes().getFirst().rooms().contains(new Position(2,0)));
        } catch(Exception e) { throw new RuntimeException(e); } });
    }
    @Test void mazeAndHellEditsStayIndependentAndRecoverFromInvalidSource() throws Exception {
        SwingUtilities.invokeAndWait(() -> { try {
            var h = new Harness(); h.panel.selectRoom(new Position(1,0)); h.click("dgn-hell-here");
            assertEquals(new Position(1,0),h.document().hell(0).position());
            assertEquals(List.of(new Position(1,0)),h.document().mazes().getFirst().layout().bosses());
            find(h.panel,"dgn-editor-maze",JComboBox.class).setSelectedIndex(1);
            assertTrue(find(h.panel,"dgn-escape-hell",JCheckBox.class).isSelected());
            h.value("dgn-hell-map","20"); h.click("dgn-hell-here"); h.click("dgn-escape-hell");
            assertFalse(h.document().hell(1).excluded()); assertEquals(20,h.document().hell(0).mapId());
            h.click("dgn-copy-maze"); assertEquals(3,h.document().mazes().size());
            String beforePreview=h.text; find(h.panel,"dgn-preview-mode",JComboBox.class).setSelectedIndex(1);
            assertEquals(beforePreview,h.text,"Preview mode must not write source");
            h.click("dgn-new-maze"); assertEquals(4,h.document().mazes().size());
            h.panel.install(h.document(),2,false,"syntax error");
            assertFalse(find(h.panel,"dgn-apply-maps",JButton.class).isEnabled());
            h.install(); assertTrue(find(h.panel,"dgn-apply-maps",JButton.class).isEnabled());
            assertTrue(h.panel.cropSummary(1,1).contains("0"));
        } catch(Exception e) { throw new RuntimeException(e); } });
    }
    @Test void newlyEnabledHellUsesExistingArchiveTemplateAndKeepsExistingDifficultyShape() throws Exception {
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();h.text=h.text.replace("[hell dungeon] 1","[hell dungeon] 0").replace("[hit count] 1 2 3 4 5\n","").replace("[seal door map index] 20","").replace("[seal door pos] 0 0","");h.install();
            h.panel.onHellTemplates(done -> done.accept(List.of(new DungeonEditorPanel.HellTemplate("dungeon/template.dgn",new DungeonDocument.HellSettings(true,false,20,new Position(1,0),List.of(3,4,5,6),7,8)))));
            h.panel.hellTemplatePicker(values -> values.getFirst());h.click("dgn-hell-enabled");
            assertTrue(h.document().hell(0).enabled());assertEquals(List.of(3,4,5,6),h.document().hell(0).hitCounts());assertEquals(new Position(0,0),h.document().hell(0).position());assertEquals(8,h.document().hell(0).coinLimit());
            String before=h.text;h.click("dgn-open-hell-map");assertEquals(before,h.text);assertEquals(List.of("map/hell.map"),h.opened);
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void fixedLayoutsAndUnverifiedEscapeSupportHaveDisabledControls() throws Exception {
        SwingUtilities.invokeAndWait(() -> { try {
            var h=new Harness();
            String first=SOURCE.substring(0,SOURCE.lastIndexOf("[maze info]")).replace("1 2 3 4 5","1 2 3 4");
            h.panel.install(DungeonDocument.parse("dungeon/x.dgn",first),2,true,"");
            assertFalse(find(h.panel,"dgn-escape-hell",JCheckBox.class).isEnabled());
            h.panel.install(DungeonDocument.parse("dungeon/x.dgn","[warroom map index] 10"),3,true,"");
            assertFalse(find(h.panel,"dgn-apply-maps",JButton.class).isEnabled());
        } catch(Exception e) { throw new RuntimeException(e); } });
    }
    @Test void sourceGridCaretAndOnlyRoleActionsPreserveIndependentHellConfiguration() throws Exception {
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();h.panel.selectSourceOffset(h.text.indexOf("BBEEAA")+4);assertEquals(new Position(2,0),h.panel.position());
            h.value("dgn-room-maps","10");h.click("dgn-apply-maps");h.click("dgn-only-start");h.click("dgn-only-boss");
            assertEquals(List.of(new Position(2,0)),h.document().mazes().getFirst().layout().starts());assertEquals(List.of(new Position(2,0)),h.document().mazes().getFirst().layout().bosses());
            assertTrue(h.panel.activeHellAt(new Position(0,0)));h.text=h.text.replace("[hell dungeon] 1","[hell dungeon] 0");h.install();assertFalse(h.panel.activeHellAt(new Position(0,0)));
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void firstLayoutReservesOnlyOneCompactObjectBarAndSwitchingBackKeepsTheSceneVisible()throws Exception{
        SwingUtilities.invokeAndWait(()->{try{
            var h=new Harness();
            var split=(JSplitPane)((BorderLayout)h.panel.getLayout()).getLayoutComponent(BorderLayout.CENTER);
            for(int width:new int[]{980,750}){
                h.panel.setSize(width,630);h.panel.doLayout();split.doLayout();
                assertTrue(h.panel.previewHost().getHeight()>400,"Initial room area collapsed at "+width);
                assertTrue(split.getRightComponent().getHeight()<=130);
                h.click("dgn-binding-page");split.doLayout();
                assertEquals(JSplitPane.HORIZONTAL_SPLIT,split.getOrientation());
                h.click("dgn-room-page");split.doLayout();
                assertTrue(h.panel.previewHost().getHeight()>400);
            }
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void oneFullHeightPreviewWithCompactRoomSelectionAndNoEmptyDiagnosticFooter()throws Exception{
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();var split=(JSplitPane)((BorderLayout)h.panel.getLayout()).getLayoutComponent(BorderLayout.CENTER);
            assertSame(h.panel.previewHost(),split.getLeftComponent(),"The main column must contain only the full preview");
            assertNotNull(find((Container)split.getRightComponent(),"dgn-editor-grid",JComponent.class));
            var footer=((BorderLayout)h.panel.getLayout()).getLayoutComponent(BorderLayout.SOUTH);assertTrue(footer.getPreferredSize().height<40,"An empty diagnostics area must not reserve rows");
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void roomGridClearsOldScenePixelsAndInspectorNeverScrolls()throws Exception{
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();var grid=find(h.panel,"dgn-editor-grid",JComponent.class);grid.setSize(320,180);var pixels=new java.awt.image.BufferedImage(320,180,java.awt.image.BufferedImage.TYPE_INT_RGB);var g=pixels.createGraphics();g.setColor(Color.MAGENTA);g.fillRect(0,0,320,180);grid.paint(g);g.dispose();assertNotEquals(Color.MAGENTA.getRGB(),pixels.getRGB(250,140),"A room grid must erase cached map pixels");
            var field=find(h.panel,"dgn-room-maps",MultiSelectDropdown.class);assertNull(SwingUtilities.getAncestorOfClass(JScrollPane.class,field));assertNull(SwingUtilities.getAncestorOfClass(JScrollPane.class,grid));assertNotNull(find(h.panel,"dgn-inspector-tabs",JTabbedPane.class));
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void automaticPoolsAreVisibleEditableAndUntouchedPoolsStayAutomatic()throws Exception{
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();h.text="[maze info] [size] 2 1 [greed] `BBEE` [start map] 0 0 [/start map] [boss map] 1 0 [/boss map]";h.install();
            var files=Map.of("dungeon/dungeon.lst","1 `x.dgn`","map/map.lst","10 `a.map` 20 `b.map`","map/a.map","[dungeon] 1 [type] `[normal]` [greed] `BBBBEEEE`","map/b.map","[dungeon] 1 [type] `[boss]` [greed] `BBBBEEEE`");
            h.panel.setMapBossContent(Map.of(10,MapBossContent.NONE,20,MapBossContent.BOSS));var dungeon=studio.pvf.preview.DungeonPreview.load("dungeon/x.dgn",h.text,files::get);var choice=DungeonEditorPreview.resolve(dungeon,h.panel.preview());String unchanged=h.text;h.panel.resolvedChoices(choice);
            assertEquals(List.of(10),find(h.panel,"dgn-room-maps",MultiSelectDropdown.class).selected());assertEquals(List.of(20),find(h.panel,"dgn-room-boss-maps",MultiSelectDropdown.class).selected());assertEquals(unchanged,h.text);
            h.value("dgn-room-maps","99");h.panel.resolvedChoices(choice);assertEquals(List.of(99),find(h.panel,"dgn-room-maps",MultiSelectDropdown.class).selected(),"An async pool resolution must not overwrite choices");
            h.click("dgn-discard-maps");h.panel.resolvedChoices(choice);h.value("dgn-room-boss-maps","20");h.click("dgn-apply-maps");
            assertFalse(h.document().mazes().getFirst().layout().maps().containsKey(new Position(0,0)),"Displaying an automatic pool must not silently pin it");assertEquals(List.of(20),h.document().mazes().getFirst().layout().bossMaps().get(new Position(0,0)));
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void roleDropdownsSupportMultipleOverlappingCandidates()throws Exception{
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();h.text=h.text.replace("BBEEAA","BBFFEE");h.install();
            var starts=find(h.panel,"dgn-start-rooms",MultiSelectDropdown.class);var bosses=find(h.panel,"dgn-boss-rooms",MultiSelectDropdown.class);
            starts.toggle(new Position(1,0));bosses.toggle(new Position(2,0));
            assertEquals(List.of(new Position(0,0),new Position(1,0)),h.document().mazes().getFirst().layout().starts());
            assertEquals(List.of(new Position(1,0),new Position(2,0)),h.document().mazes().getFirst().layout().bosses());
            h.panel.selectRoom(new Position(2,0));assertEquals(2,starts.selected().size());assertEquals(2,bosses.selected().size());
            var grid=find(h.panel,"dgn-editor-grid",JComponent.class);grid.setSize(192,64);var image=new java.awt.image.BufferedImage(192,64,2);grid.paint(image.createGraphics());
            assertTrue(hasColor(image,0,64,new Color(66,190,125)));assertTrue(hasColor(image,64,128,new Color(66,190,125)));
            assertTrue(hasColor(image,64,128,new Color(245,157,66)));assertTrue(hasColor(image,128,192,new Color(245,157,66)));
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void changingBossPoolPreservesUntouchedExplicitDuplicatesAndSource()throws Exception{
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();h.text=h.text.replace("[map specification] 0 0 10", "[map specification] 0  0\t+10 10   0011");h.install();String before=h.text;
            h.value("dgn-room-boss-maps","20, 21");h.click("dgn-apply-maps");
            String expected=DungeonDocument.parse("dungeon/x.dgn",before).setCandidates(0,new Position(0,0),true,List.of(20,21)).applyTo(before);
            assertEquals(expected,h.text,"Untouched ordinary IDs, multiplicity and formatting must survive a Boss edit");
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void diagnosticsDoNotReserveExtraRowsBelowFixedInspector()throws Exception{
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();h.text="[maze info] [size] 3 1 [greed] `AAAAAA` [map specification] 0 0 10 [/map specification] [map specification] 1 0 11 [/map specification] [map specification] 2 0 20 [/map specification] [start map] 0 0 [/start map] [boss map] 2 0 [/boss map]";h.install();
            assertTrue(h.document().diagnostics().size()>=3);var footer=((BorderLayout)h.panel.getLayout()).getLayoutComponent(BorderLayout.SOUTH);assertTrue(footer.getPreferredSize().height<40,"Diagnostics must not steal rows from fixed-page actions");
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void delayedBossClassificationRestoresAutomaticDisplayAndPreservesStagedEdits()throws Exception{
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();h.text="[maze info] [size] 2 1 [greed] `BBEE` [start map] 0 0 [/start map] [boss map] 1 0 [/boss map]";h.install();
            var files=Map.of("dungeon/dungeon.lst","1 `x.dgn`","map/map.lst","10 `a.map` 20 `b.map`","map/a.map","[dungeon] 1 [type] `[normal]` [greed] `BBBBEEEE`","map/b.map","[dungeon] 1 [type] `[boss]` [greed] `BBBBEEEE`");var choice=DungeonEditorPreview.resolve(studio.pvf.preview.DungeonPreview.load("dungeon/x.dgn",h.text,files::get),h.panel.preview());h.panel.resolvedChoices(choice);
            h.panel.setMapBossContent(Map.of(10,MapBossContent.NONE,20,MapBossContent.BOSS));assertEquals(List.of(10),find(h.panel,"dgn-room-maps",MultiSelectDropdown.class).selected());
            h.value("dgn-room-maps","99");h.panel.setMapBossContent(Map.of(10,MapBossContent.NONE,20,MapBossContent.BOSS));assertEquals(List.of(99),find(h.panel,"dgn-room-maps",MultiSelectDropdown.class).selected());
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void candidateDropdownsSeparateActualBossContentAndKeepOnlyExistingMismatches()throws Exception{
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();h.panel.setMapBossContent(Map.of(10,MapBossContent.NONE,11,MapBossContent.BOSS,20,MapBossContent.UNKNOWN));
            var normal=find(h.panel,"dgn-room-maps",MultiSelectDropdown.class);var bosses=find(h.panel,"dgn-room-boss-maps",MultiSelectDropdown.class);assertEquals(List.of(10),choiceIds(normal));assertEquals(List.of(11),choiceIds(bosses));
            h.text=h.text.replace("[map specification] 0 0 10", "[map specification] 0 0 11");h.install();assertEquals(List.of(10,11),choiceIds(normal),"Already-bound wrong-role MAP remains removable");String before=h.text;normal.toggle(11);assertEquals(List.of(10),choiceIds(normal));assertEquals(before,h.text,"Filtering/checking staged choices must not write source");
            h.panel.setMapBossContent(Map.of(10,MapBossContent.BOSS,11,MapBossContent.BOSS,20,MapBossContent.UNKNOWN));assertEquals(List.of(),choiceIds(normal));assertTrue(choiceIds(bosses).contains(10),"Unsaved MAP role changes refresh both fields");
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    private static List<Object> choiceIds(MultiSelectDropdown<?> field)throws Exception{var f=MultiSelectDropdown.class.getDeclaredField("list");f.setAccessible(true);var model=((JList<?>)f.get(field)).getModel();var result=new ArrayList<>();for(int i=0;i<model.getSize();i++)result.add(model.getElementAt(i));return result;}
    @Test void largeLayoutKeepsFixedMapHeightAndEveryCellReachableByDropdown()throws Exception{
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();h.text="[maze info] [size] 50 50 [greed] `"+"AA".repeat(2500)+"` [map specification] 49 49 10 [/map specification]";h.install();
            var grid=find(h.panel,"dgn-editor-grid",JComponent.class);assertTrue(grid.getPreferredSize().height<=108,"Large maps must not steal space from fixed inspector pages");
            var rooms=find(h.panel,"dgn-select-room",JComboBox.class);assertEquals(2500,rooms.getItemCount());rooms.setSelectedItem(new Position(49,49));assertEquals(new Position(49,49),h.panel.position());
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    @Test void nativeTilesReplaceSchematicPathsAndStaleAtlasIsIgnored()throws Exception{
        SwingUtilities.invokeAndWait(() -> {try{
            var h=new Harness();h.text="[minimap image] `Map/MiniMap/Act1.img`\n"+h.text;h.install();
            var sprites=new studio.pvf.preview.ScenePreview.SpriteLookup(){
                public studio.pvf.preview.NpkResources.Info info(String path,int frame){return new studio.pvf.preview.NpkResources.Info(18,18,0,0,18,18);}
                public studio.pvf.preview.NpkResources.Sprite sprite(String path,int frame)throws java.io.IOException{if(path.startsWith("Interface"))throw new java.io.IOException("optional");var image=new java.awt.image.BufferedImage(18,18,2);var g=image.createGraphics();g.setColor(Color.MAGENTA);g.fillRect(0,0,18,18);g.dispose();return new studio.pvf.preview.NpkResources.Sprite(image,0,0,18,18,java.nio.file.Path.of("test.npk"),path,frame,frame);}
            };
            var atlas=studio.pvf.preview.DungeonMinimap.load("Map/MiniMap/Act1.img",sprites);var grid=find(h.panel,"dgn-editor-grid",JComponent.class);grid.setSize(192,64);
            h.panel.setMinimap("Map/MiniMap/Act1.img",atlas,"");var image=new java.awt.image.BufferedImage(192,64,2);grid.paint(image.createGraphics());assertEquals(Color.MAGENTA.getRGB(),image.getRGB(40,45));
            h.text=h.text.replace("Act1.img","Act2.img");h.install();h.panel.setMinimap("Map/MiniMap/Act1.img",atlas,"");grid.paint(image.createGraphics());assertNotEquals(Color.MAGENTA.getRGB(),image.getRGB(40,45));
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    private static boolean hasColor(java.awt.image.BufferedImage image,int x0,int x1,Color color){for(int y=0;y<image.getHeight();y++)for(int x=x0;x<x1;x++)if(image.getRGB(x,y)==color.getRGB())return true;return false;}
    static <T> T find(Container parent,String name,Class<T> type) {
        for(Component c:parent.getComponents()) {
            if(name.equals(c.getName()) && type.isInstance(c)) return type.cast(c);
            if(c instanceof Container child) { try { return find(child,name,type); } catch(NoSuchElementException ignored) {} }
        }
        throw new NoSuchElementException(name);
    }
}
