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
    @Test void actorSliderUsesTheUnderlyingBodyAndRetainsInstantaneousFrames() throws Exception {
        String mob="[waiting motion] `idle.ani` [equipment] 1 `test.equ`";
        String ani="[LOOP] 1 [FRAME000] [IMAGE] `body.img` 0 [DELAY] 180 "
                +"[FRAME001] [IMAGE] `body.img` 9 [DELAY] 0 "
                +"[FRAME002] [IMAGE] `body.img` 2 [DELAY] 20";
        var assets=Map.of("monster/idle.ani",ani,"equipment/test.equ","[equipment type] `[weapon]` [layer variation] 0 -1 [waiting motion] `effect.ani`",
                "equipment/effect.ani","[FRAME000] [IMAGE] `effect.img` 0 [DELAY] 7000");
        var choice=CompositionChoice.forSource("monster/m.mob",mob).get(0);
        var scene=ScenePreview.actor("monster/m.mob",mob,choice,assets::get,IMAGES);
        var frames=scene.playbackTimeline();
        assertEquals(2,scene.render(0,false).activeFrames().size());
        assertEquals(3,frames.frameCount());
        assertEquals(200,frames.duration());
        var paused=scene.render(90,false,false,ScenePreview.ArmorMode.OFF,0,200,-1,1);
        assertEquals(1,scene.playbackFrame(paused));
        assertTrue(paused.draws().stream().anyMatch(draw->draw.prepared().source().requestedFrame()==9));
        var body=paused.draws().stream().map(ScenePreview.Draw::layer).filter(l->l.label().equals("身体")).findFirst().orElseThrow();
        var weapon=paused.draws().stream().map(ScenePreview.Draw::layer).filter(l->l.label().startsWith("装备")).findFirst().orElseThrow();
        assertEquals("monster/idle.ani",body.path());
        assertEquals(1,body.frameIndex()); // The sprite is #9 on original ANI frame 1.
        assertEquals("equipment/effect.ani",weapon.path());
        assertEquals(0,weapon.frameIndex()); // The same pose is still on the weapon's first frame.
        assertEquals(2,scene.playbackFrame(scene.render(90,false,false,ScenePreview.ArmorMode.OFF,0,200)));
        var last=scene.render(100,false,false,ScenePreview.ArmorMode.OFF,0,200,-1,2);
        assertEquals(2,scene.playbackFrame(last));
        assertEquals(0,scene.playbackFrame(scene.render(100,true,false,ScenePreview.ArmorMode.OFF,0,200)));
        assertNull(ScenePreview.load("ui/screen.ui","",assets::get,IMAGES).playbackTimeline());
    }

    @Test void monsterContourUsesTheCurrentHoofPoseAcrossTheLoopBoundary() throws Exception {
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
        assertEquals(normal,transition.draws().get(0).x(),"进入新贴图时不残留前一帧马蹄");
        assertEquals(transition.draws().get(0).prepared().transform(),scene.render(840,false).draws().get(0).prepared().transform());
        assertNotEquals(transition.draws().get(0).prepared().transform(),scene.render(795,false).draws().get(0).prepared().transform());
        assertEquals(transition.draws().get(0).prepared().transform(),scene.render(805,false).draws().get(0).prepared().transform());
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
        assertEquals(18,frame.draws().size());
        assertEquals(2,frame.draws().stream().filter(draw->draw.layer()!=null).count());
        assertEquals(1.5,frame.draws().get(0).scaleX());
        assertEquals(1,frame.draws().get(8).scaleX());
        assertEquals("LINEARDODGE",frame.draws().get(0).prepared().effect());
        assertEquals(0x96ff0000,frame.draws().get(0).prepared().image().getRGB(1,2));
        assertEquals(0x96ffc800,MonsterArmor.Style.at(250,0,-1).color());
        var noEffect=ScenePreview.actor("monster/m/m.mob",mob,choice,lookup::get,IMAGES).render(0,false,false,ScenePreview.ArmorMode.OFF);
        assertEquals(2,noEffect.draws().size());
    }
    @Test void hitCanBeRestartedAndUsesActualBurstWithAnIndependentLifetime() throws Exception {
        String mob="[category] `[full-superarmor]` [/category] [waiting motion] `idle.ani`";
        var lookup=Map.of("monster/idle.ani","[FRAME000] [IMAGE] `body.img` 0 [DELAY] 100",
                MonsterArmor.HIT_ANI,"[FRAME000] [IMAGE] `flash.img` 1 [DELAY] 160",
                MonsterArmor.HIT_PTL,"[life time] 330 [creation frequency] -1 [maximum create number] 6 [object] `particle.img` 1 [/object]");
        var scene=ScenePreview.actor("monster/m.mob",mob,CompositionChoice.forSource("monster/m.mob",mob).get(0),lookup::get,IMAGES);
        assertTrue(scene.canPreviewArmorHit(240,false,ScenePreview.ArmorMode.AUTO,0,100));
        assertFalse(scene.canPreviewArmorHit(240,false,ScenePreview.ArmorMode.OFF,0,100));
        var early=scene.render(270,false,false,ScenePreview.ArmorMode.AUTO,0,100,240);
        var flash=early.draws().stream().filter(d->d.prepared().source().img().equals("flash.img")).findFirst().orElseThrow().layer();
        assertEquals(MonsterArmor.HIT_ANI,flash.path());
        assertEquals(0,flash.frameIndex());
        assertTrue(early.draws().stream().filter(d->d.prepared().source().img().equals("particle.img")).allMatch(d->d.layer()==null));
        assertEquals(6,early.particleCount());
        var finished=scene.render(840,false,false,ScenePreview.ArmorMode.AUTO,0,100,240);
        assertFalse(finished.draws().stream().anyMatch(d->d.prepared().source().img().equals(MonsterArmor.HIT_MASK)));
        assertEquals(0,finished.particleCount());
        var again=scene.render(870,false,false,ScenePreview.ArmorMode.AUTO,0,100,840);
        assertEquals(early.draws().size(),again.draws().size());
    }
    @Test void repeatedParticleLayersKeepTheirOwnInstanceKeysAndLocalAniFrames() throws Exception {
        String mob="[category] `[full-superarmor]` [/category] [waiting motion] `idle.ani`";
        String particleAni="common/commoneffect/particle/spark.ani";
        var files=Map.of("monster/idle.ani","[FRAME000] [IMAGE] `body.img` 0 [DELAY] 500",
                MonsterArmor.HIT_PTL,"[life time] 330 [creation frequency] -1 [maximum create number] 3 [object] `spark.ani` -1 [/object]",
                particleAni,"[FRAME000] [IMAGE] `p.img` 8 [DELAY] 20 [FRAME001] [IMAGE] `p.img` 11 [DELAY] 100");
        var scene=ScenePreview.actor("monster/m.mob",mob,CompositionChoice.forSource("monster/m.mob",mob).get(0),files::get,IMAGES);
        var pose=scene.render(270,false,false,ScenePreview.ArmorMode.AUTO,0,100,240);
        var layers=pose.draws().stream().map(ScenePreview.Draw::layer).filter(l->l!=null && l.path().equals(particleAni)).toList();
        assertEquals(3,layers.size());
        assertEquals(3,layers.stream().map(AnimationLayer::key).distinct().count());
        assertTrue(layers.stream().allMatch(l->l.frameIndex()==1));
    }

    @Test void platanySelectsPartsByChapterAndRegistrationAndScalesOnlyItsNativeAnimations() throws Exception {
        String path="monster/renamed.mob";
        String mob="[waiting motion] `body.ani` [equipment] 1 `extra.equ`";
        String ani="[FRAME000] [IMAGE] `sprite.img` 0 [IMAGE POS] -4 -8 [IMAGE RATE] 2 1 " +
                "[DAMAGE BOX] -5 -3 1 10 6 12 [ATTACK BOX] 1 2 3 4 5 6 [DELAY] 100";
        var files=new HashMap<String,String>();
        files.put("monster/monster.lst","3001 `renamed.mob`");
        files.put("monster/body.ani",ani);
        files.put("equipment/extra.equ","[equipment type] `[ring]` [waiting motion] `extra.ani`");
        files.put("equipment/extra.ani",ani);
        String light="equipment/monster/golem/light/";
        files.put(light+"pl_light.equ","[equipment type] `[hair avatar]` [LAYER] 200 [waiting motion] `shine.ani`");
        files.put(light+"shine.ani",ani);
        for(String old:List.of("pthead","ptleftarm","ptrightarm","ptleg","pthorn")){
            String dir="equipment/monster/golem/gd/";
            files.put(dir+old+".equ","[equipment type] `["+old+"]` [waiting motion] `"+old+".ani`");
            files.put(dir+old+".ani",ani);
        }
        var motion=CompositionChoice.forSource(path,mob).get(0);
        var pose=ScenePreview.actor(path,mob,motion,MonsterAppearance.FULL,true,files::get,IMAGES).render(0,false);
        assertEquals(Set.of("monster/body.ani","equipment/extra.ani",light+"shine.ani"),
                pose.draws().stream().map(d->d.layer().path()).collect(java.util.stream.Collectors.toSet()));
        for(var draw:pose.draws()){
            double scale=draw.layer().path().equals("equipment/extra.ani")?1:1.5;
            var transform=draw.prepared().transform();
            assertEquals(2*scale,transform.getScaleX());
            assertEquals(-8*scale,transform.getTranslateX());
        }
        var body=pose.combatLayers().stream().filter(l->l.path().equals("monster/body.ani")).findFirst().orElseThrow().frame();
        assertEquals(new CombatFrame.Box(-7.5,-4.5,1.5,15,9,18),body.hurt().get(0));
        assertEquals(new CombatFrame.Box(1.5,3,4.5,6,7.5,9),body.attack().get(0));
        var legacy=ScenePreview.actor(path,mob,motion,MonsterAppearance.FULL,false,files::get,IMAGES).render(0,false);
        assertEquals(5,legacy.draws().stream().filter(d->d.layer().path().startsWith("equipment/monster/golem/gd/")).count());
        assertTrue(legacy.draws().stream().allMatch(d->d.prepared().transform().getScaleX()==2));
    }

    @Test void chapterTwoMonsterGearCopiesSharedBodyDelaysAndKeepsItsOwnTail() throws Exception {
        String mob="[waiting motion] `idle.ani` [equipment] 1 `test.equ`";
        var files=Map.of("monster/idle.ani","[FRAME000] [IMAGE] `body.img` 1 [DELAY] 80 [FRAME001] [IMAGE] `body.img` 2 [DELAY] 120",
                "equipment/test.equ","[equipment type] `[weapon]` [waiting motion] `blade.ani`",
                "equipment/blade.ani","[FRAME000] [IMAGE] `weapon.img` 17 [DELAY] 10 [FRAME001] [IMAGE] `weapon.img` 18 [DELAY] 20 [FRAME002] [IMAGE] `weapon.img` 19 [DELAY] 50");
        var choice=CompositionChoice.forSource("monster/test.mob",mob).get(0);
        var scene=ScenePreview.actor("monster/test.mob",mob,choice,MonsterAppearance.FULL,true,files::get,IMAGES);
        for(var sample:List.of(new int[]{79,17},new int[]{80,18},new int[]{199,18},new int[]{200,19})){
            var blade=scene.render(sample[0],false).draws().stream().filter(d->d.layer().path().equals("equipment/blade.ani")).findFirst().orElseThrow();
            assertEquals(sample[1],blade.prepared().source().requestedFrame());
        }
    }

    @Test void chapterTwoIndependentActEffectsSkipTheirOwnZeroDelayPoseDuringBodyFrameStepping() throws Exception {
        String path="monster/colossus.mob", mob="[attack action] `fire.act`";
        var files=Map.of("monster/fire.act","[MOTION] [BASE ANI] `body.ani` [SUB ANI] `eyes.ani` 0 2 [/SUB ANI] [/MOTION]",
                "monster/body.ani","[FRAME000] [IMAGE] `body.img` 1 [DELAY] 100",
                "monster/eyes.ani","[FRAME000] [IMAGE] `eyes.img` 7 [DELAY] 0 [FRAME001] [IMAGE] `eyes.img` 8 [DELAY] 100");
        var scene=ScenePreview.actor(path,mob,CompositionChoice.forSource(path,mob).get(0),MonsterAppearance.FULL,true,files::get,IMAGES);
        var pose=scene.render(0,false,false,ScenePreview.ArmorMode.OFF,0,100,-1,0);
        assertEquals(1,pose.draws().stream().map(ScenePreview.Draw::layer).filter(l->l.path().equals("monster/eyes.ani")).findFirst().orElseThrow().frameIndex());
    }

    @Test void chapterTwoSubAniStartsOnItsAuthoredBodyFrameAndRestartsWithTheAction() throws Exception {
        String path="monster/cannon.mob", mob="[attack action] `fire.act`";
        var files=Map.of("monster/fire.act","[MOTION] [BASE ANI] `body.ani` [SUB ANI] `eyes.ani` 1 2 [/SUB ANI] [/MOTION]",
                "monster/body.ani","[FRAME000] [IMAGE] `body.img` 1 [DELAY] 80 [FRAME001] [IMAGE] `body.img` 2 [DELAY] 100",
                "monster/eyes.ani","[FRAME000] [IMAGE] `eyes.img` 7 [DELAY] 30 [FRAME001] [IMAGE] `eyes.img` 8 [DELAY] 70");
        var scene=ScenePreview.actor(path,mob,CompositionChoice.forSource(path,mob).get(0),MonsterAppearance.FULL,true,files::get,IMAGES);
        for(var sample:List.of(new int[]{79,-1},new int[]{80,0},new int[]{110,1},new int[]{180,-1},new int[]{260,0})){
            var index=scene.render(sample[0],true).draws().stream().map(ScenePreview.Draw::layer)
                    .filter(l->l.path().equals("monster/eyes.ani")).mapToInt(AnimationLayer::frameIndex).findFirst().orElse(-1);
            assertEquals(sample[1],index);
        }
    }

    @Test void chapterTwoZeroStartSubAniResetsWithTheBodyCycle() throws Exception {
        String path="monster/test.mob", mob="[waiting action] `stay.act`";
        var files=Map.of("monster/stay.act","[MOTION] [BASE ANI] `body.ani` [SUB ANI] `eyes.ani` 0 2 [/SUB ANI] [/MOTION]",
                "monster/body.ani","[FRAME000] [IMAGE] `body.img` 0 [DELAY] 100",
                "monster/eyes.ani","[FRAME000] [IMAGE] `eyes.img` 0 [DELAY] 30 [FRAME001] [IMAGE] `eyes.img` 1 [DELAY] 35");
        var scene=ScenePreview.actor(path,mob,CompositionChoice.forSource(path,mob).get(0),MonsterAppearance.FULL,true,files::get,IMAGES);
        var eyes=scene.render(100,true).draws().stream().map(ScenePreview.Draw::layer).filter(l->l.path().endsWith("eyes.ani")).findFirst().orElseThrow();
        assertEquals(0,eyes.frameIndex());
    }

    @Test void authoredBodyLoopDoesNotRestartAnAlreadyAttachedEffect() throws Exception {
        String path="monster/queen.mob", mob="[waiting action] `move.act`";
        var files=Map.of("monster/move.act","[MOTION] [BASE ANI] `body.ani` [SUB ANI] `crystal.ani` 1 3 [/SUB ANI] [/MOTION]",
                "monster/body.ani","[LOOP] 1 [FRAME000] [IMAGE] `body.img` 0 [DELAY] 80 [FRAME001] [IMAGE] `body.img` 1 [DELAY] 160",
                "monster/crystal.ani","[LOOP] 1 [FRAME000] [IMAGE] `fx.img` 0 [DELAY] 120 [FRAME001] [IMAGE] `fx.img` 1 [DELAY] 360");
        var scene=ScenePreview.actor(path,mob,CompositionChoice.forSource(path,mob).get(0),MonsterAppearance.FULL,true,files::get,IMAGES);
        for(boolean repeat:List.of(false,true)){
            var crystal=scene.render(240,repeat).draws().stream().map(ScenePreview.Draw::layer)
                    .filter(l->l.path().endsWith("crystal.ani")).findFirst().orElseThrow();
            assertEquals(1,crystal.frameIndex());
        }
    }

    @Test void chapterTwoParticlePassiveActionUsesTheLocalBodyClockForSubLayers() throws Exception {
        String ptl="[life time] 800 [creation frequency] -1 [maximum create number] 1 [object type] `[passive object]` [object] `` 20 [/object]";
        var files=Map.of("passiveobject/passiveobject.lst","20 `actor.obj`",
                "passiveobject/actor.obj","[basic action] `stay.act`",
                "passiveobject/stay.act","[MOTION] [BASE ANI] `body.ani` [SUB ANI] `eyes.ani` 1 -2 [/SUB ANI] [/MOTION]",
                "passiveobject/body.ani","[LOOP] 1 [FRAME000] [IMAGE] `body.img` 0 [DELAY] 80 [FRAME001] [IMAGE] `body.img` 1 [DELAY] 100",
                "passiveobject/eyes.ani","[FRAME000] [IMAGE] `eyes.img` 7 [DELAY] 30 [FRAME001] [IMAGE] `eyes.img` 8 [DELAY] 70");
        var scene=ScenePreview.load("passiveobject/test.ptl",ptl,files::get,IMAGES,true);
        for(var sample:List.of(new int[]{79,-1},new int[]{80,7},new int[]{110,8})){
            var image=scene.render(sample[0],false).draws().stream().map(d->d.prepared().source())
                    .filter(s->s.img().endsWith("eyes.img")).mapToInt(NpkResources.Sprite::requestedFrame).findFirst().orElse(-1);
            assertEquals(sample[1],image);
        }
    }

    @Test void pinnedFinalZeroDelayBodyFrameCanReleaseItsSubAniWithReplayEnabled() throws Exception {
        String path="monster/test.mob",mob="[waiting action] `stay.act`";
        var files=Map.of("monster/stay.act","[MOTION] [BASE ANI] `body.ani` [SUB ANI] `eyes.ani` 1 2 [/SUB ANI] [/MOTION]",
                "monster/body.ani","[FRAME000] [IMAGE] `body.img` 0 [DELAY] 50 [FRAME001] [IMAGE] `body.img` 1 [DELAY] 0",
                "monster/eyes.ani","[FRAME000] [IMAGE] `eyes.img` 7 [DELAY] 100");
        var scene=ScenePreview.actor(path,mob,CompositionChoice.forSource(path,mob).get(0),MonsterAppearance.FULL,true,files::get,IMAGES);
        var pose=scene.render(50,true,false,ScenePreview.ArmorMode.OFF,0,100,-1,1);
        assertTrue(pose.draws().stream().map(ScenePreview.Draw::layer).anyMatch(l->l.path().endsWith("eyes.ani")));
    }

    @Test void chapterTwoMapMonstersUseTheirOwnBodyWhenTimingGear() throws Exception {
        String map="[tile] `a.til` [/tile]\n[monster]\n99001 1 0 20 30 0 1 1 `[fixed]` `[normal]`\n[/monster]";
        var files=Map.of("map/a.til","[IMAGE] `` 0 [pass type] "+"0 ".repeat(420),
                "monster/monster.lst","99001 `a.mob`", "monster/a.mob","[waiting motion] `body.ani` [equipment] 1 `gear.equ`",
                "monster/body.ani","[FRAME000] [IMAGE] `body.img` 0 [DELAY] 100 [FRAME001] [IMAGE] `body.img` 1 [DELAY] 100",
                "equipment/gear.equ","[waiting motion] `gear.ani`","equipment/gear.ani","[FRAME000] [IMAGE] `gear.img` 7 [DELAY] 10 [FRAME001] [IMAGE] `gear.img` 8 [DELAY] 90");
        var scene=ScenePreview.load("map/a.map",map,files::get,IMAGES,true);
        var pose=scene.render(50,false);
        assertTrue(pose.draws().stream().map(d->d.prepared().source()).anyMatch(s->s.img().endsWith("gear.img") && s.requestedFrame()==7));
    }

    @Test void countedMonsterEquipmentMayEndWithItsOpeningMarker() throws Exception {
        var definition=EntityScript.definition("[equipment] 1 `monster/arm.equ` [equipment] [width] 40 10",EntityScript.Kind.MONSTER);
        assertEquals(List.of("monster/arm.equ"),definition.equipment());
        assertThrows(java.io.IOException.class,()->EntityScript.definition("[equipment] 2 `monster/arm.equ` [equipment]",EntityScript.Kind.MONSTER));
    }

    @Test void nativeMonochromeParticleUsesAuthoredColorAndSpriteAlpha() throws Exception {
        var ani=ResourceScript.animation("[FRAME000] [IMAGE] `p.img` 0 [GRAPHIC EFFECT] `MONOCHROME` 255 150 0 [RGBA] 255 255 255 128 [DELAY] 80");
        var frame=ani.frames().get(0);assertTrue(ani.warnings().isEmpty());
        var image=PreviewRenderer.prepare(frame,IMAGES.sprite("p.img",0)).image();
        assertEquals(0x80ff9600,image.getRGB(1,2));
        assertEquals(0,image.getRGB(0,0)>>>24);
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
