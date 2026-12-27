package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class StudioResourceEditingTest {
    @Test void questUsesTheNpcCatalogForBothContactsWithoutChangingRawIdsOrMessages() throws Exception {
        var files=java.util.Map.of("npc/npc.lst","12 `Start.npc` 2 `end.npc`",
                "npc/start.npc","[name] <8::a> [small face] `face.img` 7",
                "npc/end.npc","[name] `赛丽亚`","string.lst","8 `npc/npc.chn.str` 11 `quest/q.str`",
                "npc/npc.chn.str","a>莎兰\n","quest/q.str","task>去找赛丽亚\n");
        String text="[npc index] 12 [complete npc index] 2 [type] `[meet npc]` [condition message] <11::task>";
        var quest=QuestDesignPanel.read(text,false);
        var view=QuestBrief.read(quest,files::get);
        assertEquals("莎兰",view.start().name());
        assertEquals(7,view.start().portrait().index());
        assertEquals("npc/end.npc",view.end().path());
        assertEquals("去找赛丽亚",view.objective());
        assertEquals(text,quest.source().text());
        var fallback=QuestBrief.read(QuestDesignPanel.read("[npc index] 12",false),files::get);
        assertEquals(fallback.start(),fallback.end());
        assertTrue(QuestBrief.read(quest,path->null).start().path().isEmpty());
    }

    @Test void selectingTheSpokenLineLeavesTheNpcTagAndKeyIntact() {
        String text="k><npc::18>你好！\nnext>另一句";
        assertEquals("你好！",text.substring(ActorText.bodyOffset(text,2),text.indexOf('\n')));
        assertEquals(2,ActorText.bodyOffset("k><unknown::5>标签",2));
        assertEquals(2,ActorText.bodyOffset("k>\n<npc::18>下一行",2));
    }

    @Test void particlePlotAndBurstPlaybackUseTheSameTimeWithoutEditingOrFeedingBack() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            try {
                String text="[creation frequency] -1 [maximum create number] 20 [life time] 235 "
                        +"[x axis] [move type] `[straight line]` [move variable 1] 850 850 [object] `fx.ani` 0";
                var seeks=new ArrayList<Integer>();
                var panel=new ParticleDesignPanel((stamp,edit)->fail("seeking edited PTL"),false,"fx.ptl",seeks::add);
                var parsed=panel.parse(text);
                panel.install(parsed,12,true,"");
                var plot=named(panel,"particle-time",JSlider.class);
                assertEquals(234,plot.getMaximum());
                assertEquals(78,plot.getValue());
                panel.onPlayback(81,List.of());
                assertTrue(named(panel,"particle-count",JLabel.class).getText().contains("0 颗"));
                assertEquals(81,plot.getValue());
                assertTrue(seeks.isEmpty());
                plot.setValue(99);
                assertEquals(List.of(99),seeks);
                assertTrue(named(panel,"particle-count",JLabel.class).getText().contains("20"));
                assertEquals(282,ParticleDesignPanel.burstWindow(panel.parse(text+" [random range] 40").script()));
                assertEquals(0,ParticleDesignPanel.burstWindow(panel.parse(text.replace("] -1","] 15")).script()));
                assertEquals(0,ParticleDesignPanel.burstWindow(panel.parse(text.replace("235","0")).script()));
                panel.install(null,13,false,"");
                assertFalse(plot.isEnabled());
            }catch(Exception error){throw new AssertionError(error);}
        });
    }

    @Test void actorShowsCommonFieldsFirstAndRestoresOnePortraitWithoutReplacingItsNeighbors() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            try {
                String text="[name] <8::npc> [small face] `n.img` 6 [big face] `n.img` 3 [popup face] `n.img` 5 "
                        +"[field animation] `Animation/stand.ani` [custom] 82";
                AtomicReference<String> result=new AtomicReference<>();
                var npc=new ActorDesignPanel("npc/demo.npc",(stamp,edit)->{
                    assertEquals(13,stamp);result.set(edit.applyTo(text));
                },false);
                npc.install(npc.parse(text),13,true,"");
                npc.original(npc.parse(text.replace("`n.img` 6","`n.img` 4")));
                JTable table=npc.values();
                assertEquals(4,table.getColumnCount(),"Original value is available beside the editable one");
                assertEquals(-1,findRow(table,"82"));
                assertEquals(3,children(npc,JButton.class).stream().filter(b->b.getName()!=null&&b.getName().startsWith("npc-portrait-")).count());
                var index=findRow(table,"6");
                assertTrue(index>=0);assertEquals("4",table.getValueAt(index,3));
                npc.restoreRow(index);
                assertEquals(text.replace("`n.img` 6","`n.img` 4"),result.get());
                named(npc,"resource-field-group",JComboBox.class).setSelectedItem("原生字段");
                assertTrue(findRow(table,"82")>=0);
                named(npc,"npc-portrait-0",JButton.class).doClick(0);
                assertEquals("n.img",table.getValueAt(table.getSelectedRow(),2));
            }catch(Exception error){throw new AssertionError(error);}
        });
    }

    @Test void selectingAFrameSeeksAndSelectingItAgainCanStopAutoplayWithoutEditing() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            try {
                var events=new ArrayList<Integer>();
                var panel=new AnimationDesignPanel((stamp,script)->fail("seek edited the file"),false,events::add);
                panel.install(panel.parse("[FRAME MAX] 2 [FRAME000] [IMAGE] `a.img` 0 [DELAY] 40 "
                        +"[FRAME001] [IMAGE] `a.img` 1 [DELAY] 70"),5,true,"");
                var strip=children(panel,JList.class).getFirst();
                strip.setSize(470,124);
                strip.setSelectedIndex(1);
                assertEquals(List.of(1),events);
                Rectangle cell=strip.getCellBounds(1,1);
                strip.dispatchEvent(new MouseEvent(strip,MouseEvent.MOUSE_CLICKED,0,0,cell.x+4,cell.y+3,1,false,MouseEvent.BUTTON1));
                assertEquals(List.of(1,1),events);
                var summary=named(panel,"animation-summary",JLabel.class).getText();
                assertTrue(summary.contains("110 ms"),summary);
                assertTrue(panel.selectSourceFrame(0));
                assertEquals(0,strip.getSelectedIndex());
                assertEquals(0,named(panel,"resource-values",JTable.class).getSelectedRow());
            }catch(Exception error){throw new AssertionError(error);}
        });
    }

    @Test void localizedNpcLinesPointAtTheActualDictionaryAndLeaveUnresolvedReferencesAlone() throws Exception {
        String source="[name] <8::name> [field name] <8::name> [quest speech] <8::help> "
                +"[dialog] 1 1 99 -1 0 0 <8::line> [/dialog] [dialog] 2 1 99 -1 0 0 <8::absent> [/dialog]";
        var model=ActorDesignPanel.parseActor("npc/demo.npc",source,false).withNativeFields();
        var files=java.util.Map.of("string.lst","8 `npc/npc.chn.str`",
                "npc/npc.chn.str","name>测试角色\nhelp>帮帮我！\nline><npc::18>你好！\n");
        var data=ActorText.read(model,files::get);
        assertEquals("测试角色",data.label("<8::name>"));
        assertEquals("帮帮我！",data.lines().get(0).text());
        assertEquals("你好！",data.lines().get(1).text());
        assertEquals("npc/npc.chn.str",data.lines().get(1).dictionary());
        assertEquals("line",data.lines().get(1).key());
        assertEquals("<8::absent>",data.lines().get(2).text());
        assertTrue(data.lines().get(2).dictionary().isEmpty());
        assertEquals(source,model.source().text());
    }

    @Test void doubleClickResetsAFreePreviewButNeverRepositionsARoomEdit() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var canvas=new SceneCanvas();
            canvas.setSize(320,230);
            var click=new MouseEvent(canvas,MouseEvent.MOUSE_CLICKED,0,0,31,32,2,false,MouseEvent.BUTTON1);
            canvas.panX=10;canvas.panY=20;canvas.freeZoom=3;
            canvas.roomMode=true;canvas.dispatchEvent(click);
            assertEquals(10,canvas.panX);
            canvas.roomMode=false;canvas.dispatchEvent(click);
            assertEquals(0,canvas.panX);
            assertEquals(0,canvas.panY);
            assertEquals(0,canvas.freeZoom);
        });
    }

    private static int findRow(JTable t,String value) {
        for(int r=0;r<t.getRowCount();r++)if(value.equals(t.getValueAt(r,2)))return r;
        return -1;
    }
    private static <T extends Component> List<T> children(Container root,Class<T> type) {
        var list=new ArrayList<T>();
        for(var child:root.getComponents()){
            if(type.isInstance(child)) list.add(type.cast(child));
            if(child instanceof Container nested) list.addAll(children(nested,type));
        }
        return list;
    }
    private static <T extends Component>T named(Container root,String name,Class<T> type){
        return children(root,type).stream().filter(c->name.equals(c.getName())).findFirst().orElseThrow();
    }
}
