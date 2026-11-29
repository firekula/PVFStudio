package studio.pvf.intellij;

import studio.pvf.preview.ParticleScript;
import studio.pvf.preview.ParticleTimeline;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.workspace.BinaryScriptCodec;
import javax.swing.*;
import javax.swing.table.TableRowSorter;
import java.awt.*;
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
    private final JSlider time = new JSlider(0, 5000, 750);
    private final JLabel sampleTime = new JLabel();
    private final JComponent canvas = new JPanel() {
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int x = getWidth()/2, y = getHeight()/2;
            g.setColor(getForeground());
            g.drawLine(0,y,getWidth(),y); g.drawLine(x,0,x,getHeight());
            if (model == null) return;
            var particles = new ParticleTimeline(model.script(), 42, 0).sample(time.getValue(),0,0,0,false);
            g.setColor(isEnabled() ? new Color(239,166,57) : Color.GRAY);
            for (var p : particles.particles()) {
                int px = x + (int)Math.round(p.x()), py = y + (int)Math.round(p.y()-p.z());
                g.fillOval(px-3,py-3,6,6);
            }
        }
    };

    ParticleDesignPanel(Apply apply, boolean binary) {
        super("particle", apply);
        this.binary = binary;
        var table = grid("resource-values",new String[]{"分组","原生参数","值"},() -> model.rows().size(),
                (row,col) -> {
                    var field = model.rows().get(row);
                    return switch(col) { case 0 -> field.group(); case 1 -> field.name(); default -> field.value(); };
                }, (row,col) -> col == 2 && model.rows().get(row).supported() ? v -> model.edit(row,v) : null);
        var sorter = new TableRowSorter<>(table.getModel());
        table.setRowSorter(sorter);
        var parts = new JComboBox<>(new String[]{"全部参数","发射区域","X 轴运动","Y 轴运动","Z 轴运动","生命周期","粒子资源","其他原生参数"});
        parts.addActionListener(e -> {
            if (finishEditing()) sorter.setRowFilter(parts.getSelectedIndex() == 0 ? null :
                    RowFilter.regexFilter("^" + parts.getSelectedItem() + "$",0));
        });
        var header = new JPanel(new BorderLayout(6,0));
        header.add(new JLabel("粒子发射器"), BorderLayout.WEST); header.add(parts);
        add(header, BorderLayout.NORTH);
        var plot = new JPanel(new BorderLayout(6,0));
        plot.setBorder(BorderFactory.createTitledBorder("粒子位置预览"));
        plot.add(canvas);
        var scrub = new JPanel(new BorderLayout());
        scrub.add(time); scrub.add(sampleTime,BorderLayout.EAST);
        plot.add(scrub,BorderLayout.SOUTH);
        time.addChangeListener(e -> updatePlot()); updatePlot();
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT,plot,new JScrollPane(table));
        split.setResizeWeight(.35); plot.setPreferredSize(new Dimension(360,170)); add(split);
    }
    private void updatePlot() {
        sampleTime.setText(time.getValue() + " ms");
        canvas.repaint();
    }
    @Override String designTitle() { return "粒子发射器"; }
    @Override protected void modelChanged() { updatePlot(); }
    @Override protected String statusText() { return String.join(" · ", model.script().warnings()); }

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
