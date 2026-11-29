package studio.pvf.intellij;

import studio.pvf.sceneedit.CashShopDocument;
import studio.pvf.sceneedit.ScriptEdit;
import java.awt.*;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;

final class CashShopDesignPanel extends ResourceDesignPanel<CashShopDocument> {
    private static final String ALL = "全部货架";
    private static final Map<String,String> SECTIONS = Map.of("avatar","装扮","coin","复活币","item","道具",
            "premium","会员","creature","宠物","package","礼包","recoveryitem","恢复品","visual","外观","material","材料",
            "avatar coin","装扮代币");
    private final Apply apply;
    private final boolean binary;
    private final boolean regional;
    private final JPanel firstItemBar=new JPanel(new FlowLayout(FlowLayout.LEADING));
    private final JSpinner firstCommodity=new JSpinner(new SpinnerNumberModel(10000,1,Integer.MAX_VALUE,1));
    private final Goods goods = new Goods();
    private final Details details = new Details();
    private final Restrictions restrictions = new Restrictions();
    private final JTable stockTable = grid(goods, "resource-values");
    private final JTable detailTable = grid(details, "cashshop-native-fields");
    private final JTable ruleTable = grid(restrictions, "cashshop-restrictions");
    private final TableRowSorter<Goods> sorter = new TableRowSorter<>(goods);
    private final JComboBox<String> shelves = new JComboBox<>();
    private final JLabel count = new JLabel();
    private final JLabel status = new JLabel(" ");
    private final JTextArea notes = new JTextArea();
    private final JTabbedPane tabs = new JTabbedPane();
    private final Map<String,Integer> counts = new LinkedHashMap<>();
    private CashShopDocument document;
    private int selected = -1;
    private long stamp;
    private boolean writable;
    private boolean installing;
    private boolean committing;
    private String visibleShelf=ALL;

    static String kind(String path) {
        String lower = path.replace('\\','/').toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "etc/newcashshop.etc", "etc/newcashshop.etc.chi", "etc/newcashshop.etc.jap",
                    "etc/newcashshop.etc.kor", "etc/ori_newcashshop.etc" -> "cashshop";
            default -> "";
        };
    }

    static CashShopDesignPanel create(String path, Apply apply, boolean binaryScript) {
        if (kind(path).isEmpty()) throw new IllegalArgumentException("未识别的商城文件：" + path);
        return new CashShopDesignPanel(apply, binaryScript,path.toLowerCase(Locale.ROOT).matches(".*\\.etc\\.(chi|kor|jap)$"));
    }

    private CashShopDesignPanel(Apply apply, boolean binary,boolean regional) {
        this.apply = apply;
        this.binary = binary;
        this.regional=regional;
        setName("resource-design-cashshop");
        setLayout(new BorderLayout(4,4));
        setBorder(BorderFactory.createEmptyBorder(6,8,6,8));
        shelves.setName("cashshop-shelves");
        shelves.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int i, boolean selected, boolean focus) {
                String key = value == null ? ALL : value.toString();
                String label = SECTIONS.getOrDefault(key, key);
                if (counts.containsKey(key)) label += "（" + counts.get(key) + "）";
                return super.getListCellRendererComponent(list, label, i, selected, focus);
            }
        });
        var bar = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        bar.add(new JLabel("货架分区"));
        bar.add(shelves);
        bar.add(count);
        firstItemBar.add(new JLabel("首条商品号"));firstItemBar.add(firstCommodity);bar.add(firstItemBar);
        firstCommodity.addChangeListener(e->goods.fireTableDataChanged());
        firstItemBar.setVisible(false);
        stockTable.setRowSorter(sorter);
        stockTable.getColumnModel().getColumn(5).setPreferredWidth(180);
        stockTable.getColumnModel().getColumn(6).setPreferredWidth(140);
        shelves.addActionListener(event -> {
            if (installing) return;
            if (!finishEditing()) {
                installing=true;
                try { shelves.setSelectedItem(visibleShelf); } finally { installing=false; }
                return;
            }
            filterShelf();
        });
        stockTable.getSelectionModel().addListSelectionListener(event -> {
            if (event.getValueIsAdjusting() || installing) return;
            int target = stockTable.getSelectedRow();
            int next=target<0?-1:stockTable.convertRowIndexToModel(target);
            if (next!=selected && detailTable.isEditing() && !detailTable.getCellEditor().stopCellEditing()) {
                installing=true;
                try {
                    int prior=selected<0?-1:stockTable.convertRowIndexToView(selected);
                    if(prior<0)stockTable.clearSelection();else stockTable.setRowSelectionInterval(prior,prior);
                } finally { installing=false; }
                return;
            }
            selected = next;
            details.fireTableDataChanged();
        });

        var detailBox = new JPanel(new BorderLayout());
        detailBox.setBorder(BorderFactory.createTitledBorder("所选商品的原生字段"));
        detailBox.add(new JScrollPane(detailTable));
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(stockTable), detailBox);
        split.setResizeWeight(0.65);
        split.setDividerLocation(0.65);
        var stock = new JPanel(new BorderLayout(4,4));
        stock.add(bar, BorderLayout.NORTH);
        stock.add(split, BorderLayout.CENTER);
        notes.setEditable(false);
        notes.setLineWrap(true);
        tabs.addTab("商品货架", stock);
        tabs.addTab("赠送与购买限制", new JScrollPane(ruleTable));
        tabs.addTab("区段说明", new JScrollPane(notes));
        add(tabs, BorderLayout.CENTER);
        status.setName("resource-status");
        add(status, BorderLayout.SOUTH);
    }

    @Override String designTitle() { return "商城货架"; }
    @Override CashShopDocument parse(String source) throws IOException { return CashShopDocument.parse(source, binary); }

    @Override void install(CashShopDocument next, long version, boolean allow, String error) {
        String message = error == null ? "" : error;
        boolean changed = document != next;
        if (!committing && (stamp != version || changed)) {
            for (var t : new JTable[]{stockTable, detailTable, ruleTable}) if (t.isEditing()) t.getCellEditor().cancelCellEditing();
        }
        document = next;
        firstItemBar.setVisible(seeding());
        stamp = version;
        writable = allow && next != null && message.isEmpty();
        status.setText(message.isEmpty() ? "同号状态依据已解析货架中的先后顺序；物品可售性由对应版本的物品目录决定。" : message);
        if(seeding() && message.isEmpty())status.setText("填写物品编号以建立首条商品。数量初始为 1，售价初始为 0。");
        if (!changed) return;
        int previous = selected;
        String oldShelf = (String)shelves.getSelectedItem();
        installing = true;
        try {
            counts.clear();
            shelves.removeAllItems();
            shelves.addItem(ALL);
            if (next != null) next.rows().forEach(row -> counts.merge(row.section(), 1, Integer::sum));
            counts.keySet().forEach(shelves::addItem);
            if (counts.containsKey(oldShelf)) shelves.setSelectedItem(oldShelf);
            goods.fireTableDataChanged();
            restrictions.fireTableDataChanged();
            notes.setText(next == null ? "" : String.join("\n",next.notes()));
            notes.setCaretPosition(0);
            tabs.setTitleAt(2, next == null || next.notes().isEmpty() ? "区段说明" : "区段说明（" + next.notes().size() + "）");
        } finally { installing = false; }
        filterShelf();
        if (previous >= 0 && previous < goods.getRowCount()) {
            int view = stockTable.convertRowIndexToView(previous);
            if (view >= 0) stockTable.setRowSelectionInterval(view, view);
        }
        details.fireTableDataChanged();
    }

    private void filterShelf() {
        String key = (String)shelves.getSelectedItem();
        visibleShelf=key==null?ALL:key;
        sorter.setRowFilter(key == null || key.equals(ALL) ? null : new RowFilter<>() {
            @Override public boolean include(Entry<? extends Goods,? extends Integer> entry) {
                return document != null && !seeding() && key.equals(document.rows().get(entry.getIdentifier()).section());
            }
        });
        if (stockTable.getSelectedRow() < 0 && stockTable.getRowCount() > 0) stockTable.setRowSelectionInterval(0,0);
        selected = stockTable.getSelectedRow() < 0 ? -1 : stockTable.convertRowIndexToModel(stockTable.getSelectedRow());
        count.setText(stockTable.getRowCount() + " / " + goods.getRowCount() + " 条商品记录");
    }

    @Override boolean finishEditing() {
        for (var table : new JTable[]{stockTable, detailTable, ruleTable}) {
            if (table.isEditing() && !table.getCellEditor().stopCellEditing()) return false;
        }
        return true;
    }

    private JTable grid(ShopTable model, String name) {
        var table = new JTable(model) {
            @Override public boolean editCellAt(int row,int col,java.util.EventObject event) {
                if (!isEditing() && !finishEditing()) return false;
                return super.editCellAt(row,col,event);
            }
        };
        table.setName(name);
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        table.setDefaultEditor(String.class, new ShopEditor(model));
        return table;
    }

    private abstract class ShopTable extends AbstractTableModel {
        final String[] headers;
        ShopTable(String... headers) { this.headers = headers; }
        @Override public int getColumnCount() { return headers.length; }
        @Override public String getColumnName(int column) { return headers[column]; }
        @Override public Class<?> getColumnClass(int column) { return String.class; }
        abstract Target target(int row, int column);
        @Override public boolean isCellEditable(int row, int column) { return writable && target(row,column) != null; }
    }

    private record Target(boolean rule, int row, int nativeIndex) { }
    private boolean seeding(){return document!=null && document.acceptsFirstItem();}

    private final class Goods extends ShopTable {
        Goods() { super("分区","商品号","物品编号","数量 / 装扮属性","售价","名称","同号状态"); }
        @Override public int getRowCount() { return document == null ? 0 : seeding()?1:document.rows().size(); }
        @Override Target target(int r, int c) {
            if(seeding())return c==2?new Target(false,-1,1):null;
            var row = document.rows().get(r);
            int i = switch (c) {
                case 1 -> 0; case 2 -> 1; case 3 -> row.quantityIndex();
                case 4 -> row.priceIndex(); case 5 -> row.labelIndex(); default -> -1;
            };
            return i >= 0 ? new Target(false,r,i) : null;
        }
        @Override public Object getValueAt(int r, int c) {
            if(seeding())return switch(c){case 0->regional?"地区道具":"道具";case 1->firstCommodity.getValue().toString();
                case 2,5->"";case 3->"1";case 4->"0";default->"新增";};
            var row = document.rows().get(r);
            if (c == 0) return SECTIONS.getOrDefault(row.section(),row.section());
            if (c == 6) {
                if (row.commodity() <= 0) return "保留编号";
                return document.lastCandidate(r) ? "同号末行" : "有后续同号";
            }
            var t = target(r,c);
            return t == null ? "—" : document.value(r,t.nativeIndex());
        }
    }

    private final class Details extends ShopTable {
        Details() { super("原始序位","字段","原生值"); }
        @Override public int getRowCount() {
            return document == null || selected < 0 || selected >= document.rows().size() ? 0 : document.rows().get(selected).tokens().size();
        }
        @Override Target target(int r, int c) { return c == 2 ? new Target(false,selected,r) : null; }
        @Override public Object getValueAt(int r, int c) {
            return switch (c) {
                case 0 -> Integer.toString(r + 1);
                case 1 -> document.rows().get(selected).fieldName(r);
                default -> document.value(selected,r);
            };
        }
    }

    private final class Restrictions extends ShopTable {
        Restrictions() { super("规则区段","原生值"); }
        @Override public int getRowCount() { return document == null ? 0 : document.rules().size(); }
        @Override Target target(int r, int c) { return c == 1 ? new Target(true,r,0) : null; }
        @Override public Object getValueAt(int r, int c) {
            var rule = document.rules().get(r);
            return c == 0 ? rule.section() : rule.token().raw();
        }
    }

    private final class ShopEditor extends DefaultCellEditor {
        private final ShopTable model;
        private Target target;
        private CashShopDocument original;
        private String initial;
        private long version;
        ShopEditor(ShopTable model) { super(new JTextField()); this.model = model; }
        @Override public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row, int col) {
            target = model.target(table.convertRowIndexToModel(row),table.convertColumnIndexToModel(col));
            original = document;
            version = stamp;
            initial = value.toString();
            return super.getTableCellEditorComponent(table,value,selected,row,col);
        }
        @Override public boolean stopCellEditing() {
            if (committing) return true;
            try {
                if (!writable || original != document || version != stamp) throw new IOException("当前商品来源已变化，请重新选择。");
                String text = getCellEditorValue().toString();
                if (!text.equals(initial)) {
                    if(target.row()<0)try{firstCommodity.commitEdit();}catch(java.text.ParseException e){throw new IOException("请输入有效商品号");}
                    ScriptEdit edit = target.row()<0?original.firstItem(regional,(Integer)firstCommodity.getValue(),text):
                            target.rule() ? original.changeRule(target.row(),text)
                            : original.change(target.row(), target.nativeIndex(), text);
                    committing = true;
                    apply.apply(version, edit);
                }
                return super.stopCellEditing();
            } catch (IOException invalid) {
                status.setText(invalid.getMessage());
                return false;
            } finally { committing = false; }
        }
    }
}
