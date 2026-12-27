package studio.pvf.intellij;

import studio.pvf.core.PvfArchive;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.workspace.BinaryScriptCodec;
import studio.pvf.workspace.PvfTextEncoding;
import studio.pvf.workspace.TextCodec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

/** Read-only corpus audit. Verify field coverage, edit one cell from each entry, encode, decode, and find the value again. */
public final class RemainingEtcCoverage {
    record Target(RemainingEtcPanel.Sheet sheet,int row,int col,String after){}
    public static void main(String[] args)throws Exception {
        if(args.length<3 || args.length%2!=1)throw new IllegalArgumentException("report.tsv sample archive.pvf ...");
        try(var output=Files.newBufferedWriter(Path.of(args[0]))){
            output.write("sample\tpath\tpanel\tnativeWords\tsheets\tcharset\n");
            for(int a=1;a<args.length;a+=2)try(var archive=PvfArchive.open(Path.of(args[a+1]))){
                var charset=PvfTextEncoding.defaultCharset(archive.format());
                byte[] pool=archive.entries().stream().anyMatch(e->e.path().equals("stringtable.bin"))?archive.readBytes("stringtable.bin"):null;
                var strings=pool==null?null:new BinaryScriptCodec.StringTable(pool,charset);
                int checked=0;
                for(var entry:archive.entries()){
                    String path=entry.path(),kind=RemainingEtcPanel.kind(path);
                    if(kind.isEmpty())continue;
                    try{
                        byte[] raw=archive.readBytes(path);
                        boolean binary=BinaryScriptCodec.isScript(raw);
                        var actual=PvfTextEncoding.forEntry(archive.format(),path,raw,charset,true);
                        String text=binary?BinaryScriptCodec.decode(raw,strings):TextCodec.decode(raw,actual);
                        var book=RemainingEtcPanel.read(path,text,binary);
                        covered(book,path);
                        Target cell=choose(book);
                        String change=book.edit(cell.sheet,cell.row,cell.col,cell.after).applyTo(text);
                        String decoded;
                        if(binary){
                            var encoded=BinaryScriptCodec.encode(change,raw,strings);
                            if(Arrays.equals(raw,encoded.script()))throw new AssertionError("native bytes did not change");
                            var newStrings=Arrays.equals(pool,encoded.stringTable())?strings:new BinaryScriptCodec.StringTable(encoded.stringTable(),actual);
                            decoded=BinaryScriptCodec.decode(encoded.script(),newStrings);
                            int pos=cell.row*cell.sheet.columns().size()+cell.col;
                            if(pos<cell.sheet.values().size()){
                                var token=cell.sheet.values().get(pos);
                                int word=book.source().tokens().indexOf(token);
                                if(word<0)throw new AssertionError("missing source offset");
                                int start=2+word*5;
                                byte[] result=encoded.script();
                                if(raw.length!=result.length || Arrays.mismatch(raw,0,start,result,0,start)!=-1
                                        || Arrays.mismatch(raw,start+5,raw.length,result,start+5,result.length)!=-1)
                                    throw new AssertionError("native neighbors also changed");
                            }
                        }else decoded=TextCodec.decode(TextCodec.encode(change,actual),actual);
                        var reopened=RemainingEtcPanel.read(path,decoded,binary);
                        if(!containsValue(reopened,cell))throw new AssertionError("edited cell did not reopen");
                        output.write(String.join("\t",args[a],path,kind,Integer.toString(book.source().tokens().size()),Integer.toString(book.sheets().size()),actual.name())+"\n");
                        checked++;
                    }catch(Exception|AssertionError problem){throw new IllegalStateException(args[a]+"/"+path,problem);}
                }
                System.out.println(args[a]+" "+checked);
                output.flush();
            }
        }
    }

    static void covered(RemainingEtcPanel.Book book,String path){
        var seen=new BitSet();
        for(var sheet:book.sheets()){
            if(sheet.tag().equals("release-line"))continue; // One original quoted string is split into physical lines.
            for(var token:sheet.values()){
                if(token.kind()==SourceDocument.Kind.TAG)continue;
                if(seen.get(token.range().start()))throw new AssertionError("duplicate field "+token.range().start());
                seen.set(token.range().start());
            }
        }
        if(path.equals("etc/update.etc")){
            if(book.sheets().isEmpty() || book.sheets().stream().anyMatch(s->!s.tag().equals("release-line")))throw new AssertionError("missing notice text");
            return;
        }
        for(var section:book.source().sections())for(var token:section.values()){
            if(section.tag().equals("world drop")&&token.raw().equals("-1") || section.tag().equals("emoticon tag")&&token.value().equals("$END"))
                seen.set(token.range().start());
            if(path.equals("etc/materialitemwithnpc_real.tbl")&&RemainingEtcPanel.materialIndex(section.tag())&&RemainingEtcPanel.materialMarker(token))
                seen.set(token.range().start());
        }
        for(var t:book.source().tokens())
            if(t.kind()!=SourceDocument.Kind.TAG&&!seen.get(t.range().start()))throw new AssertionError("omitted field "+t.range().start());
    }

    private static Target choose(RemainingEtcPanel.Book book)throws Exception {
        for(var sheet:book.sheets()){
            if(sheet.tag().equals("zone-count"))continue;
            if(sheet.values().isEmpty()&&sheet.insertAt()>=0)
                return new Target(sheet,0,0,sheet.tag().equals("template-heading")?"level":sheet.insertString()?"test":"2");
            for(int i=0;i<sheet.values().size();i++){
                var t=sheet.values().get(i);
                int row=i/sheet.columns().size(),col=i%sheet.columns().size();
                if(t.raw().matches("-?\\d{1,9}"))return new Target(sheet,row,col,Integer.toString(Integer.parseInt(t.raw())+1));
                if(t.raw().matches("@(?:3|9)\\(-?\\d{1,9}\\)"))return new Target(sheet,row,col,
                        Integer.toString(Integer.parseInt(book.value(sheet,row,col))+1));
                if(t.raw().matches("-?\\d+\\.\\d+[fF]?"))return new Target(sheet,row,col,
                        Float.toString(Float.parseFloat(t.raw())+2)+(t.raw().endsWith("f")?"f":""));
                if(sheet.tag().equals("release-line"))return new Target(sheet,row,col,"PVF audit");
                if(t.kind()==SourceDocument.Kind.STRING)return new Target(sheet,row,col,t.value().equals("test")?"one":"test");
            }
        }
        throw new AssertionError("no writable field");
    }

    private static boolean containsValue(RemainingEtcPanel.Book book,Target target)throws Exception {
        for(var sheet:book.sheets())if(sheet.tag().equals(target.sheet.tag())&&sheet.rows()>target.row
                &&sheet.columns().size()>target.col&&book.value(sheet,target.row,target.col).equals(target.after))return true;
        return false;
    }
}
