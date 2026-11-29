package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import javax.swing.JPanel;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Component;
import java.io.IOException;

/** A type-specific view of the existing editor document. Parsing runs on the scene worker. */
abstract class ResourceDesignPanel<M> extends JPanel {
    @FunctionalInterface
    interface Apply {
        void apply(long version, ScriptEdit edit) throws IOException;
    }

    abstract String designTitle();
    abstract M parse(String text) throws Exception;
    abstract void install(M model, long stamp, boolean writable, String error);

    /** Commit an active cell before snapshotting or changing the session. */
    boolean finishEditing() { return true; }

    static Color seriesColor(Component plot) {
        Color link = UIManager.getColor("Link.activeForeground");
        return link != null ? link : plot.getForeground();
    }
}
