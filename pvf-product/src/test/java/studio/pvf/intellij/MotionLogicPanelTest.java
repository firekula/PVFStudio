package studio.pvf.intellij;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MotionLogicPanelTest {
    @Test void nativeBehaviorTriggerCommandAndImportsAreDistinctFromSectionOpeners() throws Exception {
        String act="[TRIGGER] [DO BEHAVIOR] [ME] 2 [/TRIGGER] [BEHAVIOR] [TRIGGER] 0 [OFF] [/BEHAVIOR]";
        var d=MotionLogicPanel.parseMotion("objects/box.act(diff)",act,true);
        assertEquals(act.replace("[ME] 2","[ME] 3"),d.edit(0,"3").applyTo(act));
        assertEquals(act.replace("[TRIGGER] 0","[TRIGGER] 1"),d.edit(1,"1").applyTo(act));
        String variant=act.replace("[TRIGGER] 0 [OFF]","[TRIGGER] [ATTACK] 2 1 [RESET]");
        var opaque=MotionLogicPanel.parseMotion("objects/run.act(diff)",variant,true);
        assertEquals(variant.replace("[ME] 2","[ME] 3"),opaque.edit(0,"3").applyTo(variant));
        String ai="[ai pattern] [think] [hp] `%>=` 50 [true] [import ai] `100.ai` [false] [import ai] `50.ai` [/think] [/ai pattern]";
        var tree=MotionLogicPanel.parseMotion("mob/test.ai(diff)",ai,true);
        assertEquals(3,tree.cells().size());
        assertEquals(ai.replace("`100.ai`","`90.ai`"),tree.edit(1,"90.ai").applyTo(ai));
        assertThrows(IOException.class,()->tree.edit(1,"x.ani"));
    }
    @Test void comparedScriptsUseTheirConfirmedNativeParentsOnly() {
        for(var entry:List.of(List.of("a.ai(diff)","ai"),List.of("a.atk(diff)","attack"),
                List.of("a.ani.als(diff)","animation-layers"),List.of("a.mob(diff)","monster"),
                List.of("a.ptl(diff)","particle"),List.of("a.mob(copy)",""),List.of("a.als(diff).log","plain-text")))
            assertEquals(entry.get(1),ResourcePanelRegistry.forPath(entry.get(0),true));
    }
    @Test void regionalMapSeparatesImageTableAndNestedTownProjection() throws Exception {
        String path="region/minimap/arad.mm",text="[image] [map] `Map/Arad.img` 0 [background] `Map/Bg.img` 2 [/image] "
                +"[town] [index] 7 [area] [index] 0 [real rect] 10 12 30 35 [project rect] 2 3 5 9 [/area] [/town]";
        assertEquals("region-minimap",RegionDesignPanel.kind(path));
        var d=new RegionDesignPanel("region-minimap",(v,e)->{},true).parse(text);
        assertEquals("地图帧号",d.fields().get(1).label());
        assertEquals(2,d.shapes().size());
        assertEquals(text.replace("Arad.img` 0","Arad.img` 3"),d.edit(d.fields().get(1),"3").applyTo(text));
        assertThrows(IOException.class,()->d.edit(d.fields().get(0),"unsafe.act"));
    }
    @Test void nativeDiffCopiesAndLinkPracticeUseTheOriginalResourceGrammar() throws Exception {
        String act="[MOTION] [BASE ANI] `../ani/idle.ani` [/MOTION]";
        var action=MotionLogicPanel.parseMotion("monster/demo/act/test.act(diff)",act,true);
        assertEquals(act.replace("idle","jump"),action.edit(0,"../ani/jump.ani").applyTo(act));
        assertEquals("object",ActorDesignPanel.kind("passiveobject/test.obj(diff)"));
        String obj="[piercing power] 1000";
        assertEquals(obj.replace("1000","900"),ActorDesignPanel.parseActor("passiveobject/test.obj(diff)",obj,false).edit(0,"900").applyTo(obj));
        assertEquals("practice-replay",NarrativeDesignPanel.kind("etc/linksystem/striker/test/combo9.rep"));
        assertEquals("",NarrativeDesignPanel.kind("other/unknown.rep"));
        assertEquals("",MotionLogicPanel.kind("test.act(diff).zip"));
    }
    @Test void adjacentTextLayerRecordsRetainTheirSpacingAndCommentsBlockReordering() throws Exception {
        String sample="[use animation] `a.ani` `a`\n[add] 0 -10 `a`\r\n\t[add] 5 20 `a`";
        var doc=MotionLogicPanel.parseMotion("chr/a.als",sample,false);
        String swapped="[use animation] `a.ani` `a`\n[add] 5 20 `a`\r\n\t[add] 0 -10 `a`";
        assertEquals(swapped,MotionLogicDocument.move(doc,1,1).applyTo(sample));
        var binary=MotionLogicPanel.parseMotion("chr/a.als",sample,true);
        assertThrows(IOException.class,()->MotionLogicDocument.move(binary,1,1));
        var comment=MotionLogicPanel.parseMotion("chr/a.als",sample.replace("\r\n"," // note\r\n"),false);
        assertThrows(IOException.class,()->MotionLogicDocument.move(comment,1,1));
    }
    @Test void actionRespectsScopeAndRelativeAnimationPaths() throws Exception {
        String path="monster/demo/action/test.act";
        String src="[MOTION] [BASE ANI] `../ani/base.ani` [SUB ANI] `glass.ani` 0 -10 [/SUB ANI] [/MOTION]\r\n"
                +"[TRIGGER] [FRAME] 7 9 [/TRIGGER] [BEHAVIOR] [BASE ANI] `unknown.ani` [/BEHAVIOR]";
        var doc=MotionLogicPanel.parseMotion(path,src,false);
        assertEquals(src.replace("../ani/base.ani","../ani/idle.ani"),doc.edit(0,"../ani/idle.ani").applyTo(src));
        assertThrows(IOException.class,()->doc.edit(0,"../../../../escape.ani"));
        assertThrows(IOException.class,()->doc.edit(0,"not.act"));
        assertEquals(1,doc.cells().stream().filter(c->c.value().equals("../ani/base.ani")).count());
        assertFalse(doc.cells().stream().anyMatch(c->c.value().equals("unknown.ani")));
    }
    @Test void attacksExposeOnlyTheirOwnParameters() throws Exception {
        String src="[damage bonus] -60\n[attack type] `[magic]`\n[active status] `[freeze]` 2 0 2000\n[unknown] @9(2)";
        var doc=MotionLogicPanel.parseMotion("data/hit.atk",src,false);
        assertEquals(src.replace("-60","-50"),doc.edit(0,"-50").applyTo(src));
        assertTrue(doc.unhandled().contains("unknown"));
    }
    @Test void oldQuotedAiAndTaggedAiRetainTheSelectedBranch() throws Exception {
        for(String src:List.of(
                "[ai pattern]\n`[think]` `[event]` `==` 1\n`[true]` `[return]` 0\n`[false]` `[return]` -1\n[/ai pattern]",
                "#PVF_File\n[ai pattern] [think] [check use skill] 84 [true] [return] 0 [false] [return] -1 [/think] [/ai pattern]")){
            var doc=MotionLogicPanel.parseMotion("ai/test.ai",src,src.startsWith("#"));
            int idx=0;while(!doc.cells().get(idx).value().equals("-1"))idx++;
            assertEquals(src.replace("-1","2"),doc.edit(idx,"2").applyTo(src));
        }
    }
    @Test void aliasRegistrationAndCompositingLayerAreIndependent() throws Exception {
        String src="#PVF_File\n[use animation] `../Ani/Light.ani` `light` \n[add] 0 -10 `light`";
        var doc=MotionLogicPanel.parseMotion("character/test/effect/glow.ani.als",src,true);
        int idx=0;while(!doc.cells().get(idx).value().equals("-10"))idx++;
        assertEquals(src.replace("-10","-20"),doc.edit(idx,"-20").applyTo(src));
    }
}
