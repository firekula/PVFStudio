package studio.pvf.intellij;

import javax.swing.*;
import javax.swing.plaf.basic.ComboPopup;
import java.awt.event.MouseEvent;
import java.nio.file.*;
import java.util.*;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;

final class WdmReferenceSmoke {
    record Check(String path,String view,String row,String before,String after) {
        ResourceDesignSmoke.Case grid(){return new ResourceDesignSmoke.Case("worldmap",path,row,2,"","",view);}
    }
    static void run(Path source,Path output)throws Exception {
        var checks=new ArrayList<Check>();
        for(String s:Files.readAllLines(Path.of(System.getProperty("pvf.smoke.wdmCases")))){
            var cols=s.split("\\t",-1);checks.add(new Check(cols[0],cols[1],cols[2],cols[3],cols[4]));
        }
        check(!checks.isEmpty(),"Missing WDM checks");
        var report=new ArrayList<String>();
        var frame=ResourceDesignSmoke.open(source,output.resolve("source-drafts"));
        try {
            int index=0;
            for(var test:checks){
                var grid=enter(frame,test);
                await(()->test.before.equals(label(grid,test)));
                edt(()->{
                    int row=test.grid().rowIn(grid);
                    if(test.row.equals("@深渊任务 ID")){
                        var col=grid.getColumnModel().getColumn(2);
                        grid.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
                        col.setPreferredWidth(col.getMinWidth());col.setWidth(col.getMinWidth());
                        var rendered=(JLabel)grid.prepareRenderer(grid.getCellRenderer(row,2),row,2);
                        check(rendered.getText().contains("…/")&&test.before.equals(rendered.getToolTipText()),
                                "The narrow field lost the full name or ID: "+rendered.getText());
                    }
                    grid.scrollRectToVisible(grid.getCellRect(row,2,true));
                    check(grid.editCellAt(row,2),"Uneditable WDM ID");
                    var box=(JComboBox<?>)grid.getEditorComponent();
                    check(test.before.equals(box.getSelectedItem().toString()),"Wrong selected option "+box.getSelectedItem());
                    box.showPopup();
                    return null;
                });
                await(()->{
                    if(!(grid.getEditorComponent() instanceof JComboBox<?> combo))return false;
                    for(int n=0;n<combo.getItemCount();n++)if(test.after.equals(String.valueOf(combo.getItemAt(n))))return true;
                    return false;
                });
                var popup=edt(()->(ComboPopup)((JComboBox<?>)grid.getEditorComponent()).getUI().getAccessibleChild((JComponent)grid.getEditorComponent(),0));
                var list=popup.getList();
                if(test.row.equals("@深渊任务 ID"))edt(()->{
                    @SuppressWarnings("unchecked")
                    var box=(JComboBox<WdmReferenceCatalog.Option>)grid.getEditorComponent();
                    var renderer=box.getRenderer().getListCellRendererComponent(new JList<WdmReferenceCatalog.Option>(),
                            (WdmReferenceCatalog.Option)box.getSelectedItem(),-1,true,false);
                    check(renderer instanceof JLabel label && label.getText().endsWith("/2602") && test.before.equals(label.getToolTipText()),
                            "Selected narrow editor lost its ID or full name");
                    check(list.getVisibleRect().width>grid.getColumnModel().getColumn(2).getWidth(),"Popup stayed as narrow as its table column");
                    return null;
                });
                int i=edt(()->{
                    for(int n=0;n<list.getModel().getSize();n++)
                        if(test.after.equals(list.getModel().getElementAt(n).toString())){list.ensureIndexIsVisible(n);return n;}
                    throw new AssertionError("Missing expected selectable option "+test.after);
                });
                int image=++index;
                edt(()->{screenshot(frame,output.resolve("choices-"+image+".png"));
                    screenshot(list.getParent().getParent(),output.resolve("list-"+image+".png"));return null;});
                edt(()->{
                    var cell=list.getCellBounds(i,i);
                    int x=cell.x+8,y=cell.y+cell.height/2;
                    long now=System.currentTimeMillis();
                    list.dispatchEvent(new MouseEvent(list,MouseEvent.MOUSE_PRESSED,now,0,x,y,1,false,MouseEvent.BUTTON1));
                    list.dispatchEvent(new MouseEvent(list,MouseEvent.MOUSE_RELEASED,now+1,0,x,y,1,false,MouseEvent.BUTTON1));
                    return null;
                });
                await(()->test.after.equals(label(grid,test)));
                edt(()->{button(frame,"保存草稿").doClick();return null;});
                await(()->button(frame,"打开 PVF…").isEnabled());
            }
            ResourceDesignSmoke.export(frame,output.resolve("edited.pvf"));
        }finally{ResourceDesignSmoke.close(frame);}
        var reopened=ResourceDesignSmoke.open(output.resolve("edited.pvf"),output.resolve("fresh-workspace"));
        try{
            for(var test:checks){
                var grid=enter(reopened,test);
                await(()->test.after.equals(label(grid,test)));
                report.add(String.join("\t",test.path,test.view,test.row,test.before,test.after,edt(()->label(grid,test))));
            }
            edt(()->{screenshot(reopened,output.resolve("reopened.png"));return null;});
        }finally{ResourceDesignSmoke.close(reopened);}
        Files.write(output.resolve("wdm-controls.tsv"),report);
    }
    private static JTable enter(PvfStudioFrame frame,Check test)throws Exception {
        var row=test.grid();
        ResourceDesignSmoke.openTree(frame,row);
        await(()->ResourceDesignSmoke.visibleTable(frame,row)!=null);
        return edt(()->ResourceDesignSmoke.visibleTable(frame,row));
    }
    private static String label(JTable grid,Check test){
        int row=test.grid().rowIn(grid);
        if(row<0||row>=grid.getRowCount())return "";
        var renderer=grid.prepareRenderer(grid.getCellRenderer(row,2),row,2);
        if(!(renderer instanceof JLabel label))return "";
        String full=label.getToolTipText();
        if(full==null)return label.getText();
        check(label.getText().endsWith(full.substring(full.lastIndexOf('/'))),"ID clipped in table label "+label.getText());
        return full;
    }
}
