package studio.pvf.intellij;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import studio.pvf.core.PvfArchive;
import studio.pvf.workspace.TextCodec;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.workspace.BinaryScriptCodec;

/** Read-only catalog field-count and edit-offset audit. Arguments: report.tsv sample archive.pvf charset ... */
public final class RemainingCatalogAudit {
    public static void main(String[] args) throws Exception {
        if(args.length<4 || (args.length-1)%3!=0)throw new IllegalArgumentException("report.tsv sample archive.pvf charset ...");
        try(var out=Files.newBufferedWriter(Path.of(args[0]))) {
            out.write("sample\tpath\tpanel\tfields\tgroups\tencoding\n");
            for(int i=1;i<args.length;i+=3) {
                int checked=0;
                try(var archive=PvfArchive.open(Path.of(args[i+1]))) {
                    Charset primary=Charset.forName(args[i+2]),gbk=Charset.forName("GBK");
                    byte[] pool=archive.entries().stream().anyMatch(e->e.path().equals("stringtable.bin"))
                            ?archive.readBytes("stringtable.bin"):null;
                    var table=pool==null?null:new BinaryScriptCodec.StringTable(pool,primary);
                    var alternate=pool==null?null:new BinaryScriptCodec.StringTable(pool,gbk);
                    for(var entry:archive.entries()) {
                        String path=entry.path(),id=RemainingCatalog.kind(path);
                        if(id.isEmpty())continue;
                        byte[] body=archive.readBytes(path);
                        boolean binary=BinaryScriptCodec.isScript(body);
                        Charset used=primary;
                        String text;
                        try{text=binary?BinaryScriptCodec.decode(body,table):TextCodec.decode(body,primary);}
                        catch(IOException e){used=gbk;text=binary?BinaryScriptCodec.decode(body,alternate):TextCodec.decode(body,gbk);}
                        var book=RemainingCatalog.read(path,text,binary);
                        var fields=book.pages().stream().flatMap(page->page.tokens().stream()).toList();
                        List<SourceDocument.Token> original=book.source().tokens().stream()
                                .filter(t->t.kind()!=SourceDocument.Kind.TAG).toList();
                        if(!fields.equals(original))throw new AssertionError(path+" omitted, repeated or reordered fields");
                        for(var page:book.pages())if(page.tokens().size()!=page.rows()*page.width())throw new AssertionError(path+" incomplete record");
                        checkOffset(book,text);
                        out.write(String.join("\t",args[i],path,id,Integer.toString(fields.size()),
                                Integer.toString(book.pages().size()),used.name())+"\n");
                        checked++;
                    }
                }
                System.out.println(args[i]+": "+checked+" resource entries");
            }
        }
    }
    private static void checkOffset(RemainingCatalog.Book book,String original)throws IOException {
        for(var page:book.pages())for(int r=0;r<page.rows();r++)for(int c=0;c<page.width();c++) {
            var t=page.token(r,c);
            if(!book.writable(page,r,c) || !t.raw().matches("-?[0-9]{1,9}"))continue;
            String next=Integer.toString(Integer.parseInt(t.raw())+1);
            String edited=book.edit(page,r,c,next).applyTo(original);
            if(!edited.equals(original.substring(0,t.range().start())+next+original.substring(t.range().end())))
                throw new AssertionError("A visual field changed adjacent source");
            return;
        }
    }
}
