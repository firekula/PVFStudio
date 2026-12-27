package studio.pvf.preview;

import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ParticleOrientationTest {
    private static final String PARTICLES = """
            [life time] 1400 [creation frequency] -1 [maximum create number] 20
            [object] `chip.ani` -1 [/object]
            """;
    private static final String LINE = "[x axis] [move type] `[straight line]` [move variable 1] 400 400 ";
    private static final String FAN = "[rotation angle range type] `[circle]` [rotation angle variable] 300 0 ";
    private static final String ANI = "[FRAME000] [IMAGE] `marker.img` 0 [IMAGE POS] -1 -1 [DELAY] 1400";

    private static ParticleTimeline simulate(String script) throws Exception {
        return new ParticleTimeline(ParticleScript.parse(PARTICLES+script), 498, 0);
    }
    private static List<ParticleTimeline.Particle> at(ParticleTimeline model, long time) {
        return model.sample(time, 70, 10, 240, false).particles();
    }
    private static void angle(double expected, double actual) {
        assertEquals(Math.cos(expected), Math.cos(actual), 1e-6);
        assertEquals(Math.sin(expected), Math.sin(actual), 1e-6);
    }

    @Test void distinctFlightAnglesForAllThreeLaunchAxesMatchScreenDisplacement() throws Exception {
        for (var script : List.of(LINE+FAN,
                LINE.replace("x axis","y axis")+"[rotation angle] 0 0 -43 [rotation angle variable] 300 300",
                LINE.replace("x axis","z axis")+"[rotation angle variable] 80 40 [gravity] 1500")) {
            var model = simulate(script+" [create area size] 600 500 10 [random range] 30");
            var current = at(model, 120);
            assertEquals(20, current.size());
            assertTrue(current.stream().map(p -> Math.round(10000*p.trailTurn())).distinct().count() > 15);
            var previous = at(model, 119);
            var next = at(model, 121);
            for (int i=0; i<current.size(); i++) {
                var a=previous.get(i); var b=next.get(i);
                double tail = Math.atan2((a.y()-a.z())-(b.y()-b.z()), a.x()-b.x());
                // Vertical art starts upright, including rocks or lights launched on Z.
                angle(script.startsWith("[z axis]") ? tail-Math.PI/2 : tail, current.get(i).trailTurn());
            }
            assertEquals(current, at(model, 120));
        }
    }

    @Test void aYawRangeDoesNotRotateAnUprightGlowOrStationaryObject() throws Exception {
        var glow=simulate(LINE.replace("x axis","z axis")+"[rotation angle variable] 100 0");
        for (var p:at(glow,90)) angle(0,p.trailTurn());
        var fall=simulate(LINE.replace("x axis","z axis").replace("400 400","-100 -100")
                +"[rotation angle variable] 90 0");
        for (var p:at(fall,90)) angle(0,p.trailTurn());
    }

    @Test void interpolatedArtKeepsItsOwnSpinAndMirrorsTheFlightOnce() throws Exception {
        var clip = new AnimationTimeline(ResourceScript.animation(
                "[FRAME000] [IMAGE] `p.img` 0 [IMAGE ROTATE] 0.2 [INTERPOLATION] 1 [DELAY] 200 "
                +"[FRAME001] [IMAGE] `p.img` 0 [IMAGE ROTATE] 0.8 [DELAY] 200"));
        var particle=at(simulate(LINE+"[rotation angle] 0 90 0"),100).get(0);
        var frame=clip.sample(100,false);
        angle(Math.PI/2+.5,particle.orient(frame,false).rotation());
        angle(-Math.PI/2+.5,particle.orient(frame,true).rotation());
        angle(.5,clip.sample(100,false).rotation());
    }

    @Test void stationaryParticlesAndOrbitalEffectsKeepTheirOwnFrameRotation() throws Exception {
        for (var config:List.of("", FAN, "[gravity] 900 "+FAN,
                "[x axis] [move type] `[sin]` [move variable 1] 10 10 [move variable 2] 20 20 "+FAN,
                LINE.replace("400 400","0 0")+FAN, "[create area size] 200 100 100 "+FAN)) {
            var f=ResourceScript.Frame.still("test.img",0).withRotation(.22);
            for (var p:at(simulate(config),80)) assertSame(f,p.orient(f,false));
        }
    }

    @Test void changingVelocityAndCollisionUseTheActualTangentRatherThanEmitterOffset() throws Exception {
        var lob=simulate(LINE+"[gravity] 1000 [rotation angle] 0 30 0");
        angle(Math.toRadians(150),at(lob,0).get(0).trailTurn());
        angle(Math.PI,at(lob,200).get(0).trailTurn());
        angle(Math.toRadians(-150),at(lob,400).get(0).trailTurn());
        for (String landing : List.of("slide","stop","vanish")) {
            var sim=simulate(LINE+"[gravity] 1000 [rotation angle] 0 30 0 [landing type] `["+landing+"]`");
            var after=sim.sample(850,0,0,0,false).particles();
            if (landing.equals("vanish")) assertTrue(after.isEmpty());
            else {
                var p=after.get(0);
                angle(landing.equals("slide") ? Math.PI : Math.toRadians(-150),p.trailTurn());
                assertEquals(0, p.z(), 1e-6);
            }
        }
    }

    @Test void aFlightWithSecondaryWavesUsesTheDerivativeOfItsAnimatedPath() throws Exception {
        var wave=simulate(LINE+"[y axis] [move type] `[sin]` [move variable 1] 10 30 [move variable 2] 800 1200 "
                +"[z axis] [move type] `[cos]` [move variable 1] 20 40 [move variable 2] 500 950 "
                +"[changing term] 460 [changing type] `[ping pong]` [rotation angle] 3 10 -14");
        for(int time:List.of(140,621,972)){
            var a=at(wave,time-1).get(0);var b=at(wave,time+1).get(0);
            double expected=Math.atan2(a.y()-a.z()-b.y()+b.z(),a.x()-b.x());
            assertEquals(0, Math.IEEEremainder(at(wave,time).get(0).trailTurn()-expected,2*Math.PI),.0001);
        }
    }

    @Test void speedsRandomizedPerAxisCanDivergeEvenWithNoExplicitAngleRange() throws Exception {
        var scattered = simulate(LINE+"[z axis] [move type] `[straight line]` [move variable 1] 200 200 [random range] 50");
        assertTrue(at(scattered,70).stream().map(p->p.trailTurn()).distinct().count()>10);
        var stopped=simulate(LINE.replace("400 400","400 0")+"[changing term] 160 "
                +"[changing type] `[keep last value]` [rotation angle] 0 30 0");
        angle(Math.toRadians(150),at(stopped,450).get(0).trailTurn());
        var accelerating=simulate(LINE.replace("400 400","0 400")+"[changing term] 160 [rotation angle] 0 30 0");
        angle(Math.toRadians(150),at(accelerating,0).get(0).trailTurn());
    }

    @Test void boundsCoverAnOffCenterRotatedSpriteInBothFacings() throws Exception {
        String path="custom/offcenter.ptl";
        var files=java.util.Map.of(path,PARTICLES.replace("20\n","1\n")+LINE+"[rotation angle] 0 55 0",
                "custom/chip.ani",ANI.replace("-1 -1","-200 80")+" [IMAGE ROTATE] 1.25");
        var preview=GamePreview.load("skill/gunner/arbitrary.skl","[particle] `"+path+"`",
                files::get,files.keySet(),new GamePreviewTest.Pixels(),GamePreview.Options.defaults());
        for(boolean left:List.of(false,true)) {
            var output=preview.render(0,left,false);
            var draw=output.draws().stream().filter(d->d.prepared().source().img().equals("marker.img"))
                    .findFirst().orElseThrow();
            var rect=draw.prepared().bounds(draw.mirrored());
            assertTrue(output.bounds().contains(rect.getX()+draw.x()+.001,rect.getY()+draw.y()+.001,
                    rect.getWidth()-.002,rect.getHeight()-.002),"Clipped facingLeft="+left);
        }
    }

    @Test void customSkillSceneAndDirectImageShareTheSameOrientation() throws Exception {
        var files = new HashMap<String,String>();
        String path="assets/no-special-case.ptl";
        String source=PARTICLES+LINE+"[rotation angle] 0 55 0";
        files.put(path,source);
        files.put("assets/chip.ani",ANI);
        var pixels = new GamePreviewTest.Pixels();
        for (boolean img:List.of(false,true)) {
            String ptl = img ? source.replace("`chip.ani` -1","`marker.img` 0") : source;
            files.put(path,ptl);
            var scene=ScenePreview.load(path,ptl,files::get,pixels).render(65,false);
            var preview=GamePreview.load("skill/gunner/arbitrary.skl","[particle] `"+path+"`",
                    files::get,files.keySet(),pixels,GamePreview.Options.defaults());
            assertEquals(20,scene.draws().size());
            var sm=scene.draws().get(0).prepared().transform();
            double heading=Math.toRadians(125);
            angle(heading,Math.atan2(sm.getShearY(),sm.getScaleX()));
            for (boolean left:List.of(false,true)) {
                var draw=preview.render(65,left,false).draws().stream()
                        .filter(d->d.prepared().source().img().endsWith("marker.img")).findFirst().orElseThrow();
                var m=left?draw.prepared().mirroredTransform():draw.prepared().transform();
                angle(left ? Math.PI-heading : heading,Math.atan2(m.getShearY(),m.getScaleX()));
            }
        }
    }
}
