package studio.pvf.intellij;

import java.awt.Window;
import java.nio.file.Path;
import java.util.Arrays;
import javax.swing.*;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;

/** Drives the ordinary member viewer and file chooser; confines input to this desktop process. */
final class StaticAttachmentSmoke {
    static void edit(PvfStudioFrame frame,JTable table,ResourceDesignSmoke.Case row)throws Exception{
        boolean importing=row.view().startsWith("RAR 导入 ");
        edt(()->{
            table.changeSelection(row.rowIn(table),2,false,false);
            var panel=(AttachmentDesignPanel)SwingUtilities.getAncestorOfClass(AttachmentDesignPanel.class,table);
            check(panel!=null&&panel.isShowing(),"RAR member table is not visible");
            SwingUtilities.invokeLater(()->button(panel,importing?"导入成员文件…":"查看与编辑成员").doClick());
            return null;
        });
        await(()->dialog(importing)!=null);
        edt(()->{
            var dialog=dialog(importing);
            if(importing){
                Path cases=Path.of(System.getProperty("pvf.smoke.resourceDesignCases"));
                var chooser=components(dialog,JFileChooser.class).getFirst();
                chooser.setSelectedFile(cases.resolveSibling(row.view().substring("RAR 导入 ".length())).toFile());
                chooser.approveSelection();
            }else{
                var area=components(dialog,JTextArea.class).stream().filter(c->"rar-member-text".equals(c.getName())).findFirst().orElseThrow();
                check(area.getText().startsWith("#PVF_File"),"Unexpected member source");
                area.append(" ");
                components(dialog,JOptionPane.class).getFirst().setValue(JOptionPane.OK_OPTION);
            }
            return null;
        });
    }
    private static JDialog dialog(boolean importing){
        return Arrays.stream(Window.getWindows()).filter(w->w instanceof JDialog&&w.isShowing()).map(w->(JDialog)w)
                .filter(d->importing?!components(d,JFileChooser.class).isEmpty():
                        components(d,JTextArea.class).stream().anyMatch(c->"rar-member-text".equals(c.getName())))
                .findFirst().orElse(null);
    }
}
