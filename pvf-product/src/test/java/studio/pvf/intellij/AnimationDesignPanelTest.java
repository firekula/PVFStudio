package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

class AnimationDesignPanelTest {
    @Test void movesCopiesAndDeletesASelectedFrameWithoutReformattingItsNeighbors() throws IOException {
        String head="[FRAME MAX] 3\r\n";
        String a="[FRAME000]\r\n[delay] 10\r\n";
        String b="[FRAME001]\r\n[delay] 20\r\n[unknown] @9(5)\r\n";
        String c="[FRAME002]\r\n[delay] 30";
        String text=head+a+b+c+"\r\n// footer\r\n";
        var animation=AnimationDesignPanel.read(text);
        String moved=animation.arrange(1,AnimationDesignPanel.Operation.EARLIER).applyTo(text);
        assertEquals(head+b.replace("001","000")+a.replace("000","001")+c+"\r\n// footer\r\n",moved);
        String expanded=animation.arrange(1,AnimationDesignPanel.Operation.DUPLICATE).applyTo(text);
        assertEquals(text.replace("MAX] 3","MAX] 4").replace(c,b.replace("001","002")+c.replace("002","003")),expanded);
        assertEquals(text,AnimationDesignPanel.read(expanded).arrange(2,AnimationDesignPanel.Operation.REMOVE).applyTo(expanded));
        assertThrows(IOException.class,()->animation.arrange(0,AnimationDesignPanel.Operation.EARLIER));
    }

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
