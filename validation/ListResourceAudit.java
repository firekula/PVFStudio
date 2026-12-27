package studio.pvf.intellij;

import studio.pvf.core.PvfArchive;
import studio.pvf.workspace.*;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

/** Audit the desktop route and parser for every LST in unmodified archives. */
public final class ListResourceAudit {
    public static void main(String[] args) throws Exception {
        try(var report=Files.newBufferedWriter(Path.of(args[0]))) {
            report.write("sample\tpath\troute\tencoding\tbytes\trecords\tfields\treadonly\tresult\tfirst\n");
            for(int i=1;i<args.length;i+=2)try(var archive=PvfArchive.open(Path.of(args[i+1]))) {
                Charset primary=PvfTextEncoding.defaultCharset(archive.format());
                byte[] pool=archive.entries().stream().anyMatch(e->e.path().equals("stringtable.bin"))?archive.readBytes("stringtable.bin"):null;
                var tables=new HashMap<Charset,BinaryScriptCodec.StringTable>();
                for(var entry:archive.entries()) {
                    String path=entry.path();
                    if(!path.substring(path.lastIndexOf('/')+1).toLowerCase(Locale.ROOT).contains(".lst"))continue;
                    byte[] body=archive.readBytes(path);
                    boolean binary=BinaryScriptCodec.isScript(body);
                    String route=ResourcePanelRegistry.forPath(path,binary);
                    Charset cs=PvfTextEncoding.forEntry(archive.format(),path,body,primary,true);
                    if(binary && ListNameEncoding.matches(path) && pool!=null){
                        Charset korean=Charset.forName("MS949");
                        if(!tables.containsKey(korean))tables.put(korean,new BinaryScriptCodec.StringTable(pool,korean));
                        cs=ListNameEncoding.detect(path,body,tables.get(korean),cs);
                    }
                    String first="",result="OK";int count=0,readonly=0,fields=0;
                    try {
                        if(binary&&!tables.containsKey(cs))tables.put(cs,new BinaryScriptCodec.StringTable(pool,cs));
                        String text=binary?BinaryScriptCodec.decode(body,tables.get(cs)):TextCodec.decode(body,cs);
                        first=text.lines().map(String::strip).filter(s->!s.isEmpty()&&!s.startsWith("//")&&!s.equals("#PVF_File"))
                                .findFirst().orElse("");
                        if(route.equals("index")||route.equals("locale-index")){
                            var doc=IndexDocument.parse(route,text,binary);
                            count=doc.rows().size();
                            for(int r=0;r<count;r++){
                                if(!doc.editable(r)){readonly++;continue;}
                                var entryRow=doc.rows().get(r);
                                var id=doc.edit(r,0,"3927").replacements().getFirst();
                                var name=doc.edit(r,1,"sample/test.lst").replacements().getFirst();
                                if(id.start()!=entryRow.keyStart()||id.end()!=entryRow.keyEnd()||name.start()!=entryRow.valueStart()||name.end()!=entryRow.valueEnd())
                                    throw new IOException("Index edit does not select the original field");
                                fields+=2;
                            }
                            if(count==0)doc.firstMapping("1","sample/test.lst").applyTo(text);
                        }else if(!NativeListPanel.kind(path).isEmpty()){
                            var book=NativeListPanel.read(path,text,binary);count=book.rows().size();
                            if(book.fieldCount()!=book.source().tokens().stream().filter(t->t.kind()!=studio.pvf.sceneedit.SourceDocument.Kind.TAG).count())
                                throw new IOException("Unbound native fields");
                            for(int r=0;r<count;r++)for(int c=0;c<book.rows().get(r).size();c++){
                                var cell=book.rows().get(r).get(c);
                                if(cell.seed()){book.edit(r,c,"fighter.etc").applyTo(text);continue;}
                                if(cell.token()==null)continue;
                                var token=cell.token();
                                var edit=book.edit(r,c,token.kind()==studio.pvf.sceneedit.SourceDocument.Kind.STRING||token.raw().startsWith("@7(")?"sample": "3927").replacements().getFirst();
                                if(edit.start()!=token.range().start()||edit.end()!=token.range().end())throw new IOException("Wrong native field offset");
                                fields++;
                            }
                        }else if(route.equals("key-index"))count=InputSequenceDesignPanel.parseDictionary(text).steps().size();
                        else result="OTHER";
                    }catch(Exception ex){result=ex.getClass().getSimpleName()+" "+ex.getMessage();}
                    first=first.substring(0,Math.min(125,first.length())).replace('\t',' ');
                    result=result.replace('\t',' ').replace('\n',' ');
                    report.write(String.join("\t",args[i],path,route,cs.name(),""+body.length,""+count,""+fields,""+readonly,result,first)+"\n");
                }
                report.flush();System.out.println(args[i]);
            }
        }
    }
}
