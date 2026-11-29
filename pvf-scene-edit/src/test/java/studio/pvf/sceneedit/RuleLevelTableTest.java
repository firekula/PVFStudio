package studio.pvf.sceneedit;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class RuleLevelTableTest {
    private static final String TAG = "gold limit from level";
    private static final String TEXT = "#PVF_File\r\n[unknown] @99(0)\r\n[" + TAG + "]\r\n"
            + "0 0 // keep\r\n1\t100000\r\n[/" + TAG + "]\r\n";
    private static final String BINARY = "#PVF_File\n\n[sp table]\n1\t0\t2\t60\t\n\n[/sp table]\n";

    @Test void updatesJustTheChosenNativeTokenAndChecksTheSnapshot() throws Exception {
        var model = RuleLevelTable.parse(TEXT, TAG);
        assertEquals(2, model.rows().size());
        var edit = model.change(1, 1, "2147483647");
        assertEquals(TEXT.replace("100000", "2147483647"), edit.applyTo(TEXT));
        assertThrows(IOException.class, () -> edit.applyTo(TEXT + " "));
        assertThrows(IOException.class, () -> model.change(1, 1, "2147483648"));
        assertThrows(IOException.class, () -> model.change(1, 1, "-1"));
        assertThrows(IOException.class, () -> model.change(1, 0, "0"));
    }

    @Test void readsProjectedPairsIndependentlyOfLineBreaksAndPreservesSurroundingTokens() throws Exception {
        var model = RuleLevelTable.parse(BINARY, "sp table");
        assertEquals(2, model.rows().get(1).level());
        assertEquals(60, model.rows().get(1).value());
        assertEquals(BINARY.replace("60", "72"), model.change(1, 1, "72").applyTo(BINARY));
        String added = model.append(3, 90).applyTo(BINARY);
        assertEquals(90, RuleLevelTable.parse(added, "sp table").rows().get(2).value());
        assertThrows(IOException.class, () -> model.append(2, 70));
        assertEquals(BINARY.replace("2\t60", "\t"), model.remove(1).applyTo(BINARY));
    }

    @Test void rejectsAmbiguousBodiesBeforeOfferingEdits() {
        for (String text : new String[]{"[" + TAG + "] 1 2", "[" + TAG + "] 1 [/" + TAG + "]",
                "[" + TAG + "] 1 @3(1) [/" + TAG + "]", TEXT + TEXT}) {
            assertThrows(IOException.class, () -> RuleLevelTable.parse(text, TAG), text);
        }
    }

    @Test void separatesNewRecordEvenWhenTheClosingTagTouchesTheLastNumber() throws Exception {
        String source = "[sp table]1 60[/sp table]";
        var model = RuleLevelTable.parse(source, "sp table");
        var added = RuleLevelTable.parse(model.append(2, 90).applyTo(source), "sp table");
        assertEquals(60, added.rows().get(0).value());
        assertEquals(2, added.rows().get(1).level());
    }
}
