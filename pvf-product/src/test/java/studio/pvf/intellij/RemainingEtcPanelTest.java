package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

final class RemainingEtcPanelTest {
    @Test void existingRecordPanelsKeepUnmappedTokenTypesAndTextReferences() throws Exception {
        String src="[title] <4::name> [unknown] @9(77) @7(55)";
        var text=RecordBookDesignPanel.read(RecordBookProfiles.get("tutorial-tip"),src,false);
        var title=text.sheets().get("title").getFirst();
        assertEquals(src.replace("4::name","4::another"),text.edit(title,0,"<4::another>").applyTo(src));
        assertThrows(IOException.class,()->text.edit(title,0,"another"));
        var book=RecordBookDesignPanel.read(RecordBookProfiles.get("tutorial-tip"),src,true);
        var extras=book.extras().getFirst();
        var nativeFields=new NativeSectionsPanel.Outline(book.source(),List.of(),true);
        assertEquals("77",nativeFields.value(extras.values().getFirst()));
        assertEquals(src.replace("9(77)","9(78)"),RemainingEtcFields.write(nativeFields,extras.values().getFirst(),"78").applyTo(src));
        assertEquals(src.replace("7(55)","7(54)"),RemainingEtcFields.write(nativeFields,extras.values().getLast(),"54").applyTo(src));
        var rule=EtcRuleDocument.parse("gun-defaults","[sub type] 0 [integer] 4 80",true);
        assertEquals("[sub type] · 1",rule.extraFields().getFirst().label());
    }
    @Test void sourceBytesOutsideCellStayInPlaceInBothZonePoolVariants() throws Exception {
        String path="etc/worlddropwararea.etc";
        String src="// level | rate | item | rate | -1\r\n[world drop] 1 2 3187 15 3183 88 -1 2 0 -1 [/world drop]";
        var doc=RemainingEtcPanel.read(path,src,false);
        assertEquals(3,doc.sheets().size());
        var firstPool=doc.sheets().get(1);
        assertEquals(List.of("物品 ID","物品掉落率"),firstPool.columns());
        assertEquals(2,firstPool.rows());
        assertEquals(src.replace("3183 88","3183 98"),doc.edit(firstPool,1,1,"98").applyTo(src));
        assertThrows(IOException.class,()->doc.edit(firstPool,1,1,"bad"));
    }

    @Test void nativeSectionNamesInEmptyBuffersCanBeEnteredAndRenamed() throws Exception {
        for(var path:List.of("etc/newcashshop_nexon.etc.kor","etc/pcbanglevelbuff.etc")){
            var blank=RemainingEtcPanel.read(path,"#PVF_File\n",true);
            assertEquals(1,blank.sheets().size());
            var empty=blank.sheets().getFirst();
            assertEquals("",blank.value(empty,0,0));
            assertThrows(IOException.class,()->blank.edit(empty,0,0,"bad]\n[tag"));
            String start=blank.edit(empty,0,0,"level").applyTo(blank.source().text());
            var doc=RemainingEtcPanel.read(path,start,true);
            var sheet=doc.sheets().getFirst();
            assertEquals("level",doc.value(sheet,0,0));
            String renamed=doc.edit(sheet,0,0,"stats").applyTo(start);
            assertTrue(renamed.contains("[stats]\n[/stats]"));
        }
    }

    @Test void structuralSentinelsCannotBeCreatedFromEditableValues() throws Exception {
        for(boolean binary:List.of(true,false)){
            String pool="[world drop] 1 0 3187 15 3183 88 -1 2 0 7 99 -1 [/world drop]";
            var drop=RemainingEtcPanel.read("etc/worlddropwararea.etc",pool,binary);
            var items=drop.sheets().get(1);
            assertThrows(IOException.class,()->drop.edit(items,0,0,"-1"));
            assertThrows(IOException.class,()->drop.edit(items,1,1,"-01"));
            assertEquals(pool.replace("3187 15","3187 20"),drop.edit(items,0,1,"20").applyTo(pool));
            String chat="[emoticon tag] `/yes` `ok` `$END` `/no` `no` `$END`";
            var emotes=RemainingEtcPanel.read("etc/emoticontypetags.etc",chat,binary);
            assertThrows(IOException.class,()->emotes.edit(emotes.sheets().getFirst(),1,0,"$END"));
            assertEquals(chat.replace("`ok`","`okay`"),emotes.edit(emotes.sheets().getFirst(),1,0,"okay").applyTo(chat));
        }
    }

    @Test void sourceHeadingsRetainProvenGroupWidthWhenFirstRecordIsAdded() throws Exception {
        String path="etc/growthpowerrewardbuff.etc";
        String src="[breakaway section]\n[/breakaway section]\n[exp reward]\n[/exp reward]";
        var doc=RemainingEtcPanel.read(path,src,true);
        var group=doc.sheets().getFirst();
        String next=doc.edit(group,0,0,"1").applyTo(src);
        var again=RemainingEtcPanel.read(path,next,true);
        assertEquals(3,again.sheets().getFirst().columns().size());
        assertEquals("59",again.value(again.sheets().getFirst(),0,2));
        assertEquals("1",again.value(again.sheets().getFirst(),0,0));
    }

    @Test void materialLinksRetainAllDelimitersAndAllThreeSourceFields() throws Exception {
        String src="[normal index fighter] 2 `->` 908 6 48 `,` 902 6 48 `,` -1 [/normal index fighter]";
        var doc=RemainingEtcPanel.read("etc/materialitemwithnpc_real.tbl",src,false);
        var links=doc.sheets().get(1);
        assertEquals(List.of("任务 ID","NPC ID","任务等级"),links.columns());
        assertEquals(src.replace("902 6 48","902 6 49"),doc.edit(links,1,2,"49").applyTo(src));
        assertThrows(IOException.class,()->doc.edit(links,0,0,"-1"));
        var partial=RemainingEtcPanel.read("etc/materialitemwithnpc_real.tbl",src.replace("6 48 `,` -1","6 `,` -1"),false);
        assertThrows(IOException.class,()->partial.edit(partial.sheets().getFirst(),1,0,"x"));
    }

    @Test void noticeBodyDoesNotChangeQuotesOrOtherLineEndings() throws Exception {
        String src="#header\r\n`   첫째 줄\r\n둘째 줄\n\n`";
        var doc=RemainingEtcPanel.read("etc/update.etc",src,false);
        var s=doc.sheets().getFirst();
        assertEquals("   첫째 줄",doc.value(s,0,0));
        assertEquals(src.replace("둘째 줄","수정한 줄"),doc.edit(s,1,0,"수정한 줄").applyTo(src));
        assertThrows(IOException.class,()->doc.edit(s,0,0,"line\r\nnext"));
    }

    @Test void preservesExtraNativeWordsAndTheirTypesOnSkillEditing() throws Exception {
        String path="etc/superman/18.etc";
        String text="[skill] 173 1 179 5\n[unknown] @7(105) 0.125f";
        var book=RemainingEtcPanel.read(path,text,true);
        assertEquals(List.of("技能 ID","技能等级"),book.sheets().getFirst().columns());
        assertEquals(text.replace("173 1","173 2"),book.edit(book.sheets().getFirst(),0,1,"2").applyTo(text));
        assertEquals(text.replace("@7(105)","@7(106)"),book.edit(book.sheets().get(1),0,0,"106").applyTo(text));
        assertThrows(IOException.class,()->book.edit(book.sheets().get(1),0,0,"NaN"));
        assertEquals("",RemainingEtcPanel.kind("etc/new_unidentified.etc"));
    }
}
