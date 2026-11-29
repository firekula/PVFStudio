package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

class AnimationDesignPanelTest {
    @Test void keepsSeparateFrameValuesAndUnknownProperties() throws IOException {
        String src = "[FRAME MAX] 2\n[FRAME000]\n[IMAGE] `x.img` 0\n[DELAY] 80\n"
                + "[unknown] @9(68)\n[FRAME001]\n[IMAGE] `x.img` 1\n[DELAY] 80 // pause\n";
        var ani = AnimationDesignPanel.read(src);
        assertEquals(2, ani.frames().size());
        assertEquals(src.replace("80 // pause", "110 // pause"),
                ani.editFrame(1, 3, "110", false).applyTo(src));
        assertThrows(IOException.class, () -> ani.editFrame(0,3,"bad",false));
    }
}
