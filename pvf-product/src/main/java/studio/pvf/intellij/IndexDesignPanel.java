package studio.pvf.intellij;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.Locale;

/** Editors for ID-to-path indexes and line-based translation dictionaries. */
class IndexDesignPanel extends ResourceDesignPanel<IndexDocument> {
    private final String kind;
    private final boolean binary;
    private final Apply apply;
    private final Records records;
    private final JTable table;
    private final TableRowSorter<Records> sorter;
    private final JTextField filter = new JTextField();
    private final JPanel firstMapping=new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING));
    private final JTextField firstKey=new JTextField(16);
    private final JSpinner firstId=new JSpinner(new SpinnerNumberModel(1,0,Integer.MAX_VALUE,1));
    private final JLabel status = new JLabel();
    private IndexDocument document;
    private long stamp;
    private boolean writable;
    private boolean committing;
    private String diagnostic = "";

    static String kind(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".str")) return "strings";
        String nativeList=NativeListPanel.kind(lower);
        if(!nativeList.isEmpty())return nativeList;
        if (lower.endsWith(".lst") || lower.endsWith(".lst.chi") || lower.endsWith(".lst.jap")
                || lower.endsWith(".lst.jpn") || lower.endsWith(".lst.kor")) return "index";
        return "";
    }
    static ResourceDesignPanel<?> create(String path, Apply apply, boolean binaryScript) {
        String kind = kind(path);
        if (kind.isEmpty()) throw new IllegalArgumentException("未识别的索引或本地化路径：" + path);
        if(!NativeListPanel.kind(path).isEmpty())return new NativeListPanel(path,apply,binaryScript);
        return new IndexDesignPanel(kind, apply, binaryScript);
    }

    IndexDesignPanel(String kind, Apply apply, boolean binary) {
        this.kind = kind; this.apply = apply; this.binary = binary;
        setName("resource-design-" + kind);
        setLayout(new BorderLayout(0, 5));
        setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        records = new Records();
        table = new JTable(records);
        sorter = new TableRowSorter<>(records);
        table.setRowSorter(sorter);
        table.setName("resource-values");
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setDefaultEditor(String.class, new ValueEditor());
        table.getColumnModel().getColumn(0).setPreferredWidth(isStrings() ? 160 : 80);
        table.getColumnModel().getColumn(1).setPreferredWidth(400);
        table.getColumnModel().getColumn(2).setPreferredWidth(72);
        table.getColumnModel().getColumn(2).setMaxWidth(105);
        table.getTableHeader().setReorderingAllowed(false);

        var search = new JPanel(new BorderLayout(6, 0));
        var label = new JLabel("筛选");
        label.setLabelFor(filter);
        filter.setName("resource-filter");
        filter.setToolTipText(isStrings() ? "按键、译文或源行号筛选" : "按编号、路径或源行号筛选");
        filter.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent event) { filterRows(); }
            public void removeUpdate(DocumentEvent event) { filterRows(); }
            public void changedUpdate(DocumentEvent event) { filterRows(); }
        });
        filter.addActionListener(event -> {
            if (table.getRowCount() > 0) {
                table.setRowSelectionInterval(0, 0);
                table.scrollRectToVisible(table.getCellRect(0, 0, true));
                table.requestFocusInWindow();
            }
        });
        label.setDisplayedMnemonic(KeyEvent.VK_F);
        search.add(label, BorderLayout.WEST); search.add(filter, BorderLayout.CENTER);
        if(isStrings()){
            firstKey.setName("dictionary-first-key");
            firstMapping.add(new JLabel("首条文本键"));firstMapping.add(firstKey);
            firstMapping.setVisible(false);search.add(firstMapping,BorderLayout.EAST);
        }else{
            firstMapping.add(new JLabel("首条映射编号"));firstMapping.add(firstId);firstMapping.setVisible(false);
            firstId.addChangeListener(e->records.fireTableDataChanged());search.add(firstMapping,BorderLayout.EAST);
        }
        add(search, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        status.setName("resource-status");
        add(status, BorderLayout.SOUTH);
    }

    private boolean isStrings() { return kind.equals("strings"); }
    @Override String designTitle() { return isStrings() ? "本地化文本" : "资源索引"; }
    @Override IndexDocument parse(String text) throws IOException { return IndexDocument.parse(kind, text, binary); }

    @Override void install(IndexDocument next, long newStamp, boolean canWrite, String error) {
        if (table.isEditing() && !committing && (newStamp != stamp || !canWrite))
            table.getCellEditor().cancelCellEditing();
        boolean changed = next != document;
        document = next;
        firstMapping.setVisible(seeding());
        stamp = newStamp; writable = canWrite && next != null;
        diagnostic = error == null ? "" : error;
        if (changed) records.fireTableDataChanged();
        refreshStatus();
    }
    @Override boolean finishEditing() {
        return !table.isEditing() || table.getCellEditor().stopCellEditing();
    }

    private void filterRows() {
        String needle = filter.getText().toLowerCase(Locale.ROOT);
        sorter.setRowFilter(needle.isEmpty() ? null : new RowFilter<>() {
            @Override public boolean include(Entry<? extends Records, ? extends Integer> entry) {
                for (int i = 0; i < entry.getValueCount(); i++)
                    if (entry.getStringValue(i).toLowerCase(Locale.ROOT).contains(needle)) return true;
                return false;
            }
        });
        refreshStatus();
    }
    private void refreshStatus() {
        if(seeding() && diagnostic.isEmpty()){status.setText(isStrings()?"输入文本键后，在译文格填入首条译文。":"填写首条资源路径后即可保存索引。");return;}
        status.setText(diagnostic.isEmpty() ? "显示 " + table.getRowCount() + " / " + records.getRowCount() + " 条记录" : diagnostic);
    }
    private boolean seeding(){return document!=null && document.rows().isEmpty();}

    private final class Records extends AbstractTableModel {
        @Override public int getRowCount() { return document == null ? 0 : seeding()?1:document.rows().size(); }
        @Override public int getColumnCount() { return 3; }
        @Override public String getColumnName(int column) {
            return switch (column) { case 0 -> isStrings() ? "键" : "编号"; case 1 -> isStrings() ? "译文" : "资源路径"; default -> "源行号"; };
        }
        @Override public Class<?> getColumnClass(int column) { return column == 2 ? Integer.class : String.class; }
        @Override public Object getValueAt(int row, int column) {
            if(seeding())return column==0?(isStrings()?firstKey.getText():firstId.getValue().toString()):column==1?"":null;
            var entry = document.rows().get(row);
            return switch (column) { case 0 -> entry.key(); case 1 -> entry.value(); default -> entry.line(); };
        }
        @Override public boolean isCellEditable(int row, int column) { return writable && (seeding()?column==1:column < 2 && document.editable(row) && (column!=0 || document.rows().get(row).keyStart()>=0)); }
    }

    /** Validate before completing the cell; an invalid or stale value stays available for correction. */
    private final class ValueEditor extends DefaultCellEditor {
        private IndexDocument original;
        private long version;
        private int record;
        private int field;

        ValueEditor() { super(new JTextField()); }
        @Override public Component getTableCellEditorComponent(JTable source, Object value, boolean selected, int row, int column) {
            original = document; version = stamp;
            record = source.convertRowIndexToModel(row);
            field = source.convertColumnIndexToModel(column);
            return super.getTableCellEditorComponent(source, value, selected, row, column);
        }
        @Override public boolean stopCellEditing() {
            try {
                if (!writable || version != stamp || original != document) throw new IOException("文档已变化，请重新选择记录");
                String value = getCellEditorValue().toString();
                if (!records.getValueAt(record, field).equals(value)) {
                    if(seeding()&&!isStrings())try{firstId.commitEdit();}catch(java.text.ParseException e){throw new IOException("请输入有效资源编号");}
                    var edit = seeding()?document.firstMapping(isStrings()?firstKey.getText():firstId.getValue().toString(),value):document.edit(record, field, value);
                    committing = true;
                    apply.apply(version, edit);
                }
                return super.stopCellEditing();
            } catch (IOException failure) {
                status.setText(failure.getMessage());
                return false;
            } finally { committing = false; }
        }
    }
}
