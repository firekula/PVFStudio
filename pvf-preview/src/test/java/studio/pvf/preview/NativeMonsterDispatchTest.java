package studio.pvf.preview;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class NativeMonsterDispatchTest {
    @Test void chapterTwoCaptainAloneGetsTheSecondBomb() {
        String bomb = "monster/goblin/krazyivan_bomb2.equ";
        var captain = NativeEquipmentRecipes.forMonster(50070, true).equipment().stream()
                .filter(e -> e.path().equals(bomb)).findFirst().orElseThrow();
        assertEquals(List.of(3, 1), captain.variation());
        for (int ordinary : List.of(5006, 60101))
            assertTrue(NativeEquipmentRecipes.forMonster(ordinary, true).equipment().stream().noneMatch(e -> e.path().equals(bomb)));
        assertTrue(NativeEquipmentRecipes.forMonster(50070, false).equipment().stream().noneMatch(e -> e.path().equals(bomb)));
    }

    @Test void tauReadsEditedSizeAndHairFromTheMobBeforeRendering() throws IOException {
        for (int id : List.of(11, 16)) {
            var plain = NativeEquipmentRecipes.forMonster(id, true, "");
            assertEquals(0.8, plain.bodyScale());
            assertEquals(1, plain.declaredGearScale());
            assertEquals(2, plain.equipment().size());
            var small = NativeEquipmentRecipes.forMonster(id, true, "[int data] 40 [/int data]");
            assertEquals(0.4, small.bodyScale());
            assertEquals(0.4, small.declaredGearScale());
            assertEquals(3, small.equipment().size());
            assertTrue(small.equipment().stream().allMatch(e -> e.animationScale() == 0.4));
        }
        assertEquals(1.2, NativeEquipmentRecipes.forMonster(17, true,
                "[int data] 0 0 0 0 0 0 0 0 0 0 0 0 0 120 [/int data]").bodyScale());
    }

    @Test void chapterTwoKagelAndTransformVariantsUseTheirActualConstructor() {
        for (var pair : Map.of(64, 60, 65, 61, 907, 5, 908, 12).entrySet()) {
            var original = NativeEquipmentRecipes.forMonster(pair.getValue(), true).equipment();
            assertFalse(original.isEmpty());
            assertEquals(original, NativeEquipmentRecipes.forMonster(pair.getKey(), true).equipment());
        }
    }
}
