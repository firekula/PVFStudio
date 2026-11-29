package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.workspace.PvfWorkspace;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;
import static org.junit.jupiter.api.Assertions.*;

class WdmReferenceCatalogTest {
    @TempDir Path temp;
    private static final Charset GBK=Charset.forName("GBK");
    @Test void referencePositionsCrossConditionMarkers() {
        var doc=SourceDocument.parse("[dungeon]\n10 -1 20\n[in progress] 900 30\n[in progress] 901\n[/dungeon]\n[hell dungeon] 1\n[hell quest] 42");
        var slots=WdmReferenceFields.scan(doc.sections());
        assertEquals(List.of("10","-1","20","900","30","901","42"),slots.stream().map(s->s.token().raw()).toList());
        assertEquals(List.of("地下城 ID","所需任务 ID","地下城 ID","所需任务 ID","地下城 ID","所需任务 ID","深渊任务 ID"),slots.stream().map(s->s.label()).toList());
    }
    @Test void usesDeclaredLocaleSurvivesHomonymsAndTracksBothKindsOfDraft() throws Exception {
        var archive=temp.resolve("source.pvf");
        Files.write(archive,ByteBuffer.allocate(31).order(ByteOrder.LITTLE_ENDIAN)
                .put("DNF_SCRIPT_PACK".getBytes(StandardCharsets.US_ASCII)).putInt(4).putInt(0x2144df1c).putInt(0).putInt(0x2144df1c).array());
        try(var ws=PvfWorkspace.open(archive,temp.resolve("draft"))){
            ws.createFile("dungeon/dungeon.lst","9 \u0060b.dgn\u0060\n3 \u0060a.dgn\u0060\n4 \u0060a.dgn\u0060\n4 \u0060b.dgn\u0060".getBytes(GBK));
            ws.createFile("quest/quest.lst","3 \u0060a.qst\u0060".getBytes(GBK));
            for(String p:List.of("dungeon/a.dgn","dungeon/b.dgn","quest/a.qst"))
                ws.createFile(p,"[name] <20::name_01>".getBytes(GBK));
            ws.createFile("string.lst","1 \u0060a.chn.str\u0060 20 \u0060z.chn.str\u0060".getBytes(GBK));
            ws.createFile("a.chn.str","name_01>不同表".getBytes(GBK));
            ws.createFile("z.chn.str","name_01>同名".getBytes(GBK));
            var d=WdmReferenceFields.Kind.DUNGEON;var q=WdmReferenceFields.Kind.QUEST;
            var c=WdmReferenceCatalog.load(ws,Map.of());
            assertEquals(List.of("同名/3","同名/9"),c.options(d).stream().map(Object::toString).toList());
            assertEquals("未登记/4",c.current(d,"4").toString());
            assertEquals("同名/3",c.current(q,"3").toString());
            assertEquals("空值/",c.current(q,"").toString());
            assertEquals("无需任务/-1",c.current(q,"-1").toString());
            ws.stageText("z.chn.str","name_01>已存草稿",GBK);
            c=WdmReferenceCatalog.load(ws,Map.of("dungeon/a.dgn","[name] \u0060直接名称\u0060","z.chn.str","name_01>正在编辑"));
            assertEquals("直接名称/3",c.current(d,"3").toString());
            assertEquals("正在编辑/9",c.current(d,"9").toString());
            assertEquals("已存草稿/3",WdmReferenceCatalog.load(ws,Map.of()).current(d,"3").toString());
            c=WdmReferenceCatalog.load(ws,Map.of("quest/quest.lst","3 \u0060a.qst\u0060\n//88 \u0060a.qst\u0060 // offline",
                    "dungeon/a.dgn","[name] <999999999999999999::incomplete>"));
            assertEquals("无名称/3",c.current(d,"3").toString());
            assertEquals("已存草稿/9",c.current(d,"9").toString());
            assertEquals("已停用·已存草稿/88",c.current(q,"88").toString());
            assertTrue(c.options(q).stream().noneMatch(o->o.id().equals("88")));
            assertEquals("空地下城/-1",c.current(d,"-1").toString());
        }
    }
    @Test void openingChooserBeforeNamesArriveRefreshesItsOptionsWithoutWritingTheDocument() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            try {
                var edits=new ArrayList<String>();
                var table=new JTable(new javax.swing.table.DefaultTableModel(new Object[][]{{"地下城 1","地下城 ID","99"}},new Object[]{"记录","字段","值"}));
                table.getModel().addTableModelListener(e->edits.add(String.valueOf(table.getValueAt(0,2))));
                var cells=new WdmReferenceCells(table,row->WdmReferenceFields.Kind.DUNGEON,JComboBox::new);
                var shown=new JLabel();var longName=new WdmReferenceCatalog.Option("2602","唤醒深渊怪物 - 天帷巨兽","");
                WdmChoiceDisplay.present(shown,longName,95);
                assertTrue(shown.getText().endsWith("…/2602"));assertEquals(longName.toString(),shown.getToolTipText());
                WdmChoiceDisplay.present(shown,longName,800);
                assertEquals(longName.toString(),shown.getText());
                assertTrue(table.editCellAt(0,2));
                var box=(JComboBox<?>)table.getEditorComponent();
                assertEquals("未登记/99",box.getSelectedItem().toString());
                cells.update(new WdmReferenceCatalog(Map.of("2",new WdmReferenceCatalog.Option("2","目标","x")),Map.of()));
                assertTrue(table.isEditing());assertTrue(edits.isEmpty());
                box.setSelectedIndex(1);
                assertEquals(List.of("2"),edits);
            }catch(Exception e){throw new AssertionError(e);}
        });
    }
}