package studio.pvf.intellij;

import studio.pvf.sceneedit.*;
import java.awt.*;
import javax.swing.*;
import java.util.Map;

/** Shared placement list. The row number identifies the native record, including duplicate object IDs. */
final class SceneHierarchy extends JPanel {
    private final JList<MapEntry> list;
    private Map<EntryId,PlacementPreview.Shift> moves=Map.of();
    void updateMoves(Map<EntryId,PlacementPreview.Shift> shifts){moves=shifts;list.repaint();}
    private final JLabel title=new JLabel();
    private Map<EntryId,String> names=Map.of();
    SceneHierarchy(JList<MapEntry> list,Runnable surfaces){
        super(new BorderLayout(0,6));this.list=list;
        setPreferredSize(new Dimension(188,220));setBackground(EditorStyle.surface());
        setBorder(BorderFactory.createEmptyBorder(6,5,4,5));
        title.setForeground(EditorStyle.jade());title.setIcon(EditorStyle.symbol("grid"));
        title.setFont(title.getFont().deriveFont(Font.BOLD,14f));add(title,BorderLayout.NORTH);
        list.setFixedCellHeight(42);list.setFixedCellWidth(150);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        var row=new JPanel(new GridLayout(2,1));var name=new JLabel();var meta=new JLabel();
        row.setBorder(BorderFactory.createEmptyBorder(3,7,3,4));row.add(name);row.add(meta);
        name.putClientProperty("html.disable",true);name.setFont(name.getFont().deriveFont(Font.BOLD));
        meta.setFont(meta.getFont().deriveFont(11f));meta.setForeground(EditorStyle.muted());
        list.setCellRenderer((owner,e,index,selected,focus)->{
            String caption=RoomDrawing.label(names,e);
            name.setText(caption);row.setToolTipText(caption);
            name.setForeground(selected?EditorStyle.jade():EditorStyle.ink());
            row.setBackground(selected?new Color(32,64,61):EditorStyle.rail());
            var shift=moves.getOrDefault(e.id(),PlacementPreview.Shift.ZERO);
            meta.setForeground(shift.moved()?EditorStyle.jade():EditorStyle.muted());
            meta.setText(e.type()==MapEntry.Type.BACKGROUND?"场景设置   ·   "+e.layer():
                    "第 "+(e.id().recordOrdinal()+1)+" 个    X "+number(e.x()+shift.x())+"   Y "+number(e.y()+shift.y()));
            return row;
        });
        var scroll=new JScrollPane(list);scroll.setBorder(null);scroll.getViewport().setBackground(EditorStyle.rail());
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);add(scroll);
        var change=new JButton("远景与地面…");change.setName("scene-surfaces");
        EditorStyle.button(change,EditorStyle.Tone.NORMAL);change.addActionListener(e->surfaces.run());add(change,BorderLayout.SOUTH);
    }
    private static String number(double v){return v==Math.rint(v)?Long.toString((long)v):Double.toString(v);}
    void refresh(Map<EntryId,String> labels){names=labels;title.setText("场景对象   "+list.getModel().getSize());list.repaint();}
    void select(int index){
        if(index<0)list.clearSelection();
        else {list.setSelectedIndex(index);list.ensureIndexIsVisible(index);}
    }
}
