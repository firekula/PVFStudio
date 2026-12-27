package studio.pvf.intellij;

import studio.pvf.preview.EntityScript;
import studio.pvf.sceneedit.SceneCatalog;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.util.Locale;

final class RoomAssetPicker {
    record Choice(EntityScript.Kind kind, int id, String path) {
        @Override public String toString(){return kind.label()+"  #"+id+"   "+path;}
    }
    static Choice pick(Component parent, SceneCatalog catalog) {
        JPanel body=new JPanel(new BorderLayout(6,8));
        var search=new JTextField();search.setName("room-add-search");
        search.setToolTipText("按对象编号或资源路径过滤");
        var kinds=new JComboBox<>(new String[]{"怪物","NPC","被动对象"});
        var kindValues=new EntityScript.Kind[]{EntityScript.Kind.MONSTER,EntityScript.Kind.NPC,EntityScript.Kind.PASSIVE};
        var query=new JPanel(new BorderLayout(6,0));query.add(kinds,BorderLayout.WEST);query.add(search);
        var rows=new DefaultListModel<Choice>();var list=new JList<>(rows);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);list.setName("room-add-options");
        body.add(query,BorderLayout.NORTH);body.add(new JScrollPane(list));
        var count=new JLabel();body.add(count,BorderLayout.SOUTH);body.setPreferredSize(new Dimension(480,315));
        Runnable filter=()->{
            rows.clear();var kind=kindValues[kinds.getSelectedIndex()];
            String key=search.getText().trim().toLowerCase(Locale.ROOT);
            catalog.entities(kind).forEach((id,path)->{
                if(catalog.paths().contains(path)&&(String.valueOf(id).contains(key)||path.contains(key)))rows.addElement(new Choice(kind,id,path));
            });
            if(!rows.isEmpty())list.setSelectedIndex(0);
            count.setText(rows.isEmpty()?"没有可用对象，请检查索引或切换类型":rows.size()+" 项  ·  确定后在房间画布上点击放置，Esc 取消");
        };
        search.getDocument().addDocumentListener(new DocumentListener(){
            public void insertUpdate(DocumentEvent e){filter.run();}
            public void removeUpdate(DocumentEvent e){filter.run();}
            public void changedUpdate(DocumentEvent e){filter.run();}
        });
        kinds.addActionListener(e->filter.run());filter.run();
        SwingUtilities.invokeLater(search::requestFocusInWindow);
        return JOptionPane.showConfirmDialog(parent,body,"添加对象  ·  搜索编号或路径",JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION?list.getSelectedValue():null;
    }
}
