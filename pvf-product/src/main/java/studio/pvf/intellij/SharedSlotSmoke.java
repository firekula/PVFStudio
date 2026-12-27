package studio.pvf.intellij;

import javax.swing.*;
import java.awt.Window;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;
import static studio.pvf.intellij.ResourceDesignSmoke.*;

/** A live B0 document must not restore old string-slot text after another tab saved that slot. */
final class SharedSlotSmoke {
    private static final String INDEX="equipment/equipment.lst", STRINGS="stringtable.bin";

    static void run(Path archive,Path out)throws Exception{
        Path drafts=out.resolve("source-drafts"), exported=out.resolve("edited.pvf");
        String outcome;
        var frame=open(archive,drafts);
        try{
            var index=enterPanel(frame,"index",INDEX,0);
            expect(index,0,0,"1001");expect(index,0,1,"iron.equ");
            var strings=enterPanel(frame,"string-table",STRINGS,4);
            expect(strings,4,1,"iron.equ");
            editCell(strings,4,1,"steel.equ");
            check(save(frame,out).isEmpty(),"Saving the changed slot failed");
            var stale=enterPanel(frame,"index",INDEX,0);
            editCell(stale,0,0,"1011");
            String error=save(frame,out);
            if(!error.isEmpty()){
                check(error.contains("共享字符串或脚本已变化")&&error.contains("重新打开")&&error.contains(INDEX),
                        "Missing actionable conflict message: "+error);
                edt(()->{respond("放弃未保存编辑");button(frame,"关闭编辑器").doClick();return null;});
                await(()->components(frame,EditorTabs.class).getFirst().getTabCount()==1);
                var current=enterPanel(frame,"index",INDEX,0);
                expect(current,0,1,"steel.equ");expect(current,0,0,"1001");
                editCell(current,0,0,"1011");
                check(save(frame,out).isEmpty(),"Reapplying the numeric edit failed");
                outcome="blocked-and-reopened";
            }else outcome="merged";
        }finally{close(frame);}
        var draftFrame=open(archive,drafts);
        try{verifyBoth(draftFrame,out,"draft");ResourceDesignSmoke.export(draftFrame,exported);}
        finally{close(draftFrame);}
        var fresh=open(exported,out.resolve("independent-output-drafts"));
        try{verifyBoth(fresh,out,"reopened");}
        finally{close(fresh);}
        Files.writeString(out.resolve("shared-slot-result.txt"),outcome+"\n",StandardCharsets.UTF_8);
    }
    private static void verifyBoth(PvfStudioFrame window,Path out,String stage)throws Exception{
        var index=enterPanel(window,"index",INDEX,0);
        expect(index,0,0,"1011");expect(index,0,1,"steel.equ");
        edt(()->{screenshot(window,out.resolve(stage+"-index.png"));return null;});
        var strings=enterPanel(window,"string-table",STRINGS,4);
        expect(strings,4,1,"steel.equ");
        edt(()->{strings.changeSelection(4,1,false,false);screenshot(window,out.resolve(stage+"-string-slot.png"));return null;});
    }
    private static void expect(JTable table,int row,int col,String expected)throws Exception{
        String actual=edt(()->String.valueOf(table.getValueAt(row,col)));
        check(expected.equals(actual),"Shared-slot readback: expected "+expected+", got "+actual);
    }
    private static void editCell(JTable table,int row,int col,String value)throws Exception{
        edt(()->{
            check(table.editCellAt(row,col),"Expected editable resource cell");
            var input=(JTextField)table.getEditorComponent();input.setText(value);input.postActionEvent();return null;
        });
        await(()->!table.isEditing()&&value.equals(String.valueOf(table.getValueAt(row,col))));
    }
    private static String save(PvfStudioFrame frame,Path out)throws Exception{
        var message=new AtomicReference<String>("");
        var timer=new Timer(45,e->{
            for(var window:Window.getWindows())if(window instanceof JDialog dialog&&dialog.isShowing()&&dialog.getTitle().equals("PVF Studio")){
                var panes=components(dialog,JOptionPane.class);if(panes.isEmpty())continue;
                var pane=panes.getFirst();message.set(String.valueOf(pane.getMessage()));
                try{screenshot(dialog,out.resolve("conflict-dialog.png"));}
                catch(Exception failure){message.set("Cannot capture dialog: "+failure);}
                pane.setValue(JOptionPane.OK_OPTION);
            }
        });
        try{
            edt(()->{timer.start();button(frame,"保存草稿").doClick();return null;});
            await(()->button(frame,"打开 PVF…").isEnabled()
                    &&java.util.Arrays.stream(Window.getWindows()).noneMatch(w->w instanceof JDialog d&&d.isShowing()));
            return message.get();
        }finally{edt(()->{timer.stop();return null;});}
    }
}
