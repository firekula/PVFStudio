package studio.pvf.intellij;

import javax.swing.*;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;

/** Exercises production recovery actions, including panel transitions after closing the editor. */
final class RemainingRecoverySmoke {
    record Target(String kind,String path,int col,String before,String selected,String next,int nextCol,String expected,int rows) {
        static Target parse(String line) {
            String[] f=line.split("\\t",-1);
            if(f.length!=9)throw new IllegalArgumentException("Invalid recovery case: "+line);
            return new Target(f[0],f[1],Integer.parseInt(f[2]),f[3],f[4],f[5],Integer.parseInt(f[6]),f[7],Integer.parseInt(f[8]));
        }
    }
    private static String observed(JTable table,int col){return String.valueOf(table.getValueAt(0,col));}
    static void run(Path source,Path out)throws Exception{
        var config=Path.of(System.getProperty("pvf.smoke.variantRepair"));
        List<Target> cases=Files.readAllLines(config,StandardCharsets.UTF_8).stream().map(Target::parse).toList();
        var report=new ArrayList<String>();
        Path drafts=out.resolve("original-drafts"),exported=out.resolve("edited.pvf");
        var frame=ResourceDesignSmoke.open(source,drafts);
        try{
            for(var t:cases){
                JTable table=ResourceDesignSmoke.enterPanel(frame,t.kind,t.path,0);
                check(t.before.equals(edt(()->observed(table,t.col))),t.path+": initial value");
                if(t.kind.equals("image-recovery")||t.kind.equals(AuthoringReferenceAsset.KIND)){
                    edt(()->{
                        var driver=new Timer(50,e->{
                            for(Window window:Window.getWindows())if(window instanceof JDialog d&&d.isShowing()){
                                var choosers=components(d,JFileChooser.class);
                                if(!choosers.isEmpty()){
                                    choosers.getFirst().setSelectedFile(config.resolveSibling(t.selected).toFile());
                                    choosers.getFirst().approveSelection();
                                }
                            }
                        });
                        try{driver.start();button(frame,t.kind.equals(AuthoringReferenceAsset.KIND)?AuthoringReferenceAsset.IMPORT:"选择替换 IMG…").doClick();}
                        finally{driver.stop();}
                        return null;
                    });
                }else if((t.kind.equals("animation-recovery")||t.kind.equals("executable-recovery"))){
                    edt(()->{
                        var owner=(Container)SwingUtilities.getAncestorOfClass(ResourceDesignPanel.class,table);
                        button(owner,SiblingRecoveryAsset.RESTORE).doClick();
                        return null;
                    });
                }else{
                    edt(()->{
                        check(table.editCellAt(0,t.col),"Field not writable: "+t.path);
                        var field=(JTextField)table.getEditorComponent();field.setText(t.selected);field.postActionEvent();
                        return null;
                    });
                }
                await(()->table.getRowCount()>0 && t.selected.equals(observed(table,t.col)));
                for(boolean redo:List.of(false,true)){
                    String command=redo?"重做":"撤销",expected=redo?t.selected:t.before;
                    edt(()->{((JMenu)button(frame,"编辑(E)")).doClick(0);return null;});
                    await(()->button(frame,command).isEnabled());
                    edt(()->{button(frame,command).doClick(0);MenuSelectionManager.defaultManager().clearSelectedPath();return null;});
                    await(()->table.getRowCount()>0 && expected.equals(observed(table,t.col)));
                }
                edt(()->{button(frame,"保存草稿").doClick();return null;});
                await(()->button(frame,"打开 PVF…").isEnabled());
            }
        }finally{ResourceDesignSmoke.close(frame);}
        for(boolean finalOutput:List.of(false,true)){
            var reopened=ResourceDesignSmoke.open(finalOutput?exported:source,finalOutput?out.resolve("fresh-drafts"):drafts);
            try{
                int number=0;
                for(var t:cases){
                    JTable table=ResourceDesignSmoke.enterPanel(reopened,t.next,t.path,0);
                    await(()->table.getRowCount()>0 && t.expected.equals(observed(table,t.nextCol)));
                    if(t.rows>0)check(t.rows==edt(table::getRowCount),t.path+": unexpected row count");
                    report.add(String.join("\t",finalOutput?"export":"draft",t.path,t.kind,t.next,t.expected));
                    if(finalOutput){
                        var image=out.resolve(++number+"-"+t.kind+".png");
                        edt(()->{screenshot(reopened,image);return null;});
                    }
                }
                if(!finalOutput)ResourceDesignSmoke.export(reopened,exported);
            }finally{ResourceDesignSmoke.close(reopened);}
        }
        Files.write(out.resolve("variant-reopened.tsv"),report,StandardCharsets.UTF_8);
    }
}
