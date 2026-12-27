package studio.pvf.preview;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SceneContentTest {
    @Test void attackCandidateChecksBoundsQuarterWidthAndStrictProbability(){
        String s="[attack kind] 40 0 1 1 240 120 0 0 30 0 30 0 [/attack kind]";
        assertTrue(AttackDecision.evaluate(s,241,1,4,0,()->3999).get(0).passed());
        assertFalse(AttackDecision.evaluate(s,241,1,3,0,()->0).get(0).passed());
        assertFalse(AttackDecision.evaluate(s,121,1,0,0,()->4000).get(0).passed());
        // 4B2B30 also tests the inner X interval as [-r1,+r3] when facing right.
        assertTrue(AttackDecision.evaluate(s,120,1,0,0,()->0).get(0).passed());
        assertFalse(AttackDecision.evaluate(s.replace("120 0 0","0 0 120"),120,1,0,0,()->0).get(0).passed());
        assertFalse(AttackDecision.evaluate(s,240,0,0,0,()->0).get(0).passed());
        assertTrue(AttackDecision.evaluate(s.replace("40 0","40 100"),400,0,0,0,()->9999).get(0).passed());
        assertTrue(AttackDecision.evaluate("[attack kind] 1 2",1,1,0,0,()->0).isEmpty());
    }
    @Test void nativeObjectIdUsesEditedParameter()throws Exception{
        var event=NativeAttackEvents.select(1061,"monster/succubus/azuriness.mob",0,"Animation_Azuriness/Attack_Throw.ani").get(0);
        assertEquals(123,event.bind(java.util.List.of("123")).id());
        assertThrows(java.io.IOException.class,()->event.bind(java.util.List.of()));
    }

    @Test void callbackIdentityRequiresRegistrationSlotAndResource(){
        String path="monster/skeleton/culadskeleton.mob";
        String motion="Animation_CuladSkeleton\\ThrowDisk.ani";
        var events=NativeAttackEvents.select(50076,path,6,motion);
        assertEquals(1,events.size());
        assertEquals(30412,events.get(0).id());
        assertTrue(NativeAttackEvents.select(50076,path,5,motion).isEmpty());
        assertTrue(NativeAttackEvents.select(50077,path,6,motion).isEmpty());
        assertTrue(NativeAttackEvents.select(50076,"monster/other.mob",6,motion).isEmpty());
        assertTrue(NativeAttackEvents.select(50076,path,6,"other/ThrowDisk.ani").isEmpty());
    }

    @Test void magnificationAddsLightToTheStageWithoutBlackBorders(){
        var image=new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0,0,0xff030201);
        var t=new java.awt.geom.AffineTransform();
        var r=new java.awt.Rectangle(2,2);
        var p=new PreviewRenderer.Prepared(image,t,r,null,"LINEARDODGE",t,r);
        var d=new ScenePreview.Draw(p,0,0,1,false,1,1,false,1,0,0,0,0,null,null);
        var light=ParticleLight.prepare(java.util.Collections.nCopies(8,d));
        assertNotNull(light);
        var stage=new java.awt.image.BufferedImage(4,4,java.awt.image.BufferedImage.TYPE_INT_RGB);
        var graphics=stage.createGraphics();
        try{
            graphics.setColor(new java.awt.Color(10,15,20));graphics.fillRect(0,0,4,4);
            assertTrue(light.paint(graphics,0,0,2));
            assertEquals(new java.awt.Color(34,31,28).getRGB(),stage.getRGB(1,1));
            assertEquals(new java.awt.Color(10,15,20).getRGB(),stage.getRGB(2,2));
        } finally {graphics.dispose();}
    }
    @Test void attackUsesExplicitRecordsOnly()throws Exception{
        String mob="[throw attack] `[attack index]` 1 `[object type]` 0 `[passive object number]` 2 "
                +"`[passive object filename]` `other/path.ptl` `` `[passive object index]` 99 `[throw frame]` 3 "
                +"`[direction]` 0 1 `[passive object start x cood]` 15 -30 [/throw attack]";
        var shots=EntityScript.projectiles(mob,1);
        assertTrue(shots.get(0).global());
        assertEquals(4,shots.get(0).firstFrame(false));
        assertEquals(3,shots.get(0).firstFrame(true));
        assertTrue(shots.get(1).trajectory().isEmpty());
        assertTrue(shots.get(1).reverse());
        assertEquals(-30,shots.get(1).x());
        assertTrue(EntityScript.projectiles(mob,2).isEmpty());
        assertTrue(EntityScript.projectiles("[attack motion] `fire.ani` [/attack motion]",0).isEmpty());
    }
    @Test void panoramicMotionUsesDeclaredStride()throws Exception{
        String text="[layer] `[distantback]` [int data] 631 2400 [/int data]";
        assertEquals(631,EntityScript.sceneryPeriod(text,10000));
        assertEquals(0,EntityScript.sceneryPeriod(text.replace("distantback","normal"),10000));
    }
    @Test void multiShotPreservesIndividualOffsets()throws Exception{
        String mob="[throw attack] `[attack index]` 3 `[object type]` 1 `[passive object number]` 2 "
            +"`[passive object filename]` `a.ptl` `b.ptl` `[passive object index]` 100 `[throw frame]` 2 "
            +"`[passive object start x cood]` 20 30 [/throw attack]";
        var shots=EntityScript.projectiles(mob,3);
        assertEquals(2,shots.size());
        assertEquals(30,shots.get(1).x());
        assertEquals("a.ptl",shots.get(0).trajectory());
    }
}
