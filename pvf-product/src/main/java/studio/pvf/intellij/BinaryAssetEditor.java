package studio.pvf.intellij;

import java.io.IOException;
import studio.pvf.workspace.PvfWorkspace;

/** A small editor document represents changes to the captured binary asset. */
abstract class BinaryAssetEditor {
    abstract String kind();
    abstract String projection();
    abstract ResourceDesignPanel<?> panel(ResourceDesignPanel.Apply apply);
    abstract void stage(PvfWorkspace workspace,String path,String text)throws IOException;
    abstract String describeChanges(byte[] original,byte[] workspaceBytes,String projection)throws IOException;
}
