package studio.pvf.intellij;

import studio.pvf.workspace.PvfWorkspace;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.Executor;

/** A dedicated worker reads native catalog files. Multiple paint/parse requests share the in-flight load. */
final class WdmCatalogLoader {
    private record Input(PvfWorkspace workspace,Map<String,String> open) {}
    private record Snapshot(Input input,Map<String,String> drafts) {}
    private record Result(Snapshot snapshot,WdmReferenceCatalog choices) {}
    private int generation;
    private boolean loading,checkAgain;
    private Input requested;
    private Result cached;
    private WdmReferenceCells active;
    static boolean relevant(String path){
        return path.endsWith(".dgn")||path.endsWith(".qst")||path.endsWith(".str")||
                path.equals("stringtable.bin")||Set.of("string.lst","n_string.lst","dungeon/dungeon.lst",
                        "quest/quest.lst","n_quest/quest.lst").contains(path);
    }
    void clear(){generation++;requested=null;cached=null;active=null;loading=false;checkAgain=false;}
    void update(PvfWorkspace workspace,Map<String,String> open,Executor worker,ResourceDesignPanel<?> panel){
        var cells=panel instanceof RegionDesignPanel region?region.wdmCells:panel instanceof NativeSectionsPanel nativeView?nativeView.wdmCells:null;
        if(cells==null || workspace==null)return;
        var input=new Input(workspace,Map.copyOf(open));
        if(requested!=null && requested.workspace()!=workspace)clear();
        active=cells;requested=input;
        if(loading){checkAgain=true;return;}
        start(worker);
    }
    private void start(Executor worker){
        var input=requested;int ticket=generation;var previous=cached;loading=true;checkAgain=false;
        worker.execute(()->{
            Result result;
            try{
                var snapshot=new Snapshot(input,digests(input.workspace()));
                result=previous!=null&&snapshot.equals(previous.snapshot())?previous:
                        new Result(snapshot,WdmReferenceCatalog.load(input.workspace(),input.open()));
            }catch(IOException|RuntimeException failed){result=null;}
            var loaded=result;
            SwingUtilities.invokeLater(()->{
                if(ticket!=generation)return;
                loading=false;
                if(input.equals(requested)){
                    cached=loaded;
                    active.update(loaded==null?WdmReferenceCatalog.EMPTY:loaded.choices());
                }
                if(checkAgain || !input.equals(requested))start(worker);
            });
        });
    }
    private static Map<String,String> digests(PvfWorkspace workspace)throws IOException{
        try{
            var digests=new HashMap<String,String>();
            var sha=MessageDigest.getInstance("SHA-256");
            for(String path:workspace.dirtyPaths())if(relevant(path))
                digests.put(path,workspace.contains(path)?HexFormat.of().formatHex(sha.digest(workspace.readBytes(path))):"deleted");
            return digests;
        }catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
}
