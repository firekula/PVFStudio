package studio.pvf.preview;

import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FragmentDirectionTest {
    private static final String ROOT = "passiveobject/character/fighter/";
    private static final String PTL = ROOT + "particle/blockbusterpiece.ptl";
    private static final String BURST = """
            [x axis] [move type] `[straight line]` [move variable 1] 850 850
            [creation frequency] -1 [maximum create number] 20 [life time] 235
            [create area size] 3 1 3 [rotation angle range type] `[circle]` [rotation angle variable] 360 0
            [object] `../Animation/BlockBusterPiece.ani` -1 [/object]
            """;
    private static final String SHARD = "[FRAME000] [IMAGE] `fragment.img` 0 [IMAGE POS] -1 -1 [DELAY] 300";
    private static final String ANI = ROOT + "animation/blockbusterpiece.ani";

    @Test void glowAndBrickUseTheirOwnProjectedFlightInBothFacingsEvenOnFirstFrameAndSeek() throws Exception {
        var files = new HashMap<String,String>();
        files.put("skill/fighterskill.lst", "60 `Fighter/BlockBuster.skl`");
        files.put("character/fighter/fighter.chr", "[etc motion] " + "`Unused.ani` ".repeat(17) + "`strike.ani`");
        files.put("character/fighter/strike.ani", "[FRAME000] [IMAGE] `body.img` 0 [DELAY] 100 [ATTACK BOX] 0 0 0 100 20 40");
        files.put("passiveobject/passiveobject.lst", "21013 `character/fighter/blockbustersub.obj`");
        files.put(ROOT+"blockbustersub.obj", "[basic motion] `Animation/Hit.ani`");
        files.put(ROOT+"animation/hit.ani", "[FRAME000] [IMAGE] `` 0 [DELAY] 30 [FRAME001] [IMAGE] `` 0 [DELAY] 235");
        files.put(PTL, BURST);
        files.put(ANI, SHARD);
        files.put(ROOT+"animation/blockbusterpieceglow.ani", SHARD.replace("fragment.img","trail.img")+" [GRAPHIC EFFECT] `LINEARDODGE`");
        var model = GamePreview.load("skill/fighter/blockbuster.skl", "[type] `[active]`", files::get,
                files.keySet(), new GamePreviewTest.Pixels(), GamePreview.Options.defaults());
        for (boolean left : List.of(false, true)) {
            var end = pieces(model.render(130,left,false));
            var start = pieces(model.render(30,left,false));
            assertEquals(40,start.size(),model.warnings().toString());
            assertEquals(40,end.size());
            for (int i=0;i<40;i++) {
                var a=start.get(i);
                var b=end.get(i);
                var transform=left ? a.prepared().mirroredTransform() : a.prepared().transform();
                // The stock glow's tail goes toward image +X, opposite its screen-space flight.
                double dx=b.x()-a.x(), dy=b.y()-a.y();
                assertEquals(-1,(dx*transform.getScaleX()+dy*transform.getShearY())/Math.hypot(dx,dy),1e-7);
                var tail=left ? b.prepared().mirroredTransform() : b.prepared().transform();
                assertEquals(transform.getShearY(),tail.getShearY(),1e-7);
                assertEquals(transform.getScaleX(),tail.getScaleX(),1e-7);
                var other=end.get((i+20)%40);
                assertEquals(b.x(),other.x(),1e-7);
                assertEquals(b.y(),other.y(),1e-7);
            }
            assertTrue(pieces(model.render(266,left,false)).isEmpty());
        }
    }

    private static List<GamePreview.Draw> pieces(GamePreview.Rendered r) {
        return r.draws().stream().filter(d->d.label().contains("碎片")).toList();
    }

    @Test void sameMotionAndArtworkTurnIdenticallyUnderAnyPath() throws Exception {
        String ptl = BURST.replace("3 1 3","0 0 0").replace("360 0","0 0")+" [rotation angle] 0 90 0";
        var files = Map.of(ANI,SHARD+" [IMAGE ROTATE] 0.125");
        for (String path : List.of(PTL,ROOT+"particle/smoke.ptl")) {
            var scene = ScenePreview.load(path, ptl, files::get, new GamePreviewTest.Pixels());
            var rendered = scene.render(50,false);
            var draws = rendered.draws();
            assertEquals(20,draws.size());
            assertEquals(20,rendered.sourceParticles().size());
            var first=rendered.sourceParticles().get(0);
            assertEquals(first.x(),draws.get(0).x(),1e-6);
            assertEquals(SceneCoordinates.screenY(first.y(),first.z()),draws.get(0).y(),1e-6);
            assertTrue(scene.render(235,false).sourceParticles().isEmpty());
            var transform = draws.get(0).prepared().transform();
            double rotation = Math.PI/2 + .125;
            assertEquals(Math.sin(rotation),transform.getShearY(),1e-7);
            assertEquals(Math.cos(rotation),transform.getScaleX(),1e-7);
        }
    }
}
