package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

class InputSequenceDesignPanelTest {
    @Test void changesAnIntervalWithoutTouchingAnotherInputOrComments() throws Exception {
        String source = "[input]\n[state check]\n`a` 30 // down\n`time` 100\n[input]\n`a` 30\n`time` 100";
        var seq = InputSequenceDesignPanel.parseSequence(source);
        assertEquals(4, seq.steps().size());
        assertEquals(source.replaceFirst("100", "135"), seq.edit(1, 2, "135", false).applyTo(source));
        assertThrows(IOException.class, () -> seq.edit(0, 2, "1f", false));
    }

    @Test void rejectsTruncatedCommands() {
        assertThrows(IOException.class, () -> InputSequenceDesignPanel.parseSequence("[input]\n`a`"));
    }
}
