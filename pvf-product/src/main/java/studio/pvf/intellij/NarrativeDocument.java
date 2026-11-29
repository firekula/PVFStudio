package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Ordered dialogue commands, contextual speech pools, guide page elements and recorded practice setup. */
final class NarrativeDocument {
    enum Form { INTEGER, DECIMAL, TEXT, LOCALIZATION, READ_ONLY }
    record Field(String label,Token token,Form form) { }
    record Unit(String group,String name,String tag,List<Field> fields) {
        Unit { fields=List.copyOf(fields); }
    }
    private final SourceDocument source;
    private final boolean binary;
    private final List<Unit> units=new ArrayList<>();
    private final List<String> notes=new ArrayList<>();
    private static final Pattern KEY=Pattern.compile("<[0-9]+::[^<>\\s]+>");
    private static final Map<String,Integer> COMMANDS=Map.of("wait",3,"command disable",3,"message show",6,
            "left face appear",5,"left face disappear",5,"bg appear",5,"bg disappear",5,"talk end",2);

    private NarrativeDocument(String text,boolean binary) throws IOException {
        source=SourceDocument.parse(text);
        this.binary=binary;
        if(!source.diagnostics().isEmpty()) throw new IOException(source.diagnostics().getFirst().message());
    }
    static NarrativeDocument parse(String kind,String text,boolean binary) throws IOException {
        var model=new NarrativeDocument(text,binary);
        switch(kind) {
            case "talk" -> model.talk();
            case "word" -> model.words();
            case "tutorial-page" -> model.guide();
            case "practice-replay" -> model.replay();
            default -> throw new IOException("没有相应的原生布局。");
        }
        return model;
    }
    List<Unit> units() { return java.util.Collections.unmodifiableList(units); }
    List<String> notes() { return java.util.Collections.unmodifiableList(notes); }

    private static Form type(Token t) {
        if(t.kind()==SourceDocument.Kind.STRING) return Form.TEXT;
        if(CatalogFieldsPanel.integer(t)) return Form.INTEGER;
        if(KEY.matcher(t.raw()).matches()) return Form.LOCALIZATION;
        if(t.raw().matches("[-+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][-+]?[0-9]+)?f?")) return Form.DECIMAL;
        return Form.READ_ONLY;
    }
    private static Field field(String label,Token t) { return new Field(label,t,type(t)); }
    private static Field readOnly(String label,Token t) { return new Field(label,t,Form.READ_ONLY); }
    private static String command(Token token) {
        String s=token.value();
        return token.kind()==SourceDocument.Kind.STRING && s.startsWith("[")&&s.endsWith("]") ? s.substring(1,s.length()-1) : "";
    }
    String display(Field f) {
        String s=f.token().value();
        if(!binary || f.token().kind()!=SourceDocument.Kind.STRING || !s.contains("\\")) return s;
        var decoded=new StringBuilder();
        for(int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            if(c=='\\' && i+1<s.length()) {
                c=s.charAt(++i);
                c=switch(c){case 'r'->'\r';case 'n'->'\n';case 't'->'\t';case '0'->'\0';default->c;};
            }
            decoded.append(c);
        }
        return decoded.toString();
    }
    ScriptEdit edit(int unit,int index,String input) throws IOException {
        var f=units.get(unit).fields().get(index);
        String encoded;
        try {
            encoded=switch(f.form()) {
                case INTEGER -> Integer.toString(Integer.parseInt(input.strip()));
                case DECIMAL -> {
                    String s=input.strip().replaceFirst("f$","");
                    if(!Float.isFinite(Float.parseFloat(s))) throw new IOException("请输入有限数值。");
                    yield s+(binary?"f":"");
                }
                case LOCALIZATION -> {
                    if(!KEY.matcher(input).matches()) throw new IOException("使用 <表号::键名> 格式的本地化引用。");
                    yield input;
                }
                case TEXT -> {
                    char q=f.token().raw().charAt(0);
                    if(input.indexOf('\0')>=0 || !binary && (input.indexOf(q)>=0 || input.endsWith("\\")))
                        throw new IOException("文本含有原生字符串分隔符或不完整的转义。");
                    String value=binary?input.replace("\\","\\\\").replace("`","\\`").replace("\r","\\r").replace("\n","\\n").replace("\t","\\t"):input;
                    yield q+value+q;
                }
                case READ_ONLY -> throw new IOException("该原始字段需连同引用结构核对。");
            };
        } catch(NumberFormatException bad) { throw new IOException("输入值不符合原生数值类型。"); }
        return source.replace("修改"+f.label(),f.token().range(),encoded);
    }

    private void talk() {
        String name="未命名对话";
        var headers=new ArrayList<Unit>();
        for(var s:source.sections()) {
            if(s.tag().equals("talk name") && s.values().size()==1) {
                name=s.values().getFirst().value();
                headers.add(new Unit("对话名称",name,s.tag(),List.of(field("名称",s.values().getFirst()))));
            } else if(s.tag().equals("commands")) {
                var v=s.values();
                for(int i=0;i<v.size();) {
                    if(i+1>=v.size() || type(v.get(i))!=Form.INTEGER) { notes.add(name+"：命令序号边界待核对"); break; }
                    String op=command(v.get(i+1));
                    int width=COMMANDS.getOrDefault(op,0);
                    if(width==0 || i+width>v.size()) { notes.add(name+"：未识别或不完整的命令 "+v.get(i+1).raw()); break; }
                    var fields=new ArrayList<Field>();
                    fields.add(readOnly("命令编号",v.get(i)));
                    fields.add(readOnly("命令",v.get(i+1)));
                    for(int n=2;n<width;n++) {
                        String label=switch(op) {
                            case "wait" -> "等待值";
                            case "command disable" -> "目标命令编号";
                            case "message show" -> switch(n){case 2->"消息类型";case 5->"内容或图像路径";default->"消息参数 "+(n-2);};
                            default -> switch(n){case 2->"图像序号";case 3->"图像路径";default->"后续命令标志";};
                        };
                        var t=v.get(i+n);
                        if(command(t).equals("pass next command") || op.equals("message show") && n==2) fields.add(readOnly(label,t));
                        else fields.add(field(label,t));
                    }
                    units.add(new Unit(name,v.get(i).raw()+" · "+op,op,fields));
                    i+=width;
                }
            }
        }
        units.addAll(headers);
    }

    private void words() throws IOException {
        var stack=new ArrayList<String>();
        for(var s:source.sections()) {
            if(s.tag().startsWith("/")) {
                int matching=stack.lastIndexOf(s.tag().substring(1));
                if(matching<0)
                    throw new IOException("台词情境闭合不匹配："+s.tag());
                while(stack.size()>matching+1)notes.add("随上级情境结束：["+stack.removeLast()+"]");
                stack.removeLast();
            } else stack.add(s.tag());
            if(s.values().isEmpty()) continue;
            String condition=stack.isEmpty()?"根":stack.getLast();
            var fields=new ArrayList<Field>();
            int index=0;
            for(var t:s.values()) {
                var form=type(t);
                String label=form==Form.INTEGER ? "条件参数" : form==Form.READ_ONLY ? "原生引用 token" : form==Form.LOCALIZATION ? "本地化引用" : "台词";
                fields.add(field(label+" "+(++index),t));
            }
            String group=stack.size()>1 ? String.join(" / ",stack.subList(0,stack.size()-1)) : "情境";
            units.add(new Unit(group,condition,condition,fields));
        }
        if(!stack.isEmpty()) throw new IOException("未闭合的台词情境："+stack.getLast());
    }

    private void guide() {
        int page=0;
        var headers=new ArrayList<Unit>();
        for(var s:source.sections()) {
            if(s.tag().equals("new page")) { page++; continue; }
            if(s.tag().equals("index") && s.values().size()==1) {
                headers.add(new Unit("教程索引","编号",s.tag(),List.of(field("索引编号",s.values().getFirst()))));continue;
            }
            if(s.values().isEmpty()) continue;
            String[] labels=switch(s.tag()) {
                case "text" -> new String[]{"横坐标","纵坐标","宽度原值","样式原值","正文"};
                case "image" -> new String[]{"缩放","横坐标","纵坐标","原始参数 4","原始参数 5","原始参数 6","图像路径","帧索引"};
                case "link" -> new String[]{"横坐标","纵坐标","原始参数 3","原始参数 4","链接文字","原始参数 6","原始参数 7","原始参数 8","原始参数 9"};
                default -> new String[0];
            };
            if(page==0 || labels.length!=s.values().size()) { notes.add("["+s.tag()+"] 版式待核对");continue; }
            var fields=new ArrayList<Field>();
            for(int i=0;i<labels.length;i++) fields.add(field(labels[i],s.values().get(i)));
            units.add(new Unit("第 "+page+" 页",switch(s.tag()) {case "text"->"正文";case "image"->"插图";default->"链接";},s.tag(),fields));
        }
        units.addAll(headers);
    }

    private void replay() {
        for(var s:source.sections()) {
            if(s.tag().startsWith("/") || s.values().isEmpty()) continue;
            var v=s.values();
            if(!v.stream().allMatch(CatalogFieldsPanel::integer)) { notes.add("["+s.tag()+"] 含未识别项目");continue; }
            if(Set.of("my position","apc position").contains(s.tag()) && v.size()==4) {
                units.add(new Unit("练习场站位",s.tag().equals("my position")?"玩家":"练习对手",s.tag(),
                        List.of(field("横坐标",v.get(0)),field("纵坐标",v.get(1)),field("高度原值",v.get(2)),field("方向原值",v.get(3)))));
            } else if(Set.of("quick skill","quick skill expend","skill").contains(s.tag()) && v.size()%4==0) {
                for(int i=0;i<v.size();i+=4)
                    units.add(new Unit("技能 · "+s.tag(),"槽 "+v.get(i).raw(),s.tag(),List.of(field("槽位",v.get(i)),
                            field("技能编号",v.get(i+1)),field("等级原值",v.get(i+2)),field("原始标志",v.get(i+3)))));
            } else if(Set.of("normal key","down key","skill key").contains(s.tag())) {
                int count=Integer.parseInt(v.getFirst().raw());
                int width=switch(s.tag()){case "normal key"->12;case "down key"->3;default->8;};
                if(count<0 || (long)count*width!=v.size()-1) { notes.add("["+s.tag()+"] 事件宽度或数量待核对");continue; }
                for(int i=0;i<count;i++) {
                    var fields=new ArrayList<Field>();
                    for(int j=0;j<width;j++) fields.add(field("输入原值 "+(j+1),v.get(1+i*width+j)));
                    units.add(new Unit("输入记录 · "+s.tag(),"事件 "+(i+1),s.tag(),fields));
                }
            } else if(Set.of("equipment","avatar","minimum info","status").contains(s.tag())) {
                var fields=new ArrayList<Field>();
                for(int i=0;i<v.size();i++) fields.add(field("原始位置 "+(i+1),v.get(i)));
                units.add(new Unit("初始配置",s.tag(),s.tag(),fields));
            } else notes.add("["+s.tag()+"] 记录结构待核对");
        }
    }
}
