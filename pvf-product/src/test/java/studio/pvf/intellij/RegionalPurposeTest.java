package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RegionalPurposeTest {
    @Test void fifthHighlightFrameIsIndependentOfTheFourStandardStates() throws Exception {
        String s="[CHANGEABLE BUTTON]\n`[img index]` 16 `[button index]` 0 0 0 9 `[highlight index]` 7\n[/CHANGEABLE BUTTON]";
        var panel=ButtonSkinDesignPanel.read(s);
        assertEquals(s.replace("index]` 7","index]` 12"),panel.frameEdit(0,4,"12").applyTo(s));
        String switched=panel.switchImage(0,"Interface/button.img",false).applyTo(s);
        assertEquals(s.replace("`[img index]` 16","`[img path]` `Interface/button.img`"),switched);
        assertEquals(s,ButtonSkinDesignPanel.read(switched).switchImage(0,"16",false).applyTo(switched));
    }
    @Test void editsWindowGeometryWithoutAControlBlockAndPreservesOptionBindings()throws Exception{
        String s="[type] `popup`\n[size] 16 6\n[ui controls] `[text]` `name` 0 0 1 @7(42) 0\n[int option] `line height` 16\n[/int option]\n[/ui controls]";
        var model=RegionDesignPanel.parseRegion("ui",s,true);
        for(String token:new String[]{"popup","line height","42"})assertTrue(model.fields().stream().anyMatch(f->f.value().equals(token)),token);
        var reference=model.fields().stream().filter(f->f.value().equals("42")).findFirst().orElseThrow();
        assertEquals(s.replace("@7(42)","@7(43)"),model.edit(reference,"43").applyTo(s));
        assertEquals(1,RegionDesignPanel.parseRegion("ui","[size] 16 6",false).fields().stream().filter(f->f.value().equals("16")).count());
    }
    @Test void editsTownNameConditionsAndTavernEntrance()throws Exception{
        String s="[name] <14::name_1>\n[limit level] 40\n[area] 0 `map.map` `[pub]` 330 220 [/area]";
        var m=RegionDesignPanel.parseRegion("town",s,false);
        for(String v:new String[]{"<14::name_1>","40","330","220"})assertTrue(m.fields().stream().anyMatch(f->f.value().equals(v)),v);
        var field=m.fields().stream().filter(f->f.value().equals("<14::name_1>")).findFirst().orElseThrow();
        assertEquals(s.replace("name_1","name_2"),m.edit(field,"<14::name_2>").applyTo(s));
    }

    @Test void compactTextRecordKeepsItsInlineStringAndIntegerList()throws Exception{
        String s="[ui controls] `[text]` `2` `` 2 -1 400 [/ui controls]";
        var m=RegionDesignPanel.parseRegion("ui",s,true);
        assertTrue(m.shapes().isEmpty());assertEquals(6,m.fields().size());
        assertEquals(s.replace("``","`100`"),m.edit(m.fields().get(2),"100").applyTo(s));
        String reduced=m.edit(m.fields().get(3),"1").applyTo(s);
        assertEquals("1",RegionDesignPanel.parseRegion("ui",reduced,true).fields().get(3).value());
        assertFalse(reduced.contains("400"));
    }

    @Test void createsNativeRecordsInEmptyControlAndImageLists()throws Exception{
        String s="[ui controls]\r\n[/ui controls]\r\n";
        var m=RegionDesignPanel.parseRegion("ui",s,true,"ui/titlebook/eventtab.ui");
        String populated=m.edit(m.fields().get(1),"100").applyTo(s);
        var next=RegionDesignPanel.parseRegion("ui",populated,true);
        assertEquals("100",next.fields().get(1).value());assertEquals(1,next.shapes().size());
        assertEquals(2,next.fields().stream().filter(f->f.label().contains("个数")).count());
        var other=RegionDesignPanel.parseRegion("ui","#PVF_File\n",true,"ui/common/randomimagelist.ui");
        String image=other.edit(other.fields().getFirst(),"banner.img").applyTo(other.source().text());
        assertTrue(image.contains("[image]\n[img path] `banner.img`\n[index] 0\n[/image]"));
        assertThrows(java.io.IOException.class,()->RegionDesignPanel.parseRegion("ui","unparsed payload",false));
    }

    @Test void changesZoneModeAndItsNativeParametersTogether()throws Exception{
        String s="[area] 1 `map` `[normal]` [/area]";
        var m=RegionDesignPanel.parseRegion("town",s,false);
        var mode=m.fields().getLast();
        String next=m.edit(mode,"pub").applyTo(s);
        var edited=RegionDesignPanel.parseRegion("town",next,false);
        assertTrue(next.contains("`[pub]` 0 0"));assertTrue(edited.shapes().isEmpty());
        assertEquals("酒馆参数 1",edited.fields().get(3).label());
        assertThrows(java.io.IOException.class,()->m.edit(mode,"bad mode"));
    }
}
