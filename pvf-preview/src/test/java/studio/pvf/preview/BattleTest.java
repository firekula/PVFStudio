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
    private static String frames(int... delays){
        var text=new StringBuilder("[FRAME MAX] "+delays.length+" ");
        for(int i=0;i<delays.length;i++)text.append("[FRAME"+String.format(Locale.ROOT,"%03d",i)+"] [IMAGE] `test.img` 0 [DELAY] "+delays[i]+" ");
        return text.toString();
    }
    private static String attackAnimation(int z,int... delays){
        var text=new StringBuilder(frames(delays));
        return text+" [ATTACK BOX] 0 -10 "+z+" 200 20 40 [DAMAGE BOX] -10 -8 0 20 16 40";
    }
    private static String mob(String attackDelay,String extra){
        return "[width] 20 10 [attack delay] "+attackDelay+" [sight] 300 [hit recovery] 950 "
                +"[waiting motion] `idle.ani` [move motion] `move.ani` [damage motion 1] `damage.ani` [down motion] `down.ani` "
                +"[attack motion] `attack.ani` [/attack motion] [etc motion] `fall.ani` `back.ani` `front.ani` [/etc motion] "
                +"[attack info] `attack.atk` [/attack info] [attack kind] 100 0 0 1 0 0 0 0 0 0 0 0 [/attack kind] "+extra;
    }
    private static final String DUMMY="[width] 20 10 [attack delay] 99999 [sight] 300 [hit recovery] 1000 "
            +"[waiting motion] `idle.ani` [move motion] `move.ani` [damage motion 1] `damage.ani` [down motion] `down.ani` "
            +"[attack kind] 0 0 0 0 0 0 0 0 0 0 0 0 [/attack kind]";
    private static final String DAMAGE_ATK="[damage reaction] `[damage]` [push aside] 200 [lift up] 0 [knuck back] 0";
    private static final String DOWN_ATK="[damage reaction] `[down]` [push aside] 200 [lift up] 100 [knuck back] 0";
    private static Map<String,String> baseFiles(){
        var files=new HashMap<String,String>();
        files.put("monster/idle.ani",ANI);
        files.put("monster/move.ani",frames(160));
        files.put("monster/damage.ani",frames(10000));
        files.put("monster/down.ani",frames(80,80,10000));
        files.put("monster/fall.ani",frames(100));
        files.put("monster/back.ani",frames(100));
        files.put("monster/front.ani",frames(100));
        files.put("monster/attack.atk",DAMAGE_ATK);
        files.put("monster/particle/fallingsteel.ptl","[x axis] [move variable 1] 50 50 [z axis] [move variable 1] -700 -1700");
        files.put("passiveobject/passiveobject.lst","30496 `test/steel.obj`\n30495 `test/exp.obj`");
        files.put("passiveobject/test/steel.obj","[basic motion] `steel.ani` [etc motion] `steelground.ani` [/etc motion] [attack info] `steel.atk`");
        files.put("passiveobject/test/steel.ani",frames(100));
        files.put("passiveobject/test/steelground.ani",frames(100));
        files.put("passiveobject/test/steel.atk",DAMAGE_ATK);
        files.put("passiveobject/test/exp.obj","[basic motion] `exp.ani` [attack info] `exp.atk`");
        files.put("passiveobject/test/exp.ani",frames(200));
        files.put("passiveobject/test/exp.atk",DAMAGE_ATK);
        return files;
    }
    private static Battle.Pose team(Battle.Frame frame,int team){
        return frame.poses().stream().filter(p->!p.label().isEmpty()&&p.team()==team).findFirst().orElseThrow();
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
    @Test void nativeJumpPhasesRaiseHoldLandAndAllowAnotherAttack()throws Exception{
        var files=baseFiles();
        String primary=mob("80","");
        files.put("monster/test.mob",primary);
        files.put("monster/dummy.mob",DUMMY);
        files.put("monster/attack.ani",attackAnimation(0,80,80,10000));
        var phases=List.of(BattlePhase.lift(2,800),BattlePhase.hover(600,3000),
                BattlePhase.rain(30496,8,"particle/fallingsteel.ptl",240,60,240),
                BattlePhase.fall(0,1,2),BattlePhase.land(30495,50));
        var fight=new Battle("monster/test.mob",primary,files::get,IMAGES,11,false,"monster/dummy.mob",
                (path,slot,motion)->path.equals("monster/test.mob")&&motion.equals("attack.ani")?phases:List.of());
        Battle.Frame frame=fight.step();
        long hover=-1,leftHover=-1,landed=-1;
        boolean rising=false,rain=false,layers=false,finish=false,again=false;
        int attacksAtLand=-1;
        var seenLayers=new ArrayList<String>();
        String heroAction="";
        while(frame.time()<9000&&!again){
            frame=fight.step();
            var hero=team(frame,0);
            boolean attacking=hero.action().contains("attack.ani");
            if(attacking&&!hero.grounded()&&hero.z()>0&&hero.z()<600)rising=true;
            if(hover<0&&attacking&&hero.z()>=599.9){
                hover=frame.time();
                rain=frame.poses().stream().filter(p->p.action().startsWith("field:30496")).count()==8;
                assertEquals(2,hero.frame(),"hold frame stays at raw ANI index");
            }else if(hover>=0&&attacking&&hero.z()>=599.9){
                leftHover=frame.time();
                assertTrue(frame.poses().stream().allMatch(p->p.z()<=600.01));
            }
            if(hover>=0&&!attacking&&hero.z()<600&&landed<0){
                heroAction=hero.action();
                assertTrue(frame.time()-hover>=2992,"hover must last about 3000 ms");
                hero.picture().draws().stream().filter(d->d.layer()!=null).map(d->d.layer().path()+"@"+d.layer().frameIndex())
                        .forEach(seenLayers::add);
                layers|=hero.picture().draws().stream().anyMatch(d->d.layer()!=null&&d.layer().path().endsWith("back.ani"))
                        &&hero.picture().draws().stream().anyMatch(d->d.layer()!=null&&d.layer().path().endsWith("front.ani"));
            }
            if(landed<0&&hero.action().contains("idle.ani")&&frame.attacks()>0&&hover>=0){
                landed=frame.time();
                attacksAtLand=frame.attacks();
                finish=hero.grounded()&&hero.z()==0
                        &&frame.poses().stream().noneMatch(p->p.action().startsWith("field:30496"));
            }
            if(landed>=0){
                assertTrue(frame.poses().stream().anyMatch(p->p.action().startsWith("field:30495")));
                again=frame.attacks()>attacksAtLand&&hero.action().contains("attack.ani");
            }
            if(landed>=0&&frame.time()-landed>1000)break;
        }
        assertTrue(rising,"must rise after frame index 2");
        assertTrue(hover>0,"must reach Z 600");
        assertTrue(leftHover-hover>=2992,"must hover 3000 ms");
        assertTrue(rain,"hover start must create eight falling objects");
        assertTrue(layers,"fall must compose etc motion 0 with back and front layers: "+seenLayers+" action="+heroAction);
        assertTrue(finish,"landing at Z<=50 must clear ground objects and return to idle");
        assertTrue(landed>hover,"must descend and land");
        assertTrue(again,"must return to normal targeting and select an attack again");
    }
    @Test void hitRecoveryUsesClientTimerFormulaInsteadOfHoldFrameDelay()throws Exception{
        var files=baseFiles();
        files.put("monster/attack.ani",attackAnimation(0,100));
        files.put("monster/test.mob",mob("80","[cooltime] 5000 [/cooltime]"));
        files.put("monster/dummy.mob",DUMMY);
        int visibleNormal=visibleDamageFrames(files,DUMMY.replace("[hit recovery] 1000","[hit recovery] 950"));
        int visibleFast=visibleDamageFrames(files,DUMMY.replace("[hit recovery] 1000","[hit recovery] 1900"));
        assertTrue(visibleNormal>=6&&visibleNormal<=10,"950 recovery holds about 150 ms, got "+visibleNormal+" frames");
        assertTrue(visibleFast>=1&&visibleFast<=3,"1900 recovery holds about 25 ms, got "+visibleFast+" frames");
        assertTrue(visibleFast<visibleNormal);
    }
    private static int visibleDamageFrames(Map<String,String> files,String target)throws Exception{
        files.put("monster/dummy.mob",target);
        var fight=new Battle("monster/test.mob",files.get("monster/test.mob"),files::get,IMAGES,11,false,"monster/dummy.mob");
        var frame=fight.step();
        boolean hit=false;
        int visible=0;
        while(frame.time()<2500){
            frame=fight.step();
            if(!hit&&frame.hits()>0)hit=true;
            if(hit&&team(frame,1).action().contains("damage.ani"))visible++;
            if(hit&&visible>0&&!team(frame,1).action().contains("damage.ani"))break;
        }
        assertTrue(hit);
        return visible;
    }
    @Test void continuousAttackWindowCannotRefreshHitStun()throws Exception{
        var files=baseFiles();
        files.put("monster/attack.ani",attackAnimation(0,100,100,100,100,100,100,100,100));
        files.put("monster/test.mob",mob("80","[cooltime] 5000 [/cooltime]"));
        files.put("monster/dummy.mob",DUMMY);
        var fight=new Battle("monster/test.mob",files.get("monster/test.mob"),files::get,IMAGES,11,false,"monster/dummy.mob");
        var frame=fight.step();
        long hitTime=-1;
        boolean recovered=false;
        while(frame.time()<4000&&!recovered){
            frame=fight.step();
            if(hitTime<0&&frame.hits()>0)hitTime=frame.time();
            if(hitTime>=0){
                if(frame.time()-hitTime<650)assertEquals(1,frame.hits(),"one continuous attack window may hit only once");
                recovered=!team(frame,1).action().contains("damage.ani");
            }
        }
        assertTrue(hitTime>=0&&recovered);
        while(frame.time()<hitTime+650){
            frame=fight.step();
            assertEquals(1,frame.hits());
        }
    }
    @Test void damagedTargetRecoversAndCounterattacks()throws Exception{
        var files=baseFiles();
        files.put("monster/attack.ani",attackAnimation(0,100));
        files.put("monster/test.mob",mob("80","[cooltime] 5000 [/cooltime]"));
        files.put("monster/dummy.mob",mob("1200",""));
        files.put("monster/dummy.atk",DAMAGE_ATK);
        files.put("monster/dummy.ani",attackAnimation(0,100));
        String dummy=files.get("monster/dummy.mob")
                .replace("[attack motion] `attack.ani`","[attack motion] `dummy.ani`")
                .replace("[attack info] `attack.atk`","[attack info] `dummy.atk`");
        files.put("monster/dummy.mob",dummy);
        var fight=new Battle("monster/test.mob",files.get("monster/test.mob"),files::get,IMAGES,11,false,"monster/dummy.mob");
        var frame=fight.step();
        long hitTime=-1,recoverTime=-1,counter=-1;
        int attacksAtRecovery=-1;
        while(frame.time()<3500&&counter<0){
            frame=fight.step();
            var target=team(frame,1);
            if(hitTime<0&&target.action().contains("damage.ani"))hitTime=frame.time();
            if(hitTime>=0&&recoverTime<0&&!target.action().contains("damage.ani")){
                recoverTime=frame.time();attacksAtRecovery=frame.attacks();
            }
            if(recoverTime>=0&&frame.attacks()>attacksAtRecovery&&target.action().contains("dummy.ani"))counter=frame.time();
        }
        assertTrue(hitTime>=0&&recoverTime>hitTime,"must leave Damage1 hold frame");
        assertTrue(recoverTime-hitTime<=240,"recovery must use timer, not 10000 ms hold");
        assertTrue(counter>recoverTime,"recovered unit must be able to select and land a attack");
    }
    @Test void downReactionKnocksBackLiftsRecoversAndCounters()throws Exception{
        var files=baseFiles();
        files.put("monster/attack.ani",attackAnimation(0,100));
        files.put("monster/attack.atk",DOWN_ATK);
        files.put("monster/test.mob",mob("80","[cooltime] 5000 [/cooltime]"));
        files.put("monster/dummy.mob",mob("1500",""));
        files.put("monster/dummy.mob",files.get("monster/dummy.mob").replace("[sight] 300","[sight] 300 [move speed] 550"));
        files.put("monster/dummy.atk",DAMAGE_ATK);
        files.put("monster/dummy.ani",attackAnimation(0,100));
        String dummy=files.get("monster/dummy.mob")
                .replace("[attack motion] `attack.ani`","[attack motion] `dummy.ani`")
                .replace("[attack info] `attack.atk`","[attack info] `dummy.atk`");
        files.put("monster/dummy.mob",dummy);
        var fight=new Battle("monster/test.mob",files.get("monster/test.mob"),files::get,IMAGES,11,false,"monster/dummy.mob");
        var frame=fight.step();
        long hitTime=-1,recoverTime=-1,counter=-1;
        boolean down=false,air=false;
        double startX=0,maxZ=0;
        int attacksAtRecovery=-1;
        while(frame.time()<4500&&counter<0){
            frame=fight.step();
            var target=team(frame,1);
            if(hitTime<0&&target.action().contains("down.ani")){hitTime=frame.time();startX=target.x();}
            if(hitTime>=0){
                if(target.action().contains("down.ani")){
                    down=true;maxZ=Math.max(maxZ,target.z());air|=target.z()>0&&!target.grounded();
                }
                if(down&&recoverTime<0&&target.action().contains("idle.ani")){
                    recoverTime=frame.time();attacksAtRecovery=frame.attacks();
                }
                if(recoverTime>=0&&frame.attacks()>attacksAtRecovery&&target.action().contains("dummy.ani"))counter=frame.time();
            }
        }
        assertTrue(down&&air,"down reaction must enter down motion and lift the target");
        assertTrue(maxZ>0);
        assertTrue(recoverTime>hitTime,"knocked-down unit must get up");
        assertTrue(counter>recoverTime,"unit must counter after getting up");
        assertTrue(team(frame,1).x()>startX,"push aside moves target away from attacker");
    }
    @Test void implicitWeaponLayerContributesToBothSelectionAndCollision()throws Exception{
        var files=baseFiles();
        files.put("monster/monster.lst","14 `Tau/TauGuard.mob`");
        String guard="[width] 60 20 [attack delay] 80 [sight] 100 [waiting motion] `idle.ani` "
                +"[damage motion 1] `damage.ani` [attack motion] `body.ani` [/attack motion] "
                +"[attack info] `attack.atk` [/attack info] [attack kind] 100 0 0 1 0 0 0 0 0 0 0 0 [/attack kind]";
        files.put("monster/tau/tauguard.mob",guard);
        files.put("monster/tau/idle.ani",ANI);
        files.put("monster/tau/damage.ani",frames(10000));
        files.put("monster/tau/attack.atk",DAMAGE_ATK);
        files.put("monster/tau/body.ani",frames(200));
        files.put("equipment/monster/tau/weapon01.equ","[equipment type] `[weapon]` [layer] 20 [attack motion] `weaponattack.ani`");
        files.put("equipment/monster/tau/weaponattack.ani",attackAnimation(0,200));
        files.put("monster/tau/weaponattack.ani",attackAnimation(0,200));
        files.put("monster/test.mob",DUMMY);
        var fight=new Battle("monster/tau/tauguard.mob",guard,files::get,IMAGES,7,false,"monster/test.mob");
        var frame=fight.step();
        while(frame.time()<500&&frame.attacks()==0)frame=fight.step();
        assertEquals(1,frame.attacks(),"weapon01 extends the implicit attack range without [equipment] in MOB");
        assertTrue(frame.hits()>=1,"the same composed weapon layer must participate in collision");
    }
}
