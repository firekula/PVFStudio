package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The skill input dictionary and the AI character input track have different native grammars. */
final class InputSequenceDesignPanel extends ResourceDesignPanel<InputSequenceDesignPanel.InputData> {
    record Step(String section, Token action, Token parameter) {}
    record InputData(SourceDocument source, List<Step> steps, boolean dictionary) {
        String value(int row, int column) {
            Step step = steps.get(row);
            if (dictionary) {
                String raw = step.action().raw();
                return column == 0 ? step.parameter().raw() : raw.substring(1, raw.length()-1);
            }
            return switch (column) {
                case 0 -> step.section();
                case 1 -> step.action() == null ? "区段参数" : step.action().value();
                default -> step.parameter().value();
            };
        }

        ScriptEdit edit(int row, int column, String value, boolean binary) throws IOException {
            Step step = steps.get(row);
            Token token;
            String replacement;
            if (dictionary && column == 1) {
                if (!value.matches("[A-Za-z0-9_]+")) throw new IOException("键名使用字母、数字或下划线");
                token = step.action();
                replacement = "(" + value + ")";
            } else {
                token = !dictionary && column == 1 ? step.action() : step.parameter();
                if (token == null) throw new IOException("区段名不能作为输入指令更改");
                if (token.kind() == SourceDocument.Kind.STRING) {
                    char quote = token.raw().charAt(0);
                    if (value.indexOf('\0') >= 0 || value.contains("\n") || value.contains("\r")
                            || (!binary && value.indexOf(quote) >= 0))
                        throw new IOException("指令或路径中包含无效字符");
                    replacement = quote + (binary ? value.replace("\\", "\\\\").replace("\u0060","\\\u0060") : value) + quote;
                } else {
                    int number = integer(value);
                    if (dictionary && (number < 0 || steps.stream().anyMatch(other ->
                            other != step && Integer.parseInt(other.parameter().raw()) == number)))
                        throw new IOException("按键编号须非负且唯一");
                    replacement = value;
                }
            }
            return source.replace(dictionary ? "修改按键索引" : "修改输入序列", token.range(), replacement);
        }
    }

    private static int integer(String raw) throws IOException {
        try { return Integer.parseInt(raw); }
        catch (NumberFormatException invalid) { throw new IOException("需要 32 位整数：" + raw); }
    }

    private static SourceDocument document(String text) throws IOException {
        SourceDocument doc = SourceDocument.parse(text);
        if (!doc.diagnostics().isEmpty()) throw new IOException(doc.diagnostics().getFirst().message());
        return doc;
    }

    static InputData parseSequence(String text) throws IOException {
        var doc = document(text);
        if (doc.sections("input").isEmpty()) throw new IOException("未找到输入段");
        List<Step> steps = new ArrayList<>();
        int group = 0;
        for (var section : doc.sections()) {
            String tag = section.tag();
            List<Token> values = section.values();
            if (tag.equals("input")) group++;
            if (tag.equals("input") || tag.equals("state check")) {
                if ((values.size() & 1) != 0) throw new IOException("输入指令缺少参数");
                for (int i = 0; i < values.size(); i+=2) {
                    if (values.get(i).kind() != SourceDocument.Kind.STRING) throw new IOException("无法识别输入指令");
                    integer(values.get(i+1).raw());
                    steps.add(new Step("输入 " + group + (tag.equals("state check") ? " · 状态检查" : ""),
                            values.get(i), values.get(i+1)));
                }
            } else {
                for (Token token : values) {
                    if (token.kind() != SourceDocument.Kind.STRING) integer(token.raw());
                    steps.add(new Step(section.heading().raw(), null, token));
                }
            }
        }
        if (steps.isEmpty()) throw new IOException("输入文件缺少指令");
        return new InputData(doc, List.copyOf(steps), false);
    }

    static InputData parseDictionary(String text) throws IOException {
        var doc = document(text);
        List<Token> tokens = doc.tokens();
        if (tokens.isEmpty() || (tokens.size() & 1) != 0) throw new IOException("按键索引须为编号与括号键名对");
        List<Step> pairs = new ArrayList<>();
        var seen = new java.util.HashSet<Integer>();
        for (int i=0; i<tokens.size(); i+=2) {
            Token id=tokens.get(i), key=tokens.get(i+1);
            int number=integer(id.raw());
            if (number < 0 || !seen.add(number) || !key.raw().matches("\\([A-Za-z0-9_]+\\)"))
                throw new IOException("无效或重复的按键索引：" + id.raw() + " " + key.raw());
            pairs.add(new Step("按键索引",key,id));
        }
        return new InputData(doc,List.copyOf(pairs),true);
    }

    static String kind(String path) {
        if (path.equals("skill/rdarkeyindex.dat")) return "key-index";
        return path.endsWith(".key") ? "key-input" : "";
    }

    private final Apply apply;
    private final boolean binary, dictionary;
    private final JLabel status = new JLabel("正在读取按键…");
    private final DefaultListModel<String> order = new DefaultListModel<>();
    private final JList<String> strip = new JList<>(order);
    private final JTable table;
    private InputData model;
    private long stamp;
    private boolean writable, committing, synchronizing;

    InputSequenceDesignPanel(String path, Apply apply, boolean binary) {
        this.apply = apply;
        this.binary = binary;
        dictionary = kind(path).equals("key-index");
        setLayout(new BorderLayout(6,6));
        setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
        strip.setLayoutOrientation(JList.HORIZONTAL_WRAP);
        strip.setVisibleRowCount(dictionary ? 2 : 1);
        strip.setFixedCellWidth(dictionary ? 96 : 146);
        strip.setFixedCellHeight(32);
        strip.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        var stripPane = new JScrollPane(strip);
        stripPane.setPreferredSize(new Dimension(320,dictionary ? 105 : 85));
        stripPane.setBorder(BorderFactory.createTitledBorder(dictionary ? "技能输入键位" : "原生指令顺序"));
        add(stripPane,BorderLayout.NORTH);
        var data = new AbstractTableModel() {
            public int getRowCount() { return model == null ? 0 : model.steps().size(); }
            public int getColumnCount() { return dictionary ? 2 : 3; }
            public String getColumnName(int c) {
                if (dictionary) return c==0 ? "编号" : "按键标记";
                return switch(c) {case 0 -> "区段"; case 1 -> "输入指令"; default -> "原生参数";};
            }
            public Object getValueAt(int r,int c) { return model.value(r,c); }
            public boolean isCellEditable(int r,int c) {
                return writable && (dictionary || c == 2 || (c == 1 && model.steps().get(r).action()!=null));
            }
        };
        table = new JTable(data);
        table.setName("resource-values");
        table.setRowHeight(26);
        table.getTableHeader().setReorderingAllowed(false);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setDefaultEditor(Object.class, new DefaultCellEditor(new JTextField()) {
            long version;
            InputData original;
            String before;
            int row, column;
            @Override public Component getTableCellEditorComponent(JTable t,Object value,boolean selected,int r,int c) {
                original=model; version=stamp; row=r; column=c; before=value.toString();
                return super.getTableCellEditorComponent(t,value,selected,r,c);
            }
            @Override public boolean stopCellEditing() {
                if (committing) return false;
                String value = getCellEditorValue().toString();
                try {
                    committing=true;
                    if (!value.equals(before)) apply.apply(version,original.edit(row,column,value,binary));
                    return super.stopCellEditing();
                } catch (IOException failure) {
                    status.setText(failure.getMessage());
                    return false;
                } finally { committing=false; }
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> {
            int row = table.getSelectedRow();
            if (!synchronizing && row>=0 && strip.getSelectedIndex()!=row) {
                strip.setSelectedIndex(row);
                strip.ensureIndexIsVisible(row);
            }
        });
        strip.addListSelectionListener(e -> {
            int row = strip.getSelectedIndex();
            if (!synchronizing && row>=0 && row!=table.getSelectedRow() && finishEditing()) {
                table.setRowSelectionInterval(row,row);
                table.scrollRectToVisible(table.getCellRect(row,0,true));
            }
        });
        add(new JScrollPane(table),BorderLayout.CENTER);
        add(status,BorderLayout.SOUTH);
    }

    @Override String designTitle() { return dictionary ? "按键索引" : "按键序列"; }
    @Override InputData parse(String text) throws IOException {return dictionary ? parseDictionary(text) : parseSequence(text);}
    @Override void install(InputData next,long version,boolean editable,String error) {
        if (!committing && version!=stamp && table.isEditing()) table.getCellEditor().cancelCellEditing();
        writable=editable; stamp=version;
        if (next!=model) {
            int selected=table.getSelectedRow();
            model=next;
            synchronizing=true;
            try {
                ((AbstractTableModel)table.getModel()).fireTableDataChanged();
                order.clear();
                if (model!=null) for (int i=0;i<model.steps().size();i++)
                    order.addElement(dictionary ? model.value(i,1)+"  #"+model.value(i,0)
                            : (i+1)+"   "+model.value(i,1)+" · "+model.value(i,2));
                if (!order.isEmpty()) {
                    int row=Math.clamp(selected,0,order.size()-1);
                    strip.setSelectedIndex(row); table.setRowSelectionInterval(row,row);
                }
            } finally {synchronizing=false;}
        }
        status.setText(error==null || error.isBlank() ? "双击表格修改；选择上方条目可定位原生记录。" : error);
    }
    @Override boolean finishEditing() {return !table.isEditing() || table.getCellEditor().stopCellEditing();}
}
