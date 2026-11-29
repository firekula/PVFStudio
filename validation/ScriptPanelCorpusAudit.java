package studio.pvf.intellij;

import studio.pvf.core.PvfArchive;
import studio.pvf.workspace.*;
import java.nio.file.*;
import java.util.*;

/** Counts mounted original script records and reports any entry that cannot enter its purpose panel. */
public final class ScriptPanelCorpusAudit {
    private static final Set<String> EXTENSIONS=Set.of("skl","qst","npc","mob","sd","cre","str","chr","txt","aic");
    private static int fields(String path,String text,boolean binary) throws Exception {
        String kind=ResourcePanelRegistry.forPath(path,binary);
        return switch(kind) {
            case "skill" -> SkillDesignPanel.parseSkill(text,binary).withNativeFields().cells().size();
            case "quest" -> {
                var q=QuestDesignPanel.read(text,binary);
                yield q.conditions().size()+q.messages().size()+q.setup().size()+q.rewards().size();
            }
            case "ai-character","character","monster","creature","npc" -> ActorDesignPanel.parseActor(path,text,binary).withNativeFields().cells().size();
            case "skill-data","ui-data","script-data" -> ScalarDataDesignPanel.Scalars.parse(text,binary).rows().size();
            case "catalog-constants" -> RemainingCatalog.read(path,text,binary).pages().stream().mapToInt(p->p.tokens().size()).sum();
            case "strings" -> IndexDocument.parse(kind,text,binary).rows().size();
            case "plain-text" -> AttachmentDocument.parse(kind,text).rows().size();
            default -> throw new IllegalArgumentException("unhandled purpose "+kind);
        };
    }
    public static void main(String[] args) throws Exception {
        try(var out=Files.newBufferedWriter(Path.of(args[0]))) {
            out.write("sample\tpath\tencoding\tfields\tdiagnostic\n");
            for (int i=1;i<args.length;i+=2)try(var archive=PvfArchive.open(Path.of(args[i+1]))) {
                String sample=args[i];
                var preferred=PvfTextEncoding.defaultCharset(archive.format());
                var pool=archive.entries().stream().anyMatch(e->e.path().equals("stringtable.bin"))?
                        new BinaryScriptCodec.StringTable(archive.readBytes("stringtable.bin"),preferred):null;
                int checked=0,errors=0;
                for(var entry:archive.entries()) {
                    String path=entry.path();
                    if(!EXTENSIONS.contains(path.substring(path.lastIndexOf('.')+1)))continue;
                    var bytes=archive.readBytes(entry);boolean binary=BinaryScriptCodec.isScript(bytes);
                    var charset=PvfTextEncoding.forEntry(archive.format(),path,bytes,preferred,true);
                    int count=-1;String error="";
                    try {
                        String text=binary?BinaryScriptCodec.decode(bytes,pool):NativeAttachmentCodec.matches(path,bytes)?
                                NativeAttachmentCodec.decode(path,bytes,charset):TextCodec.decode(bytes,charset);
                        if(text.indexOf('\0')>=0)throw new IllegalStateException("embedded null");
                        count=fields(path,text,binary);
                    } catch(Exception failure) {error=failure.toString().replaceAll("[\r\n\t]"," ");errors++;}
                    out.write(sample+"\t"+path+"\t"+(binary?"B0":charset.name())+"\t"+count+"\t"+error+"\n");checked++;
                }
                out.flush();System.out.println(sample+" checked="+checked+" diagnostics="+errors);
            }
        }
    }
}
