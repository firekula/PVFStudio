package studio.pvf.intellij;

import studio.pvf.preview.ParticleScript;
import studio.pvf.preview.ParticleTimeline;
import studio.pvf.preview.ScenePreview;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.workspace.BinaryScriptCodec;
import javax.swing.*;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Native emitter parameters, three independent movement axes, and deterministic position sampling. */
final class ParticleDesignPanel extends CatalogFieldsPanel<ParticleDesignPanel.Emitter> {
    private static final List<String> AXES = List.of("X 轴运动", "Y 轴运动", "Z 轴运动");
    private static final Set<String> MOVEMENT = Set.of("move type", "move variable 1", "move variable 2");
    private static final Set<String> SPAWN = Set.of("creation pos", "creation frequency", "maximum create number",
            "maximum create time", "create area size", "create area rotation angle", "rotation angle range type",
            "rotation angle variable", "random range", "how to create object", "create pos correct");
    private static final Set<String> LIFE = Set.of("life time", "landing type", "transparent value", "layer",
            "rotation angle", "gravity", "changing term", "changing type", "display effect rate");

    record Field(String group, String name, String value, SourceDocument.Token token, boolean supported) {}
    record Emitter(SourceDocument source, ParticleScript script, List<Field> rows, boolean binary) {
        ScriptEdit edit(int row, String value) throws IOException {
            Field field = rows.get(row);
            if (!field.supported()) throw new IOException("该字段缺少已识别的原生类型");
            String literal = replaceToken(field.token(), value, binary);
            var change = source.replace("修改粒子 " + field.name(), field.token().range(), literal);
            ParticleScript.parse(change.applyTo(source.text()));
            return change;
        }
    }

    private static String replaceToken(SourceDocument.Token token, String value, boolean binary) throws IOException {
        if (token.kind() == SourceDocument.Kind.STRING) {
            if (value.chars().anyMatch(Character::isISOControl)) throw new IOException("请输入单行参数");
            if (binary) return BinaryScriptCodec.quote(value);
            char delimiter = token.raw().charAt(0);
            if (value.indexOf(delimiter) >= 0) throw new IOException("字符串包含原生分隔符");
            String raw = delimiter + value + delimiter;
            if (!SourceDocument.parse(raw).diagnostics().isEmpty()) throw new IOException("引号边界不完整");
            return raw;
        }
        if (integer(token)) {
            try { return Integer.toString(Integer.parseInt(value)); }
            catch (NumberFormatException invalid) { throw new IOException("请输入 32 位整数"); }
        }
        if (!value.matches("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?")
                || !Float.isFinite(Float.parseFloat(value))) throw new IOException("请输入有限数值");
        return value + (token.raw().endsWith("f") ? "f" : "");
    }

    private final boolean binary;
    private final int seed;
    private final java.util.function.IntConsumer seek;
    private final JSlider time = new JSlider(0, 5000, 750);
    private final JLabel sampleTime = new JLabel(), summary = new JLabel();
    private boolean adjusting;
    private List<ParticleTimeline.Particle> points = List.of();
    private double extent;
    private final JComponent canvas = new JPanel() {
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (model == null || extent <= 0) return;
            var g = (Graphics2D)graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                int x=getWidth()/2, y=getHeight()/2;
                double scale=Math.max(1,Math.min(x,y)-8)/extent;
                g.setColor(EditorStyle.border());
                g.drawLine(0,y,getWidth(),y); g.drawLine(x,0,x,getHeight());
                g.setColor(EditorStyle.amber()); g.drawOval(x-4,y-4,8,8);
                var root=model.script().position();
                for(var p:points){
                    int px=x+(int)Math.round((p.x()-root.x())*scale);
                    int py=y+(int)Math.round((p.y()-p.z()-root.y()+root.z())*scale);
                    g.setColor(new Color(63,183,158,70));
                    g.drawLine(x,y,px,py);
                    g.setColor(EditorStyle.jade()); g.fillOval(px-3,py-3,6,6);
                }
            } finally { g.dispose(); }
        }
    };

    ParticleDesignPanel(Apply apply,boolean binary) {
        this(apply,binary,"",ignored->{});
    }
    ParticleDesignPanel(Apply apply,boolean binary,String path,java.util.function.IntConsumer seek) {
        super("particle", apply);
        this.binary = binary;
        seed=path.hashCode();
        this.seek=seek;
        var table = grid("resource-values",new String[]{"分组","参数","当前值"},() -> model.rows().size(),
                (row,col) -> {
                    var field = model.rows().get(row);
                    return switch(col) { case 0 -> field.group(); case 1 -> field.name(); default -> field.value(); };
                }, (row,col) -> col == 2 && model.rows().get(row).supported() ? v -> model.edit(row,v) : null);
        ResourceStyle.values(table,(row,col)->{
            var value=String.valueOf(table.getValueAt(row,col));
            return col==1?caption(value):value;
        });
        var sorter = new TableRowSorter<>(table.getModel());
        table.setRowSorter(sorter);
        var parts = new JComboBox<>(new String[]{"全部参数","发射区域","X 轴运动","Y 轴运动","Z 轴运动","生命周期","粒子资源","其他原生参数"});
        parts.addActionListener(e -> {
            if (finishEditing()) sorter.setRowFilter(parts.getSelectedIndex() == 0 ? null :
                    RowFilter.regexFilter("^" + parts.getSelectedItem() + "$",0));
        });
        var header = new JPanel(new BorderLayout(8,0));
        header.add(new JLabel("显示"), BorderLayout.WEST); header.add(parts);
        header.setBorder(BorderFactory.createEmptyBorder(0,0,8,0));
        add(header, BorderLayout.NORTH);
        var plot = new JPanel(new BorderLayout(6,5));
        plot.setBackground(EditorStyle.rail());
        plot.setBorder(BorderFactory.createEmptyBorder(7,10,4,10));
        var info = new JPanel(new BorderLayout(5,0)); info.setOpaque(false);
        summary.setForeground(EditorStyle.muted()); sampleTime.setForeground(EditorStyle.jade());
        sampleTime.setName("particle-count");
        info.add(summary);info.add(sampleTime,BorderLayout.EAST);
        plot.add(info,BorderLayout.NORTH);
        canvas.setOpaque(false);
        canvas.setToolTipText("橙圈为发射中心，绿色为当前粒子的位置。连线表示相对偏移。");
        plot.add(canvas);
        time.setName("particle-time");
        time.setToolTipText("拖动查看该时刻的粒子分布");
        plot.add(time,BorderLayout.SOUTH);
        time.addChangeListener(e -> {
            if(adjusting || model==null)return;
            updatePlot(time.getValue());
            seek.accept(time.getValue());
        });
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT,plot,new JScrollPane(table));
        split.setResizeWeight(.25); plot.setPreferredSize(new Dimension(360,172)); add(split);
    }

    /** Only a finite, simultaneous burst can use this short playback window. */
    static int burstWindow(ParticleScript script) {
        if(script.frequency()!=-1 || script.life()<=0)return 0;
        double duration=Math.ceil(script.life()*(1+script.random()/200));
        return duration<=60_000?(int)duration:0;
    }
    /** A fixed view for the whole burst. Derive its size from the one-third pose, never from a moving frame. */
    static Rectangle2D burstBounds(ScenePreview.Rendered pose) {
        if(pose.draws().isEmpty())return pose.overviewBounds();
        double x=pose.bounds().getCenterX(),y=pose.bounds().getCenterY();
        double w=64,h=54;
        for(var draw:pose.draws()){
            var ink=draw.prepared().bounds(draw.mirrored());
            w=Math.max(w,3.1*Math.abs(draw.x()-x)+Math.max(Math.abs(ink.getMinX()),Math.abs(ink.getMaxX())));
            h=Math.max(h,3.1*Math.abs(draw.y()-y)+Math.max(Math.abs(ink.getMinY()),Math.abs(ink.getMaxY())));
        }
        return new Rectangle2D.Double(x-w,y-h,2*w,2*h);
    }

    void onPlayback(long ms,List<ParticleTimeline.Particle> rendered) {
        if(model==null)return;
        adjusting=true;
        try{
            if(burstWindow(model.script())==0 && ms>time.getMaximum())
                time.setMaximum((int)Math.min(Integer.MAX_VALUE,ms+5000));
            time.setValue((int)Math.min(Integer.MAX_VALUE,ms));
        }finally{adjusting=false;}
        updatePlot(ms,rendered);
    }
    // Scrubbing also works before a sprite folder is mounted. During playback the scene supplies its own sample.
    private void updatePlot(long ms) {
        var p=model.script().position();
        updatePlot(ms,new ParticleTimeline(model.script(),seed,0).sample(ms,p.x(),p.y(),p.z(),false).particles());
    }
    private void updatePlot(long ms,List<ParticleTimeline.Particle> rendered){
        points=rendered;
        var p=model.script().position();
        for(var point:points)extent=Math.max(extent,Math.max(Math.abs(point.x()-p.x()),Math.abs(point.y()-point.z()-p.y()+p.z())));
        sampleTime.setText(ms+" ms   ·   "+points.size()+" 颗");
        canvas.repaint();
    }
    @Override String designTitle() { return "粒子发射器"; }
    @Override protected void modelChanged() {
        time.setEnabled(model!=null);
        points=List.of();
        extent=16;
        if(model==null){summary.setText("");sampleTime.setText("");canvas.repaint();return;}
        var script=model.script();
        int burst=burstWindow(script);
        summary.setText((script.frequency()==-1?"瞬时发射":"粒子分布")+(script.maximum()>0?"   ·   上限 "+script.maximum()+" 颗":"")
                +(script.life()>0?"   ·   寿命 "+script.life()+" ms":""));
        adjusting=true;
        try{time.getModel().setRangeProperties(burst>0?burst/3:750,0,0,burst>0?burst-1:5000,false);}
        finally{adjusting=false;}
        updatePlot(time.getValue());
    }
    @Override protected String statusText() { return String.join(" · ", model.script().warnings()); }

    @Override protected List<Option> options(String name,int row,int col){
        if(col!=2)return List.of();
        String key=model.rows().get(row).name();
        String values=switch(key){
            case "move type"->"stop|straight line|sin|cos";
            case "changing type"->"keep changing|keep last value|ping pong";
            case "landing type"->"pierce|slide|stop|vanish";
            case "rotation angle range type"->"rectangle|circle";
            case "how to create object"->"randomize|in order";
            case "object type"->"animation|passive object";
            case "layer"->"close|normal|bottom|closeback|middleback|distantback";
            default->"";
        };
        if(values.isEmpty())return List.of();
        return java.util.Arrays.stream(values.split("[|]")).map(x->new Option("["+x+"]",x)).toList();
    }
    private static String caption(String raw) {
        int split=raw.indexOf(" · ");
        String key=split<0?raw:raw.substring(0,split);
        String label=switch(key){
            case "move type" -> "运动方式";
            case "move variable 1" -> "运动参数一";
            case "move variable 2" -> "运动参数二";
            case "changing term" -> "变化周期 (ms)";
            case "changing type" -> "变化方式";
            case "gravity" -> "重力";
            case "rotation angle" -> "旋转角度";
            case "life time" -> "寿命 (ms)";
            case "landing type" -> "落地处理";
            case "transparent value" -> "透明度";
            case "creation pos" -> "发射位置";
            case "creation frequency" -> "发射频率";
            case "maximum create number" -> "最大发射数";
            case "maximum create time" -> "最大发射时间 (ms)";
            case "create area size" -> "发射区域大小";
            case "create area rotation angle" -> "发射区域角度";
            case "rotation angle range type" -> "角度分布";
            case "rotation angle variable" -> "角度范围";
            case "random range" -> "随机幅度";
            case "how to create object" -> "生成顺序";
            case "object type" -> "对象类型";
            case "object" -> "对象资源";
            case "layer" -> "图层";
            case "create pos correct" -> "修正发射位置";
            case "display effect rate" -> "特效显示比例";
            default -> key;
        };
        return split<0?label:label+raw.substring(split);
    }

    @Override Emitter parse(String text) throws IOException {
        return parseEmitter(text,binary);
    }
    static Emitter parseEmitter(String text,boolean binary)throws IOException {
        var source = SourceDocument.parse(text);
        if (!source.diagnostics().isEmpty()) throw new IOException(source.diagnostics().getFirst().message());
        var script = ParticleScript.parse(text);
        var fields = new ArrayList<Field>();
        String axis = AXES.getFirst();
        for (var section : source.sections()) {
            String tag = section.tag();
            if (tag.matches("[xyz] axis")) { axis = AXES.get("xyz".indexOf(tag.charAt(0))); continue; }
            String group = MOVEMENT.contains(tag) ? axis : SPAWN.contains(tag) ? "发射区域" :
                    LIFE.contains(tag) ? "生命周期" : tag.equals("object") || tag.equals("object type") ? "粒子资源" : "其他原生参数";
            int index = 0;
            for (var token : section.values()) {
                String value = binary && token.kind() == SourceDocument.Kind.STRING ? BinaryScriptCodec.unquote(token.raw()) : token.value();
                if (token.kind() == SourceDocument.Kind.ATOM && value.endsWith("f")) value = value.substring(0,value.length()-1);
                String caption = tag + (section.values().size() > 1 ? " · " + (++index) : "");
                fields.add(new Field(group,caption,value,token, !group.equals("其他原生参数") &&
                        (token.kind() == SourceDocument.Kind.STRING || integer(token) || token.raw().matches("[+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?f?"))));
            }
        }
        return new Emitter(source,script,List.copyOf(fields),binary);
    }
}
