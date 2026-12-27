package studio.pvf.intellij;

import studio.pvf.preview.GameScript;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

final class NpcLinks extends JPanel {
    record Link(String label,String path){public String toString(){return label;}}
    private final JList<Link> list=new JList<>();
    private final JLabel status=new JLabel("正在读取关联…");
    private Consumer<String> open;
    private final JComboBox<String> filter=new JComboBox<>(new String[]{"全部","任务","商店和商品","功能"});
    private List<Link> entries=List.of();
    private void refresh(){
        var visible=entries.stream().filter(link->switch(filter.getSelectedIndex()){
            case 1->link.path().endsWith(".qst");
            case 2->!link.path().isEmpty()&&!link.path().endsWith(".qst");
            case 3->link.path().isEmpty();
            default->true;
        }).toArray(Link[]::new);
        list.setListData(visible);
        status.setText(visible.length==0?"未找到关联记录":"共 "+visible.length+" 条   ·   点击打开关联文件");
    }
    NpcLinks(){
        super(new BorderLayout(0,8));
        setBorder(BorderFactory.createEmptyBorder(10,10,10,10));
        list.setName("npc-relations");list.setFixedCellHeight(32);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.addListSelectionListener(e->{
            Link link=list.getSelectedValue();
            if(!e.getValueIsAdjusting()&&link!=null&&!link.path().isEmpty()){
                list.clearSelection();open.accept(link.path());
            }
        });
        var top=new JPanel(new BorderLayout(8,0));
        filter.addActionListener(e->refresh());top.add(filter,BorderLayout.WEST);top.add(status);
        add(top,BorderLayout.NORTH);add(new JScrollPane(list));
    }
    void showLinks(List<Link> rows,Consumer<String> jump){
        open=jump;entries=List.copyOf(rows);refresh();
    }
    static List<Link> read(String path,String text,GameScript.Lookup lookup)throws IOException{
        var rows=new ArrayList<Link>();
        var strings=new GameScript.Strings(lookup,new ArrayList<>());
        for(String role:GameScript.values(GameScript.fields(text),"role")){
            if(!role.startsWith("["))continue;
            String key=GameScript.flag(role);
            String name=switch(key){
                case "item shop","itemshop"->"商店";case "disjoint item"->"分解";case "product item"->"生产";
                case "upgrade item"->"强化";case "item storage"->"仓库";case "guild"->"公会";
                case "recover stamina"->"恢复疲劳";case "post box"->"邮箱";case "sera shop"->"商城";
                case "automat","coke vending machine"->"自动售货机";case "avagacha"->"装扮抽取";default->key;};
            rows.add(new Link("功能    "+name,""));
        }
        var ids=new HashSet<String>();
        GameScript.catalog(lookup.read("npc/npc.lst")).forEach((id,file)->{if(("npc/"+file).equals(path))ids.add(id.toString());});
        if(ids.isEmpty())return rows;
        var goods=new HashMap<Integer,String>();
        for(String dir:List.of("equipment","stackable"))
            GameScript.catalog(lookup.read(dir+"/"+dir+".lst")).forEach((id,file)->goods.putIfAbsent(id,dir+"/"+file));
        for(String dir:List.of("quest","itemshop")){
            for(var entry:GameScript.catalog(lookup.read(dir+"/"+dir+".lst")).entrySet()){
                String file=dir+"/"+entry.getValue();
                try{
                    var fields=GameScript.fields(lookup.read(file));
                    boolean shop=dir.equals("itemshop"),start=ids.contains(GameScript.value(fields,shop?"npc":"npc index"));
                    boolean end=!shop&&ids.contains(GameScript.value(fields,"complete npc index"));
                    if(!start&&!end)continue;
                    String kind=shop?"商店":start&&end?"发布和完成":start?"发布任务":"完成任务";
                    String name=strings.resolve(GameScript.value(fields,"name"));
                    rows.add(new Link(kind+"    #"+entry.getKey()+"   "+(name.isBlank()?file:name),file));
                    if(shop)for(String token:new LinkedHashSet<>(GameScript.values(fields,"sell item"))){
                        String item=goods.get(GameScript.integer(token,-1));
                        if(item==null)continue;
                        String title=strings.resolve(GameScript.value(GameScript.fields(lookup.read(item)),"name"));
                        rows.add(new Link("      商品   #"+token+"   "+(title.isBlank()?item:title),item));
                    }
                }catch(IOException|IllegalArgumentException unavailable){/* Skip unreadable unrelated entries. */}
            }
        }
        return rows;
    }
}
