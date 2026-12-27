package studio.pvf.intellij;

import studio.pvf.preview.GameScript;
import studio.pvf.workspace.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/** Read-only summary. All writes, including saving unsaved tabs, stay in the export workflow. */
final class StudioReview extends JPanel {
    record Input(String text,Charset charset,boolean unsaved,boolean binary){}
    record Delta(String label,String before,String after){}
    record Change(String path,String name,boolean live,boolean unsaved,Delta delta){}
    private static final Map<String,String> LABELS=Map.ofEntries(
            Map.entry("name","名称"),Map.entry("minimum level","需求等级"),Map.entry("durability","耐久度"),
            Map.entry("monster","怪物"),Map.entry("npc","NPC"),Map.entry("animation","动画"),Map.entry("tile","地块"),
            Map.entry("map specification","房间地图"),Map.entry("boss map specification","首领房间地图"),
            Map.entry("consume mp","MP 消耗"),Map.entry("cool time","冷却时间"),Map.entry("price","价格"),
            Map.entry("casting time","施放时间"),Map.entry("required level","学习等级"),Map.entry("maximum level","最高等级"));
    static List<Change> describe(PvfWorkspace current,Map<String,Input> open)throws IOException{
        var changes=new ArrayList<Change>();
        var paths=new LinkedHashSet<>(open.keySet());paths.addAll(new TreeSet<>(current.dirtyPaths()));
        var charset=PvfTextEncoding.defaultCharset(current.archive().format());
        var originalPaths=new HashSet<String>();for(var e:current.archive().entries())originalPaths.add(e.path());
        long budget=16L*1024*1024;
        for(String path:paths){
            var input=open.get(path);
            boolean live=current.contains(path),pending=input!=null&&input.unsaved();
            String name=StudioContents.stem(path);Delta delta;
            if(!live)delta=new Delta("已删除或移动","","");
            else if(!originalPaths.contains(path))delta=new Delta("新增或移入","","");
            else if(input!=null&&input.binary())delta=new Delta("二进制字段，打开文件可查看详细差异","","");
            else if(current.length(path)>1_000_000||current.archive().entry(path).length()>1_000_000||budget<=0)
                delta=new Delta("体积较大，打开文件可查看详细差异","","");
            else try{
                var encoding=input!=null?input.charset():current.entryCharset(path,current.readBytes(path),charset,true);
                var before=current.readOriginalText(path,encoding);
                var after=input==null?current.readText(path,encoding):input.text();
                budget-=before.length()+after.length();
                name=StudioContents.readable(GameScript.value(GameScript.fields(after),"name"),path);
                delta=diff(before,after);
            }catch(IOException|RuntimeException unsupported){
                delta=new Delta("无法概览，打开文件查看详情","","");
            }
            changes.add(new Change(path,name,live,pending,delta));
        }
        return List.copyOf(changes);
    }
    private record Key(String tag,int occurrence){}
    private static Map<Key,List<String>> values(String text){
        var values=new LinkedHashMap<Key,List<String>>();
        var counts=new HashMap<String,Integer>();
        for(var field:GameScript.fields(text)){
            if(field.tag().startsWith("/"))continue;
            values.put(new Key(field.tag(),counts.merge(field.tag(),1,Integer::sum)),field.values());
        }
        return values;
    }
    static Delta diff(String before,String after){
        var left=values(before);var right=values(after);
        var keys=new LinkedHashSet<>(left.keySet());keys.addAll(right.keySet());
        keys.removeIf(key->Objects.equals(left.get(key),right.get(key)));
        if(!keys.isEmpty()){
            var key=keys.getFirst();String tag=LABELS.getOrDefault(key.tag(),"["+key.tag()+"]");
            if(key.occurrence()>1)tag+=" · "+key.occurrence();
            if(keys.size()>1)tag+=" 等 "+keys.size()+" 处";
            return difference(tag,left.getOrDefault(key,List.of()),right.getOrDefault(key,List.of()));
        }
        var a=before.lines().toList();var b=after.lines().toList();
        if(a.equals(b))return new Delta("文本内容相同，请核对换行或文件状态","","");
        return difference("内容变更",a,b);
    }
    private static Delta difference(String tag,List<String> left,List<String> right){
        int start=0,end=0,n=Math.min(left.size(),right.size());
        while(start<n&&left.get(start).equals(right.get(start)))start++;
        while(end<n-start&&left.get(left.size()-1-end).equals(right.get(right.size()-1-end)))end++;
        return new Delta(tag,part(left,start,end),part(right,start,end));
    }
    private static String part(List<String> data,int start,int end){
        if(start>=data.size()-end)return "—";
        int last=Math.min(start+6,data.size()-end);
        String text=String.join(" ",data.subList(start,last)).replaceAll("\\p{Cntrl}"," ");
        return text.length()>100?text.substring(0,100)+"…":last<data.size()-end?text+"…":text;
    }
    StudioReview(List<Change> rows,Path path,boolean backup,Runnable back,Consumer<String> open,Runnable export){
        super(new BorderLayout(0,14));setName("studio-review");setBackground(EditorStyle.surface());
        setBorder(BorderFactory.createEmptyBorder(20,22,18,22));setMinimumSize(new Dimension(380,280));
        long count=rows.stream().filter(Change::unsaved).count();
        var heading=new JPanel(new BorderLayout(0,6));heading.setOpaque(false);
        var title=text("核对工作区改动",EditorStyle.ink());title.setFont(title.getFont().deriveFont(Font.BOLD,20f));
        var cancel=new JButton("返回编辑",EditorStyle.symbol("back"));cancel.setName("studio-back");
        EditorStyle.button(cancel,EditorStyle.Tone.QUIET);cancel.addActionListener(e->back.run());
        registerKeyboardAction(e->back.run(),KeyStroke.getKeyStroke("ESCAPE"),WHEN_IN_FOCUSED_WINDOW);
        heading.add(title);heading.add(cancel,BorderLayout.EAST);
        heading.add(text("共涉及 "+rows.size()+" 个文件，继续导出时会先保存 "+count+" 项未保存编辑。",EditorStyle.muted()),BorderLayout.SOUTH);
        add(heading,BorderLayout.NORTH);
        if(rows.isEmpty()){
            var label=text("尚无改动，可以将原包导出到新位置。",EditorStyle.muted());label.setHorizontalAlignment(SwingConstants.CENTER);add(label);
        }else{
            var list=new JList<>(rows.toArray(Change[]::new));list.setName("studio-review-list");list.setBackground(getBackground());
            list.setFixedCellHeight(98);list.setFixedCellWidth(330);list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setCellRenderer(new ChangeView());
            list.addMouseListener(new MouseAdapter(){
                public void mouseClicked(MouseEvent e){
                    int i=list.locationToIndex(e.getPoint());
                    if(SwingUtilities.isLeftMouseButton(e)&&i>=0&&list.getCellBounds(i,i).contains(e.getPoint())&&rows.get(i).live())open.accept(rows.get(i).path());
                }
            });
            list.registerKeyboardAction(e->{
                var row=list.getSelectedValue();if(row!=null&&row.live())open.accept(row.path());
            },KeyStroke.getKeyStroke("ENTER"),WHEN_FOCUSED);
            var scroll=new JScrollPane(list,JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            scroll.setBorder(BorderFactory.createMatteBorder(1,0,0,0,EditorStyle.border()));add(scroll);
        }
        var bottom=new JPanel(new BorderLayout(0,14));bottom.setOpaque(false);
        var info=new JPanel(new GridLayout(0,1,0,9));info.setBackground(EditorStyle.rail());info.setBorder(BorderFactory.createEmptyBorder(13,16,13,16));
        var source=text("只读原包     "+path.getFileName(),EditorStyle.ink());source.setToolTipText(path.toString());info.add(source);
        info.add(text("导出范围     整个工作区，含已保存草稿"+(backup?"   ·   自动备份已开启":"   ·   自动备份已关闭"),EditorStyle.muted()));
        info.add(text("选择另存位置后将检查原包和目标文件，写入后重新读取校验。",EditorStyle.muted()));
        bottom.add(info);
        var controls=new JPanel(new BorderLayout());controls.setOpaque(false);
        var submit=new JButton("选择位置并导出新 PVF",EditorStyle.symbol("export"));
        submit.setName("studio-confirm-export");EditorStyle.button(submit,EditorStyle.Tone.PRIMARY);
        submit.setBorder(BorderFactory.createEmptyBorder(9,16,9,16));submit.addActionListener(e->export.run());
        controls.add(submit,BorderLayout.EAST);controls.add(text("点击条目可返回编辑  ·  每项只显示首处改动",EditorStyle.muted()));
        bottom.add(controls,BorderLayout.SOUTH);add(bottom,BorderLayout.SOUTH);
    }
    private static JLabel text(String value,Color color){
        var l=new JLabel();l.putClientProperty("html.disable",true);l.setText(value);l.setForeground(color);return l;
    }
    private static final class ChangeView extends JPanel implements ListCellRenderer<Change>{
        final JLabel title=text("",EditorStyle.ink()),path=text("",EditorStyle.muted()),tag=text("",EditorStyle.ink());
        final JLabel label=text("",EditorStyle.muted()),before=text("",EditorStyle.muted()),after=text("",EditorStyle.jade()),mark=new JLabel();
        ChangeView(){
            super(new BorderLayout(11,7));setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,1,0,EditorStyle.border()),
                    BorderFactory.createEmptyBorder(10,8,10,8)));
            title.setFont(title.getFont().deriveFont(Font.BOLD,14f));
            var rows=new JPanel(new GridLayout(2,1,0,3));rows.setOpaque(false);rows.add(title);rows.add(path);
            var key=new JPanel(new BorderLayout(10,0));key.setOpaque(false);key.add(mark,BorderLayout.WEST);key.add(rows);key.add(label,BorderLayout.EAST);add(key);
            var value=new JPanel(new GridLayout(1,3,14,0));value.setOpaque(false);value.setBorder(BorderFactory.createEmptyBorder(0,46,0,0));
            before.setHorizontalAlignment(SwingConstants.RIGHT);value.add(tag);value.add(before);value.add(after);add(value,BorderLayout.SOUTH);
        }
        public Component getListCellRendererComponent(JList<? extends Change> list,Change value,int i,boolean selected,boolean focus){
            setBackground(selected?EditorStyle.selected():EditorStyle.surface());
            mark.setIcon(PvfFileIcons.forEntry(value.path(),false,false));
            title.setText(value.name()+(value.live()?"    ›":""));path.setText(value.path());
            label.setText(value.unsaved()?"未保存":"草稿已保存");label.setForeground(value.unsaved()?EditorStyle.amber():EditorStyle.muted());
            var delta=value.delta();tag.setText(delta.label());before.setText(delta.before());
            after.setText(delta.after().isEmpty()?"":"→    "+delta.after());return this;
        }
    }
}
