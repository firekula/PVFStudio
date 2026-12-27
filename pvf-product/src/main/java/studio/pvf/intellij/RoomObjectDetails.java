package studio.pvf.intellij;

import studio.pvf.preview.EntityScript;
import studio.pvf.preview.ScenePreview;
import studio.pvf.sceneedit.MapEntry;
import studio.pvf.sceneedit.SceneCatalog;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.StringJoiner;

/** Inspector for the exact native placement, not just its shared monster/NPC/object definition. */
final class RoomObjectDetails extends JPanel {
    private final JLabel name=label("room-object-name"),identity=label("room-object-id"),picture=new JLabel();
    private final JLabel position=label("room-object-position"),original=label("room-object-original");
    private final JTextArea path=text("room-object-resource"),properties=text("room-object-properties");
    private final JPanel body=new JPanel();

    private final JPanel editor=new JPanel();
    private final JButton jump=new JButton("打开资源");
    private Consumer<String> open=p->{};
    private Runnable onInput=()->{},revert=()->{};
    private java.util.function.BooleanSupplier modified=()->false;
    void onEdit(Runnable change,Runnable reset){onInput=change;revert=reset;}
    boolean dirty(){return modified.getAsBoolean();}
    void onOpen(Consumer<String> action){open=action;}
    boolean hasResource(){return jump.isVisible()&&path.isEnabled();}
    void openResource(){if(hasResource())open.accept(path.getText());}
    void writable(boolean enabled){for(var c:editor.getComponents())if(!(c instanceof JLabel))c.setEnabled(enabled);}
    private void form(MapEntry entry,Map<String,String> staged,Consumer<Map<String,String>> apply){
        editor.removeAll();
        var reads=new java.util.LinkedHashMap<String,java.util.function.Supplier<String>>();
        var baseline=new java.util.LinkedHashMap<String,String>();
        var save=new JButton("应用属性");save.setName("room-property-apply");EditorStyle.button(save,EditorStyle.Tone.ACCENT);
        if(entry!=null)for(String key:List.of("autoLevel","level","facing","monsterType","copyType","randomDrops","fixedDrops","layer")){
            if(!entry.fields().containsKey(key))continue;
            String original=staged.getOrDefault(key,entry.properties().get(key));
            baseline.put(key,original);
            var options=MapEditorPanel.CHOICES.get(key);
            JComponent input;
            if(options!=null){
                var box=new JComboBox<>(options.toArray(String[]::new));
                box.getModel().setSelectedItem(original);box.setRenderer(MapEditorPanel.choiceRenderer(key));
                box.addActionListener(e->onInput.run());
                reads.put(key,()->(String)box.getSelectedItem());input=box;
            }else{
                var text=new JTextField(original);text.addActionListener(e->save.doClick(0));
                text.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
                    public void insertUpdate(javax.swing.event.DocumentEvent e){onInput.run();}
                    public void removeUpdate(javax.swing.event.DocumentEvent e){onInput.run();}
                    public void changedUpdate(javax.swing.event.DocumentEvent e){onInput.run();}
                });
                reads.put(key,()->text.getText().strip());input=text;
            }
            input.setName("room-property-"+key);
            editor.add(new JLabel(MapEditorPanel.propertyLabel(key)));editor.add(input);
        }
        modified=()->reads.entrySet().stream().anyMatch(e->!baseline.get(e.getKey()).equals(e.getValue().get()));
        if(!reads.isEmpty()){
            save.addActionListener(e->{
                var values=new java.util.LinkedHashMap<String,String>();
                reads.forEach((k,get)->values.put(k,get.get()));apply.accept(values);
            });
            var reset=new JButton("还原");reset.setName("room-property-reset");EditorStyle.button(reset,EditorStyle.Tone.QUIET);
            reset.addActionListener(e->revert.run());editor.add(reset);editor.add(save);
        }
        int height=editor.getComponentCount()/2*34;
        editor.setPreferredSize(new Dimension(165,height));editor.setMaximumSize(new Dimension(Integer.MAX_VALUE,height));
        editor.setVisible(height>0);editor.revalidate();editor.repaint();
    }

    RoomObjectDetails(Runnable close) {
        super(new BorderLayout(0,8));
        setName("room-inspector");setPreferredSize(new Dimension(220,240));setMinimumSize(new Dimension(160,80));
        setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,1,0,0,EditorStyle.border()),
                BorderFactory.createEmptyBorder(7,12,7,10)));
        setBackground(EditorStyle.surface());
        var header=new JPanel(new BorderLayout());header.setOpaque(false);
        var title=new JLabel("对象详情");title.setIcon(EditorStyle.symbol("grid"));title.setForeground(EditorStyle.jade());
        title.setFont(title.getFont().deriveFont(Font.BOLD,14f));header.add(title);
        var collapse=new JButton("×");collapse.setName("room-hide-details");collapse.setToolTipText("收起对象详情");
        EditorStyle.button(collapse,EditorStyle.Tone.QUIET);collapse.addActionListener(e->close.run());
        jump.setName("room-open-resource");EditorStyle.button(jump,EditorStyle.Tone.QUIET);
        jump.addActionListener(e->openResource());
        var links=new JPanel(new FlowLayout(FlowLayout.RIGHT,0,0));links.setOpaque(false);
        links.add(jump);links.add(collapse);header.add(links,BorderLayout.EAST);add(header,BorderLayout.NORTH);
        body.setOpaque(false);body.setLayout(new BoxLayout(body,BoxLayout.Y_AXIS));
        var card=new JPanel(new BorderLayout(8,0));card.setOpaque(false);
        var labels=new JPanel(new GridLayout(2,1));labels.setOpaque(false);
        labels.add(name);labels.add(identity);
        name.setFont(title.getFont().deriveFont(15f));identity.setForeground(EditorStyle.muted());
        card.add(picture,BorderLayout.WEST);card.add(labels);card.setMaximumSize(new Dimension(Integer.MAX_VALUE,60));
        card.setPreferredSize(new Dimension(180,54));body.add(card);
        body.add(Box.createVerticalStrut(10));body.add(new JSeparator());body.add(Box.createVerticalStrut(9));
        position.setFont(position.getFont().deriveFont(Font.BOLD,13f));body.add(position);
        original.setForeground(EditorStyle.muted());body.add(Box.createVerticalStrut(3));body.add(original);
        body.add(Box.createVerticalStrut(10));body.add(properties);
        editor.setOpaque(false);editor.setLayout(new GridLayout(0,2,3,3));body.add(editor);
        body.add(Box.createVerticalStrut(9));var source=new JLabel("资源路径");source.setForeground(EditorStyle.muted());
        body.add(source);body.add(Box.createVerticalStrut(3));body.add(path);
        for(var c:body.getComponents())if(c instanceof JComponent j){
            j.setAlignmentX(LEFT_ALIGNMENT);
            if(j instanceof JSeparator)j.setMaximumSize(new Dimension(Integer.MAX_VALUE,1));
        }
        path.setForeground(EditorStyle.jade());
        path.addMouseListener(new java.awt.event.MouseAdapter(){
            @Override public void mouseClicked(java.awt.event.MouseEvent e){
                if(SwingUtilities.isLeftMouseButton(e)&&path.isEnabled()&&path.getSelectedText()==null)open.accept(path.getText());
            }
        });body.add(Box.createVerticalGlue());
        var scroll=new JScrollPane(body,JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setOpaque(false);scroll.getViewport().setOpaque(false);scroll.setBorder(null);scroll.getVerticalScrollBar().setUnitIncrement(18);
        add(scroll);setVisible(false);
    }
    private static JLabel label(String id){
        var l=new JLabel();l.setName(id);l.putClientProperty("html.disable",true);
        l.setMaximumSize(new Dimension(Integer.MAX_VALUE,24));return l;
    }
    private static JTextArea text(String id){
        var area=new JTextArea();area.setName(id);area.setFont(UIManager.getFont("Label.font"));
        area.setEditable(false);area.setLineWrap(true);area.setWrapStyleWord(false);area.setOpaque(false);area.setBorder(null);
        return area;
    }
    private static String coordinates(double x,double y,double z){
        return "X "+number(x)+"     Y "+number(y)+"     Z "+number(z);
    }
    private static String number(double n){return n==Math.rint(n)?Long.toString((long)n):Double.toString(n);}
    private static String resource(RoomMapEdit.Target target,MapEntry entry,SceneCatalog catalog) {
        if(catalog==null)return entry.reference()==null?"":entry.reference();
        var kind=switch(entry.type()){
            case NPC -> EntityScript.Kind.NPC;
            case MONSTER -> EntityScript.Kind.MONSTER;
            case PASSIVE -> EntityScript.Kind.PASSIVE;
            default -> null;
        };
        if(entry.type()==MapEntry.Type.SPECIAL)kind=EntityScript.Kind.PASSIVE;
        if(kind!=null)return catalog.entities(kind).getOrDefault(entry.definitionId(),"");
        return entry.reference()==null||entry.reference().isBlank()?"":catalog.resolve(target.path(),entry.reference());
    }
    String describe(RoomMapEdit.Target target, MapEntry entry, SceneCatalog catalog,PlacementPreview.Shift shift, ScenePreview.Rendered scene,
                    Map<String,String> staged,Consumer<Map<String,String>> apply){
        form(entry,staged,apply);path.setEnabled(false);jump.setVisible(false);
        if(entry==null){
            name.setText("未选择对象");name.setToolTipText(null);identity.setText("点击画布或从列表选择");
            picture.setIcon(null);picture.setVisible(false);path.setToolTipText(null);
            position.setToolTipText(null);original.setToolTipText(null);
            position.setText("");original.setText("");properties.setText("");path.setText("—");
            return "未选择对象";
        }
        String ref=resource(target,entry,catalog);
        if(scene!=null&&entry.type()==MapEntry.Type.GATE)ref=scene.entities().stream()
                .filter(v->entry.id().equals(SceneHitIndex.id(v.info().spawn().source()))).map(v->v.info().definition()).findFirst().orElse("");
        path.setEnabled(!ref.isBlank()&&catalog!=null&&catalog.paths().contains(ref));
        jump.setVisible(path.isEnabled());
        path.setCursor(Cursor.getPredefinedCursor(path.isEnabled()?Cursor.HAND_CURSOR:Cursor.DEFAULT_CURSOR));
        String title=RoomDrawing.label(target,entry);
        String display=target.names().get(entry.id());
        if(entry.type()==MapEntry.Type.GATE)display=title+" · 出入口";
        if(display==null||display.isBlank())display=ref.isBlank()?title:StudioContents.stem(ref);
        name.setText(display);name.setToolTipText(title);
        identity.setText(RoomDrawing.type(entry)+(entry.definitionId()<0?"":"  #"+entry.definitionId()));
        picture.setIcon(thumbnail(scene,entry));picture.setVisible(picture.getIcon()!=null);
        var place=entry.id();
        String record="区段 "+(place.sectionOccurrence()+1)+"   ·   第 "+(place.recordOrdinal()+1)+" 个";
        String at=coordinates(entry.x()+shift.x(),entry.y()+shift.y(),entry.z()+shift.z());
        position.setText(at);position.setToolTipText(at);
        position.setForeground(shift.moved()?EditorStyle.jade():EditorStyle.ink());
        original.setText(shift.moved()?"原位   "+coordinates(entry.x(),entry.y(),entry.z()):"当前地图位置");
        original.setToolTipText(original.getText());
        StringJoiner lines=new StringJoiner("\n");
        lines.add("地图    #"+target.id()+"   ·   "+StudioContents.stem(target.path()));
        lines.add(record);
        for(String key:List.of("npcId","order","contentCount")){
            String value=entry.properties().get(key);if(value==null)continue;
            lines.add(MapEditorPanel.propertyLabel(key)+"    "+MapEditorPanel.optionLabel(key,value));
        }
        properties.setText(lines.toString());properties.setCaretPosition(0);
        path.setText(ref.isBlank()?"未找到对应资源":ref);path.setCaretPosition(0);path.setToolTipText(path.isEnabled()?"点击打开 "+ref:ref);
        return record+"   ·   "+(ref.isBlank()?title:ref);
    }
    private static Icon thumbnail(ScenePreview.Rendered scene,MapEntry entry){
        if(scene==null)return null;
        var draws=scene.draws().stream().filter(d->!d.repeat()&&d.opacity()>0&&entry.id().equals(SceneHitIndex.id(d.source()))).toList();
        Rectangle2D all=null;
        for(var d:draws){
            var b=d.prepared().bounds(d.mirrored());
            var region=new Rectangle2D.Double(d.x()+b.getX(),d.y()+b.getY(),b.getWidth(),b.getHeight());
            all=all==null?region:all.createUnion(region);
        }
        if(all==null||all.isEmpty())return null;
        double scale=Math.min(2,50/Math.max(all.getWidth(),all.getHeight()));
        var img=new BufferedImage(54,54,BufferedImage.TYPE_INT_ARGB);
        var g=img.createGraphics();
        try{
            g.setColor(EditorStyle.chrome());g.fillRoundRect(0,0,54,54,9,9);
            for(var d:draws)d.prepared().paint(g,27+(d.x()-all.getCenterX())*scale,27+(d.y()-all.getCenterY())*scale,scale,d.mirrored(),d.opacity());
        }finally{g.dispose();}
        return new ImageIcon(img);
    }
}
