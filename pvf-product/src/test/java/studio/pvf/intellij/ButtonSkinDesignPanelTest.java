package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

class ButtonSkinDesignPanelTest {
    private static final String SAMPLE = "[CHANGEABLE BUTTON]\n"
            + "`[img index]` 16\n`[button index]` 30 31 32 30 // first\n[/CHANGEABLE BUTTON]\n"
            + "[CHANGEABLE BUTTON]\n`[img path]` `Interface/popup02.img`\n"
            + "`[button index]` 86 87 88 86\n[/CHANGEABLE BUTTON]\n";

    @Test void updatesOnlyTheHoverFrameOfTheSelectedButton() throws Exception {
        var skin = ButtonSkinDesignPanel.read(SAMPLE);
        assertEquals(2, skin.buttons().size());
        assertEquals("Interface/popup02.img", skin.buttons().get(1).image().value());
        assertEquals(SAMPLE.replace("86 87 88", "86 92 88"),
                skin.frameEdit(1, 1, "92").applyTo(SAMPLE));
        assertThrows(IOException.class, () -> skin.frameEdit(1, 0, "-1"));
    }

    @Test void rejectsAnIncompleteStateSetAndAmbiguousImageBindings() {
        assertThrows(IOException.class, () -> ButtonSkinDesignPanel.read(SAMPLE.replace("86 87 88 86", "86 87")));
        assertThrows(IOException.class, () -> ButtonSkinDesignPanel.read(SAMPLE.replace("`[img index]` 16",
                "`[img index]` 16 `[img path]` `alternate.img`")));
    }
}
