package studio.pvf.preview;

import org.junit.jupiter.api.Test;
import java.awt.image.BufferedImage;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ComposedResourceTest {
    private static final ScenePreview.SpriteLookup IMAGES = new ScenePreview.SpriteLookup() {
        public NpkResources.Info info(String path, int frame) { return new NpkResources.Info(4, 4, 0, 0, 4, 4); }
        public NpkResources.Sprite sprite(String path, int frame) {
            var pixels=new BufferedImage(4,4,BufferedImage.TYPE_INT_ARGB);
            pixels.setRGB(1,2,0xffffffff);
            return new NpkResources.Sprite(pixels, 0, 0, 4, 4, java.nio.file.Path.of("test"), path, frame, frame); }
    };
    @Test void showsAllControlSpritesAtNativePositionsAndUsesDefaultButtonState() throws Exception {
        String text = "[ui controls] `[button]` `OK` 3 9 1 `ok.img` 4 2 3 4 5 [/ui controls]\n"
                + "[ui controls] `[radiobutton]` `r` 8 20 1 `r.img` 14 2 0 1 2 3 4 5 6 7 8 9 12 13 1 [/ui controls]";
        var frame = ScenePreview.load("ui/test.ui", text, p -> null, IMAGES).render(0,false);
        assertEquals(List.of(2,0,8),frame.draws().stream().map(d->d.prepared().source().requestedFrame()).toList());
        assertEquals(List.of(3d,12d,20d),frame.draws().stream().map(ScenePreview.Draw::x).toList());
        assertEquals(List.of(9d,25d,33d),frame.draws().stream().map(ScenePreview.Draw::y).toList());
    }
    @Test void monsterContourFollowsThePreviousHoofPoseBrieflyAtTheLoopBoundary() throws Exception {
        String mob="[category] `[full-superarmor]` [/category] [move motion] `move.ani`";
        String ani="[LOOP] 1 [FRAME000] [IMAGE] `horse.img` 0 [DELAY] 80 " +
                "[FRAME001] [IMAGE] `horse.img` 1 [IMAGE POS] 12 0 [DELAY] 80";
        var choice=CompositionChoice.forSource("monster/horse.mob",mob).get(0);
        var scene=ScenePreview.actor("monster/horse.mob",mob,choice,
                k->k.equals("monster/move.ani")?ani:null,IMAGES);
        var first=scene.render(0,false);
        assertEquals(0,first.activeFrames().values().iterator().next());
        double normal=scene.render(840,false).draws().get(0).x();
        var transition=scene.render(805,false);
        assertEquals(0,transition.activeFrames().values().iterator().next());
        assertEquals(normal+12,transition.draws().get(0).x(),"上一姿态的蹄子应露在当前身体旁");
        assertEquals(normal,scene.render(0,false,false,ScenePreview.ArmorMode.FORCE,0).draws().get(0).x()/2,1);
        assertEquals(normal,scene.render(840,false).draws().get(0).x(),"轮廓须随后跟上身体");
        assertEquals(normal+12,scene.render(805,false).draws().get(0).x(),"回拖应重现相同换帧");
    }
    @Test void townOffersRealMapForEachArea() {
        var options=CompositionChoice.forSource("town/city.twn","[area] 2 `City/a.map` [/area] [area] 4 `City/b.map` [/area]");
        assertEquals(List.of("map/city/a.map","map/city/b.map"),options.stream().map(CompositionChoice::reference).toList());
    }
    @Test void attackComposesBodyAndMatchingEquippedLayer() throws Exception {
        String mob="[waiting motion] `idle.ani` [attack motion] `a.ani` `b.ani` [/attack motion] [equipment] 1 `monster/axe.equ` [/equipment]";
        String ani="[FRAME000] [IMAGE] `body.img` 0 [DELAY] 100 [DAMAGE TYPE] `SUPERARMOR`";
        var lookup=Map.of("monster/m/b.ani",ani,"equipment/monster/axe.equ","[layer] 700 [attack motion] `axe1.ani` `axe2.ani` [/attack motion]",
                "equipment/monster/axe2.ani","[FRAME000] [IMAGE] `axe.img` 2 [DELAY] 100","monster/monster.lst","3 `m/m.mob`");
        var choice=CompositionChoice.forSource("monster/m/m.mob",mob).stream().filter(c->c.reference().equals("b.ani")).findFirst().orElseThrow();
        var frame=ScenePreview.actor("monster/m/m.mob",mob,choice,lookup::get,IMAGES).render(0,false);
        assertEquals(List.of("body.img","axe.img"),frame.draws().stream().filter(d->!d.prepared().source().img().equals("组合霸体轮廓")).map(d->d.prepared().source().img()).toList());
        assertEquals(10,frame.draws().size());
        assertEquals(2,frame.draws().get(0).scaleX());
        assertEquals(1,MonsterArmor.scale(500));assertEquals(1.5,MonsterArmor.scale(250));
        assertEquals(0,MonsterArmor.color(0).getGreen());
        assertEquals(255,MonsterArmor.color(500).getGreen());
        var noEffect=ScenePreview.actor("monster/m/m.mob",mob,choice,lookup::get,IMAGES).render(0,false,false,ScenePreview.ArmorMode.OFF);
        assertEquals(2,noEffect.draws().size());
    }
    @Test void resolvesForwardParentAndRealClientText() throws Exception {
        String ui="[ui controls] `[image]` `child` 3 4 1 `a.img` 1 2 [parent] `root` [/ui controls] "
                +"[ui controls] `[control]` `root` 20 30 0 2 100 50 [/ui controls] "
                +"[ui controls] `[text]` `caption` 2 3 1 `测试` 9 0 120 0 1 0 1 255 255 255 [/ui controls]";
        var rendered=ScenePreview.load("ui/a.ui",ui,p->null,IMAGES).render(0,false);
        assertEquals(23,rendered.draws().get(0).x());
        assertEquals(34,rendered.draws().get(0).y());
        assertTrue(rendered.draws().get(1).prepared().source().img().contains("测试"));
        byte[] nativeTable="// test\r\n135>正在连接服务器……\r\n".getBytes(java.nio.charset.Charset.forName("GBK"));
        for(int i=0;i<nativeTable.length;i++)nativeTable[i]^=(byte)0xbd;
        assertEquals("正在连接服务器……",ClientInterfaceStrings.decode(nativeTable).get(135));
    }
    @Test void attackInfoUsesSameOrdinalAndReportsConditionalStatus() throws Exception {
        var c=new CompositionChoice("attack motion",1,"a.ani","");
        var data=Map.of("monster/tau/heading.atk","[hit info] `[blow]` `[no blood]` 200 1 [active status] `[stun]` 30 0 1000",
                ActorActionInfo.STUN_BACK,"ani",ActorActionInfo.STUN_FRONT,"ani");
        var info=ActorActionInfo.read("monster/tau/m.mob","[attack info] `swing.atk` `heading.atk` [/attack info]",
                c,List.of(),"",data::get);
        assertTrue(info.details().contains("30%"));assertTrue(info.hasStun());
        assertEquals(3,info.links().size());
    }
}
