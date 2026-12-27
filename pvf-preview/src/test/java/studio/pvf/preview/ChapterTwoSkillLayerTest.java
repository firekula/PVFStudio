package studio.pvf.preview;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ChapterTwoSkillLayerTest {
    @Test void registeredCastIncludesWhipAndCombinationEffectsFromTheirOwnAnimations() throws Exception {
        checkCast("mage",20,5,"whip","whiptomonsterswing");
        checkCast("priest",31,19,"gorgeouscombination","gorgeouscombination");
    }

    @Test void thrustSelectsNormalAndPowderPoseAndWrapsTheWeaponInTwoEffects() throws Exception {
        String chr="character/mage/mage.chr",skill="skill/mage/thrust.skl";
        Map<String,String> files=Map.of("skill/mageskill.lst","4 `mage/thrust.skl`",
                skill,"[type] `[active]`","character/mage/motion.ani","[FRAME000] [DELAY] 50");
        var actions=Map.of("etc motion:1","motion.ani","etc motion:29","motion.ani");
        for(int slot:new int[]{1,29}){
            String action="etc motion:"+slot;
            var binding=ChapterTwoPlayer.binding(chr,chr,"mage",action,actions,files::get,files.keySet());
            assertNotNull(binding);
            assertEquals(action,binding.cast().action());
            assertEquals(java.util.List.of("thrustunder","thrustover"),
                    binding.cast().clips().stream().map(GameEffectRecipes.Attachment::label).toList());
            assertEquals(java.util.List.of(-1,1),
                    binding.cast().clips().stream().map(GameEffectRecipes.Attachment::layer).toList());
        }
    }

    @Test void thrustAnchorUsesSixthFrameOfCurrentEquipmentAndBody() throws Exception {
        String frames="[FRAME000] [ATTACK BOX] 500 0 0 40 10 10 [DELAY] 20 "
                +"[FRAME001] [DELAY] 20 [FRAME002] [DELAY] 20 [FRAME003] [DELAY] 20 [FRAME004] [DELAY] 20 [FRAME005] ";
        var files=Map.of("body.ani",frames+"[DAMAGE BOX] 300 0 0 40 10 10 [ATTACK BOX] 10 0 0 30 10 10 [DELAY] 50",
                "weapon.ani",frames+"[ATTACK BOX] 50 -10 30 145 20 25 [DELAY] 50");
        var body=new CharacterAppearance.Part("body.ani",java.util.List.of(),0,"body","");
        var weapon=new CharacterAppearance.Part("weapon.ani",java.util.List.of(),100,"weapon","");
        var equipped=new CharacterAppearance.Model("mage",java.util.List.of(body,weapon),Map.of(),Map.of(),java.util.List.of(),"etc motion:1","body.ani");
        var unarmed=new CharacterAppearance.Model("mage",java.util.List.of(body),Map.of(),Map.of(),java.util.List.of(),"etc motion:1","body.ani");
        assertEquals(190,ChapterTwoPlayer.thrustTipX(equipped,files::get));
        assertEquals(35,ChapterTwoPlayer.thrustTipX(unarmed,files::get));
    }

    private void checkCast(String job,int id,int slot,String name,String effect) throws Exception {
        String chr="character/"+job+"/"+job+".chr",skill="skill/"+job+"/"+name+".skl";
        String ani="character/"+job+"/motion.ani",fx="character/"+job+"/effect/animation/"+effect+".ani";
        var files=new HashMap<String,String>();
        files.put("skill/"+job+"skill.lst",id+" `"+job+"/"+name+".skl`");
        files.put(skill,"[type] `[active]`");
        files.put(ani,"[FRAME000] [IMAGE] `body.img` 0 [DELAY] 50 [FRAME001] [IMAGE] `body.img` 1 [DELAY] 100");
        files.put(fx,"[FRAME000] [IMAGE] `fx.img` 3 [DELAY] 100 [FRAME001] [IMAGE] `fx.img` 4 [DELAY] 50");
        var actions=Map.of("etc motion:"+slot,"motion.ani");
        for(String source:new String[]{chr,skill}){
            var binding=ChapterTwoPlayer.binding(chr,source,job,"etc motion:"+slot,actions,files::get,files.keySet());
            assertNotNull(binding,source);
            assertEquals(skill,binding.path());
            assertEquals("etc motion:"+slot,binding.cast().action());
            var clip=binding.cast().clips().get(0);
            assertEquals(fx,clip.path());
            assertEquals(1,clip.layer());
            assertEquals(0,clip.start());
            assertEquals(150,clip.end());
            assertTrue(binding.copiedDelays().isEmpty());
        }
    }
}
