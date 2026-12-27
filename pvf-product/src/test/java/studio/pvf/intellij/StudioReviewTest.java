package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StudioReviewTest{
    @Test void describesTheEditedValueInsideALongSection(){
        var old="[name] `港口`\n[monster] 52 1 0 160 208 0 0 1 2 0 0 1 2 0\n[monster] 52 1 0 232 209 0 0 1 2 0 0 1 2 0\n";
        var delta=StudioReview.diff(old,old.replace("232","249"));
        assertTrue(delta.label().contains("怪物"));assertTrue(delta.label().contains("2"));
        assertTrue(delta.before().contains("232"));assertTrue(delta.after().contains("249"));
    }
    @Test void plainValuesAndStructuralChangesBothHaveReadableSummaries(){
        var delta=StudioReview.diff("[consume mp] 12 30","[consume mp] 15 30");
        assertTrue(delta.label().contains("消耗"));assertTrue(delta.before().contains("12"));assertTrue(delta.after().contains("15"));
        assertFalse(StudioReview.diff("10 `a.map`","10 `a.map`\n11 `b.map`").after().isBlank());
    }
}
