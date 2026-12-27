package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JCheckBox;
import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

class PreviewPlaybackPreferencesTest {
    @Test void bothPanelsShareIndependentSwitchesAndRestorePreviousChoices(@TempDir Path directory) throws Exception {
        Path file=directory.resolve("preview-playback.properties");
        Files.writeString(file,"autoPlay=false\nloop=false\n");
        var io=new ArrayDeque<Runnable>();
        var warnings=new ArrayList<String>();
        var prefs=new PreviewPlaybackPreferences(file,io::addLast,warnings::add);
        var monsterAuto=new JCheckBox(); var monsterLoop=new JCheckBox();
        var playerAuto=new JCheckBox(); var playerLoop=new JCheckBox();
        SwingUtilities.invokeAndWait(()->{
            prefs.bind(monsterAuto,monsterLoop);
            prefs.bind(playerAuto,playerLoop);
            prefs.load();
            assertFalse(monsterAuto.isSelected());
            assertTrue(monsterLoop.isSelected());
            monsterAuto.doClick(0); // A user choice while the startup read is in flight.
            assertTrue(playerAuto.isSelected());
        });
        io.removeFirst().run();
        SwingUtilities.invokeAndWait(()->{
            assertTrue(monsterAuto.isSelected());
            assertFalse(playerLoop.isSelected());
            playerLoop.doClick(0);
            assertTrue(monsterLoop.isSelected());
        });
        while(!io.isEmpty())io.removeFirst().run();
        var reopened=new PreviewPlaybackPreferences(file,io::addLast,warnings::add);
        var auto=new JCheckBox(); var loop=new JCheckBox();
        SwingUtilities.invokeAndWait(()->{reopened.bind(auto,loop);reopened.load();});
        io.removeFirst().run();
        SwingUtilities.invokeAndWait(()->{assertTrue(auto.isSelected());assertTrue(loop.isSelected());});
        assertTrue(warnings.isEmpty());
    }
}
