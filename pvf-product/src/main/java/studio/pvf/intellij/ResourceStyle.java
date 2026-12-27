package studio.pvf.intellij;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.util.function.BiFunction;

/** Shared spacing and editable-value treatment for the desktop resource views. */
final class ResourceStyle {
    private ResourceStyle(){}

    static void apply(JComponent component){
        if(Boolean.TRUE.equals(component.getClientProperty("studio.resourceStyle")))return;
        component.putClientProperty("studio.resourceStyle",true);
        if(component.getBorder() instanceof javax.swing.border.TitledBorder section){
            section.setTitleColor(EditorStyle.muted());
            section.setBorder(BorderFactory.createMatteBorder(1,0,0,0,EditorStyle.border()));
        }
        if(component instanceof JTable table){
            formatTable(table);
        }else if(component instanceof JList<?> list){
            list.setSelectionBackground(EditorStyle.selected());list.setSelectionForeground(EditorStyle.jade());
            list.setBackground(EditorStyle.rail());list.setForeground(EditorStyle.ink());
            if(list.getFixedCellHeight()<0 && list.getCellRenderer() instanceof DefaultListCellRenderer)
                list.setFixedCellHeight(Math.max(28,list.getFontMetrics(list.getFont()).getHeight()+9));
        }else if(component instanceof JScrollPane pane){
            if(!(pane.getBorder() instanceof javax.swing.border.TitledBorder))pane.setBorder(null);
            pane.setViewportBorder(null);pane.getViewport().setBackground(EditorStyle.surface());
            if(pane.getViewport().getView() instanceof JComponent view)apply(view);
        }else if(component instanceof JPanel || component instanceof JSplitPane || component instanceof JTabbedPane){
            if(component.getBackground()==null || component.getBackground() instanceof javax.swing.plaf.UIResource ||
                    component.getBackground().equals(UIManager.getColor("Panel.background")))component.setBackground(EditorStyle.surface());
            if(component instanceof JSplitPane split){
                double weight=split.getResizeWeight();int position=split.getDividerLocation();
                EditorStyle.divider(split);split.setResizeWeight(weight);
                if(position>0)split.setDividerLocation(position);
                if(split.getLeftComponent() instanceof JComponent part)apply(part);
                if(split.getRightComponent() instanceof JComponent part)apply(part);
                return;
            }
            if(component instanceof JTabbedPane tabs && tabs.getTabPlacement()==SwingConstants.TOP
                    && tabs.getTabLayoutPolicy()==JTabbedPane.WRAP_TAB_LAYOUT)EditorStyle.tabs(tabs);
            for(Component child:component.getComponents())if(child instanceof JComponent item)apply(item);
        }else if(component.getClass()==JButton.class || component.getClass()==JToggleButton.class){
            var button=(AbstractButton)component;
            if(!Boolean.TRUE.equals(button.getClientProperty("studio.styledButton")))
                EditorStyle.button(button,button.getText()!=null && button.getText().startsWith("删除")
                        ?EditorStyle.Tone.DELETE:EditorStyle.Tone.NORMAL);
        }else if(component instanceof JTextArea text && !text.isEditable()){
            text.setBackground(EditorStyle.rail());text.setForeground(EditorStyle.ink());
        }else if(component instanceof JCheckBox check){
            check.setOpaque(false);check.setForeground(EditorStyle.muted());
        }else if(component instanceof JSlider slider && !slider.getPaintLabels() && !slider.getPaintTicks()
                && slider.getOrientation()==JSlider.HORIZONTAL)EditorStyle.slider(slider);
    }

    private static void formatTable(JTable table){
        table.setBackground(EditorStyle.surface());table.setForeground(EditorStyle.ink());
        table.setGridColor(new Color(123,145,169,42));table.setShowVerticalLines(false);
        table.setSelectionBackground(EditorStyle.selected());table.setSelectionForeground(EditorStyle.ink());
        table.setIntercellSpacing(new Dimension(6,1));table.setFillsViewportHeight(true);
        table.setRowHeight(Math.max(table.getRowHeight(),32));
        table.setFont(table.getFont().deriveFont(13f));
        if(table.getTableHeader()==null)return;
        var header=table.getTableHeader();
        header.setBackground(EditorStyle.rail());header.setForeground(EditorStyle.muted());
        header.setPreferredSize(new Dimension(60,31));
        if(table.getRowSorter()==null){
            header.setDefaultRenderer(new DefaultTableCellRenderer(){
                @Override public Component getTableCellRendererComponent(JTable t,Object value,boolean selected,boolean focus,int row,int column){
                    super.getTableCellRendererComponent(t,value,selected,focus,row,column);
                    setBorder(BorderFactory.createEmptyBorder(6,7,6,2));
                    setBackground(EditorStyle.rail());setForeground(EditorStyle.muted());
                    return this;
                }
            });
        }
    }

    static void values(JTable table,BiFunction<Integer,Integer,String> display){
        table.setDefaultRenderer(Object.class,new DefaultTableCellRenderer(){
            private boolean editable,active;
            {putClientProperty("html.disable",true);}
            @Override public Component getTableCellRendererComponent(JTable t,Object value,boolean selected,boolean focus,int row,int col){
                super.getTableCellRendererComponent(t,value,selected,focus,row,col);
                editable=t.isCellEditable(row,col);active=focus;
                setOpaque(false);
                setText(display.apply(row,col));
                setForeground(editable?EditorStyle.ink():col==0?EditorStyle.jade():EditorStyle.muted());
                setBorder(BorderFactory.createEmptyBorder(2,editable?10:5,2,4));
                setFont(t.getFont().deriveFont(editable||col==0?Font.BOLD:Font.PLAIN));
                setToolTipText(String.valueOf(value));
                return this;
            }
            @Override protected void paintComponent(Graphics graphics){
                Graphics2D g=(Graphics2D)graphics.create();
                try{
                    g.setColor(getBackground());g.fillRect(0,0,getWidth(),getHeight());
                    if(editable){
                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                        g.setColor(EditorStyle.dark()?new Color(47,57,69):Color.WHITE);g.fillRoundRect(1,3,getWidth()-3,getHeight()-6,8,8);
                        g.setColor(active?EditorStyle.jade():EditorStyle.border());g.drawRoundRect(1,3,getWidth()-4,getHeight()-7,8,8);
                    }
                    super.paintComponent(g);
                }finally{g.dispose();}
            }
        });
    }
}
