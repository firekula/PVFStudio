package studio.pvf.intellij;

import studio.pvf.preview.GameScript;
import javax.swing.*;
import java.awt.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Portraits, movement and spoken lines from the NPC document and its actual string catalog. */
final class NpcProfile {
    private final ActorDesignPanel owner;
    private final JPanel faces=new JPanel(new GridLayout(1,0,8,0));
    private final JPanel voice=new JPanel(new BorderLayout(0,6));
    final NpcLinks relations=new NpcLinks();
    private final JTabbedPane pages=new JTabbedPane();
    private final JButton motion=new JButton("场景动作",EditorStyle.symbol("film"));
    private final JButton open=new JButton("编辑动画",EditorStyle.symbol("link"));
    private final JPanel actions=new JPanel(new BorderLayout());
    private final JLabel count=new JLabel();
    private final JPanel rows=new JPanel();
    private final JScrollPane scroll=new JScrollPane(rows);
    private final ButtonGroup selection=new ButtonGroup();
    private StudioThumbnails images;
    private ActorText words=ActorText.EMPTY;
    private BiConsumer<String,Integer> inspect=(p,i)->{};
    private Consumer<String> edit=p->{};
    private Consumer<ActorText.Line> locate=line->{};

    NpcProfile(ActorDesignPanel owner,JCheckBox invisible){
        this.owner=owner;
        faces.setOpaque(false);faces.setBorder(BorderFactory.createEmptyBorder(2,0,5,0));
        var buttons=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
        buttons.setOpaque(false);buttons.add(motion);buttons.add(open);
        motion.setName("npc-motion");open.setName("npc-edit-motion");
        EditorStyle.button(motion,EditorStyle.Tone.ACCENT);EditorStyle.button(open,EditorStyle.Tone.QUIET);
        motion.addActionListener(e->{
            if(!owner.finishEditing())return;
            selection.clearSelection();inspect.accept(words.motion(),-1);
        });
        open.addActionListener(e->{if(owner.finishEditing())edit.accept(words.motion());});
        motion.setEnabled(false);open.setEnabled(false);
        invisible.setOpaque(false);invisible.setForeground(EditorStyle.muted());
        invisible.setText("交互时隐藏");
        actions.setOpaque(false);actions.add(buttons);actions.add(invisible,BorderLayout.EAST);
        owner.overview.add(faces);owner.overview.add(actions,BorderLayout.SOUTH);
        pages.setName("npc-pages");EditorStyle.tabs(pages);
        voice.setBorder(BorderFactory.createEmptyBorder(13,12,8,10));voice.setBackground(EditorStyle.surface());
        count.setForeground(EditorStyle.muted());count.setName("npc-line-count");voice.add(count,BorderLayout.NORTH);
        scroll.getVerticalScrollBar().setUnitIncrement(20);
        rows.setLayout(new BoxLayout(rows,BoxLayout.Y_AXIS));rows.setBackground(EditorStyle.surface());
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(null);scroll.getViewport().setBackground(EditorStyle.surface());voice.add(scroll);
        pages.addChangeListener(e->{
            if(pages.getSelectedIndex()>0&&!owner.finishEditing())pages.setSelectedIndex(0);
        });
    }
    JComponent pages(){
        if(pages.getTabCount()==0){
            pages.addTab("外观与属性",owner);pages.addTab("对白",voice);pages.addTab("任务与服务",relations);
        }
        return pages;
    }
    void connect(StudioThumbnails images,BiConsumer<String,Integer> inspect,Consumer<String> edit,Consumer<ActorText.Line> locate){
        this.images=images;this.inspect=inspect;this.edit=edit;this.locate=locate;
        faces.repaint();
    }
    void reset(){
        for(var c:faces.getComponents())selection.remove((AbstractButton)c);
        faces.removeAll();faces.setVisible(false);words=ActorText.EMPTY;
        motion.setEnabled(false);open.setEnabled(false);rows.removeAll();count.setText("正在读取对白…");
    }
    void add(String label,String path,String number,int row){
        int index=GameScript.integer(number,-1);
        var button=new Portrait(label,path,index);
        button.setName("npc-portrait-"+faces.getComponentCount());
        button.getAccessibleContext().setAccessibleName(label+" "+number);
        button.setToolTipText(path+"   #"+number+"  ·  查看图像并定位属性");
        button.addActionListener(e->{
            if(!owner.finishEditing())return;
            button.setSelected(true);owner.revealProperty(row);
            if(index>=0)inspect.accept(path,index);
        });
        selection.add(button);faces.add(button);faces.setVisible(true);
    }
    void show(ActorText data){
        words=data;
        boolean animated=!data.motion().isBlank();
        motion.setEnabled(animated);open.setEnabled(animated);
        motion.setToolTipText(data.motion());open.setToolTipText(data.motion());
        rows.removeAll();
        count.setText(data.lines().isEmpty()?"没有配置对白":data.lines().size()+" 段对白   ·   词典原文可能由多处引用");
        if(pages.getTabCount()>1)pages.setTitleAt(1,data.lines().isEmpty()?"对白":"对白   "+data.lines().size());
        int number=0;
        for(var line:data.lines()){
            var card=new JPanel(new BorderLayout(0,5)){
                @Override public Dimension getMaximumSize(){return new Dimension(Integer.MAX_VALUE,getPreferredSize().height);}
            };
            card.setBackground(EditorStyle.rail());card.setBorder(BorderFactory.createEmptyBorder(7,13,13,10));
            var heading=new JPanel(new BorderLayout(6,0));heading.setOpaque(false);
            var title=new JLabel(line.title());title.setFont(title.getFont().deriveFont(Font.BOLD,13f));title.setForeground(EditorStyle.jade());
            heading.add(title);
            var view=new JButton(line.dictionary().isEmpty()?"定位引用":"编辑原文",EditorStyle.symbol("link"));
            view.setName("npc-source-"+number);
            view.setToolTipText(line.dictionary().isEmpty()?"查看 NPC 中的原始字段":line.dictionary()+"   "+line.key());
            EditorStyle.button(view,EditorStyle.Tone.QUIET);
            view.addActionListener(e->{if(words==data&&owner.finishEditing())locate.accept(line);});
            heading.add(view,BorderLayout.EAST);card.add(heading,BorderLayout.NORTH);
            var body=new JTextArea(line.text()){
                @Override public Dimension getPreferredSize(){
                    int width=scroll.getViewport().getWidth()-32;
                    if(width<80)width=340;
                    if(getWidth()!=width)setSize(width,Short.MAX_VALUE);
                    return new Dimension(48,super.getPreferredSize().height);
                }
            };
            body.setName("npc-line-"+number++);
            body.setFont(title.getFont().deriveFont(Font.PLAIN,14f));body.setForeground(EditorStyle.ink());
            body.setLineWrap(true);body.setWrapStyleWord(true);body.setEditable(false);body.setOpaque(false);
            body.setBorder(null);card.add(body);rows.add(card);rows.add(Box.createVerticalStrut(9));
        }
        rows.revalidate();rows.repaint();owner.values().repaint();
    }

    private final class Portrait extends JButton {
        private final String caption,path;
        private final int index;
        Portrait(String caption,String path,int index){
            this.caption=caption;this.path=path;this.index=index;
            EditorStyle.button(this,EditorStyle.Tone.NORMAL);setPreferredSize(new Dimension(108,82));
            setBackground(EditorStyle.rail());setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);
            var g=(Graphics2D)graphics.create();
            try{
                int w=getWidth(),h=getHeight();
                boolean stacked=w<135;
                var result=images==null?null:images.image(path,index,stacked?50:60);
                int cx=stacked?w/2:40,cy=stacked?h/2-10:h/2;
                if(result!=null&&result.icon()!=null){
                    Icon image=result.icon();image.paintIcon(this,g,cx-image.getIconWidth()/2,cy-image.getIconHeight()/2);
                }else{
                    String hint=result==null?"未载入贴图":result.note();
                    g.setColor(EditorStyle.muted());g.setFont(getFont().deriveFont(10f));
                    g.drawString(hint,cx-g.getFontMetrics().stringWidth(hint)/2,cy+4);
                }
                g.setColor(isSelected()?EditorStyle.jade():EditorStyle.ink());
                g.setFont(getFont().deriveFont(Font.BOLD,12f));
                if(stacked){
                    String text=caption+"  #"+index;
                    if(g.getFontMetrics().stringWidth(text)>w-6)text=caption;
                    g.drawString(text,Math.max(3,(w-g.getFontMetrics().stringWidth(text))/2),h-7);
                }else{
                    g.drawString(caption,77,h/2-4);
                    g.setFont(getFont().deriveFont(12f));g.setColor(EditorStyle.muted());
                    g.drawString("#"+index,77,h/2+15);
                }
            }finally{g.dispose();}
        }
    }
}
