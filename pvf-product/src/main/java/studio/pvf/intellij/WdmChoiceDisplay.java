package studio.pvf.intellij;


import javax.swing.*;
import java.awt.*;

/** The numeric identifier stays visible when the table, editor or monitor is narrower than a name. */
final class WdmChoiceDisplay {
    static void install(JComboBox<WdmReferenceCatalog.Option> box){
        box.setRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focus){
                super.getListCellRendererComponent(list,value,index,selected,focus);
                if(value instanceof WdmReferenceCatalog.Option option){
                    int width=index<0?editorTextWidth(box):list.getVisibleRect().width;
                    present(this,option,width);
                }
                return this;
            }
        });
    }
    private static int editorTextWidth(JComboBox<?> box){
        int decorations=box.getInsets().left+box.getInsets().right+8;
        for(var child:box.getComponents())if(child instanceof AbstractButton)decorations+=Math.max(child.getWidth(),child.getPreferredSize().width);
        return Math.max(1,box.getWidth()-decorations);
    }
    static int popupWidth(JComboBox<?> box){
        var metrics=box.getFontMetrics(box.getFont());int widest=box.getWidth();
        for(int i=0;i<box.getItemCount();i++)widest=Math.max(widest,metrics.stringWidth(box.getItemAt(i).toString())+48);
        var device=box.getGraphicsConfiguration();
        if(device==null)return widest;
        var insets=Toolkit.getDefaultToolkit().getScreenInsets(device);
        return Math.min(widest,Math.max(1,device.getBounds().width-insets.left-insets.right-8));
    }
    static void present(JLabel label,WdmReferenceCatalog.Option option,int width){
        var margins=label.getInsets();int space=width-margins.left-margins.right-2;
        var font=label.getFontMetrics(label.getFont());
        String full=option.toString();label.putClientProperty("html.disable",Boolean.TRUE);label.setToolTipText(full);
        if(width<=0 || font.stringWidth(full)<=space){label.setText(full);return;}
        String name=option.name(),tail="…/"+option.id();
        int low=0,high=name.length();
        while(low<high){
            int mid=(low+high+1)>>>1;
            if(font.stringWidth(name.substring(0,mid)+tail)<=space)low=mid;else high=mid-1;
        }
        if(low>0 && Character.isHighSurrogate(name.charAt(low-1)))low--;
        label.setText(name.substring(0,low)+tail);
    }
}
