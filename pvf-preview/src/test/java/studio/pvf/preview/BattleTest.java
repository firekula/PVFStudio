package studio.pvf.preview;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BattleTest {
    private static final String MOB="[width] 20 10 [attack delay] 80 [sight] 300 [waiting motion] `idle.ani` "
            +"[attack motion] `attack.ani` [/attack motion] [attack kind] 100 0 0 1 0 0 0 0 0 0 0 0 [/attack kind]";
    private static final String ANI="[FRAME MAX] 1 [FRAME000] [IMAGE] `test.img` 0 [DELAY] 160 [DAMAGE BOX] -10 -8 0 20 16 40";
    private static final ScenePreview.SpriteLookup IMAGES=new ScenePreview.SpriteLookup(){
        public NpkResources.Info info(String path,int index){return new NpkResources.Info(1,1,0,0,1,1);}
        public NpkResources.Sprite sprite(String path,int index){
            return new NpkResources.Sprite(new java.awt.image.BufferedImage(1,1,2),0,0,1,1,
                    java.nio.file.Path.of("test"),path,index,index);
        }
    };
    private static Battle.Frame sample(String mob,int z)throws Exception{
        var files=Map.of("monster/monster.lst","12345 `test.mob`","monster/test.mob",mob,
                "monster/idle.ani",ANI,"monster/attack.ani",ANI+" [ATTACK BOX] 0 -10 "+z+" 200 20 20");
        var fight=new Battle("monster/test.mob",mob,files::get,IMAGES,7,false);
        var frame=fight.step();
        while(frame.time()<192)frame=fight.step();
        return frame;
    }
    @Test void derivedBoundsTriggerBothFacingsAndDeduplicateContinuousContacts()throws Exception{
        var frame=sample(MOB,0);
        assertEquals(2,frame.attacks());
        assertEquals(2,frame.hits());
    }
    @Test void elevationSeparatesVisuallyOverlappingBoxes()throws Exception{
        var frame=sample(MOB,45);
        assertEquals(2,frame.attacks());
        assertEquals(0,frame.hits());
    }
    @Test void disabledSlotsStayDisabledWhenTheAnimationContainsAttackBoxes()throws Exception{
        assertEquals(0,sample(MOB.replace("100 0 0 1","100 0 0 0"),0).attacks());
    }
    @Test void adjacentCommentsDoNotBecomeAttackColumns(){
        var row=AttackDecision.parameters(MOB.replace(" [/attack kind]","// note 123\n[/attack kind]"));
        assertEquals(12,row.size());
        assertEquals("0",row.get(11));
    }
    @Test void secondEnemyIsCheckedBeforeTheFallbackRoll(){
        var data=GameScript.values(GameScript.fields(MOB.replace("1 0 0 0 0 0 0 0 0","1 100 0 0 0 10 0 10 0")),"attack kind");
        var targets=List.of(new AttackDecision.Target(110,1,0,0),new AttackDecision.Target(30,1,0,0));
        assertTrue(AttackDecision.evaluate(data,targets,()->5000,false).get(0).passed());
    }
}
