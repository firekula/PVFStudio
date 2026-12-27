package studio.pvf.intellij;

import studio.pvf.sceneedit.RuleLevelTable;
import studio.pvf.sceneedit.ScriptEdit;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.io.IOException;
import java.util.Locale;

final class RuleDesignPanel extends ResourceDesignPanel<RuleLevelTable> {
    private final String title;
    private final String tag;
    private final Apply apply;
    private final Values values = new Values();
    private final JTable table = new JTable(values);
    private final Curve curve = new Curve();
    private final JLabel status = new JLabel(" ");
    private final JButton add = new JButton("添加等级");
    private final JButton remove = new JButton("删除所选等级");
    private RuleLevelTable model;
    private long stamp;
    private boolean writable;
    private boolean endingEdit;

    static String kind(String path) {
        return switch (path.replace('\\', '/').toLowerCase(Locale.ROOT)) {
            case "etc/goldlimitbylevel.etc" -> "gold-cap";
            case "etc/sptable.etc" -> "skill-points";
            default -> "";
        };
    }

    static RuleDesignPanel create(String path, Apply apply) {
        String kind = kind(path);
        if (kind.isEmpty()) throw new IllegalArgumentException("没有对应的等级规则面板：" + path);
        return new RuleDesignPanel(kind, apply);
    }

    private RuleDesignPanel(String kind, Apply apply) {
        this.apply = apply;
        boolean gold = kind.equals("gold-cap");
        title = gold ? "金币上限" : "SP 点数";
        tag = gold ? "gold limit from level" : "sp table";
        setName("resource-design-" + kind);
        setLayout(new BorderLayout(6, 6));
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        table.setName("resource-values");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(1).setHeaderValue(title);
        table.getColumnModel().getColumn(1).setIdentifier(title);
        table.setDefaultEditor(Object.class, new NumberEditor());
        table.getSelectionModel().addListSelectionListener(e -> {
            curve.repaint();
            remove.setEnabled(writable && table.getSelectedRow() >= 0);
        });
        add.addActionListener(e -> appendRow());
        remove.addActionListener(e -> removeRow());
        var actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
        actions.add(add);
        actions.add(remove);
        var chartHost = new JPanel(new BorderLayout());
        chartHost.setBorder(BorderFactory.createTitledBorder(title + "与等级"));
        chartHost.add(curve);
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(table), chartHost);
        split.setResizeWeight(0.52);
        split.setDividerLocation(0.52);
        add(actions, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        setWritable(false);
    }

    @Override String designTitle() { return title; }
    @Override RuleLevelTable parse(String source) throws IOException { return RuleLevelTable.parse(source, tag); }

    @Override void install(RuleLevelTable next, long version, boolean allow, String error) {
        boolean failed = error != null && !error.isBlank();
        if (table.isEditing() && !endingEdit) {
            if (stamp == version && next != null && ((allow && !failed) || "正在解析…".equals(error))) {
                setWritable(allow && !failed);
                status.setText(failed ? error : "正在编辑单元格");
                return;
            }
            table.getCellEditor().cancelCellEditing();
        }
        int selected = table.getSelectedRow();
        model = next;
        stamp = version;
        values.fireTableDataChanged();
        if (model != null && !model.rows().isEmpty()) {
            int row = Math.max(0, Math.min(selected, model.rows().size() - 1));
            table.setRowSelectionInterval(row, row);
        }
        setWritable(allow && next != null && !failed);
        status.setText(failed ? error : next == null ? "正在读取等级表…" : "共 " + next.rows().size() + " 条等级记录");
        curve.repaint();
    }

    private void setWritable(boolean allow) {
        writable = allow;
        add.setEnabled(allow);
        remove.setEnabled(allow && table.getSelectedRow() >= 0);
    }

    @Override boolean finishEditing() {
        return !table.isEditing() || table.getCellEditor().stopCellEditing();
    }

    private void submit(ScriptEdit edit) throws IOException {
        if (!writable) throw new IOException("文档已变化，请在刷新后重新编辑。");
        if (edit.replacements().stream().allMatch(part -> part.expected().equals(part.value()))) return;
        long submitted = stamp;
        apply.apply(submitted, edit);
        if (submitted == stamp) setWritable(false); // Await the editor's snapshot, including changes from Undo.
    }

    private void appendRow() {
        if (!finishEditing() || !writable || model == null) return;
        int maxLevel = model.rows().stream().mapToInt(RuleLevelTable.Row::level).max().orElse(-1);
        if (maxLevel == Integer.MAX_VALUE) {
            status.setText("最后一个等级已达整数上限。");
            return;
        }
        try { submit(model.append(maxLevel + 1, 0)); }
        catch (IOException ex) { status.setText(ex.getMessage()); }
    }

    private void removeRow() {
        if (!finishEditing() || !writable || table.getSelectedRow() < 0) return;
        try { submit(model.remove(table.convertRowIndexToModel(table.getSelectedRow()))); }
        catch (IOException ex) { status.setText(ex.getMessage()); }
    }

    private void changeCell(int row, int col, Object entered) throws IOException {
        String input = entered.toString().strip();
        if (String.valueOf(values.getValueAt(row, col)).equals(input)) return;
        submit(model.change(row, col, input));
    }

    private final class NumberEditor extends DefaultCellEditor {
        private int row, col;
        private long editingStamp;

        NumberEditor() { super(new JTextField()); }

        @Override public Component getTableCellEditorComponent(JTable host, Object value, boolean selected, int row, int col) {
            this.row = host.convertRowIndexToModel(row);
            this.col = host.convertColumnIndexToModel(col);
            this.editingStamp = stamp;
            return super.getTableCellEditorComponent(host, value, selected, row, col);
        }

        @Override public boolean stopCellEditing() {
            if (endingEdit) return true;
            endingEdit = true;
            try {
                if (editingStamp != stamp || !writable) throw new IOException("文档版本已变化，请重新选择单元格。");
                changeCell(row, col, getCellEditorValue());
                return super.stopCellEditing();
            } catch (IOException ex) {
                status.setText(ex.getMessage());
                return false;
            } finally {
                endingEdit = false;
            }
        }
    }

    private final class Values extends AbstractTableModel {
        @Override public int getRowCount() { return model == null ? 0 : model.rows().size(); }
        @Override public int getColumnCount() { return 2; }
        @Override public String getColumnName(int col) { return col == 0 ? "等级" : title; }
        @Override public Object getValueAt(int row, int col) {
            var pair = model.rows().get(row);
            return col == 0 ? pair.level() : pair.value();
        }
        @Override public boolean isCellEditable(int row, int col) { return writable; }
        @Override public void setValueAt(Object value, int row, int col) {
            if (endingEdit || !writable) return;
            try { changeCell(row, col, value); }
            catch (IOException ex) { status.setText(ex.getMessage()); }
        }
    }

    private final class Curve extends JPanel {
        Curve() {
            setName("resource-level-curve");
            setPreferredSize(new Dimension(260, 200));
            setMinimumSize(new Dimension(125, 100));
        }
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (model == null || model.rows().isEmpty()) return;
            var g = (Graphics2D)graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                var rows = model.rows();
                var metrics = g.getFontMetrics();
                int maxLevel = rows.stream().mapToInt(RuleLevelTable.Row::level).max().orElse(0);
                int maxValue = rows.stream().mapToInt(RuleLevelTable.Row::value).max().orElse(0);
                String maxText = Integer.toString(maxValue);
                int left = metrics.stringWidth(maxText) + 10, right = getWidth() - 14;
                int bottom = getHeight() - 31, top = metrics.getHeight() + 5;
                if (right <= left || bottom <= top) return;
                g.setColor(getForeground());
                g.drawLine(left, top, left, bottom);
                g.drawLine(left, bottom, right, bottom);
                g.drawString(maxText, 3, top);
                g.drawString("0", 3, bottom);
                String end = "等级 " + maxLevel;
                g.drawString(end, right - metrics.stringWidth(end), bottom + metrics.getAscent() + 5);
                g.setColor(seriesColor(this));
                g.setStroke(new BasicStroke(2f));
                int prevX = 0, prevY = 0;
                for (int i = 0; i < rows.size(); i++) {
                    var point = rows.get(i);
                    int x = left + (int)Math.round((right - left) * (point.level() / (double)Math.max(1, maxLevel)));
                    int y = bottom - (int)Math.round((bottom - top) * (point.value() / (double)Math.max(1, maxValue)));
                    if (i > 0) g.drawLine(prevX, prevY, x, y);
                    if (i == table.getSelectedRow()) g.fillOval(x - 4, y - 4, 8, 8);
                    prevX = x;
                    prevY = y;
                }
            } finally { g.dispose(); }
        }
    }
}
