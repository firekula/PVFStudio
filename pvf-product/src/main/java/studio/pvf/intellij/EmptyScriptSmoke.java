package studio.pvf.intellij;

import javax.swing.*;
import java.nio.file.*;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;
import static studio.pvf.intellij.VisualDungeonWorkbenchSmoke.named;

final class EmptyScriptSmoke {
    private static final String NPC="npc/100000454_westcoastdummy.npc", DICTIONARY="common/common.kor.str";
    private static void open(PvfStudioFrame frame,String path)throws Exception{
        ResourceDesignSmoke.openTree(frame,new ResourceDesignSmoke.Case(path.equals(NPC)?"npc":"strings",path,"0",1,"","",""));
        await(()->button(frame,"打开 PVF…").isEnabled());
    }
    private static JCheckBox flag(PvfStudioFrame frame)throws Exception {
        open(frame,NPC);
        await(()->components(frame,JCheckBox.class).stream().anyMatch(c->"npc-invisible-on-proc".equals(c.getName())&&c.isShowing()&&c.isEnabled()));
        return edt(()->named(frame,"npc-invisible-on-proc",JCheckBox.class));
    }
    private static JTable dictionary(PvfStudioFrame frame)throws Exception{
        open(frame,DICTIONARY);
        await(()->components(frame,IndexDesignPanel.class).stream().filter(JComponent::isShowing)
                .flatMap(p->components(p,JTable.class).stream()).anyMatch(t->t.getRowCount()>0&&t.isCellEditable(0,1)));
        return edt(()->components(frame,IndexDesignPanel.class).stream().filter(JComponent::isShowing)
                .flatMap(p->components(p,JTable.class).stream()).findFirst().orElseThrow());
    }
    static void run(Path archive,Path output)throws Exception {
        var frame=ResourceDesignSmoke.open(archive,output.resolve("source-drafts"));
        try {
            var hidden=flag(frame);
            edt(()->{check(hidden.isSelected(),"Original dummy flag missing");hidden.doClick();return null;});
            edt(()->{button(frame,"保存草稿").doClick();return null;});
            await(()->button(frame,"打开 PVF…").isEnabled());
            var grid=dictionary(frame);
            edt(()->{
                var key=named(frame,"dictionary-first-key",JTextField.class);
                check(key.isShowing(),"Original dictionary was not empty");key.setText("studio_title");
                check(grid.editCellAt(0,1),"First translation is not writable");
                ((JTextField)grid.getEditorComponent()).setText("New title");
                check(grid.getCellEditor().stopCellEditing(),"First translation was not applied");return null;
            });
            await(()->"studio_title".equals(grid.getValueAt(0,0))&&"New title".equals(grid.getValueAt(0,1)));
            edt(()->{button(frame,"保存草稿").doClick();return null;});
            await(()->button(frame,"打开 PVF…").isEnabled());ResourceDesignSmoke.export(frame,output.resolve("edited.pvf"));
        }finally{ResourceDesignSmoke.close(frame);}
        var reopened=ResourceDesignSmoke.open(output.resolve("edited.pvf"),output.resolve("fresh-workspace"));
        try{
            var hidden=flag(reopened);check(!edt(hidden::isSelected),"Reopened NPC still contains visibility flag");
            edt(()->{screenshot(reopened,output.resolve("npc-flag.png"));return null;});
            var grid=dictionary(reopened);check(edt(()->"studio_title".equals(grid.getValueAt(0,0))&&"New title".equals(grid.getValueAt(0,1))),"New translation missing");
            edt(()->{screenshot(reopened,output.resolve("dictionary.png"));return null;});
        }finally{ResourceDesignSmoke.close(reopened);}
    }
}
