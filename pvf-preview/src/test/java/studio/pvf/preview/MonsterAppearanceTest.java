package studio.pvf.preview;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MonsterAppearanceTest {
    @Test void woundedHeartAndRuneColorsAreExclusiveToTheirChapterTwoConstructors() {
        assertEquals(List.of(MonsterAppearance.FULL, MonsterAppearance.GUARDIAN_UNCLOAKED),
                MonsterAppearance.forMonster(true, List.of(1006)));
        assertTrue(MonsterAppearance.GUARDIAN_UNCLOAKED.removed("breast avatar"));
        assertEquals(List.of(MonsterAppearance.FULL, MonsterAppearance.HEART_WOUNDED),
                MonsterAppearance.forMonster(true, List.of(50072)));
        assertEquals(List.of(MonsterAppearance.FULL, MonsterAppearance.RUNE_BLUE, MonsterAppearance.RUNE_GOLD),
                MonsterAppearance.forMonster(true, List.of(1086)));
        assertEquals(List.of(MonsterAppearance.FULL), MonsterAppearance.forMonster(false, List.of(1086)));
        assertEquals(List.of(MonsterAppearance.FULL), MonsterAppearance.forMonster(true, List.of(1086, 50072)));
    }

    @Test void soldierPartLossAccumulatesByActualEquipmentSlot() {
        assertTrue(MonsterAppearance.supportsDispatch(true,List.of(701)));
        assertFalse(MonsterAppearance.supportsDispatch(false,List.of(701)));
        assertFalse(MonsterAppearance.supportsDispatch(true,List.of(1013)));
        assertFalse(MonsterAppearance.supportsDispatch(true,List.of(701,1013)));
        assertTrue(MonsterAppearance.HEAD.removed("hair avatar"));
        assertFalse(MonsterAppearance.HEAD.removed("wrist"));
        assertTrue(MonsterAppearance.ARM.removed("hat avatar"));
        assertTrue(MonsterAppearance.ARM.removed("wrist"));
        assertTrue(MonsterAppearance.LEGS.removed("shoes"));
        assertFalse(MonsterAppearance.LEGS.removed("amulet"));
        assertEquals(40,MonsterAppearance.LEGS.verticalShift());
    }

    @Test void nativeDispatchSurvivesAFileRenameButNotAChapterOrClassChange() throws Exception {
        assertTrue(stageAvailable("monster/custom/renamed.mob",701,true,true));
        assertFalse(stageAvailable("monster/soldier/axeexpeller.mob",701,false,true));
        assertFalse(stageAvailable("monster/soldier/axeexpeller.mob",1013,true,true));
        assertFalse(stageAvailable("monster/custom/renamed.mob",701,true,false));
    }

    private boolean stageAvailable(String path,int id,boolean chapterTwo,boolean complete)throws Exception{
        String body="[waiting motion] `idle.ani`", ani="[FRAME000] [IMAGE] `sprite.img` 0 [DELAY] 100";
        var resource=new studio.pvf.preview.ScenePreview.SpriteLookup(){
            public NpkResources.Info info(String p,int n){return new NpkResources.Info(1,1,0,0,1,1);}
            public NpkResources.Sprite sprite(String p,int n){
                var image=new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_ARGB);
                image.setRGB(0,0,-1);
                return new NpkResources.Sprite(image,0,0,1,1,java.nio.file.Path.of("test"),p,n,n);
            }
        };
        ScenePreview.TextLookup lookup=p->{
            if(p.equals("monster/monster.lst"))return id+" `"+path.substring("monster/".length())+"`";
            if(p.endsWith(".ani"))return ani;
            if(!p.endsWith(".equ") || !complete)return null;
            String slot=p.endsWith("leg.equ")?"shoes":p.endsWith("rightarm.equ")?"wrist":p.endsWith("head.equ")?"hair avatar":
                    p.endsWith("headend.equ")?"hat avatar":"amulet";
            return "[equipment type] `["+slot+"]` 0 [layer] 1 [waiting motion] `gear.ani`";
        };
        var result=ScenePreview.actor(path,body,CompositionChoice.forSource(path,body).get(0),MonsterAppearance.LEGS,
                chapterTwo,lookup,resource);
        return result.hasPartStages();
    }

    @Test void preparationEffectsComposeWithTheRegisteredAttackAndKeepLayerOrdering() throws Exception {
        String mob="[attack motion] `a.ani` `whirl.ani` [/attack motion] " +
                "[ready action] `[motion index]` 1 `[effect ani file & layer index]` 2 `back.ani` -100 `front.ani` 100 [/ready action]";
        assertEquals(List.of(new EntityScript.Motion("back.ani",-100),new EntityScript.Motion("front.ani",100)),
                EntityScript.preparationEffects(mob).get(1));
        var choices=CompositionChoice.forSource("monster/sample.mob",mob);
        var ready=choices.stream().filter(c->c.tag().equals("ready action")).toList();
        assertEquals(1,ready.size());
        assertEquals("whirl.ani",ready.get(0).reference());
    }

    @Test void readsReleaseFrameOffsetsAndPassiveIdForTheSelectedAttackOnly() throws Exception {
        String mob="""
                [throw attack]
                `[attack index]` 3
                `[passive object number]` 1
                `[passive object filename]` `Particle/IceBreath1.ptl`
                `[object type]` 1
                `[passive object index]` 30413
                `[throw frame]` 3
                `[passive object start x cood]` 60
                `[passive object start y cood]` 0
                `[passive object start z cood]` 70
                `[attack number]` 1
                [/throw attack]
                """;
        assertTrue(EntityScript.projectiles(mob,0).isEmpty());
        var throwsAtFrame=EntityScript.projectiles(mob,3);
        assertEquals(List.of(new EntityScript.Projectile("Particle/IceBreath1.ptl",30413,3,60,0,70)),throwsAtFrame);
    }
}
