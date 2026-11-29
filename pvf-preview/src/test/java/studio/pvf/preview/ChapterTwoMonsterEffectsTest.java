package studio.pvf.preview;

import org.junit.jupiter.api.Test;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ChapterTwoMonsterEffectsTest {
    private static final ScenePreview.SpriteLookup IMAGES = new ScenePreview.SpriteLookup() {
        public NpkResources.Info info(String path, int frame) { return new NpkResources.Info(1, 1, 0, 0, 1, 1); }
        public NpkResources.Sprite sprite(String path, int frame) {
            var pixel = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            pixel.setRGB(0, 0, -1);
            return new NpkResources.Sprite(pixel, 0, 0, 1, 1, Path.of("test"), path, frame, frame);
        }
    };
    private static final String WRAITH = "[etc motion] `0.ani` `1.ani` `2.ani` `3.ani` "
            + "`4.ani` `5.ani` `first.ani` `second.ani` `glow.ani` [/etc motion]";

    private static CompositionChoice choice(String tag, int index) {
        return new CompositionChoice(tag, index, "body.ani", "body");
    }

    @Test void lilithAttachesTheCurrentMobSlotsAtTheNativeOffsetsInInsertionOrder() {
        for (int id : new int[]{50077, 50509}) {
            assertEquals(List.of(new ChapterTwoMonsterEffects.Layer("first.ani", 1, 0, -65),
                            new ChapterTwoMonsterEffects.Layer("second.ani", 1, 0, -65)),
                    ChapterTwoMonsterEffects.forAction(id, choice("attack motion", 4), WRAITH));
            assertEquals(List.of(new ChapterTwoMonsterEffects.Layer("glow.ani", 1, 0, 0)),
                    ChapterTwoMonsterEffects.forAction(id, choice("attack motion", 5), WRAITH));
        }
    }

    @Test void similarPathsAndAdjacentStatesDoNotInheritAttackEffects() {
        assertTrue(ChapterTwoMonsterEffects.forAction(412, choice("attack motion", 4), WRAITH).isEmpty());
        assertTrue(ChapterTwoMonsterEffects.forAction(50077, choice("attack motion", 3), WRAITH).isEmpty());
        assertTrue(ChapterTwoMonsterEffects.forAction(50077, choice("etc motion", 4), WRAITH).isEmpty());
        assertTrue(ChapterTwoMonsterEffects.forAction(50077, null, WRAITH).isEmpty());
        assertTrue(ChapterTwoMonsterEffects.forAction(50077, choice("attack motion", 4),
                "[etc motion] `short.ani` [/etc motion]").isEmpty());
    }

    @Test void throwReleasesTheHandObjectAtFrameThreeAndRecreatesItOnReplay() throws Exception {
        String path = "monster/test.mob";
        String mob = "[attack motion] `body.ani` [/attack motion] [etc motion] `hand.ani` [/etc motion]";
        String body = "[FRAME0] [IMAGE] `body.img` 0 [DELAY] 50 [FRAME1] [IMAGE] `body.img` 1 [DELAY] 50 "
                + "[FRAME2] [IMAGE] `body.img` 2 [DELAY] 0 [FRAME3] [IMAGE] `body.img` 3 [DELAY] 100";
        var scripts = Map.of("monster/monster.lst", "60 `test.mob`", "monster/body.ani", body,
                "monster/hand.ani", "[FRAME0] [IMAGE] `hand.img` 0 [DELAY] 250");
        var motion = CompositionChoice.forSource(path, mob).get(0);
        var scene = ScenePreview.actor(path, mob, motion, MonsterAppearance.FULL, true, scripts::get, IMAGES);
        for (int[] sample : List.of(new int[]{99, -1, 1}, new int[]{100, 2, 1}, new int[]{100, 3, 0},
                new int[]{199, -1, 0}, new int[]{200, -1, 1})) {
            var pose = scene.render(sample[0], true, false, ScenePreview.ArmorMode.OFF, 0, 100, -1, sample[1]);
            assertEquals(sample[2], pose.draws().stream().filter(d -> d.layer().path().endsWith("hand.ani")).count());
            assertEquals(sample[2], pose.activeFrames().keySet().stream().filter(k -> k.endsWith("hand.ani")).count());
        }
        var legacy = ScenePreview.actor(path, mob, motion, MonsterAppearance.FULL, false, scripts::get, IMAGES);
        assertTrue(legacy.render(0, false).draws().stream().noneMatch(d -> d.layer().path().endsWith("hand.ani")));
    }

    @Test void emptyMonsterMotionSlotsRetainNativeIndicesAndRepeatedPathsRemainDistinct() {
        var choices = CompositionChoice.forSource("monster/razor.mob",
                "[attack motion] `hit.ani` `throw.ani` `` `throw.ani` [/attack motion]");
        assertEquals(List.of(0, 1, 3), choices.stream().map(CompositionChoice::ordinal).toList());
        String slots = "[etc motion] `charge.ani` [/etc motion]";
        assertEquals(new ChapterTwoMonsterEffects.Layer("charge.ani", 1000, -40, -140, 3),
                ChapterTwoMonsterEffects.forAction(50008, choices.get(1), slots).get(0));
        assertEquals(new ChapterTwoMonsterEffects.Layer("charge.ani", 1000, -40, -140),
                ChapterTwoMonsterEffects.forAction(50008, choices.get(2), slots).get(0));
    }

    @Test void emergedGhoulUsesItsSkullUntilReleaseWhileOlrekHoldsHisOwnEmptyTerminalFrame() {
        String slots = "[etc motion] `` `` `` `first.ani` `both.ani` [/etc motion]";
        for (int id : new int[]{401,404,3017,50034}) {
            for (int attack=0; attack<2; attack++) {
                int endFrame = id==50034 ? -1 : attack==0 ? 3 : 9;
                assertEquals(List.of(new ChapterTwoMonsterEffects.Layer(attack==0?"first.ani":"both.ani",100,0,0,endFrame)),
                        ChapterTwoMonsterEffects.forAction(id,choice("attack motion",attack),slots));
            }
            assertTrue(ChapterTwoMonsterEffects.forAction(id,choice("waiting motion",0),slots).isEmpty());
        }
    }

    @Test void morganDetachesItsBombsAtTheNativeReleaseFramesAndOnTheNextState() {
        String slots="[etc motion] `` `` `` `` `one.ani` `two.ani` [/etc motion]";
        assertEquals(List.of(new ChapterTwoMonsterEffects.Layer("one.ani",100,0,0,3)),
                ChapterTwoMonsterEffects.forAction(402,choice("attack motion",2),slots));
        assertEquals(List.of(new ChapterTwoMonsterEffects.Layer("two.ani",100,0,0,9)),
                ChapterTwoMonsterEffects.forAction(402,choice("attack motion",3),slots));
        for (String tag:List.of("waiting motion","damage motion 1","down motion","etc motion"))
            assertTrue(ChapterTwoMonsterEffects.forAction(402,choice(tag,0),slots).isEmpty());
    }
    @Test void guardCastSamplesWaitingImageTopAndKeepsSelectedAttackGeometry() throws Exception {
        String path="monster/king.mob";
        String mob="[waiting motion] `idle.ani` [attack motion] `` `` `` `cast.ani` [/attack motion] "
                +"[etc motion] `` `glow.ani` [/etc motion]";
        var files=Map.of("monster/monster.lst","711 `king.mob`","monster/idle.ani",
                "[FRAME0] [IMAGE] `idle.img` 0 [IMAGE POS] 0 -40 [IMAGE RATE] 1 2 [DELAY] 100",
                "monster/cast.ani","[FRAME0] [IMAGE] `cast.img` 0 [IMAGE POS] 0 -5 [DELAY] 100",
                "monster/glow.ani","[FRAME0] [IMAGE] `glow.img` 0 [DELAY] 100");
        var sprites=new ScenePreview.SpriteLookup(){
            public NpkResources.Info info(String path,int i){return new NpkResources.Info(1,1,0,4,5,5);}
            public NpkResources.Sprite sprite(String path,int i)throws java.io.IOException{return IMAGES.sprite(path,i);}
        };
        var scene=ScenePreview.actor(path,mob,new CompositionChoice("attack motion",3,"cast.ani","cast"),
                MonsterAppearance.FULL,true,files::get,sprites);
        var frame=scene.render(0,false);
        var cast=frame.draws().stream().filter(d->d.layer().path().endsWith("glow.ani")).findFirst().orElseThrow();
        assertEquals(-72,cast.y());
    }

    @Test void selectedRobotFamiliesUseTheirOwnGunAndBoostSlots() {
        StringBuilder b=new StringBuilder("[etc motion] ");
        for (int i=0;i<15;i++) b.append('`').append(i).append(".ani` ");
        String slots=b.append("[/etc motion]").toString();
        var gun=ChapterTwoMonsterEffects.forAction(60004,choice("attack motion",0),slots);
        assertEquals(List.of(new ChapterTwoMonsterEffects.Layer("2.ani",-1,0,-60)),gun);
        assertEquals("1.ani",ChapterTwoMonsterEffects.forAction(60004,null,slots).get(0).path());
        assertEquals("3.ani",ChapterTwoMonsterEffects.forAction(60004,choice("damage motion 1",0),slots).get(0).path());
        assertEquals("14.ani",ChapterTwoMonsterEffects.forAction(60018,choice("attack motion",1),slots).get(0).path());
        assertEquals("9.ani",ChapterTwoMonsterEffects.forAction(60018,null,slots).get(0).path());
        for (int id:new int[]{60002,60013,60014})
            assertEquals("0.ani",ChapterTwoMonsterEffects.forAction(id,choice("attack motion",0),slots).get(0).path());
        for (int id:new int[]{60015,60016,60017})
            assertTrue(ChapterTwoMonsterEffects.forAction(id,choice("attack motion",0),slots).isEmpty());
    }

    @Test void illusionSwapsBothSourcesAndRestartsOnlyTheNewEffectsClock() throws Exception {
        String path="monster/clone.mob", mob="[waiting motion] `born.ani` [etc motion] `birthfx.ani` `stand.ani` `idlefx.ani` [/etc motion]";
        String two="[LOOP] 1 [FRAME0] [IMAGE] `m.img` 0 [DELAY] 80 [FRAME1] [IMAGE] `m.img` 1 [DELAY] 120";
        var files=new HashMap<>(Map.of("monster/monster.lst","60040 `clone.mob`","monster/born.ani","[FRAME0] [IMAGE] `b.img` 0 [DELAY] 100",
                "monster/stand.ani",two,"monster/birthfx.ani",two,"monster/idlefx.ani",
                "[LOOP] 1 [FRAME0] [IMAGE] `effect.img` 0 [DELAY] 50 [FRAME1] [IMAGE] `effect.img` 1 [DELAY] 80"));
        files.put(path,mob);
        var scene=ScenePreview.actor(path,mob,new CompositionChoice("waiting motion",0,"born.ani",""),
                MonsterAppearance.FULL,true,files::get,IMAGES);
        assertEquals(300,scene.playbackTimeline().duration());
        for (int t:new int[]{99,100,181,300,302,430,510,120}) {
            var draws=scene.render(t,true).draws();
            String fx=t<100?"birthfx.ani":"idlefx.ani";
            var layer=draws.stream().filter(d->d.layer().label().equals("特效")).findFirst().orElseThrow().layer();
            assertEquals("monster/"+fx,layer.path());
            assertEquals(t<100 ? t>=80?1:0 : (t-100)%130>=50?1:0,layer.frameIndex());
            var body=draws.stream().filter(d->d.layer().label().equals("身体")).findFirst().orElseThrow().layer();
            assertEquals(t<100?"monster/born.ani":"monster/stand.ani",body.path());
        }
        assertEquals(100,scene.playbackTimeline().loopStart());
        var held=scene.render(5000,false);
        assertEquals(1,held.draws().stream().filter(d->d.layer().label().equals("特效")).findFirst().orElseThrow().layer().frameIndex());
        files.put("map/a.til","[IMAGE] `` 0 [pass type] "+"0 ".repeat(420));
        var map=ScenePreview.load("map/test.map","[tile] `a.til` [/tile] "
                +"[monster] 60040 1 0 20 30 0 1 1 `[fixed]` `[normal]` [/monster]",files::get,IMAGES,true);
        var later=map.render(300,false);
        assertTrue(later.activeFrames().keySet().stream().anyMatch(k->k.endsWith("stand.ani")));
        assertFalse(later.activeFrames().keySet().stream().anyMatch(k->k.endsWith("born.ani")));
        assertTrue(later.activeFrames().entrySet().stream().anyMatch(e->e.getKey().endsWith("idlefx.ani")&&e.getValue()==1));

    }

    @Test void ambiguousMonsterAndOtherResourceTypesNeverAcquireASameNumberedMonsterPhase() throws Exception {
        String text="[waiting motion] `body.ani` [etc motion] `birthfx.ani` `standing.ani` `steadyfx.ani` [/etc motion]";
        String frames="[FRAME0] [IMAGE] `body.img` 0 [DELAY] 50";
        String path="monster/dual.mob";
        var files=Map.of("monster/monster.lst","60001 `dual.mob` 60040 `dual.mob`",
                "monster/body.ani",frames,"npc/npc.lst","60001 `dual.npc`","npc/body.ani",frames);
        var motion=new CompositionChoice("waiting motion",0,"body.ani","idle");
        var actor=ScenePreview.actor(path,text,motion,MonsterAppearance.FULL,true,files::get,IMAGES);
        assertEquals(50,actor.playbackTimeline().duration());
        assertTrue(actor.render(0,false).warnings().stream().anyMatch(w->w.contains("多个编号")));
        var npc=ScenePreview.actor("npc/dual.npc",text,motion,MonsterAppearance.FULL,true,files::get,IMAGES);
        assertEquals(50,npc.playbackTimeline().duration());
        assertFalse(npc.render(0,false).warnings().stream().anyMatch(w->w.contains("阶段")));
    }

    @Test void loopInterpolationTargetsTheAuthoredZeroDelayFirstFrame() throws Exception {
        var ani=ResourceScript.animation("[LOOP] 1 [FRAME0] [IMAGE] `ice.img` 0 [IMAGE ROTATE] 0 [DELAY] 0 "
                +"[FRAME1] [IMAGE] `ice.img` 0 [IMAGE ROTATE] 6.283185 [DELAY] 500 [INTERPOLATION] 1");
        var timeline=new AnimationTimeline(ani);
        assertEquals(1,timeline.frameAt(0,false));
        assertEquals(Math.PI,timeline.sample(250,false).rotation(),0.00001);
    }

    @Test void casillasOneShotStopsOnItsOwnLastDelayAndRestartsOnlyWithTheAttack() throws Exception {
        String path = "monster/test.mob", mob = "[attack motion] `body.ani` [/attack motion]";
        var files = Map.of("monster/monster.lst", "60024 `test.mob`",
                "monster/body.ani", "[FRAME0] [IMAGE] `body.img` 0 [DELAY] 120",
                "monster/animation/slash/slash1-1.ani", "[FRAME0] [IMAGE] `slash.img` 0 [DELAY] 50",
                "monster/animation/slash/slash1-2.ani", "[FRAME0] [IMAGE] `in.img` 0 [DELAY] 70");
        var scene = ScenePreview.actor(path, mob, choice("attack motion", 0), MonsterAppearance.FULL,
                true, files::get, IMAGES);
        for (int[] sample : List.of(new int[]{49, 2}, new int[]{50, 1}, new int[]{70, 0}, new int[]{120, 2})) {
            var pose = scene.render(sample[0], true);
            assertEquals(sample[1], pose.draws().stream().filter(d -> d.layer().path().contains("/slash/")).count());
        }
    }

    @Test void lotusUsesItsRealIdleTentaclesAsThePlaybackClockAndReplacesOnlyTheAttackingLeg() throws Exception {
        String path = "monster/lotus.mob";
        var files = new HashMap<String, String>();
        files.put("monster/monster.lst", "3002 `lotus.mob`");
        files.put("monster/dummy.ani", "[FRAME0] [IMAGE] `` 0 [DELAY] 100");
        var mob = new StringBuilder("[waiting motion] `dummy.ani` [attack motion] `dummy.ani` [/attack motion] [etc motion] ");
        for (int i = 0; i < 36; i++) {
            mob.append('`').append(i).append(".ani` ");
            files.put("monster/" + i + ".ani", i >= 10 && i <= 13
                    ? "[LOOP] 1 [FRAME0] [IMAGE] `leg.img` 0 [DELAY] 100 [FRAME1] [IMAGE] `leg.img` 1 [DELAY] 100"
                    : "[FRAME0] [IMAGE] `part.img` 0 [DELAY] 10000");
        }
        String text = mob.append("[/etc motion]").toString();
        var idle = ScenePreview.actor(path, text, new CompositionChoice("waiting motion", 0, "dummy.ani", "idle"), MonsterAppearance.FULL,
                true, files::get, IMAGES);
        assertEquals(2, idle.playbackTimeline().frameCount());
        var pose = idle.render(100, false);
        assertEquals(9, pose.draws().size());
        assertEquals(4, pose.draws().stream().filter(d -> d.layer().frameIndex() == 1).count());
        var attack = ChapterTwoMonsterEffects.forAction(3002, choice("attack motion", 0), text);
        assertFalse(attack.stream().anyMatch(l -> l.path().equals("10.ani")));
        assertTrue(attack.contains(new ChapterTwoMonsterEffects.Layer("32.ani", -600, 0, 0)));
        assertTrue(attack.contains(new ChapterTwoMonsterEffects.Layer("24.ani", -590, 0, 0)));
        var death = ChapterTwoMonsterEffects.forAction(3002, choice("down motion", 0), text);
        assertEquals(List.of("5.ani","6.ani","7.ani","8.ani","9.ani","15.ani"),
                death.stream().map(ChapterTwoMonsterEffects.Layer::path).toList());
    }
    @Test void kingRollChangesTheEditableBodyAndDropsChargeAtTwoSeconds() throws Exception {
        String mob = "[attack motion] `` `` `` `` `` `ready.ani` [/attack motion] "
                + "[etc motion] `` `` `` `` `flash.ani` `roll.ani` [/etc motion]";
        var files = Map.of("monster/monster.lst", "251 `king.mob`", "monster/ready.ani",
                "[LOOP] 1 [FRAME0] [IMAGE] `a.img` 0 [DELAY] 150 [FRAME1] [IMAGE] `a.img` 1 [DELAY] 0",
                "monster/roll.ani", "[LOOP] 1 [FRAME0] [IMAGE] `b.img` 0 [DELAY] 140 [ATTACK BOX] 0 0 0 10 10 10 [DAMAGE BOX] 0 0 0 8 8 8 "
                        + "[FRAME1] [IMAGE] `b.img` 1 [DELAY] 0",
                "monster/flash.ani", "[LOOP] 1 [FRAME0] [IMAGE] `fx.img` 0 [DELAY] 50");
        var motion = CompositionChoice.forSource("monster/king.mob", mob).stream()
                .filter(m -> m.tag().equals("attack motion") && m.ordinal() == 5).findFirst().orElseThrow();
        var scene = ScenePreview.actor("monster/king.mob",mob,motion,MonsterAppearance.FULL,true,files::get,IMAGES);
        var timeline = scene.playbackTimeline();
        assertEquals(12000, timeline.duration());
        for (int t : new int[]{1999,2000,11999,12000,2100,10}) {
            var pose = scene.render(t,true);
            var body = pose.draws().stream().filter(d -> d.layer().label().equals("身体")).findFirst().orElseThrow().layer();
            boolean ready = t % 12000 < 2000;
            assertEquals(ready ? "monster/ready.ani" : "monster/roll.ani",body.path());
            assertEquals(0,body.frameIndex());
            assertEquals(ready,pose.draws().stream().anyMatch(d -> d.layer().path().endsWith("flash.ani")));
            assertEquals(timeline.frameAt(t,true),scene.playbackFrame(pose));
        }
        for (int t : new int[]{0,2000}) {
            var auto = scene.render(t,false);
            var pinned = scene.render(t,false,false,ScenePreview.ArmorMode.OFF,0,100,-1,timeline.frameAt(t,false));
            for (var pose : List.of(auto,pinned)) {
                var drawn = pose.draws().stream().filter(d -> d.layer().label().equals("身体")).findFirst().orElseThrow();
                assertEquals(1.5,drawn.scaleX());
                if (t==2000) {
                    var combat = pose.combatLayers().get(0).frame();
                    assertEquals(15,combat.attack().get(0).width());
                    assertEquals(12,combat.hurt().get(0).width());
                }
            }
        }
        // In each phase the zero-delay source frame has its own slider stop at a shared timestamp.
        for (int t : new int[]{150,2140}) {
            int instantaneous = timeline.frameAt(t,true) - 1;
            var pose = scene.render(t,true,false,ScenePreview.ArmorMode.OFF,0,100,-1,instantaneous);
            var body = pose.draws().stream().filter(d -> d.layer().label().equals("身体")).findFirst().orElseThrow().layer();
            assertEquals(t<2000?"monster/ready.ani":"monster/roll.ani",body.path());
            assertEquals(1,body.frameIndex());
            assertEquals(instantaneous,scene.playbackFrame(pose));
        }
    }
}
