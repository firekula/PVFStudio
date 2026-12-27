package studio.pvf.intellij;

import studio.pvf.workspace.BinaryView;
import studio.pvf.workspace.PvfTextEncoding;
import studio.pvf.workspace.PvfWorkspace;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.Map;

/** An opened document supplies its own encoding and unsaved edits. Other resources use their own entry evidence. */
final class WorkspacePreviewLookup {
    private final PvfWorkspace workspace;
    private final Charset defaultCharset;
    private final Map<String,String> open;

    WorkspacePreviewLookup(PvfWorkspace workspace,Map<String,String> open) {
        this.workspace=workspace;
        this.defaultCharset=PvfTextEncoding.defaultCharset(workspace.archive().format());
        this.open=Map.copyOf(open);
    }
    String read(String path) throws IOException {
        String text=open.get(path);
        if(text!=null && !BinaryView.isView(text))return text;
        return workspace.contains(path) ? workspace.readText(path,defaultCharset,true) : null;
    }
}
