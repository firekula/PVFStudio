package studio.pvf.preview;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChapterTwoNugolAttackTest {
    private static final String MOTIONS = "[etc motion] `` `` `` `` `` `out.ani` `spin.ani` `in.ani` [/etc motion]";

    @Test void phasesUseTheEditedEtcSlotsAndTheFirstTimerValue() throws Exception {
        var phases = ChapterTwoNugolAttack.plan(MOTIONS + " [int data] 147 999 [/int data]").stages();
        assertEquals(List.of(new ChapterTwoMonsterPhases.Stage("out.ani", -1),
                new ChapterTwoMonsterPhases.Stage("spin.ani", 147),
                new ChapterTwoMonsterPhases.Stage("in.ani", -1)), phases);
        assertEquals(0, ChapterTwoNugolAttack.plan(MOTIONS).stages().get(1).durationMs());
        assertThrows(IOException.class, () -> ChapterTwoNugolAttack.plan(MOTIONS.replace("`spin.ani`", "``")));
    }

    @Test void kingUsesTheParentHandlerOnlyForARegisteredAttackAtIndexOne() {
        String path = "monster/nugol/kingnugol.mob";
        String stockSlots = "[attack motion] `spit.ani` `` `` `laser.ani` `spit.ani` [/attack motion]";
        assertTrue(CompositionChoice.forSource(path, stockSlots).stream().noneMatch(c -> ChapterTwoNugolAttack.matches(1085, c)));
        String editedSlots = "[attack motion] `spit.ani` `edited.ani` `` `laser.ani` [/attack motion]";
        var selected = CompositionChoice.forSource(path, editedSlots).get(1);
        assertTrue(ChapterTwoNugolAttack.matches(1084, selected));
        assertTrue(ChapterTwoNugolAttack.matches(1085, selected));
        assertFalse(ChapterTwoNugolAttack.matches(1083, selected));
        assertFalse(ChapterTwoNugolAttack.matches(1084, new CompositionChoice("etc motion", 1, "edited.ani", "")));
    }

    @Test void originalDurationsKeepUniqueSourceFrameAddressesAcrossThePartialSpin() throws Exception {
        var plan = ChapterTwoNugolAttack.plan(MOTIONS + " [int data] 3000 [/int data]");
        var attack = new ChapterTwoMonsterPhases(plan, path -> {
            var animation = switch (path) {
                case "out.ani" -> sourceAnimation(false, 80, 80, 80, 80, 500);
                case "spin.ani" -> sourceAnimation(true, 80, 80, 80, 80);
                case "in.ani" -> sourceAnimation(false, 80, 80, 80, 80, 80);
                default -> throw new AssertionError(path);
            };
            return new ChapterTwoMonsterPhases.Source(path, animation);
        });
        assertEquals(820, attack.stageStart(1));
        assertEquals(3820, attack.stageStart(2));
        assertEquals(4220, new AnimationTimeline(attack.animation()).duration());
        assertEquals(48, attack.animation().frames().size());
        assertEquals("out.ani", attack.pose(4).path());
        assertEquals("spin.ani", attack.pose(42).path());
        assertEquals(1, attack.pose(42).sourceFrame());
        assertEquals(40, attack.animation().frames().get(42).delay());
        assertEquals("in.ani", attack.pose(43).path());
        assertEquals(0, attack.pose(43).sourceFrame());
    }

    private static ResourceScript.Animation sourceAnimation(boolean loop, int... delays) throws IOException {
        var text = new StringBuilder("[loop] ").append(loop ? 1 : 0).append('\n');
        for (int i = 0; i < delays.length; i++)
            text.append("[frame").append(i).append("]\n[image] `test.img` ").append(i)
                    .append("\n[delay] ").append(delays[i]).append('\n');
        return ResourceScript.animation(text.toString());
    }
}
