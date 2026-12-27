package studio.pvf.intellij;

import javax.swing.*;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicSliderUI;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.geom.Path2D;
import java.util.Objects;

/** Product surfaces only. Native editor, platform and dialog defaults remain untouched. */
final class EditorStyle {
    private EditorStyle(){}
    enum Tone { QUIET, NORMAL, ACCENT, PRIMARY, DELETE }
    static boolean dark(){
        Color background=UIManager.getColor("Panel.background");
        return background!=null&&background.getRed()+background.getGreen()+background.getBlue()<400;
    }
    static Color muted(){return dark()?new Color(166,183,199):new Color(76,92,104);}
    static Color jade(){return dark()?new Color(99,229,189):new Color(0,110,85);}
    static Color ink(){return dark()?new Color(226,234,244):new Color(34,49,61);}
    static Color surface(){return dark()?new Color(32,38,46):new Color(248,250,252);}
    static Color chrome(){return dark()?new Color(23,28,34):new Color(255,255,255);}
    static Color rail(){return dark()?new Color(27,33,39):new Color(239,244,248);}
    static Color raised(){return dark()?new Color(40,49,60):new Color(232,239,245);}
    static Color selected(){return dark()?new Color(33,60,57):new Color(214,242,234);}
    static void surfacePanels(JPanel root){
        root.setBackground(surface());
        for(Component c:root.getComponents())if(c.getClass()==JPanel.class)surfacePanels((JPanel)c);
    }
    static Color amber(){return dark()?new Color(248,190,108):new Color(144,79,13);}
    static void tabs(JTabbedPane pane){
        pane.setBackground(surface());pane.setForeground(muted());
        pane.setUI(new javax.swing.plaf.basic.BasicTabbedPaneUI(){
            @Override protected void installDefaults(){
                super.installDefaults();
                tabInsets=new Insets(9,10,9,10);tabAreaInsets=new Insets(0,4,0,0);
                selectedTabPadInsets=new Insets(0,0,0,0);contentBorderInsets=new Insets(1,0,0,0);
            }
            @Override protected void paintTabBackground(Graphics g,int placement,int index,int x,int y,int w,int h,boolean active){
                g.setColor(active?surface():rail());g.fillRect(x,y,w,h);
            }
            @Override protected void paintTabBorder(Graphics g,int placement,int index,int x,int y,int w,int h,boolean active){
                if(active){g.setColor(jade());g.fillRect(x+6,y+h-2,w-12,2);}
            }
            @Override protected void paintText(Graphics g,int placement,Font font,FontMetrics metrics,int index,String title,Rectangle box,boolean active){
                g.setColor(active?jade():muted());g.setFont(font);g.drawString(title,box.x,box.y+metrics.getAscent());
            }
            @Override protected void paintContentBorder(Graphics g,int placement,int selected){
                g.setColor(border());g.drawLine(0,calculateTabAreaHeight(placement,runCount,maxTabHeight),tabPane.getWidth(),calculateTabAreaHeight(placement,runCount,maxTabHeight));
            }
        });
    }
    static Color border(){return dark()?new Color(57,70,83):new Color(199,210,218);}
    static void divider(JSplitPane split){
        split.setUI(new javax.swing.plaf.basic.BasicSplitPaneUI(){
            @Override public javax.swing.plaf.basic.BasicSplitPaneDivider createDefaultDivider(){
                return new javax.swing.plaf.basic.BasicSplitPaneDivider(this){
                    @Override public void paint(Graphics graphics){
                        graphics.setColor(surface());graphics.fillRect(0,0,getWidth(),getHeight());
                        graphics.setColor(EditorStyle.border());
                        if(split.getOrientation()==JSplitPane.HORIZONTAL_SPLIT)graphics.drawLine(0,0,0,getHeight());
                        else graphics.drawLine(0,0,getWidth(),0);
                    }
                };
            }
        });
        split.setBorder(null);split.setDividerSize(5);split.setContinuousLayout(true);
    }
    static void button(AbstractButton button,Tone tone){
        button.putClientProperty("studio.styledButton",true);
        button.setUI(new Control(tone));
        button.setFocusPainted(false);button.setOpaque(false);button.setContentAreaFilled(false);
        button.setRolloverEnabled(true);button.setIconTextGap(5);
        button.setBorder(BorderFactory.createEmptyBorder(6,10,6,10));
        if(tone==Tone.PRIMARY||tone==Tone.ACCENT)button.setFont(button.getFont().deriveFont(Font.BOLD));
        button.putClientProperty("html.disable",true);
        Runnable sync=()->button.setForeground(!button.isEnabled()?muted():button.isSelected()?jade():switch(tone){
            case PRIMARY -> new Color(12,42,39);
            case ACCENT -> jade();
            case QUIET -> muted();
            case DELETE -> dark()?new Color(255,160,151):new Color(166,49,43);
            default -> ink();
        });
        button.addChangeListener(e->sync.run());sync.run();
    }
    private static final class Control extends BasicButtonUI {
        final Tone tone;
        Control(Tone tone){this.tone=tone;}
        @Override public void update(Graphics graphics,JComponent c){
            AbstractButton b=(AbstractButton)c;
            Graphics2D g=(Graphics2D)graphics.create();
            try{
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                if(!b.isEnabled())g.setComposite(AlphaComposite.SrcOver.derive(.50f));
                var model=b.getModel();
                boolean active=model.isSelected()||model.isPressed(),hover=model.isRollover();
                int w=c.getWidth()-1,h=c.getHeight()-1;
                Color bg=tone==Tone.PRIMARY?new Color(92,221,177):active||tone==Tone.ACCENT
                        ?(dark()?new Color(31,69,63):new Color(218,245,235))
                        :tone==Tone.QUIET?null:surface();
                if(bg!=null){g.setColor(bg);g.fillRoundRect(0,0,w,h,9,9);}
                if(hover){g.setColor(new Color(87,190,163,36));g.fillRoundRect(0,0,w,h,9,9);}
                if(tone!=Tone.QUIET||active||b.hasFocus()){
                    g.setColor(b.hasFocus()||hover||active?jade():tone==Tone.PRIMARY?new Color(92,221,177):border());
                    g.drawRoundRect(0,0,w,h,9,9);
                }
                paint(g,b);
            }finally{g.dispose();}
        }
    }
    static void slider(JSlider slider){
        slider.setUI(new BasicSliderUI(slider){
            @Override protected Dimension getThumbSize(){return new Dimension(13,14);}
            @Override public void paintTrack(Graphics graphics){
                Graphics2D g=(Graphics2D)graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                int top=trackRect.y+trackRect.height/2-2;
                g.setColor(border());g.fillRoundRect(trackRect.x,top,trackRect.width,5,5,5);
                g.setColor(jade());g.fillRoundRect(trackRect.x,top,Math.max(0,thumbRect.x-trackRect.x+6),5,5,5);g.dispose();
            }
            @Override public void paintThumb(Graphics graphics){
                Graphics2D g=(Graphics2D)graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(slider.isEnabled()?jade():muted());g.fillOval(thumbRect.x,thumbRect.y+1,12,12);
                if(slider.hasFocus()){g.setColor(ink());g.drawOval(thumbRect.x,thumbRect.y+1,12,12);}g.dispose();
            }
        });
        slider.setOpaque(false);
    }
    static Icon symbol(String type) {
        return new Icon(){
            public int getIconWidth(){return 16;}
            public int getIconHeight(){return 16;}
            public void paintIcon(Component c,Graphics graphics,int x,int y){
                Graphics2D g=(Graphics2D)graphics.create();
                try {
                    g.translate(x,y);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setStroke(new BasicStroke(1.5f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                    g.setColor(c.getForeground());
                    switch(type){
                        case "undo","redo" -> {
                            if(type.equals("redo")){g.translate(16,0);g.scale(-1,1);}
                            g.drawLine(2,6,6,2);g.drawLine(2,6,6,10);g.drawLine(2,6,10,6);
                            g.drawArc(7,6,7,7,90,-180);g.drawLine(8,13,11,13);
                        }
                        case "search" -> {g.drawOval(2,2,9,9);g.drawLine(10,10,14,14);}
                        case "folder" -> {
                            g.drawRoundRect(1,5,14,8,2,2);g.drawLine(1,6,1,3);g.drawLine(1,3,6,3);g.drawLine(6,3,8,5);
                        }
                        case "link" -> {
                            g.rotate(-Math.PI/4,8,8);g.drawRoundRect(0,5,9,6,6,6);g.drawRoundRect(7,5,9,6,6,6);
                        }
                        case "back" -> {g.drawLine(2,8,14,8);g.drawLine(2,8,7,3);g.drawLine(2,8,7,13);}
                        case "forward" -> {g.drawLine(2,8,14,8);g.drawLine(14,8,9,3);g.drawLine(14,8,9,13);}
                        case "check" -> {g.drawLine(2,8,6,12);g.drawLine(6,12,14,3);}
                        case "close" -> {g.drawLine(4,4,12,12);g.drawLine(12,4,4,12);}
                        case "copy" -> {g.drawRoundRect(2,2,9,9,2,2);g.drawRoundRect(5,5,9,9,2,2);}
                        case "plus" -> {g.drawLine(2,8,14,8);g.drawLine(8,2,8,14);}
                        case "delete" -> {g.drawLine(2,4,14,4);g.drawRoundRect(4,4,8,10,2,2);g.drawLine(6,2,10,2);g.drawLine(7,7,7,11);g.drawLine(9,7,9,11);}
                        case "save" -> {
                            g.drawRoundRect(2,2,12,12,3,3);g.drawRect(5,2,5,4);g.drawRoundRect(5,9,6,5,2,2);
                        }
                        case "export" -> {
                            g.drawLine(8,2,8,10);g.drawLine(4,6,8,2);g.drawLine(12,6,8,2);
                            g.drawLine(2,10,2,14);g.drawLine(2,14,14,14);g.drawLine(14,10,14,14);
                        }
                        case "expand" -> {
                            for(int dx:new int[]{-1,1})for(int dy:new int[]{-1,1}){
                                g.drawLine(8+dx*6,8+dy*6,8+dx*2,8+dy*6);
                                g.drawLine(8+dx*6,8+dy*6,8+dx*6,8+dy*2);
                            }
                        }
                        case "grid" -> {for(int i:new int[]{2,9})for(int j:new int[]{2,9})g.drawRoundRect(i,j,5,5,1,1);}
                        case "eye" -> {
                            Path2D eye=new Path2D.Double();eye.moveTo(1,8);eye.quadTo(8,-2,15,8);eye.quadTo(8,18,1,8);
                            g.draw(eye);g.drawOval(6,6,4,4);
                        }
                        case "film" -> {
                            g.drawRoundRect(1,2,14,12,2,2);g.drawLine(5,2,5,14);g.drawLine(11,2,11,14);
                            for(int n:new int[]{6,10}){g.drawLine(1,n,5,n);g.drawLine(11,n,15,n);}
                        }
                        case "play" -> {
                            if(c instanceof AbstractButton b&&b.getText().equals("暂停")){
                                g.fillRoundRect(4,3,3,10,1,1);g.fillRoundRect(10,3,3,10,1,1);
                            }else g.fillPolygon(new int[]{4,4,13},new int[]{2,14,8},3);
                        }
                        case "lock" -> {g.drawArc(5,1,6,9,0,180);g.drawRoundRect(3,6,10,8,2,2);g.drawLine(8,9,8,11);}
                        default -> throw new IllegalArgumentException(type);
                    }
                }finally{g.dispose();}
            }
        };
    }

    static void fields(JTable table,java.util.function.IntPredicate changed,java.util.function.UnaryOperator<String> display){
        table.setDefaultRenderer(String.class,new DefaultTableCellRenderer(){
            private boolean input,focus;
            {putClientProperty("html.disable",true);}
            @Override public Component getTableCellRendererComponent(JTable t,Object v,boolean selected,boolean focused,int row,int col){
                super.getTableCellRendererComponent(t,v,selected,focused,row,col);
                boolean repeated=col==0&&row>0&&Objects.equals(v,t.getValueAt(row-1,0));
                if(repeated&&!selected)setText("");
                input=col==2&&t.isCellEditable(row,col);focus=focused;
                setBorder(BorderFactory.createEmptyBorder(2,input?11:6,2,5));
                setOpaque(false);
                setForeground(selected?t.getSelectionForeground():col==0?jade():col==1?ink():muted());
                if(input)setForeground(changed.test(row)?jade():ink());
                if(col==2 && v!=null)setText(display.apply(v.toString()));
                setFont(t.getFont().deriveFont(col==0||input?Font.BOLD:Font.PLAIN));
                setToolTipText(v==null?null:v.toString());
                return this;
            }
            @Override protected void paintComponent(Graphics graphics){
                Graphics2D g=(Graphics2D)graphics.create();
                try{
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setColor(getBackground());g.fillRect(0,0,getWidth(),getHeight());
                    if(input){
                        g.setColor(dark()?new Color(47,57,69):Color.WHITE);g.fillRoundRect(2,3,getWidth()-4,getHeight()-6,8,8);
                        g.setColor(focus?jade():border());g.drawRoundRect(2,3,getWidth()-5,getHeight()-7,8,8);
                    }
                    super.paintComponent(g);
                }finally{g.dispose();}
            }
        });
    }
}
