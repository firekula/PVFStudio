package studio.pvf.intellij;

import javax.swing.*;
import java.awt.*;
import java.util.EnumMap;
import java.util.function.BooleanSupplier;

/** Stable tab identity; switching never creates, disposes or edits a code editor. */
final class VisualEditorSurface extends JPanel {
    enum Mode { CODE, SPLIT, DESIGN }
    private final JComponent code;
    private JComponent visual;
    private final JPanel body = new JPanel(new BorderLayout());
    private final JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT,4,2));
    private final JLabel heading=new JLabel();
    private final JLabel emblem=new JLabel(),metadata=new JLabel(),flag=new JLabel();
    private final JPanel identity=new JPanel(new BorderLayout(11,0));
    private String location="";
    private StudioContents.Item item;
    private final JPanel toolbar=new JPanel(new BorderLayout(8,0));
    private final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
    private final EnumMap<Mode, JToggleButton> buttons = new EnumMap<>(Mode.class);
    private final Runnable changed;
    private Mode mode = Mode.CODE;
    private double ratio = .5;
    private boolean pendingDivider;
    private BooleanSupplier beforeModeChange = () -> true;
    VisualEditorSurface(JComponent code, JComponent visual, Runnable changed) {
        super(new BorderLayout()); this.code = code; this.visual = visual; this.changed = changed;
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 2)); bar.setName("scene-view-toolbar");
        ButtonGroup group = new ButtonGroup(); String[] titles = {"代码", "分屏", "设计"};
        for (Mode item : new Mode[]{Mode.DESIGN,Mode.SPLIT,Mode.CODE}) {
            JToggleButton button = new JToggleButton(titles[item.ordinal()]); button.setName("scene-mode-" + item.name().toLowerCase());
            group.add(button); bar.add(button); buttons.put(item, button); button.addActionListener(e -> setMode(item));
        }
        EditorStyle.divider(split);split.setResizeWeight(.5);
        split.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, e -> {
            if (mode == Mode.SPLIT && split.isShowing() && split.getWidth() > 0) {
                ratio = Math.clamp((double)split.getDividerLocation() / split.getWidth(), .1, .9);split.setResizeWeight(ratio); changed.run();
            }
        });
        heading.setVisible(false);heading.setName("studio-content-title");heading.putClientProperty("html.disable",true);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD,19f));heading.setForeground(EditorStyle.ink());
        metadata.setName("studio-metadata");metadata.setForeground(EditorStyle.muted());metadata.putClientProperty("html.disable",true);
        flag.setName("studio-draft-state");flag.setForeground(EditorStyle.muted());
        var captions=new JPanel(new BorderLayout(2,4));captions.setOpaque(false);captions.add(heading);captions.add(metadata,BorderLayout.SOUTH);
        identity.setOpaque(false);identity.add(emblem,BorderLayout.WEST);identity.add(captions);identity.setVisible(false);
        var controls=new JPanel(new FlowLayout(FlowLayout.RIGHT,5,4));controls.setOpaque(false);
        controls.add(flag);controls.add(tools);controls.add(bar);bar.setOpaque(false);tools.setOpaque(false);
        toolbar.add(identity);toolbar.add(controls,BorderLayout.EAST);toolbar.setBackground(EditorStyle.surface());
        for(var b:buttons.values())EditorStyle.button(b,EditorStyle.Tone.QUIET);
        body.setBackground(EditorStyle.surface());
        add(toolbar, BorderLayout.NORTH); add(body); setMode(Mode.CODE);
    }
    void identify(String title,String path,Icon icon){
        identify(title,path,icon,EditorStyle.ink());
    }
    void identify(String title,String path,Icon icon,Color color){
        heading.setForeground(color);
        location=path;String text=StudioContents.readable(title,path);
        heading.setText(text);heading.setToolTipText(path);heading.setVisible(true);
        emblem.setIcon(icon);
        emblem.setToolTipText(path);
        identity.setVisible(true);describe();
        if(Boolean.TRUE.equals(toolbar.getClientProperty("styled")))return;
        toolbar.putClientProperty("styled",true);
        toolbar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,1,0,EditorStyle.border()),
                BorderFactory.createEmptyBorder(8,15,8,10)));
        for(var c:tools.getComponents())if(c instanceof JButton b)EditorStyle.button(b,EditorStyle.Tone.QUIET);
    }
    private void describe(){
        if(location.isEmpty())return;
        var type=StudioContents.Kind.of(location);
        String label=type==null?"资源":type.title;
        if(item!=null&&item.path().equals(location)&&!item.number().isBlank())label+="   /   #"+item.number();
        metadata.setText(label+"   /   "+location);metadata.setToolTipText(location);
    }
    void state(StudioContents.Item entry,boolean unsaved,boolean saved){
        item=entry;
        flag.setText(unsaved?"未保存":saved?"草稿已保存":"与原包一致");
        flag.setIcon(unsaved?null:EditorStyle.symbol("check"));
        flag.setForeground(unsaved?EditorStyle.amber():EditorStyle.muted());
        flag.setBorder(BorderFactory.createEmptyBorder(0,0,0,7));describe();
    }
    JComponent code() { return code; }
    void designTitle(String title) { buttons.get(Mode.DESIGN).setText(title); }
    JComponent visual() { return visual instanceof ResourceWorkspace desk?desk.editor():visual; }
    ResourceWorkspace resourceWorkspace(){return visual instanceof ResourceWorkspace desk?desk:null;}
    Mode mode() { return mode; }
    double ratio() { return ratio; }
    void action(String title,String name,Runnable run) {
        removeAction(name);
        JButton button=new JButton(title); button.setName(name); button.addActionListener(e -> run.run()); tools.add(button); tools.revalidate();
        if(heading.isVisible())EditorStyle.button(button,EditorStyle.Tone.QUIET);
    }
    void removeAction(String name) {
        for(Component c:tools.getComponents())if(name.equals(c.getName()))tools.remove(c);
        tools.revalidate();tools.repaint();
    }
    void setVisual(JComponent component) { visual = component; setMode(mode); }
    void beforeModeChange(BooleanSupplier check) { beforeModeChange = check; }
    void setMode(Mode next) {
        if (next != mode && !beforeModeChange.getAsBoolean()) {
            buttons.get(mode).setSelected(true);
            return;
        }
        mode = next; pendingDivider=next==Mode.SPLIT;split.setResizeWeight(ratio); split.setLeftComponent(null); split.setRightComponent(null); body.removeAll();
        switch (mode) {
            case CODE -> body.add(code);
            case DESIGN -> body.add(visual);
            case SPLIT -> { split.setLeftComponent(code); split.setRightComponent(visual); body.add(split); split.setDividerLocation(ratio); }
        }
        buttons.get(mode).setSelected(true); revalidate(); repaint(); changed.run();
    }
    @Override public void doLayout(){
        int extras=tools.getPreferredSize().width;
        flag.setVisible(getWidth()>=680+extras);
        metadata.setVisible(getWidth()>=510+extras);
        emblem.setVisible(getWidth()>=460+extras);
        super.doLayout();if(mode==Mode.SPLIT&&pendingDivider){body.doLayout();if(split.getWidth()>0){pendingDivider=false;split.setDividerLocation(ratio);}}
    }
    void restore(String value, double splitRatio) {
        ratio = Double.isFinite(splitRatio) ? Math.clamp(splitRatio, .1, .9) : .5;
        try { setMode(Mode.valueOf(value)); } catch (IllegalArgumentException | NullPointerException ignored) { setMode(Mode.CODE); }
    }
    void focusContent() { (mode == Mode.CODE ? code : visual).requestFocusInWindow(); }
}
