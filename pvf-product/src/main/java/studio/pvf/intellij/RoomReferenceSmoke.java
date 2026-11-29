package studio.pvf.intellij;

import studio.pvf.preview.DungeonScript.Position;
import javax.swing.*;
import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;

/** Uses mounted Chapter Two assets, actual scene pixels, typed incoming references and source navigation. */
final class RoomReferenceSmoke {
    static void run(Path archive,Path output)throws Exception {
        var frame=ResourceDesignSmoke.open(archive,output.resolve("drafts"));
        boolean writeback=Boolean.getBoolean("pvf.smoke.roomWriteback");
        var evidence=new ArrayList<String>();
        try{
            var field=PvfStudioFrame.class.getDeclaredField("preview");field.setAccessible(true);
            var preview=(ResourcePreviewPanel)field.get(frame);
            edt(()->{frame.setSize(1264,810);preview.scan(Path.of(System.getProperty("pvf.preview.npk")));
                frame.openEntry("dungeon/act1/grakkarak.dgn");return null;});
            waitFor(()->!components(frame,DungeonEditorPanel.class).isEmpty(),"副本设计视图");
            var panel=edt(()->components(frame,DungeonEditorPanel.class).getFirst());
            var position=new Position(1,0);
            edt(()->{panel.selectRoom(position);return null;});
            waitFor(()->preview.renderedScene()!=null&&!preview.renderedScene().draws().isEmpty() &&
                panel.preview().mapId()!=null && position.equals(panel.preview().position()),"所选房间 MAP   "+preview.previewDetails());
            edt(()->{screenshot(frame,output.resolve("grakkarak-room.png"));
                evidence.add("grakkarak (1,0) MAP "+panel.preview().mapId()+" draws "+preview.renderedScene().draws().size());
                evidence.add(preview.previewDetails());return null;});
            String target="monster/tau/tauarmy.mob";
            edt(()->{frame.openEntry(target);return null;});
            waitFor(()->button(frame,"打开 PVF…").isEnabled()&&components(frame,EditorTabs.class).getFirst().getTabCount()==2,"牛头兵文件");
            edt(()->{
                var tabs=components(frame,EditorTabs.class).getFirst();
                var menu=tabs.menuFor(tabs.getSelectedComponent());
                for(var item:menu.getComponents())if(item instanceof JMenuItem option&&option.getText().startsWith("查找引用")){
                    option.doClick();return null;
                }
                throw new AssertionError("标签页缺少查找引用");
            });
            var dialog=edt(()->Arrays.stream(frame.getOwnedWindows()).filter(w->w instanceof IncomingReferencesDialog&&w.isShowing())
                    .map(w->(IncomingReferencesDialog)w).findFirst().orElseThrow());
            var list=edt(()->components(dialog,JList.class).getFirst());
            waitFor(()->list.getModel().getSize()>0,"牛头兵引用列表");
            var hit=edt(()->{
                boolean registration=false;
                int mapRow=-1;
                for(int i=0;i<list.getModel().getSize();i++){
                    var h=(IncomingReferences.Hit)list.getModel().getElementAt(i);
                    if(h.source().equals("monster/monster.lst"))registration=true;
                    if(mapRow<0&&h.source().endsWith(".map")&&h.spelling().equals("11"))mapRow=i;
                    evidence.add(h.toString());
                }
                check(registration&&mapRow>=0,"缺少牛头兵登记或地图放置");
                list.setSelectedIndex(mapRow);screenshot(dialog,output.resolve("tauarmy-incoming.png"));
                var selected=(IncomingReferences.Hit)list.getSelectedValue();
                button(dialog,"打开引用位置").doClick();
                return selected;
            });
            waitFor(()->{
                var tabs=components(frame,EditorTabs.class).getFirst();var selected=tabs.getSelectedComponent();
                if(selected==null||tabs.getTabCount()!=3)return false;
                var editor=editor(selected);
                return hit.spelling().equals(editor.getSelectionModel().getSelectedText())&&editor.getSelectionModel().getSelectionStart()==hit.start();
            },"引用结果跳转并选中编号");
            edt(()->{dialog.dispose();frame.openEntry("town/hendonmyre.twn");return null;});
            waitFor(()->components(frame,RegionDesignPanel.class).stream().anyMatch(p->p.roomImageCount()>=9),"赫顿玛尔各区域合成缩略图");
            edt(()->{screenshot(frame,output.resolve("hendon-overview.png"));
                for(var region:components(frame,RegionDesignPanel.class))if(region.roomImageCount()>0)
                    evidence.add("HendonMyre overview maps "+region.roomImageCount());
                return null;
            });
            if(writeback){
                for(var edit:visualEdits()){
                    ResourceDesignSmoke.editCase(frame,edit,false,false,new ArrayList<>(),false);
                    confirmVisual(frame,preview,edit,output,"edited");
                }
                ResourceDesignSmoke.export(frame,output.resolve("edited.pvf"));
            }
            Files.write(output.resolve("verified.txt"),evidence);
        }catch(Exception|AssertionError failure){
            edt(()->{screenshot(frame,output.resolve("failure.png"));Files.writeString(output.resolve("details.txt"),components(frame,ResourcePreviewPanel.class).stream().map(ResourcePreviewPanel::previewDetails).toList().toString());return null;});
            throw failure;
        }finally{ResourceDesignSmoke.close(frame);}
        if(writeback) {
            var reopened=ResourceDesignSmoke.open(output.resolve("edited.pvf"),output.resolve("fresh-drafts"));
            try{
                var field=PvfStudioFrame.class.getDeclaredField("preview");field.setAccessible(true);
                var preview=(ResourcePreviewPanel)field.get(reopened);
                edt(()->{preview.scan(Path.of(System.getProperty("pvf.preview.npk")));return null;});
                for(var edit:visualEdits()){
                    ResourceDesignSmoke.openTree(reopened,edit);
                    waitFor(()->{
                        var table=ResourceDesignSmoke.visibleTable(reopened,edit);
                        if(table==null)return false;
                        int row=edit.rowIn(table);
                        return row>=0&&edit.after().equals(table.getValueAt(row,edit.col()));
                    },"重开后的专用面板字段 "+edit.path());
                    confirmVisual(reopened,preview,edit,output,"reopened");
                }
            }finally{ResourceDesignSmoke.close(reopened);}
        }
    }
    private static java.util.List<ResourceDesignSmoke.Case> visualEdits(){
        return java.util.List.of(
            new ResourceDesignSmoke.Case("ui","ui/test/testbutton.ui","@X",2,"0","37",""),
            new ResourceDesignSmoke.Case("town","town/hendonmyre.twn","@地图路径",2,"HendonMyre/Hendon.map","HendonMyre/Hendon_Auction.map",""));
    }
    private static void confirmVisual(PvfStudioFrame frame,ResourcePreviewPanel preview,ResourceDesignSmoke.Case edit,Path output,String phase)throws Exception{
        if(edit.panel().equals("ui")){
            waitFor(()->preview.renderedScene()!=null && preview.renderedScene().draws().stream()
                .anyMatch(d->d.prepared().source().img().toLowerCase(Locale.ROOT).endsWith("numbtn.img")&&d.x()==37),"取消按钮的合成位置");
        }else{
            waitFor(()->{
                for(var box:components(preview,JComboBox.class))for(int i=0;i<box.getItemCount();i++)
                    if(box.getItemAt(i) instanceof studio.pvf.preview.CompositionChoice c && c.ordinal()==0 && c.reference().equals("map/hendonmyre/hendon_auction.map")){
                        if(box.getSelectedIndex()!=i)box.setSelectedIndex(i);
                        return preview.renderedScene()!=null && preview.renderedScene().town() && preview.previewDetails().contains("hendon_auction.map");
                    }
                return false;
            },"第零区域显示新绑定的拍卖场");
        }
        edt(()->{screenshot(frame,output.resolve(phase+"-"+edit.panel()+".png"));return null;});
    }
    private static void waitFor(BooleanSupplier condition,String name)throws Exception{
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.MINUTES.toNanos(4);
        while(!edt(condition::getAsBoolean)){
            if(System.nanoTime()>deadline)throw new AssertionError(name);
            Thread.sleep(100);
        }
    }
}
