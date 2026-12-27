package studio.pvf.intellij;

import studio.pvf.core.PvfArchive;
import studio.pvf.sceneedit.DungeonDocument;
import studio.pvf.sceneedit.MapDocument;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.workspace.BinaryAniCodec;
import studio.pvf.workspace.BinaryScriptCodec;
import studio.pvf.workspace.PvfTextEncoding;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.FutureTask;

/** Per-entry native edit proof for the 270 non-catalog outside-etc gaps. No client file is written. */
public final class RemainingVariantAudit {
    record Change(String field,String before,String after,ScriptEdit edit){}
    record Result(String category,String detail){}
    static String sha(byte[] b)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
    static void require(boolean condition,String message)throws IOException {if(!condition)throw new IOException(message);}
    static List<JTable> tables(Container root) {
        var result=new ArrayList<JTable>();
        for(Component child:root.getComponents()){
            if(child instanceof JTable t) result.add(t);
            else if(child instanceof Container c) result.addAll(tables(c));
        }
        return result;
    }
    static ResourceDesignPanel<?> panel(String kind,String name,ResourceDesignPanel.Apply apply,boolean binary) throws Exception {
        return switch(kind){
            case "animation"->new AnimationDesignPanel(apply,true,f->{});
            case "tile"->new TileDesignPanel(apply,binary);
            case "equip","avatar"->new EquipmentDesignPanel(name,apply,binary);
            case "ui"->new RegionDesignPanel(kind,apply,binary);
            case "skill"->new SkillDesignPanel(name,apply,binary);
            case "object"->new ActorDesignPanel(name,apply,binary);
            case "quest"->QuestDesignPanel.create(name,apply,binary);
            case "animation-layers"->new MotionLogicPanel(name,apply,binary);
            default->throw new IOException("Unregistered panel "+kind);
        };
    }
    static <M> void install(ResourceDesignPanel<M> panel,String text)throws Exception{
        panel.install(panel.parse(text),1,true,null);
    }
    static Change widgetChange(String kind,String name,String text,boolean binary)throws Exception{
        var changes=new AtomicReference<ScriptEdit>();
        var panel=panel(kind,name,(stamp,edit)->changes.set(edit),binary);
        install(panel,text);
        for(var table:tables(panel)){
            for(int r=0;r<table.getRowCount();r++)for(int c=0;c<table.getColumnCount();c++){
                if(!table.isCellEditable(r,c))continue;
                String before=String.valueOf(table.getValueAt(r,c));
                if(!before.matches("-?\\d{1,9}"))continue;
                int n=Integer.parseInt(before);
                String after=Integer.toString(n==2?1:n+1);
                if(!table.editCellAt(r,c))continue;
                if(!(table.getEditorComponent() instanceof JTextField cell)){table.getCellEditor().cancelCellEditing();continue;}
                changes.set(null);cell.setText(after);
                if(!table.getCellEditor().stopCellEditing()){table.getCellEditor().cancelCellEditing();continue;}
                if(changes.get()==null)continue;
                String next=changes.get().applyTo(text);if(next.equals(text))continue;
                install(panel,next);
                if(!String.valueOf(table.getValueAt(r,c)).equals(after))continue;
                return new Change(table.getName()+"["+r+","+c+"] "+table.getColumnName(c),before,after,changes.get());
            }
        }
        throw new IOException("No changed control read back from "+kind+" "+name);
    }
    static Change scene(String kind,String name,String original)throws IOException {
        if(kind.equals("map")){
            var map=MapDocument.parse(name,original);
            for(var entry:map.entries())if(entry.fields().containsKey("x")&&entry.fields().containsKey("y")){
                var edit=map.move(entry.id(),entry.x()+1,entry.y(),entry.z());
                var reopened=MapDocument.parse(name,edit.applyTo(original));
                require(reopened.entries().stream().anyMatch(e->e.id().equals(entry.id())&&e.x()==entry.x()+1),"Lost MAP coordinate");
                return new Change("map-object X",Double.toString(entry.x()),Double.toString(entry.x()+1),edit);
            }
        }else{
            var dungeon=DungeonDocument.parse(name,original,true);
            for(var maze:dungeon.mazes())for(var position:maze.layout().maps().keySet()){
                var values=new ArrayList<>(maze.layout().maps().get(position));if(values.isEmpty())continue;
                int before=values.getFirst();values.set(0,before+1);
                var edit=dungeon.setCandidates(maze.index(),position,false,values);
                var reopened=DungeonDocument.parse(name,edit.applyTo(original),true);
                require(reopened.mazes().get(maze.index()).layout().maps().get(position).equals(values),"Lost maze candidates");
                return new Change("maze "+maze.index()+" room "+position+" map id",String.valueOf(before),String.valueOf(before+1),edit);
            }
        }
        throw new IOException("No editable scene placement");
    }
    static Result audit(PvfArchive archive,String path,String kind,byte[] data,BinaryScriptCodec.StringTable pool)throws Exception{
        Charset charset=PvfTextEncoding.defaultCharset(archive.format());
        if(kind.equals("animation-recovery")){
            String peer=RemainingAnimationRecovery.canonicalSibling(path);byte[] donor=archive.readBytes(peer);
            require(RemainingAnimationRecovery.fromSibling(peer,data,donor,charset)!=null,"No valid same-package original");
            try{BinaryAniCodec.decode(data,charset);throw new IOException("Original decodes without recovery");}
            catch(BinaryAniCodec.FormatException damaged){/* expected */}
            return new Result("animation sibling",peer+"; donor bytes="+donor.length+"; donor sha256="+sha(donor));
        }
        if(kind.equals("legacy-equipment-stats")){
            var stats=RemainingEquipmentStats.open(path,data);
            String text=stats.projection();var edit=stats.change(stats.parse(text),0,8,"12");
            byte[] after=stats.render(edit.applyTo(text));
            var expected=data.clone();require(expected[43]==11,"Unknown matrix");expected[43]=12;
            require(Arrays.equals(after,expected),"Unexpected matrix write");
            return new Result("equipment matrix","34 columns × "+(data.length-2)/170+" records; row 0 slot 8: 11 -> 12");
        }
        if(kind.equals("empty")){
            require(data.length==0,"Marker is not empty");var asset=BinaryResourceAsset.open(path,data,charset);
            require(asset!=null&&asset.kind().equals(kind),"No editable empty marker panel");
            String text=asset.projection();require(Arrays.equals(new byte[]{65},asset.render(asset.change(text,"H","41").applyTo(text))),"No payload insert");
            return new Result("empty marker","0 bytes -> 0x41");
        }
        if(kind.equals("image-recovery")||kind.equals("squirrel-placeholder")){
            var asset=RemainingPayloadRepair.open(path,data);require(asset!=null&&asset.kind().equals(kind),"Missing replacement panel");
            if(kind.equals("squirrel-placeholder")){
                String text=asset.projection();require(data.length==2&&new String(asset.render(asset.change(text,"local value=1;").applyTo(text)),
                        java.nio.charset.StandardCharsets.UTF_8).equals("local value=1;"),"Cannot initialize empty Squirrel");
            }
            return new Result(kind,kind.equals("image-recovery")?"B0 signature; actual native-donor GUI replacement in final repair report":"B0 D0; no statements; explicit initialization");
        }
        boolean binary=BinaryScriptCodec.isScript(data);
        require(binary||BinaryAniCodec.isBinary(path,data),"Unrecognized original payload");
        require(ResourcePanelRegistry.forPath(path,binary).equals(kind),"Route changed");
        String logical=RemainingVariantRoutes.logicalPath(path,binary);
        String original=binary?BinaryScriptCodec.decode(data,pool):BinaryAniCodec.decode(data,charset);
        Change change;
        if(kind.equals("dgn")||kind.equals("map"))change=scene(kind,logical,original);
        else{
            var run=new FutureTask<Change>(()->widgetChange(kind,logical,original,binary));
            SwingUtilities.invokeAndWait(run);change=run.get();
        }
        String next=change.edit.applyTo(original);byte[] encoded;
        if(binary){
            var out=BinaryScriptCodec.encode(next,data,pool);encoded=out.script();
            String reopened=BinaryScriptCodec.decode(encoded,pool);
            var wanted=SourceDocument.parse(next).tokens().stream().map(SourceDocument.Token::raw).toList();
            var actual=SourceDocument.parse(reopened).tokens().stream().map(SourceDocument.Token::raw).toList();
            require(!reopened.equals(original)&&wanted.equals(actual),"Reopened B0 fields differ from the panel edit");
        }else{
            encoded=BinaryAniCodec.encode(next,data,charset);
            require(BinaryAniCodec.decode(encoded,charset).equals(next),"ANI fields did not roundtrip");
        }
        require(!Arrays.equals(data,encoded),"Entry wire bytes unchanged");
        return new Result(binary?"B0 field":"native ANI field",logical+"; "+change.field+"; "+change.before+" -> "+change.after+"; first wire difference="+Arrays.mismatch(data,encoded));
    }
    public static void main(String[] args)throws Exception{
        var coverage=Files.readAllLines(Path.of(args[0]));int total=0,failed=0;
        try(var out=Files.newBufferedWriter(Path.of(args[1]))){
            out.write("sample\tpath\tpanel\tcategory\tbytes\tsha256\tproof\n");
            for(int n=2;n<args.length;n+=2)try(var archive=PvfArchive.open(Path.of(args[n+1]))){
                var pool=new BinaryScriptCodec.StringTable(archive.readBytes("stringtable.bin"),PvfTextEncoding.defaultCharset(archive.format()));
                for(String line:coverage){String[] f=line.split("\t",-1);
                    if(!f[0].equals(args[n])||!f[1].equals("previous-gap")||!f[2].equals("outside-etc")||f[3].startsWith("catalog-"))continue;
                    String path=f[5],kind=f[3];byte[] data=archive.readBytes(path);total++;
                    Result result;
                    try{result=audit(archive,path,kind,data,pool);}catch(Exception e){failed++;result=new Result("FAILED",e.toString());}
                    out.write(String.join("\t",args[n],path,kind,result.category,Integer.toString(data.length),sha(data),result.detail.replaceAll("[\\t\\r\\n]"," "))+"\n");
                }
            }
        }
        System.out.println("Original entries="+total+" failed="+failed);
        require(total==270&&failed==0,"Incomplete original entry audit");
    }
}
