package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import studio.pvf.workspace.BinaryScriptCodec;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The section picker selects an actual table occurrence. Virtual rows point into the original token stream. */
final class RemainingEtcPanel extends CatalogFieldsPanel<RemainingEtcPanel.Book> {
    record Sheet(String tag,String label,List<String> columns,List<Token> values,int insertAt,boolean insertString) {
        int rows() { return values.isEmpty() ? (insertAt>=0 ? 1 : 0) : (values.size()+columns.size()-1)/columns.size(); }
        @Override public String toString(){return label;}
    }
    record Book(SourceDocument source,List<Sheet> sheets,NativeSectionsPanel.Outline literals) {
        String value(Sheet sheet,int row,int col) throws IOException {
            int i=row*sheet.columns.size()+col;
            if(sheet.tag.equals("release-line"))return sheet.values.get(i).raw();
            if(sheet.tag.equals("template-heading"))return i<sheet.values.size()?sheet.values.get(i).value():"";
            return i<sheet.values.size()?literals.value(sheet.values.get(i)):"";
        }
        ScriptEdit edit(Sheet sheet,int row,int col,String value)throws IOException {
            int i=row*sheet.columns.size()+col;
            if(sheet.tag.equals("zone-count"))throw new IOException("区间数来自后续等级区间数量");
            if(sheet.tag.equals("template-heading")){
                String name=value.strip();
                if(name.isEmpty() || name.startsWith("/") || name.matches("(?s).*[\\[\\]\\p{Cntrl}].*"))
                    throw new IOException("请输入原生区段名");
                String open="["+name+"]", close="[/"+name+"]", nl=source.newline();
                if(sheet.values.isEmpty())return source.replace("新增模板区段",new SourceDocument.Range(sheet.insertAt,sheet.insertAt),nl+open+nl+close+nl);
                var previous=sheet.values.getFirst();
                var changes=new ArrayList<ScriptEdit.Replacement>();
                changes.add(source.replacement(previous.range(),open));
                if(sheet.values.size()>1)changes.add(source.replacement(sheet.values.get(1).range(),close));
                return new ScriptEdit("修改模板区段名",source.text(),changes);
            }
            if(sheet.tag.equals("release-line")){
                if(value.contains("`") || value.contains("\n") || value.contains("\r"))throw new IOException("请输入一行公告正文");
                return source.replace("修改公告正文",sheet.values.get(i).range(),value);
            }
            if(i<sheet.values.size()){
                var token=sheet.values.get(i);
                if((sheet.tag.equals("world drop")||materialIndex(sheet.tag))&&token.raw().matches("[+-]?\\d+")&&NativeField.integer(value)==-1)
                    throw new IOException("-1 为本组记录的结束标记");
                if(materialIndex(sheet.tag)&&(materialMarker(token)||value.equals(",")||value.equals("->")))
                    throw new IOException("材料与任务映射的分隔符不能作为字段值");
                if(sheet.tag.equals("emoticon tag")&&value.equals("$END"))
                    throw new IOException("$END 为表情触发词组结束标记");
                return literals.edit(token,value);
            }
            if(sheet.insertAt<0||row!=0||col!=0 || value.isBlank())throw new IOException("请选择已有记录");
            String token;
            if(sheet.insertString) {
                if(value.contains("`") || value.chars().anyMatch(Character::isISOControl))throw new IOException("请输入单行文字");
                token=literals.binary()?BinaryScriptCodec.quote(value):"`"+value+"`";
            } else {
                token=Integer.toString(NativeField.integer(value));
                if(sheet.tag.equals("breakaway section"))token+=" 40 59";
                if(sheet.tag.equals("exp reward"))token+=" 25 25 25";
                if(sheet.tag.equals("schedule")){
                    token+=" 3 1 `2011-05-31 00:00:00` `2030-12-31 23:59:59` `SAT` `20:00:00` `20:59:59`";
                    if(source.sections().isEmpty())token="[schedule]"+source.newline()+token+source.newline()+"[/schedule]";
                }
            }
            return source.replace("添加"+sheet.columns.getFirst(),new SourceDocument.Range(sheet.insertAt,sheet.insertAt),source.newline()+token+source.newline());
        }
    }
    private final RemainingEtcProfiles.Profile profile;
    private final String path;
    private final boolean binary;
    private final JComboBox<Sheet> group=new JComboBox<>();
    private final JTable table;
    private List<String> headings=List.of("记录","原生值");
    private int selection;
    private boolean updating;

    static String kind(String path){var p=RemainingEtcProfiles.forPath(path);return p==null?"":p.id();}
    static RemainingEtcPanel create(String path,Apply apply,boolean binary) {
        return new RemainingEtcPanel(path,apply,binary);
    }
    private RemainingEtcPanel(String path,Apply apply,boolean binary) {
        super(kind(path),apply);
        this.path=path;this.profile=RemainingEtcProfiles.forPath(path);this.binary=binary;
        var header=new JPanel(new BorderLayout(8,2));
        var label=new JLabel(profile.rows());label.setLabelFor(group);
        group.setName("etc-purpose-section");
        group.setPrototypeDisplayValue(new Sheet("","[native section] · 00000",List.of(),List.of(),-1,false));
        header.add(label,BorderLayout.WEST);header.add(group);
        add(header,BorderLayout.NORTH);
        table=grid("resource-values",()->headings,()->sheet()==null?0:sheet().rows(),(r,c)->{
            if(c==0)return Integer.toString(r+1);
            try{return model.value(sheet(),r,c-1);}catch(IOException invalid){return invalid.getMessage();}
        },(r,c)->{
            if(c==0)return null;
            var s=sheet();int i=r*s.columns.size()+c-1;
            if(materialIndex(s.tag)&&i<s.values.size()&&materialMarker(s.values.get(i)))return null;
            if(s.tag.equals("zone-count"))return null;
            if(s.tag.equals("template-heading")&&i!=0)return null;
            if(i>=s.values.size()&&!(s.insertAt>=0&&i==0))return null;
            return input->model.edit(s,r,c-1,input);
        });
        table.setRowHeight(25);
        group.addActionListener(e->{
            if(updating||group.getSelectedIndex()<0)return;
            if(!finishEditing()){updating=true;group.setSelectedIndex(selection);updating=false;return;}
            selection=group.getSelectedIndex();showColumns();message.setText(statusText());
        });
        add(new JScrollPane(table));
    }
    private Sheet sheet(){return model==null||selection<0||selection>=model.sheets.size()?null:model.sheets.get(selection);}
    private void showColumns(){
        var columns=new ArrayList<String>();columns.add("记录");
        if(sheet()!=null)columns.addAll(sheet().columns);
        headings=List.copyOf(columns);
        ((AbstractTableModel)table.getModel()).fireTableStructureChanged();
        table.getColumnModel().getColumn(0).setPreferredWidth(48);
        table.getColumnModel().getColumn(0).setMaxWidth(90);
        table.setAutoResizeMode(columns.size()>7?JTable.AUTO_RESIZE_OFF:JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        for(int c=1;c<columns.size();c++)table.getColumnModel().getColumn(c).setPreferredWidth(columns.size()>7?105:160);
    }
    @Override protected void modelChanged(){
        int prior=selection;boolean first=group.getItemCount()==0;
        updating=true;
        try {
            group.setModel(new DefaultComboBoxModel<>(model==null?new java.util.Vector<>():new java.util.Vector<>(model.sheets)));
            selection=group.getItemCount()==0?-1:Math.clamp(prior,0,group.getItemCount()-1);
            if(first&&model!=null)for(int i=0;i<model.sheets.size();i++)if(model.sheets.get(i).tag.equals(profile.section())){selection=i;break;}
            group.setSelectedIndex(selection);
            showColumns();
        }finally{updating=false;}
    }
    @Override String designTitle(){return profile.title();}
    @Override protected String statusText(){return profile.title()+" · "+model.sheets.size()+" 个表段 · "+(sheet()==null?0:sheet().rows())+" 条记录";}
    @Override Book parse(String text)throws IOException{return read(path,text,binary);}

    static Book read(String path,String text,boolean binary)throws IOException {
        var profile=RemainingEtcProfiles.forPath(path);
        if(profile==null)throw new IOException("未知 ETC 用途");
        var source=SourceDocument.parse(text);
        if(!source.diagnostics().isEmpty())throw new IOException(source.diagnostics().getFirst().message());
        var out=new ArrayList<Sheet>();
        var literals=new NativeSectionsPanel.Outline(source,List.of(),binary);
        if(profile.id().equals("etc-release-notes")&&!binary){
            for(var token:source.tokens()){
                if(token.kind()!=SourceDocument.Kind.STRING || token.raw().charAt(0)!='`')
                    throw new IOException("更新公告包含未识别的正文边界");
                var lines=new ArrayList<Token>();
                String body=token.value();
                var line=java.util.regex.Pattern.compile("[^\\r\\n]*(?:\\r\\n|\\r|\\n|$)").matcher(body);
                while(line.find() && line.start()<body.length()){
                    String raw=line.group().replaceFirst("[\\r\\n]+$","");
                    int at=token.range().start()+1+line.start();
                    lines.add(new Token(SourceDocument.Kind.ATOM,raw,new SourceDocument.Range(at,at+raw.length())));
                }
                out.add(new Sheet("release-line","公告 "+(out.size()+1),List.of("公告正文"),List.copyOf(lines),-1,false));
            }
            return new Book(source,List.copyOf(out),literals);
        }
        var sections=source.sections();
        if(path.equals("etc/chn_servercheckschedule.etc")&&sections.isEmpty()&&source.tokens().isEmpty())
            out.add(new Sheet("schedule","添加服务日程",RemainingEtcColumns.names(path,"schedule"),List.of(),text.length(),false));
        boolean emptyTemplate=profile.section().equals("template-heading");
        if(emptyTemplate){
            var open=new java.util.ArrayDeque<SourceDocument.Section>();
            var closing=new java.util.HashMap<Token,Token>();
            for(var s:sections){
                if(!s.tag().startsWith("/"))open.push(s);
                else if(!open.isEmpty()&&s.tag().equals("/"+open.peek().tag()))
                    closing.put(open.pop().heading(),s.heading());
            }
            for(var s:sections){
                if(s.tag().startsWith("/"))continue;
                Token close=closing.get(s.heading());
                var pair=close!=null?List.of(s.heading(),close):List.of(s.heading());
                out.add(new Sheet("template-heading",s.heading().raw()+" · 名称",List.of("原生区段名","结束标签"),pair,-1,false));
            }
            out.add(new Sheet("template-heading","新增区段",List.of("原生区段名"),List.of(),text.length(),false));
        }
        int head=sections.isEmpty()?text.length():sections.getFirst().heading().range().start();
        if(head>0){
            var tokens=source.tokens().stream().takeWhile(t->t.range().start()<head).toList();
            if(!tokens.isEmpty())append(out,profile,path,"",profile.title(),tokens,-1,false);
        }
        for(var s:sections){
            String tag=s.tag();
            boolean addString=profile.id().equals("etc-gm-roster")&&!tag.startsWith("/")||tag.equals("movie path");
            boolean addInteger=profile.id().equals("etc-item-dictionary")&&(tag.equals("unvisible item")||tag.equals("unvisible dungeon select item"))
                    || profile.id().equals("etc-return-player-buffs")&&(tag.equals("breakaway section")||tag.equals("exp reward"))
                    || tag.equals("item process") || tag.equals("hidden npc") || path.equals("etc/chn_servercheckschedule.etc")&&tag.equals("schedule")
                    || emptyTemplate && !tag.startsWith("/");
            if(s.values().isEmpty()&&!addString&&!addInteger)continue;
            String label=s.heading().raw()+(s.occurrence()==0?"":" · "+(s.occurrence()+1));
            int insertion=s.values().isEmpty()?s.heading().range().end():-1;
            append(out,profile,path,tag,label,s.values(),insertion,addString);
        }
        return new Book(source,List.copyOf(out),literals);
    }
    private static void append(List<Sheet> out, RemainingEtcProfiles.Profile p,String path,String tag,String label,List<Token> t,int at,boolean string){
        if(p.id().equals("etc-material-npcs")&&materialIndex(tag)&&materialGroups(out,tag,label,t))return;
        if(tag.equals("equalization")&&zoneTables(out,label,t))return;
        if(tag.equals("ai list")&&t.stream().allMatch(v->v.raw().matches("[0-9]+"))&&t.size()%2==0){
            out.add(new Sheet(tag,label,List.of("头像帧号","电脑角色 ID"),t,-1,false));
            return;
        }
        if(tag.equals("tutorial info")&&t.size()>=4){
            out.add(new Sheet(tag,label+" · 教学设置",List.of("教程 ID","窗口位置","对白数","标题引用"),t.subList(0,4),-1,false));
            if(t.size()>4)out.add(new Sheet(tag,label+" · 对白",List.of("对白引用"),t.subList(4,t.size()),-1,false));
            return;
        }
        if(tag.equals("pvp map basic data")&&(t.size()==6||t.size()==7)){
            var headings=new ArrayList<>(List.of("地图 ID","大图帧号","小图帧号","死亡竞赛","比赛场可见","普通场可见"));
            if(t.size()==7)headings.add("原生显示标记");
            out.add(new Sheet(tag,label,List.copyOf(headings),t,-1,false));
            return;
        }
        if(tag.endsWith("image index pair")&&!t.isEmpty()){
            out.add(new Sheet(tag,label+" · 图集",List.of("头像图集"),t.subList(0,1),-1,false));
            if(t.size()>1)out.add(new Sheet(tag,label+" · 帧映射",t.size()%2==1?List.of("角色 ID","帧号"):List.of("原生映射值"),t.subList(1,t.size()),-1,false));
            return;
        }
        if(tag.equals("skill")&&p.id().equals("etc-skill-preload")&&!t.isEmpty()){
            out.add(new Sheet(tag,label,List.of("技能 ID"),t.subList(0,1),-1,false));
            if(t.size()>1)out.add(new Sheet(tag,label+" · 资源",List.of("预载路径"),t.subList(1,t.size()),-1,false));
            return;
        }
        if(tag.equals("world drop")){
            int start=0;
            for(int i=0;i<t.size();i++)if(t.get(i).raw().equals("-1")&&i-start>=2){
                String level=t.get(start).raw();
                out.add(new Sheet(tag,label+" · 等级 "+level,List.of("等级","掉落率"),t.subList(start,start+2),-1,false));
                if(i>start+2){var entries=t.subList(start+2,i);out.add(new Sheet(tag,"等级 "+level+" · 物品池",entries.size()%2==0?List.of("物品 ID","物品掉落率"):List.of("掉落参数"),entries,-1,false));}
                // -1 is the structural record terminator.
                start=i+1;
            }
            if(start==t.size())return;
            t=t.subList(start,t.size());
        }
        if(tag.equals("emoticon tag")){
            int start=0;
            for(int i=0;i<t.size();i++)if(t.get(i).value().equals("$END")){
                if(i>start)out.add(new Sheet(tag,t.get(start).value()+" · 触发词",List.of("命令 / 触发词"),t.subList(start,i),-1,false));
                start=i+1;
            }
            if(start==t.size())return;
            t=t.subList(start,t.size());
        }
        if(tag.equals("dungeon")&&p.id().equals("etc-channel-areas")&&t.size()>=2){
            out.add(new Sheet(tag,label+" · 区域",List.of("区域标签","名称 / 文本引用"),t.subList(0,2),-1,false));
            if(t.size()>2)out.add(new Sheet(tag,label+" · 地下城清单",List.of("地下城 ID"),t.subList(2,t.size()),-1,false));
            return;
        }
        if(tag.equals("equipment part set")&&t.size()>=2){
            out.add(new Sheet(tag,label+" · 套装",List.of("套装 ID","装备文件"),t.subList(0,2),-1,false));
            int width=t.size()>3 && t.get(2).kind()==SourceDocument.Kind.STRING && t.get(3).kind()==SourceDocument.Kind.STRING &&
                    t.size()>5 && t.get(5).kind()==SourceDocument.Kind.STRING?3:4;
            if(t.size()>2){
                var parts=t.subList(2,t.size());
                var cols=width==3?List.of("部件名","装备部位","品级"):List.of("部件名","装备部位","品级","部件参数");
                out.add(new Sheet(tag,label+" · 部件",parts.size()%width==0?cols:List.of("原生部件参数"),parts,-1,false));
            }
            return;
        }
        var cols=RemainingEtcColumns.names(path,tag);
        if(cols==null&&tag.equals(p.section()))cols=p.columns();
        if(cols==null || !t.isEmpty()&&t.size()%cols.size()!=0) cols=List.of(tag.isEmpty()?p.title():tag);
        out.add(new Sheet(tag,label,cols,t,at,string));
    }
    static boolean materialIndex(String tag){return tag.equals("normal index")||tag.startsWith("normal index ");}
    static boolean materialMarker(Token t){
        return t.raw().equals("-1")||t.kind()==SourceDocument.Kind.STRING&&(t.value().equals(",")||t.value().equals("->"));
    }
    private static boolean materialGroups(List<Sheet> out,String tag,String label,List<Token> tokens){
        var parsed=new ArrayList<Sheet>();
        for(int i=0;i<tokens.size();){
            var item=tokens.get(i++);
            if(!item.raw().matches("\\d+")||i==tokens.size()||!tokens.get(i++).value().equals("->"))return false;
            var links=new ArrayList<Token>();
            while(i<tokens.size()&&!tokens.get(i).raw().equals("-1")){
                if(i+3>=tokens.size()||!tokens.get(i+3).value().equals(","))return false;
                links.addAll(tokens.subList(i,i+3));i+=4;
            }
            if(i>=tokens.size())return false;
            i++;
            parsed.add(new Sheet(tag,label+" · 物品 "+item.raw(),List.of("材料物品 ID"),List.of(item),-1,false));
            if(!links.isEmpty())parsed.add(new Sheet(tag,"物品 "+item.raw()+" · 关联任务",List.of("任务 ID","NPC ID","任务等级"),List.copyOf(links),-1,false));
        }
        out.addAll(parsed);return true;
    }
    private static boolean zoneTables(List<Sheet> out,String label,List<Token> words){
        if(words.size()<4)return false;
        var names=new ArrayList<Integer>();
        for(int i=3;i<words.size();i++){
            var t=words.get(i);
            if(t.kind()==SourceDocument.Kind.STRING || t.raw().startsWith("<") || t.raw().startsWith("@7("))names.add(i);
        }
        if(names.isEmpty()||names.getFirst()!=3||!words.getFirst().raw().equals(Integer.toString(names.size())))return false;
        var sheets=new ArrayList<Sheet>();
        sheets.add(new Sheet("zone-count",label+" · 等级区间数",List.of("区间数"),words.subList(0,1),-1,false));
        for(int i=0;i<names.size();i++){
            int name=names.get(i),end=i+1==names.size()?words.size():names.get(i+1)-2;
            int length=end-name-1;
            if(length<=0 || length%99!=0 || length/99<12 || length/99>18)return false;
            String title=words.get(name).value();
            sheets.add(new Sheet("zone-bounds",title+" · 等级区间",List.of("最低等级","最高等级","区间名称"),words.subList(name-2,name+1),-1,false));
            var fields=new ArrayList<>(List.of("伤害","防御","HP","力量","体力","智力","精神","物理固定伤害","物理伤害修正","魔法固定伤害","魔法伤害修正","异常状态修正"));
            while(fields.size()<length/99)fields.add("原生系数 "+fields.size());
            sheets.add(new Sheet("equalization",title+" · 属性修正",List.copyOf(fields),words.subList(name+1,end),-1,false));
        }
        out.addAll(sheets);
        return true;
    }
}
