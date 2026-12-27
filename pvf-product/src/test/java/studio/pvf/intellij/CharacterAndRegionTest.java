package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import studio.pvf.preview.*;
import java.awt.Rectangle;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CharacterAndRegionTest {
    @Test void wideAndTallRegionsFitTheEntireImage(){
        assertEquals(new Rectangle(228,20,220,121),RegionDesignPanel.fitRoom(240,132,10,20,656,121));
        assertEquals(new Rectangle(0,67,120,66),RegionDesignPanel.fitRoom(240,132,0,0,120,200));
    }

    @Test void growthAndAwakeningDoNotOverrideBaseStats()throws Exception{
        String path="character/fighter/fighter.chr";
        String text="[growtype name] <0::job> `气功师` [initial value] [attack speed] 950 [HP MAX] 200 [weight] 50000 "
                +"[growtype 2] [HP MAX] 45 [awakening name] `test` [awakening 1] [HP MAX] 77";
        var data=Map.of(path,text,"string.lst","0 `job.str`","job.str","job>格斗家");
        var info=GameItemInfo.read(path,text,data::get,1);
        assertEquals("格斗家",info.name());
        assertEquals("角色",info.type());
        assertFalse(info.tooltip().toString().contains("kg"));
        assertEquals(info.name(),StudioContents.catalog(data.keySet(),data::get).get(path).readName(data::get).title());
        var sheet=CharacterProfile.read(GameScript.fields(text),data::get);
        assertEquals(List.of("属性","初始值","气功师"),sheet.headers());
        assertTrue(sheet.rows().contains(List.of("HP 最大值","200","45")));
        assertTrue(sheet.rows().contains(List.of("攻击速度","950","—")));
    }
}
