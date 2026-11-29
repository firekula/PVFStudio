package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ShopDesignPanel extends CatalogFieldsPanel<ShopDesignPanel.Shop> {
    record Shelf(String name, List<Token> slots) { Shelf { slots = List.copyOf(slots); } }
    record Shop(SourceDocument source, Token npc, String type, List<Shelf> shelves, List<String> notes) {
        Shop { shelves = List.copyOf(shelves); notes = List.copyOf(notes); }
        ScriptEdit npcChange(String value) throws IOException {
            if (npc == null) throw new IOException("缺少可识别的 NPC 编号。");
            return integerEdit(source,npc,value,0,Integer.MAX_VALUE,"商店 NPC 编号");
        }
        ScriptEdit slotChange(int shelf,int slot,String value) throws IOException {
            return integerEdit(source,shelves.get(shelf).slots().get(slot),value,-1,Integer.MAX_VALUE,"货位物品编号");
        }
    }

    static String kind(String path) {
        String name = path.replace('\\','/').toLowerCase(Locale.ROOT);
        return name.endsWith(".shp") && !name.startsWith("cashshop/") ? "shop" : "";
    }
    static ShopDesignPanel create(String path, Apply apply, boolean binaryScript) {
        if (kind(path).isEmpty()) throw new IllegalArgumentException("未识别的 NPC 商店文件：" + path);
        return new ShopDesignPanel(apply,binaryScript);
    }

    static Shop read(String text, boolean binary) throws IOException {
        var source = SourceDocument.parse(text);
        if (!source.diagnostics().isEmpty()) throw new IOException(source.diagnostics().getFirst().message());
        var shelves = new ArrayList<Shelf>();
        var notes = new ArrayList<String>();
        Token npc = null;
        var npcs = source.sections("npc");
        if (npcs.size() == 1 && npcs.getFirst().values().size() == 1 && integer(npcs.getFirst().values().getFirst()))
            npc = npcs.getFirst().values().getFirst();
        else notes.add("NPC 编号缺失或不唯一");
        var types = source.sections("type");
        String type = types.size() == 1 && !types.getFirst().values().isEmpty() ? types.getFirst().values().getFirst().value() : "";
        String tab = "";
        for (int i = 0; i < source.sections().size(); i++) {
            var section = source.sections().get(i);
            switch (section.tag()) {
                case "tab" -> tab = section.values().isEmpty() ? "" : section.values().getFirst().value();
                case "/tab" -> tab = "";
                case "sell item", "item list" -> {
                    if (i + 1 >= source.sections().size() || !source.sections().get(i+1).tag().equals("/" + section.tag())
                            || !section.values().stream().allMatch(CatalogFieldsPanel::integer)) {
                        notes.add("[" + section.tag() + "] 的货位边界待核对");
                        continue;
                    }
                    String label = section.tag().equals("sell item") ? "出售物品" : tab.isBlank() ? "物品列表" : tab;
                    shelves.add(new Shelf(label, section.values()));
                }
                default -> { }
            }
        }
        return new Shop(source,npc,type,shelves,notes);
    }

    private final boolean binary;
    private final JComboBox<String> chooser = new JComboBox<>();
    private final JList<String> slots = new JList<>();
    private final DefaultListModel<String> slotCards = new DefaultListModel<>();
    private final JTable values;
    private final JLabel typeLabel = new JLabel();
    private boolean refreshing, selecting;
    private int shelfIndex=-1;

    private ShopDesignPanel(Apply apply,boolean binary) {
        super("shop",apply);
        this.binary = binary;
        var bar = new JPanel(new FlowLayout(FlowLayout.LEADING));
        bar.add(new JLabel("货架"));
        bar.add(chooser);
        bar.add(typeLabel);
        chooser.setName("shop-shelves");
        add(bar, BorderLayout.NORTH);
        values = grid("resource-values",new String[]{"货位","物品编号","位置状态"},
                this::slotCount, (r,c) -> switch(c) {
                    case 0 -> Integer.toString(r+1);
                    case 1 -> selectedShelf().slots().get(r).raw();
                    default -> selectedShelf().slots().get(r).raw().equals("-1") ? "空位" : "物品引用";
                }, (r,c) -> {
                    int index = shelfIndex;
                    return c == 1 ? value -> model.slotChange(index,r,value) : null;
                });
        slots.setName("shop-slot-grid");
        slots.setModel(slotCards);
        slots.setLayoutOrientation(JList.HORIZONTAL_WRAP);
        slots.setVisibleRowCount(-1);
        slots.setFixedCellWidth(108);
        slots.setFixedCellHeight(35);
        slots.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        slots.addListSelectionListener(e -> selectSlot(slots.getSelectedIndex(), true));
        values.getSelectionModel().addListSelectionListener(e -> selectSlot(values.getSelectedRow(), false));
        chooser.addActionListener(e -> {
            if(refreshing)return;
            if(!finishEditing()){
                refreshing=true;
                try{chooser.setSelectedIndex(shelfIndex);}finally{refreshing=false;}
                return;
            }
            shelfIndex=chooser.getSelectedIndex();
            loadSlots();
        });
        var sales = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(slots),new JScrollPane(values));
        sales.setResizeWeight(0.46);
        var tabs = new JTabbedPane();
        tabs.addTab("货架与空位",sales);
        var npc = grid("shop-npc",new String[]{"关联","编号"},()->model.npc()==null?0:1,
                (r,c)->c==0?"销售 NPC":model.npc().raw(),(r,c)->c==1 ? value->model.npcChange(value) : null);
        tabs.addTab("NPC 引用",new JScrollPane(npc));
        add(tabs,BorderLayout.CENTER);
    }

    @Override String designTitle() { return "NPC 商店"; }
    @Override Shop parse(String text) throws IOException { return read(text,binary); }
    @Override protected String statusText() {
        return model.notes().isEmpty() ? "选择货位编辑物品编号，-1 表示原生空位。" : String.join("；",model.notes());
    }
    @Override protected void modelChanged() {
        int old = chooser.getSelectedIndex();
        refreshing = true;
        try {
            chooser.removeAllItems();
            if (model != null) {
                for (var shelf : model.shelves()) chooser.addItem(shelf.name());
                if (!model.shelves().isEmpty()) chooser.setSelectedIndex(Math.max(0,Math.min(old,model.shelves().size()-1)));
            }
        } finally { refreshing = false; }
        shelfIndex=chooser.getSelectedIndex();
        typeLabel.setText(model == null ? "" : model.type());
        loadSlots();
    }

    private Shelf selectedShelf() {
        int index = shelfIndex;
        return model != null && index >= 0 && index < model.shelves().size() ? model.shelves().get(index) : null;
    }
    private int slotCount() { return selectedShelf() == null ? 0 : selectedShelf().slots().size(); }
    private void loadSlots() {
        slotCards.clear();
        for (int i=0;i<slotCount();i++) {
            String raw = selectedShelf().slots().get(i).raw();
            slotCards.addElement((i+1)+"  ·  "+(raw.equals("-1")?"空位":raw));
        }
        refresh(values);
    }
    private void selectSlot(int row, boolean fromGrid) {
        if (selecting || row<0 || row>=slotCount()) return;
        selecting = true;
        try {
            if (fromGrid) {
                values.setRowSelectionInterval(row,row);
                values.scrollRectToVisible(values.getCellRect(row,1,true));
            } else {
                slots.setSelectedIndex(row);
                slots.ensureIndexIsVisible(row);
            }
        } finally { selecting=false; }
    }
}
