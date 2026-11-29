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
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.function.Consumer;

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
        var tabNames=source.sections("tab name");
        int day=0;
        for (int i = 0; i < source.sections().size(); i++) {
            var section = source.sections().get(i);
            switch (section.tag()) {
                case "tab" -> tab = section.values().isEmpty() ? "" : section.values().getFirst().value();
                case "/tab" -> tab = "";
                case "sell item", "item list", "one a day item" -> {
                    String next=i+1<source.sections().size()?source.sections().get(i+1).tag():"";
                    // 70S2's equipmentshop4 ends its integer shelf at the following message.
                    boolean complete=next.equals("/"+section.tag()) || section.tag().equals("sell item")&&next.equals("message");
                    if (!complete || !section.values().stream().allMatch(CatalogFieldsPanel::integer)) {
                        notes.add("[" + section.tag() + "] 的货位边界待核对");
                        continue;
                    }
                    String label = section.tag().equals("sell item") ? "出售物品" :
                            section.tag().equals("one a day item")?"每日货单 "+(++day):tab.isBlank() ? "物品列表" : tab;
                    long separators=section.values().stream().filter(t->t.raw().equals("-2")).count();
                    if(section.tag().equals("sell item")&&separators>0&&tabNames.size()==1&&
                            tabNames.getFirst().values().size()==separators+1){
                        int start=0,n=0;
                        for(int j=0;j<=section.values().size();j++)if(j==section.values().size()||section.values().get(j).raw().equals("-2")){
                            shelves.add(new Shelf(tabNames.getFirst().values().get(n++).value(),section.values().subList(start,j)));start=j+1;
                        }
                    }else shelves.add(new Shelf(label, section.values()));
                }
                case "item" -> {
                    if(!source.sections("log item").isEmpty() && !section.values().isEmpty() &&
                            section.values().stream().allMatch(CatalogFieldsPanel::integer) &&
                            Integer.parseInt(section.values().getFirst().raw())==section.values().size()-1)
                        shelves.add(new Shelf("购买记录跟踪清单",section.values().subList(1,section.values().size())));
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
    private final JTabbedPane tabs = new JTabbedPane();
    private final JTextArea sellingAt = new JTextArea(2,24), description = new JTextArea(3,24);
    private final JLabel icon = new JLabel();
    private final JButton openProduct=new JButton("打开商品定义");
    private final JButton resourceFolder=new JButton("选择图标资源目录");
    private final CommerceCells products,npcs;
    private Map<String,CommerceLoader.Goods> merchandise=Map.of();
    private Consumer<String> open=path->{};
    private boolean refreshing, selecting;
    private int shelfIndex=-1;

    private ShopDesignPanel(Apply apply,boolean binary) {
        super("shop",apply);
        this.binary = binary;
        var bar = new JPanel(new FlowLayout(FlowLayout.LEADING));
        bar.add(new JLabel("货架"));
        bar.add(chooser);
        bar.add(typeLabel);
        bar.add(resourceFolder);
        chooser.setName("shop-shelves");
        add(bar, BorderLayout.NORTH);
        values = grid("resource-values",new String[]{"货位","商品 / ID","配置售价","效果"},
                this::slotCount, (r,c) -> switch(c) {
                    case 0 -> Integer.toString(r+1);
                    case 1 -> selectedShelf().slots().get(r).raw();
                    case 2 -> {var g=goods(r);yield g==null||g.item().price().isBlank()?"—":g.item().price();}
                    default -> {var g=goods(r);yield g==null?"":g.item().effects().replace('\n',' ');}
                }, (r,c) -> {
                    int index = shelfIndex;
                    return c == 1 ? value -> model.slotChange(index,r,value) : null;
                });
        products=new CommerceCells(values,1,r->"items",Object.class);
        values.getColumnModel().getColumn(0).setPreferredWidth(40);
        values.getColumnModel().getColumn(1).setPreferredWidth(210);
        slots.setName("shop-slot-grid");
        slots.setModel(slotCards);
        slots.setLayoutOrientation(JList.HORIZONTAL_WRAP);
        slots.setVisibleRowCount(-1);
        slots.setFixedCellWidth(145);
        slots.setFixedCellHeight(42);
        slots.setCellRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> list,Object value,int row,boolean selected,boolean focus){
                super.getListCellRendererComponent(list,value,row,selected,focus);
                putClientProperty("html.disable",true);var g=goods(row);
                if(g!=null){setIcon(g.icon());setText(g.item().name());setToolTipText(g.item().name()+"/"+selectedShelf().slots().get(row).raw());}
                return this;
            }
        });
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
        sales.setResizeWeight(0.30);
        var goodsPage=new JPanel(new BorderLayout(4,4));
        sellingAt.setName("shop-location");sellingAt.setEditable(false);sellingAt.setLineWrap(true);sellingAt.setWrapStyleWord(true);sellingAt.setBackground(getBackground());
        description.setName("shop-description");description.setEditable(false);description.setLineWrap(true);description.setWrapStyleWord(true);
        openProduct.setEnabled(false);openProduct.addActionListener(e->{var g=goods(values.getSelectedRow());if(g!=null)open.accept(g.item().path());});
        var detail=new JPanel(new BorderLayout(6,2));detail.add(icon,BorderLayout.WEST);detail.add(new JScrollPane(description));detail.add(openProduct,BorderLayout.EAST);
        goodsPage.add(new JScrollPane(sellingAt),BorderLayout.NORTH);goodsPage.add(sales);goodsPage.add(detail,BorderLayout.SOUTH);
        tabs.addTab("在售商品",goodsPage);
        var npc = grid("shop-npc",new String[]{"关联","编号"},()->model.npc()==null?0:1,
                (r,c)->c==0?"销售 NPC":model.npc().raw(),(r,c)->c==1 ? value->model.npcChange(value) : null);
        npcs=new CommerceCells(npc,1,r->"npcs",Object.class);
        tabs.addTab("NPC 引用",new JScrollPane(npc));
        add(tabs,BorderLayout.CENTER);
    }

    @Override String designTitle() { return "NPC 商店"; }
    @Override Shop parse(String text) throws IOException { return read(text,binary); }
    @Override protected String statusText() {
        if(logOnly())return "此清单记录需跟踪购买的物品，首个计数字段随原文保留。";
        if(model.shelves().isEmpty() && model.notes().isEmpty())return "此文件没有配置在售货位。";
        return model.notes().isEmpty() ? "选择货位编辑物品编号，-1 表示原生空位。" : String.join("；",model.notes());
    }
    @Override protected void modelChanged() {
        int old = chooser.getSelectedIndex();
        refreshing = true;
        try {
            chooser.removeAllItems();
            if (model != null) {
                for (var shelf : model.shelves()) chooser.addItem(shelf.name());
                if (!model.shelves().isEmpty()) {
                    int chosen=Math.max(0,Math.min(old,model.shelves().size()-1));
                    if(old<0)for(int i=0;i<model.shelves().size();i++)if(!model.shelves().get(i).slots().isEmpty()){chosen=i;break;}
                    chooser.setSelectedIndex(chosen);
                }
            }
        } finally { refreshing = false; }
        shelfIndex=chooser.getSelectedIndex();
        typeLabel.setText(model == null ? "" : model.type());
        tabs.setTitleAt(0,logOnly()?"购买跟踪名单":"在售商品");
        loadSlots();
    }

    private Shelf selectedShelf() {
        int index = shelfIndex;
        return model != null && index >= 0 && index < model.shelves().size() ? model.shelves().get(index) : null;
    }
    private CommerceLoader.Goods goods(int row){return row<0||row>=slotCount()?null:merchandise.get(selectedShelf().slots().get(row).raw());}
    Set<String> ids(){
        var result=new LinkedHashSet<String>();if(model!=null)for(var shelf:model.shelves())for(var slot:shelf.slots())result.add(slot.raw());
        result.remove("-1");return result;
    }
    String merchant(){return model==null||model.npc()==null?"":model.npc().raw();}
    private boolean logOnly(){return model!=null&&!model.source().sections("log item").isEmpty();}
    void setActions(Consumer<String> go,Runnable chooseResources){
        open=go;resourceFolder.addActionListener(e->chooseResources.run());
    }
    void commerceData(CommerceLoader.Data data){
        merchandise=data.goods();products.update(data.choices());npcs.update(data.choices());
        sellingAt.setText(logOnly()?data.location().replaceFirst("^出售地点","跟踪 NPC 与城镇"):data.location());sellingAt.setCaretPosition(0);slots.repaint();values.repaint();
        if(values.getSelectedRow()<0&&slotCount()>0)values.setRowSelectionInterval(0,0);showDetail(values.getSelectedRow());
    }
    private void showDetail(int row){
        var g=goods(row);openProduct.setEnabled(g!=null);icon.setIcon(g==null?null:g.icon());
        if(g==null){description.setText(row<0?"":selectedShelf().slots().get(row).raw().equals("-1")?"空货位":"没有找到该编号的商品定义");return;}
        var item=g.item();description.setText(item.name()+"/"+selectedShelf().slots().get(row).raw()+"　"+(item.price().isBlank()?"未配置基础售价":"配置售价 "+item.price())
                +"\n"+(item.effects().isBlank()?"未配置效果说明":item.effects())+"\n"+item.path());description.setCaretPosition(0);
        icon.setToolTipText(item.image()+" #"+item.frame());
    }
    private int slotCount() { return selectedShelf() == null ? 0 : selectedShelf().slots().size(); }
    private void loadSlots() {
        slotCards.clear();
        for (int i=0;i<slotCount();i++) {
            String raw = selectedShelf().slots().get(i).raw();
            slotCards.addElement((i+1)+"  ·  "+(raw.equals("-1")?"空位":raw));
        }
        refresh(values);
        if(slotCount()>0)values.setRowSelectionInterval(0,0);else showDetail(-1);
    }
    private void selectSlot(int row, boolean fromGrid) {
        if (selecting || row<0 || row>=slotCount()) return;
        selecting = true;
        try {
            showDetail(row);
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
