package studio.pvf.intellij;

import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.workspace.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Report actual referenced IDs per WDM against its own archive's workspace catalog. */
public final class WdmCatalogAudit {
    public static void main(String[] args)throws Exception {
        if(args.length!=3)throw new IllegalArgumentException("source.pvf workspace-dir report.tsv");
        try(var workspace=PvfWorkspace.open(Path.of(args[0]),Path.of(args[1]))){
            var catalog=WdmReferenceCatalog.load(workspace,Map.of());
            var charset=PvfTextEncoding.defaultCharset(workspace.archive().format());
            var pool=workspace.contains("stringtable.bin")?
                    new BinaryScriptCodec.StringTable(workspace.readBytes("stringtable.bin"),charset):null;
            var rows=new ArrayList<String>();
            rows.add("path\tgroup\tfield\tid\tlabel\tdefinition");
            for(String path:new TreeSet<>(workspace.paths())){
                if(!path.endsWith(".wdm"))continue;
                byte[] data=workspace.readBytes(path);
                String text=BinaryScriptCodec.isScript(data)?BinaryScriptCodec.decode(data,pool):
                        new String(data,PvfTextEncoding.forEntry(workspace.archive().format(),path,data,charset,true));
                for(var slot:WdmReferenceFields.scan(SourceDocument.parse(text).sections())){
                    String id=slot.token().value();
                    var choice=catalog.current(slot.kind(),id);
                    rows.add(String.join("\t",path,slot.group(),slot.label(),id,choice.name(),choice.path()));
                }
            }
            Files.write(Path.of(args[2]),rows,StandardCharsets.UTF_8);
        }
    }
}
