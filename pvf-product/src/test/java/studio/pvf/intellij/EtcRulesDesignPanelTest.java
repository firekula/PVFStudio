package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;

final class EtcRulesDesignPanelTest {
    @Test void preservesWorldDropLevelBoundariesAndSentinels() throws Exception {
        String src="[world drop]\n1 0 3176 100 3030 85 -1\n2 10 3176 75 -1\n[/world drop]";
        var model=EtcRuleDocument.parse("world-drop",src,true);
        assertEquals(2,model.sheets().size());
        assertEquals(src.replace("3176 100","3176 101"),model.change(0,0,3,"101").applyTo(src));
        assertThrows(IOException.class,()->model.change(0,0,3,"100.5"));
        assertTrue(EtcRuleDocument.parse("world-drop",src.replace("75 -1","75"),true).sheets().isEmpty());
    }
    @Test void retainsFloatTokenTypeAndSelectsTheProvenEnhancementLayout() throws Exception {
        String src="[table] 1 0.018f 0.1f 0.033f 0.2f 0 1 0 3171 2 [/table]";
        var model=EtcRuleDocument.parse("upgrade",src,true);
        assertEquals(src.replace("3171 2","3171 3"),model.change(0,0,9,"3").applyTo(src));
        assertEquals(src.replace("0.018f","0.02f"),model.change(0,0,1,"0.02").applyTo(src));
        assertThrows(IOException.class,()->model.change(0,0,1,"NaN"));
    }
    @Test void separatesRewardBandsGunParametersAndChannels() throws Exception {
        String clear="[drop prob] `default` 1 10 5 `event` 2 11 15 [/drop prob]";
        var reward=EtcRuleDocument.parse("clear-reward",clear,false);
        assertEquals(clear.replace("11 15","11 16"),reward.change(1,0,2,"16").applyTo(clear));
        String gun="[sub type] 0 [integer] 4 4 80 [/integer] [string] `up.ptl` `down.ptl` [/string]";
        var guns=EtcRuleDocument.parse("gun-defaults",gun,true);
        assertEquals(gun.replace("down.ptl","other.ptl"),guns.change(1,1,0,"other.ptl").applyTo(gun));
        String pvp="[PVP CHANNEL INFO] 1 1 `Arena` 0 9 0 [/PVP CHANNEL INFO]";
        assertEquals(pvp.replace("0 9 0","0 10 0"),EtcRuleDocument.parse("pvp-channels",pvp,true).change(0,0,2,"10").applyTo(pvp));
    }
}
