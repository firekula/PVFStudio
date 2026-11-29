package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import studio.pvf.workspace.BinaryScriptCodec;
import javax.swing.*;
import java.awt.BorderLayout;
import java.io.IOException;
import java.util.*;
import java.util.function.IntConsumer;

/** Native LST grammars whose records are not ordinary ID-to-filename pairs. */
final class NativeListPanel extends CatalogFieldsPanel<NativeListPanel.Book> {
    private record Profile(String id,String title,String... columns) {}
    private static Profile profile(String path) {
        String p=path.toLowerCase(Locale.ROOT);
        if(!p.endsWith(".lst"))return null;
        if(p.matches("skillname[0-9]+\\.lst"))return names("skill","技能");
        return switch(p) {
            case "npcname.lst" -> names("npc","NPC");
            case "monstername.lst" -> names("monster","怪物");
            case "itemname.lst" -> names("item","物品");
            case "aicharactername.lst" -> names("apc","APC");
            case "passiveobjectname.lst" -> names("object","被动对象");
            case "aicharacter/operatingvalue.lst" -> new Profile("list-operation-values","AI 操作值字典","操作名称","原生值");
            case "quest/dflegacy-disabled-quests.lst" -> new Profile("list-disabled-quests","停止发放的任务","任务编号");
            case "cashshop/cashshop.lst" -> new Profile("list-cashshop-catalog","商城配置目录","商城编号","商品表路径","附注");
            case "etc/globaltutorialinfo/characterlist.lst" -> new Profile("list-tutorial-characters","教程角色列表","原生区段","字段","角色条目");
            case "n_quest/dailyrandomquest.lst" -> new Profile("list-random-quests","随机日常任务组","原生区段","字段","值");
            case "n_quest/trainingquest.lst" -> new Profile("list-training-quests","训练任务等级与抽取","原生区段","字段","值");
            case "n_quest/epicquest.lst" -> new Profile("list-epic-quests","史诗任务章节","原生区段","字段","值");
            default -> null;
        };
    }
    private static Profile names(String id,String label){return new Profile("list-"+id+"-names",label+"名称索引",label+"名称",label+"编号");}
    static String kind(String path) {var p=profile(path);return p==null?"":p.id();}
    record Cell(String display,Token token,boolean seed) {
        Cell(String label){this(label,null,false);}
    }
    record Book(SourceDocument source,boolean binary,List<List<Cell>> rows) {
        ScriptEdit edit(int r,int c,String input)throws IOException{
            Cell cell=rows.get(r).get(c);
            if(cell.seed()) {
                String nl=source.newline();
                String sep=source.text().isEmpty()||source.text().endsWith("\n")||source.text().endsWith("\r")?"":nl;
                String value=stringLiteral(input,binary);
                int end=source.text().length();
                return source.replace("新增教程角色",new SourceDocument.Range(end,end),sep+value+nl);
            }
            Token token=cell.token();
            if(token==null)throw new IOException("该列标识记录位置");
            String value;
            if(token.raw().startsWith("@7(")&&binary){
                if(input.matches("@7\\([0-9]+\\)")){
                    NativeField.integer(input.substring(3,input.length()-1));value=input;
                }else value=stringLiteral(input,true);
            } else value=NativeField.literal(token,input,binary);
            return source.replace("修改列表字段",token.range(),value);
        }
        int fieldCount(){return rows.stream().mapToInt(row->(int)row.stream().filter(c->c.token()!=null).count()).sum();}
    }
    private static String stringLiteral(String input,boolean binary)throws IOException{
        if(input.indexOf('\0')>=0 || !binary&&input.indexOf('`')>=0)throw new IOException("字符无法写入原生字符串");
        return binary?BinaryScriptCodec.quote(input):"`"+input+"`";
    }
    private final String path;
    private final Profile spec;
    private final boolean binary;
    private final JButton rawSlot=new JButton("查看原始槽位");
    private final JTable records;
    NativeListPanel(String path,Apply apply,boolean binary){
        this(path,apply,binary,null);
    }
    NativeListPanel(String path,Apply apply,boolean binary,IntConsumer openSlot){
        super(kind(path),apply);this.path=path;this.spec=profile(path);this.binary=binary;
        records=grid("resource-values",spec.columns(),()->model.rows().size(),
                (r,c)->model.rows().get(r).get(c).display(),
                (r,c)->{var cell=model.rows().get(r).get(c);return cell.seed()||cell.token()!=null?value->model.edit(r,c,value):null;});
        var header=new JPanel(new BorderLayout());
        header.add(new JLabel(spec.title()),BorderLayout.CENTER);
        if(openSlot!=null && binary && spec.id().endsWith("-names")){
            rawSlot.setEnabled(false);rawSlot.setName("list-open-raw-slot");header.add(rawSlot,BorderLayout.EAST);
            records.getSelectionModel().addListSelectionListener(e->rawSlot.setEnabled(selectedSlot()>=0));
            rawSlot.addActionListener(e->{if(!finishEditing())return;int index=selectedSlot();if(index>=0)openSlot.accept(index);});
        }
        add(header,BorderLayout.NORTH);
        add(new JScrollPane(records),BorderLayout.CENTER);
    }
    private int selectedSlot(){
        int row=records.getSelectedRow();
        if(model==null||row<0||row>=records.getRowCount())return -1;
        Token token=model.rows().get(records.convertRowIndexToModel(row)).getFirst().token();
        if(token==null||!token.raw().startsWith("@7("))return -1;
        try{return Integer.parseInt(token.raw().substring(3,token.raw().length()-1));}
        catch(NumberFormatException invalid){return -1;}
    }
    @Override String designTitle(){return spec.title();}
    @Override protected void modelChanged(){rawSlot.setEnabled(selectedSlot()>=0);}
    @Override protected String statusText(){return model.rows().size()+" 条记录";}
    @Override Book parse(String text)throws IOException{return read(path,text,binary);}
    static Book read(String path,String text,boolean binary)throws IOException{
        var spec=profile(path);var source=SourceDocument.parse(text);
        if(!source.diagnostics().isEmpty())throw new IOException(source.diagnostics().getFirst().message());
        var rows=new ArrayList<List<Cell>>();var tokens=source.tokens();
        switch(spec.id()){
            case "list-cashshop-catalog" -> {
                for(int i=0;i<tokens.size();){
                    Token id=tokens.get(i++);requireInteger(id);
                    if(i>=tokens.size())throw new IOException("商城编号后缺少商品表路径");
                    Token file=tokens.get(i++);requireString(file,binary);
                    Cell note=new Cell("");
                    if(i<tokens.size() && string(tokens.get(i),binary))note=cell(tokens.get(i++),binary);
                    rows.add(List.of(cell(id,binary),cell(file,binary),note));
                }
            }
            case "list-disabled-quests" -> {
                for(Token token:tokens){requireInteger(token);rows.add(List.of(cell(token,binary)));}
            }
            case "list-epic-quests","list-training-quests","list-random-quests","list-tutorial-characters" -> {
                for(var section:source.sections()){
                    int i=0;String tag=section.tag();String key=section.heading().raw()+" · "+(section.occurrence()+1);
                    for(Token token:section.values()){
                        String label=switch(tag){
                            case "episode_name" -> "章节名称"; case "complete_text" -> "完成文案"; case "epic_index" -> "任务编号";
                            case "episode" -> "章节参数 "+(i+1); case "group" -> i==0?"组编号":i==1?"组参数":"候选任务编号";
                            case "level" -> i==0?"等级":"等级配置 "+i; case "rand value" -> "随机值 "+(i+1);
                            case "select prob" -> i==0?"抽取配置":i%2==1?"等级差":"概率"; case "list" -> "角色配置";
                            default -> "参数 "+(i+1);
                        };
                        rows.add(List.of(new Cell(key),new Cell(label),cell(token,binary)));i++;
                    }
                    if(i==0 && tag.equals("list"))rows.add(List.of(new Cell(key),new Cell("首条角色配置"),new Cell("",null,true)));
                }
                if(source.tokens().stream().filter(t->t.kind()!=SourceDocument.Kind.TAG).count()!=rows.stream().filter(r->r.get(2).token()!=null).count())
                    throw new IOException("存在未归属原生区段的记录");
            }
            default -> {
                if(tokens.size()%2!=0)throw new IOException("名称后缺少编号");
                for(int i=0;i<tokens.size();i+=2) {
                    Token name=tokens.get(i),id=tokens.get(i+1);requireString(name,binary);requireInteger(id);
                    rows.add(List.of(cell(name,binary),cell(id,binary)));
                }
            }
        }
        return new Book(source,binary,List.copyOf(rows));
    }
    private static boolean string(Token t,boolean binary){return t.kind()==SourceDocument.Kind.STRING||binary&&t.raw().matches("@7\\(-?\\d+\\)");}
    private static void requireString(Token t,boolean binary)throws IOException{if(!string(t,binary))throw new IOException("需要原生字符串或字符串槽："+t.raw());}
    private static void requireInteger(Token t)throws IOException{NativeField.integer(t.raw());}
    private static Cell cell(Token t,boolean binary)throws IOException{return new Cell(NativeField.display(t,binary),t,false);}
}
