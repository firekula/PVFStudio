package studio.pvf.intellij;

import studio.pvf.sceneedit.*;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import javax.swing.*;

/** Replace a reference in place. Never translate repeated scenery or change the tile grid shape. */
final class SceneSurfaces {
    record Slot(String title,MapEntry animation,int index,boolean extra,String reference){
        public String toString(){return title+"    "+reference;}
    }
    static ScriptEdit replace(MapDocument doc,Slot slot,String ref)throws IOException{
        if(slot.animation()!=null)return doc.setField(slot.animation().id(),"reference",ref);
        var values=new ArrayList<>(doc.tiles(slot.extra()).stream().map(MapDocument.TileEntry::reference).toList());
        values.set(slot.index(),ref);
        return doc.replaceTiles(slot.extra(),values);
    }
    static ScriptEdit choose(Component owner,MapDocument doc,SceneCatalog catalog)throws IOException{
        if(catalog==null)throw new IOException("正在读取资源目录");
        var slots=new JComboBox<Slot>();
        for(var e:doc.entries())if(e.type()==MapEntry.Type.BACKGROUND)
            slots.addItem(new Slot(MapEditorPanel.optionLabel("layer",e.layer()),e,0,false,e.reference()));
        for(boolean extra:new boolean[]{false,true}){
            int i=0;
            for(var tile:doc.tiles(extra))slots.addItem(new Slot((extra?"扩展地块 ":"地面 ")+(i+1),null,i++,extra,tile.reference()));
        }
        if(slots.getItemCount()==0)throw new IOException("没有远景或地块，请从地图素材库添加");
        var files=new JComboBox<String>();
        Runnable refresh=()->{
            var slot=(Slot)slots.getSelectedItem();
            var paths=catalog.filesUnder(doc.path(),slot.animation()==null?".til":".ani");
            files.setModel(new DefaultComboBoxModel<>(paths.toArray(String[]::new)));
            files.getModel().setSelectedItem(catalog.resolve(doc.path(),slot.reference()));
        };
        slots.addActionListener(e->refresh.run());refresh.run();
        var form=new JPanel(new GridLayout(4,1,0,6));form.setPreferredSize(new Dimension(480,138));
        form.add(new JLabel("选择要替换的图层或地块"));form.add(slots);
        form.add(new JLabel("同目录资源（含子目录）"));form.add(files);
        if(JOptionPane.showConfirmDialog(owner,form,"远景与地面",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION)return null;
        var slot=(Slot)slots.getSelectedItem();
        String path=(String)files.getSelectedItem();
        if(path==null||path.equals(catalog.resolve(doc.path(),slot.reference())))return null;
        return replace(doc,slot,catalog.relative(doc.path(),path));
    }
}
