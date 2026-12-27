package studio.pvf.intellij;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import static studio.pvf.intellij.StudioContents.Kind;

final class StudioLanding extends JPanel {
    private final Map<Kind,JButton> shortcuts=new EnumMap<>(Kind.class);
    private final JButton open=new JButton("打开 PVF 文件");
    private final JPanel choices=new JPanel();
    private final JLabel title=new JLabel(),hint=new JLabel();
    private final Consumer<Path> pick;
    private final Consumer<Kind> select;

    private Path archive;
    private List<Path> recent=List.of();
    private boolean enabled=true;
    StudioLanding(Runnable choose,Consumer<Path> pick,Consumer<Kind> select){
        super(new GridBagLayout());this.pick=pick;this.select=select;
        setName("studio-landing");setBackground(EditorStyle.surface());setMinimumSize(new Dimension(0,0));
        var column=new JPanel(new GridBagLayout());column.setOpaque(false);
        var c=new GridBagConstraints();c.gridx=0;c.gridy=0;c.weightx=1;c.fill=GridBagConstraints.HORIZONTAL;
        c.insets=new Insets(0,0,10,0);
        title.setName("studio-home-title");title.putClientProperty("html.disable",true);
        title.setFont(title.getFont().deriveFont(Font.BOLD,27f));title.setForeground(EditorStyle.ink());title.setIcon(StudioArt.brand(43));title.setIconTextGap(16);
        column.add(title,c);c.gridy++;
        hint.setForeground(EditorStyle.muted());hint.setFont(hint.getFont().deriveFont(14f));column.add(hint,c);c.gridy++;
        choices.setOpaque(false);c.insets=new Insets(16,0,14,0);column.add(choices,c);c.gridy++;
        var actions=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));actions.setOpaque(false);
        open.setName("studio-open");EditorStyle.button(open,EditorStyle.Tone.PRIMARY);open.setIcon(EditorStyle.symbol("folder"));
        open.setBorder(BorderFactory.createEmptyBorder(10,17,10,17));open.addActionListener(e->choose.run());
        var key=new JLabel("    Ctrl+O");key.setForeground(EditorStyle.muted());actions.add(open);actions.add(key);
        c.insets=new Insets(10,0,0,0);column.add(actions,c);
        var center=new JPanel(new BorderLayout()){
            @Override public Dimension getPreferredSize(){
                return new Dimension(Math.min(560,Math.max(330,StudioLanding.this.getWidth()-72)),super.getPreferredSize().height);
            }
        };
        center.setOpaque(false);center.add(column);
        add(center);
        update(null,Map.of());
    }
    void recent(List<Path> values){recent=List.copyOf(values);if(archive==null)update(null,Map.of());}
    void enabled(boolean available){
        enabled=available;open.setEnabled(enabled);
        for(Component b:choices.getComponents())if(b instanceof JButton)
            b.setEnabled(enabled&&!Boolean.TRUE.equals(((JButton)b).getClientProperty("empty")));
    }
    void setArtwork(Map<Kind,Icon> icons){
        shortcuts.forEach((kind,button)->button.setIcon(icons.get(kind)));
    }
    void update(Path source,Map<Kind,Integer> counts){
        archive=source;choices.removeAll();shortcuts.clear();
        if(archive==null){
            title.setText("PVF Studio  V2.10");hint.setText("在画布上编辑房间，查看装备和技能的动作效果。");
            open.setText("打开 PVF 文件");choices.setLayout(new GridLayout(0,1,0,7));
            String text=recent.isEmpty()?"原包只读，编辑会保存在独立草稿中。":"最近打开";
            var label=new JLabel(text);label.setForeground(EditorStyle.muted());choices.add(label);
            for(Path path:recent.stream().limit(4).toList()){
                var action=new JButton(path.getFileName()+"    "+path.getParent(),EditorStyle.symbol("folder"));
                EditorStyle.button(action,EditorStyle.Tone.NORMAL);
                action.setHorizontalAlignment(SwingConstants.LEFT);action.setToolTipText(path.toString());
                action.addActionListener(e->pick.accept(path));choices.add(action);
            }
        }else{
            title.setText(archive.getFileName().toString());title.setToolTipText(archive.toString());
            open.setText("切换 PVF 文件");choices.setLayout(new GridLayout(0,2,12,8));
            hint.setText(counts.isEmpty()?"从左侧文件页打开配置，或按 Ctrl+P 查找路径。":"选择分类浏览内容，或在左侧搜索名称和编号。");
            for(Kind k:StudioContents.SHORTCUTS){
                int n=counts.getOrDefault(k,0);
                var b=new JButton(k.title+"     "+n);b.setName("studio-browse-"+k.name().toLowerCase(Locale.ROOT));
                shortcuts.put(k,b);
                EditorStyle.button(b,EditorStyle.Tone.NORMAL);b.setFont(b.getFont().deriveFont(Font.BOLD,15f));
                b.setHorizontalAlignment(SwingConstants.LEFT);b.setIconTextGap(15);
                b.setPreferredSize(new Dimension(165,56));
                b.setBorder(BorderFactory.createEmptyBorder(7,18,7,18));
                b.addActionListener(e->select.accept(k));b.putClientProperty("empty",n==0);choices.add(b);
            }
        }
        enabled(enabled);revalidate();repaint();
    }
    @Override protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();
        int w=getWidth(),h=getHeight();
        g.setPaint(new GradientPaint(w*.3f,h*.3f,EditorStyle.surface(),w,0,EditorStyle.selected()));
        g.fillRect(0,0,w,h);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(83,180,163,29));
        for(int i=0;i<12;i++){
            int offset=i*23;
            g.drawOval(w-320-offset,-200-offset,490+offset*2,390+offset*2);
            g.drawOval(-400-offset,h-130-offset,560+offset*2,300+offset*2);
        }
        g.dispose();
    }
}
