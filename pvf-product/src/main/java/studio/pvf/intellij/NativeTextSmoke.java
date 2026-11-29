package studio.pvf.intellij;

import java.awt.Window;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.*;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;

/** Real multiline string and initially empty native-script controls in two separate workspaces. */
final class NativeTextSmoke {
    private static final ResourceDesignSmoke.Case TEXT=new ResourceDesignSmoke.Case("catalog-attendance","event/attendance.evt","0",1,"","","explain · 1");
    private static JTable select(PvfStudioFrame frame,ResourceDesignSmoke.Case c)throws Exception{
        ResourceDesignSmoke.openTree(frame,c);
        await(()->ResourceDesignSmoke.visibleTable(frame,c)!=null);
        return edt(()->ResourceDesignSmoke.visibleTable(frame,c));
    }
    private static JTable emptyFields(PvfStudioFrame frame)throws Exception{
        ResourceDesignSmoke.enterPanel(frame,"catalog-placeholder","dummy.etc",0);
        edt(()->{var tab=(java.awt.Container)components(frame,EditorTabs.class).getFirst().getSelectedComponent();
            button(tab,"原生区段").doClick();return null;});
        await(()->components(frame,JPanel.class).stream().anyMatch(p->"resource-design-native-fields".equals(p.getName())&&p.isShowing()));
        return edt(()->components(frame,JTable.class).stream().filter(t->"resource-values".equals(t.getName())&&t.isShowing()).findFirst().orElseThrow());
    }
    static void run(Path archive,Path out)throws Exception{
        Path exported=out.resolve("edited.pvf");String original;
        var source=ResourceDesignSmoke.open(archive,out.resolve("source-drafts"));
        try{
            JTable t=select(source,TEXT);
            original=edt(()->String.valueOf(t.getValueAt(0,1)));
            check(original.contains("\r\n"),"Missing original native CRLF");
            for(boolean change:new boolean[]{false,true}){
                edt(()->{
                    check(t.editCellAt(0,1),"Multiline cell not editable");
                    var area=(JTextArea)((JScrollPane)t.getEditorComponent()).getViewport().getView();
                    check(area.getText().equals(original),"Opening editor changed original newlines");
                    if(change)area.insert("X",0);
                    check(t.getCellEditor().stopCellEditing(),"Multiline commit failed");return null;
                });
                String expected=change?"X"+original:original;
                await(()->expected.equals(t.getValueAt(0,1)));
            }
            var empty=emptyFields(source);check(edt(empty::getRowCount)==0,"Expected an empty script");
            edt(()->{
                var timer=new Timer(100,e->{
                    for(var w:Window.getWindows())if(w instanceof JDialog d && d.isShowing()){
                        var panes=components(d,JOptionPane.class);
                        if(!panes.isEmpty()){panes.getFirst().setInputValue("13");panes.getFirst().setValue(JOptionPane.OK_OPTION);}
                    }
                });
                timer.start();
                try{button(source,"添加字段").doClick();}finally{timer.stop();}
                return null;
            });
            await(()->empty.getRowCount()==1 && "13".equals(empty.getValueAt(0,2)));
            edt(()->{button(source,"保存草稿").doClick();return null;});
            await(()->button(source,"打开 PVF…").isEnabled());
            ResourceDesignSmoke.export(source,exported);
        }finally{ResourceDesignSmoke.close(source);}
        var output=ResourceDesignSmoke.open(exported,out.resolve("independent-drafts"));
        try{
            var t=select(output,TEXT);
            String reopened=edt(()->String.valueOf(t.getValueAt(0,1)));
            check(reopened.equals("X"+original),"Multiline text differs after reopening");
            Files.writeString(out.resolve("original-field.txt"),original,StandardCharsets.UTF_8);
            Files.writeString(out.resolve("reopened-field.txt"),reopened,StandardCharsets.UTF_8);
            edt(()->{check(t.editCellAt(0,1),"Reopened text unavailable");screenshot(output,out.resolve("reopened-multiline.png"));
                t.getCellEditor().cancelCellEditing();return null;});
            var fields=emptyFields(output);
            await(()->fields.getRowCount()==1 && "13".equals(fields.getValueAt(0,2)));
            edt(()->{screenshot(output,out.resolve("reopened-native-field.png"));return null;});
        }finally{ResourceDesignSmoke.close(output);}
    }
    private NativeTextSmoke(){}
}
