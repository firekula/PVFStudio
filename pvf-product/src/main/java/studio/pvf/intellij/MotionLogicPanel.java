package studio.pvf.intellij;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Navigates the source order of actions and layers, attack properties, and native AI branches. */
final class MotionLogicPanel extends PropertySheetPanel {
    private static final Map<String,String> TYPES=Map.of("act","action","atk","attack","ai","ai","als","animation-layers");
    private final String path, family;
    private final DefaultListModel<Entry> entries=new DefaultListModel<>();
    private final JList<Entry> timeline=new JList<>(entries);
    private final DefaultMutableTreeNode root=new DefaultMutableTreeNode("行为分支");
    private final DefaultTreeModel treeModel=new DefaultTreeModel(root);
    private final JTree branches=new JTree(treeModel);
    private final JPanel attacks=new JPanel(new FlowLayout(FlowLayout.LEADING,4,0));
    private final JButton earlier=new JButton("上移记录"), later=new JButton("下移记录");
    private ScriptPropertyDocument snapshot;

    private record Entry(int row,String name) { @Override public String toString(){return name;} }

    static String kind(String path) {
        int period=path.lastIndexOf('.');
        if(period<0)return "";
        String suffix=path.substring(period+1).toLowerCase(Locale.ROOT);
        if(suffix.endsWith("(diff)"))suffix=suffix.substring(0,suffix.length()-6);
        return TYPES.getOrDefault(suffix,"");
    }
    MotionLogicPanel(String path,Apply apply,boolean binaryScript) {
        super(kind(path),apply,binaryScript);
        this.path=path;family=kind(path);
        switch(family) {
            case "ai" -> {
                branches.setName("motion-branches");branches.setRootVisible(false);
                branches.setShowsRootHandles(true);
                branches.addTreeSelectionListener(e->{
                    var node=(DefaultMutableTreeNode)branches.getLastSelectedPathComponent();
                    if(node!=null && node.getUserObject() instanceof Entry child) select(child.row());
                });
                addOverview("条件与返回分支",new JScrollPane(branches),100);
            }
            case "attack" -> {
                attacks.setName("motion-attack-groups");
                var scroll=new JScrollPane(attacks,JScrollPane.VERTICAL_SCROLLBAR_NEVER,JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
                addOverview("攻击效果与状态",scroll,55);
            }
            default -> {
                timeline.setName(family.equals("action")?"action-sequence":"animation-layer-stack");
                timeline.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
                timeline.addListSelectionListener(e->{
                    var entry=timeline.getSelectedValue();
                    if(!e.getValueIsAdjusting() && entry!=null) select(entry.row());
                });
                addOverview(family.equals("action")?"动作与触发顺序":"动画定义与叠加顺序",new JScrollPane(timeline),87);
                var moves=new JPanel(new FlowLayout(FlowLayout.LEADING,4,0));
                earlier.setName("motion-move-up"); later.setName("motion-move-down");
                earlier.addActionListener(e->move(-1));later.addActionListener(e->move(1));
                moves.add(earlier);moves.add(later);overview.add(moves,BorderLayout.SOUTH);
            }
        }
    }
    private void addOverview(String caption,JComponent content,int height) {
        overview.setBorder(BorderFactory.createTitledBorder(caption));
        content.setPreferredSize(new Dimension(160,height));overview.add(content,BorderLayout.CENTER);
    }
    @Override ScriptPropertyDocument parse(String text)throws IOException {return parseMotion(path,text,binary).withNativeFields();}
    static ScriptPropertyDocument parseMotion(String path,String text,boolean binary)throws IOException {
        String kind=kind(path);
        if(kind.isEmpty())throw new IOException("未知动作脚本类型");
        return MotionLogicDocument.parse(path,kind,text,binary);
    }
    @Override void install(ScriptPropertyDocument next,long stamp,boolean writable,String error) {
        super.install(next,stamp,writable,error);
        earlier.setEnabled(next!=null&&writable&&!binary);later.setEnabled(earlier.isEnabled());
        if(next==null){entries.clear();root.removeAllChildren();treeModel.reload();attacks.removeAll();snapshot=null;}
    }
    @Override void refreshOverview(ScriptPropertyDocument model) {
        snapshot=model;
        if(family.equals("ai")){refreshBranches(model);return;}
        if(family.equals("attack")){refreshAttacks(model);return;}
        entries.clear();
        for(int i=0;i<model.cells().size();i++){
            var cell=model.cells().get(i);
            if(family.equals("animation-layers") && cell.label().equals("起始帧") && i+1<model.cells().size()){
                var layer=model.cells().get(i+1);
                entries.addElement(new Entry(i,"帧 "+cell.value()+"  ·  "+cell.group()+"  ·  层 "+layer.value()));
                i++;
            } else entries.addElement(new Entry(i,cell.group()+"  ·  "+cell.label()+"  "+cell.value()));
        }
    }
    private void refreshBranches(ScriptPropertyDocument model) {
        root.removeAllChildren();
        DefaultMutableTreeNode condition=null;
        for(int i=0;i<model.cells().size();i++){
            var cell=model.cells().get(i);var node=new DefaultMutableTreeNode(new Entry(i,cell.label()+"  "+cell.value()));
            if(cell.label().startsWith("成功")||cell.label().startsWith("失败")){
                (condition==null?root:condition).add(node);
            } else {root.add(node);condition=node;}
        }
        treeModel.reload();
        for(int i=0;i<branches.getRowCount();i++)branches.expandRow(i);
    }
    private void refreshAttacks(ScriptPropertyDocument model) {
        attacks.removeAll();
        var firstRows=new LinkedHashMap<String,Integer>();
        for(int i=0;i<model.cells().size();i++)firstRows.putIfAbsent(model.cells().get(i).group(),i);
        firstRows.forEach((name,row)->{
            var button=new JButton(name);
            button.addActionListener(e->select(row));
            attacks.add(button);
        });
        attacks.revalidate();attacks.repaint();
    }
    private void select(int modelRow) {
        if(!finishEditing())return;
        int row=values().convertRowIndexToView(modelRow);
        if(row<0){report("该字段已由分组筛选器隐藏");return;}
        values().setRowSelectionInterval(row,row);
        values().scrollRectToVisible(values().getCellRect(row,2,true));
    }
    private void move(int direction) {
        if(!finishEditing() || snapshot==null)return;
        int row=values().getSelectedRow();
        if(row<0){report("请选择要移动的记录");return;}
        try {
            var doc=snapshot;
            applyDocumentEdit(doc,MotionLogicDocument.move(doc,values().convertRowIndexToModel(row),direction));
        } catch(IOException invalid){report(invalid.getMessage());}
    }
}
