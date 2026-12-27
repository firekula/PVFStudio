package studio.pvf.intellij;

import studio.pvf.preview.GameScript;
import studio.pvf.preview.GamePreview;
import javax.swing.*;
import javax.swing.table.*;
import java.awt.*;
import java.io.IOException;
import java.util.*;
import java.util.List;

/** CHR blocks have repeated attribute names. Never flatten them into item bonuses. */
final class CharacterProfile extends JPanel {
    record Sheet(List<String> headers,List<List<String>> rows){}
    private static final Map<String,String> LABELS=new LinkedHashMap<>();
    static {
        String[][] stats={{"hp max","HP 最大值"},{"mp max","MP 最大值"},{"physical attack","力量"},
            {"magical attack","智力"},{"physical defense","体力"},{"magical defense","精神"},
            {"hp regen speed","HP 恢复"},{"mp regen speed","MP 恢复"},{"attack speed","攻击速度"},
            {"cast speed","施放速度"},{"move speed","移动速度"},{"hit recovery","硬直"},
            {"jump power","跳跃力"},{"jump speed","跳跃速度"},{"inventory limit","负重上限 (g)"},
            {"fire resistance","火属性抗性"},{"water resistance","冰属性抗性"},
            {"light resistance","光属性抗性"},{"dark resistance","暗属性抗性"}};
        for(var stat:stats)LABELS.put(stat[0],stat[1]);
    }
    static Sheet read(List<GameScript.Field> fields,GameScript.Lookup lookup)throws IOException{
        var strings=new GameScript.Strings(lookup,new ArrayList<>());
        var names=GameScript.values(fields,"growtype name");
        var headers=new ArrayList<>(List.of("属性","初始值"));
        var columns=new ArrayList<Map<String,String>>();
        columns.add(new HashMap<>());
        Map<String,String> current=null;
        for(var field:fields){
            String tag=field.tag();
            if(tag.equals("initial value"))current=columns.getFirst();
            else if(tag.matches("growtype [1-9][0-9]*")){
                int n=GameScript.integer(tag.substring(9),0);
                String name=n>0&&n<=names.size()?strings.resolve(names.get(n-1)):"";
                headers.add(name.isBlank()||name.startsWith("<")?tag:name);
                current=new HashMap<>();
                columns.add(current);
            }else if(tag.startsWith("awakening")||tag.startsWith("/growtype")||tag.equals("/initial value")||tag.equals("module damage rate"))current=null;
            else if(current!=null&&LABELS.containsKey(tag)&&!field.values().isEmpty())current.putIfAbsent(tag,field.text());
        }
        var rows=new ArrayList<List<String>>();
        LABELS.forEach((tag,label)->{
            if(columns.stream().noneMatch(c->c.containsKey(tag)))return;
            var row=new ArrayList<>(List.of(label));
            for(var col:columns)row.add(col.getOrDefault(tag,"—"));
            rows.add(List.copyOf(row));
        });
        return new Sheet(List.copyOf(headers),List.copyOf(rows));
    }

    CharacterProfile(){super(new BorderLayout(0,10));setBorder(BorderFactory.createEmptyBorder(14,14,14,14));}
    void showProfile(String name,Sheet sheet,GamePreview model,String mode){
        removeAll();
        var head=new JPanel(new GridLayout(0,1,0,6));
        var title=new JLabel(name+"   /   初始属性与职业成长");
        title.setFont(title.getFont().deriveFont(Font.BOLD,17f));title.setForeground(EditorStyle.jade());
        head.add(title);
        head.add(new JLabel("各列为 CHR 原值，未叠加装备或换算百分比。横线表示未配置。"));
        if(model!=null){
            var actor=model.appearance();
            String path=Objects.toString(actor.bodyAnimation(),"未解析到本体动画");
            var label=new JLabel(mode+"   ·   "+actor.actions().size()+" 个动作   ·   "+path);
            label.setToolTipText(path);label.setForeground(EditorStyle.muted());head.add(label);
        }
        add(head,BorderLayout.NORTH);
        if(sheet.rows().isEmpty())add(new JLabel("没有可识别的初始属性或成长区段"));
        else {
            var table=new JTable(new AbstractTableModel(){
                public int getRowCount(){return sheet.rows().size();}
                public int getColumnCount(){return sheet.headers().size();}
                public String getColumnName(int col){return sheet.headers().get(col);}
                public Object getValueAt(int row,int col){return sheet.rows().get(row).get(col);}
            }){
                public boolean getScrollableTracksViewportWidth(){return getParent()!=null&&getParent().getWidth()>=getPreferredSize().width;}
            };
            table.setName("character-growth");table.setRowHeight(31);table.setShowVerticalLines(false);
            table.getTableHeader().setReorderingAllowed(false);
            table.getColumnModel().getColumn(0).setMinWidth(112);
            table.setDefaultRenderer(Object.class,new DefaultTableCellRenderer(){
                public Component getTableCellRendererComponent(JTable t,Object value,boolean selected,boolean focus,int row,int col){
                    super.getTableCellRendererComponent(t,value,selected,focus,row,col);
                    setHorizontalAlignment(col==0?LEFT:CENTER);
                    setBorder(BorderFactory.createEmptyBorder(0,8,0,8));
                    if(!selected){
                        setBackground(row%2==0?EditorStyle.surface():EditorStyle.rail());
                        setForeground(col==1?EditorStyle.jade():col==0?EditorStyle.muted():EditorStyle.ink());
                    }
                    return this;
                }
            });
            var scroll=new JScrollPane(table);scroll.setBorder(null);add(scroll);
        }
        revalidate();repaint();
    }
}
