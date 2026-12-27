package studio.pvf.intellij;

import studio.pvf.preview.SceneScript;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

final class TileDesignPanel extends CatalogFieldsPanel<TileDesignPanel.Tile> {
    record Field(String title, Token token, String display) {}
    record Tile(SourceDocument source, List<Token> passes, List<Field> fields, boolean binary) {
        ScriptEdit paint(int row, int col, int type) throws IOException {
            if (type < 0 || type > 2) throw new IOException("通行值须为 0、1 或 2");
            Token cell = passes.get(row * SceneScript.COLUMNS + col);
            return source.replace("修改地块通行格",cell.range(),String.valueOf(type));
        }
        ScriptEdit field(int index,String value) throws IOException {
            Field f = fields.get(index);
            var change = source.replace("修改地块 " + f.title(),f.token().range(),NativeField.scalarLiteral(f.token(),value,binary));
            SceneScript.tile(change.applyTo(source.text()));
            return change;
        }
    }
    private final boolean binary;
    private static final Color[] COLORS = {new Color(33,85,74),new Color(110,78,36),new Color(102,52,57)};
    TileDesignPanel(Apply apply,boolean binary) {
        super("tile",apply);
        this.binary = binary;
        String[] columns = IntStream.range(0,SceneScript.COLUMNS).mapToObj(i->Integer.toString(i+1)).toArray(String[]::new);
        var passes = grid("resource-values",columns,() -> model.passes().size()/SceneScript.COLUMNS,
                (r,c) -> model.passes().get(r*SceneScript.COLUMNS+c).raw(),
                (r,c) -> input -> model.paint(r,c,NativeField.integer(input)));
        passes.setCellSelectionEnabled(true);
        passes.putClientProperty("studio.resourceStyle",true);
        passes.setRowHeight(21);passes.setIntercellSpacing(new Dimension(1,1));
        passes.setGridColor(EditorStyle.rail());passes.setBackground(EditorStyle.rail());
        passes.setSelectionForeground(EditorStyle.ink());passes.setSelectionBackground(EditorStyle.selected());
        passes.getTableHeader().setBackground(EditorStyle.rail());
        passes.setDefaultRenderer(Object.class,new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t,Object value,boolean selected,boolean focus,int row,int col) {
                super.getTableCellRendererComponent(t,value,selected,focus,row,col);
                setHorizontalAlignment(SwingConstants.CENTER);
                int type = Integer.parseInt(value.toString());
                setBackground(selected ? t.getSelectionBackground() : COLORS[type]);
                setForeground(selected ? t.getSelectionForeground() : new Color(236,242,246));
                setToolTipText(switch(type){case 0 -> "可通行";case 1 -> "仅浮空";default -> "禁行";});
                return this;
            }
        });
        var metadata = grid("tile-image-fields",new String[]{"图片与地块属性","原生值"},()->model.fields().size(),
                (r,c)-> c==0 ? model.fields().get(r).title() : model.fields().get(r).display(),
                (r,c)-> c==1 ? v->model.field(r,v) : null);
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(passes),new JScrollPane(metadata));
        split.setResizeWeight(.7); add(split);
        var legend=new JPanel(new FlowLayout(FlowLayout.LEFT,7,2));
        legend.add(new JLabel("通行格"));
        String[] labels={"0   可通行","1   仅浮空","2   禁行"};
        for(int i=0;i<3;i++){
            var badge=new JLabel(labels[i]);
            badge.setForeground(Color.WHITE);badge.setOpaque(true);badge.setBackground(COLORS[i]);
            badge.setBorder(BorderFactory.createEmptyBorder(3,9,3,9));legend.add(badge);
        }
        add(legend,BorderLayout.NORTH);
    }
    @Override String designTitle() { return "地块与通行"; }
    @Override Tile parse(String text) throws IOException {
        var source = SourceDocument.parse(text);
        if (!source.diagnostics().isEmpty()) throw new IOException(source.diagnostics().getFirst().message());
        SceneScript.tile(text);
        var fields = new ArrayList<Field>();
        var passes = new ArrayList<Token>();
        for (var s : source.sections()) {
            List<String> names = switch(s.tag()) {
                case "image" -> List.of("IMG 路径","图像帧");
                case "img pos" -> List.of("图像偏移");
                case "tile type" -> List.of("地块类型");
                default -> List.of();
            };
            if (s.tag().equals("pass type")) {
                passes.addAll(s.values());
                continue;
            }
            for (int i=0;i<s.values().size();i++) {
                Token token=s.values().get(i);
                String title=i<names.size()?names.get(i):s.heading().raw()+" · 参数 "+(i+1);
                fields.add(new Field(title,token,NativeField.scalarValue(token,binary)));
            }
        }
        return new Tile(source,List.copyOf(passes),List.copyOf(fields),binary);
    }
    @Override protected void modelChanged() {}
    @Override protected String statusText() { return "14 列 × " + model.passes().size()/SceneScript.COLUMNS + " 行"; }
}
