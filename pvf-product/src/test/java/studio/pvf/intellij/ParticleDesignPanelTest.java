package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;

class ParticleDesignPanelTest {
    @Test void selectsRepeatedMovementByAxisAndPreservesOtherBytes() throws Exception {
        String script = "[gravity] 20\r\n[x axis] [move variable 1] 10 20 // X\r\n"
                + "[z axis] [move variable 1] 10 20 // Z\r\n[object] `dot.ani` -1 [/object]";
        var panel = new ParticleDesignPanel((v,e) -> {}, false);
        var model = panel.parse(script);
        assertEquals("Z 轴运动",model.rows().get(3).group());
        assertEquals(script.replace("10 20 // Z","14 20 // Z"), model.edit(3, "14").applyTo(script));
        assertThrows(IOException.class, () -> model.edit(0,"1.5"));
        assertEquals(script.replace("dot.ani","fx.ani"),model.edit(5,"fx.ani").applyTo(script));
    }
    @Test void rejectsStructurallyInvalidParticleEdits() throws Exception {
        String script = "[transparent value] 90 0 [layer] `[bottom]`";
        var model = new ParticleDesignPanel((v,e) -> {}, false).parse(script);
        assertThrows(IOException.class, () -> model.edit(0, "256"));
        assertThrows(IOException.class, () -> model.edit(2, "[invalid]"));
    }
}
