package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Section;
import studio.pvf.sceneedit.SourceDocument.Token;
import java.io.IOException;
import java.util.*;
import static studio.pvf.intellij.ScriptPropertyDocument.*;
import static studio.pvf.intellij.ScriptPropertyDocument.Kind.*;

final class MotionLogicDocument {
    private MotionLogicDocument(){}
    private static final Set<String> SCOPES=Set.of("motion","trigger","behavior");
    private static final Map<String,String> ATTACK_INTS=Map.ofEntries(Map.entry("damage bonus","伤害加成"),
            Map.entry("push aside","推开距离"),Map.entry("lift up","浮空参数"),Map.entry("knuck back","击退参数"),
            Map.entry("weapon damage apply","武器伤害应用"),Map.entry("attack enemy","攻击敌方"),Map.entry("attack friend","攻击友方"));
    private static final Map<String,String> ATTACK_ENUM=Map.of("attack type","攻击类型","elemental property","元素属性",
            "damage reaction","受击反应","attack direction","攻击方向");
    private static final Map<String,Integer> SUB_STRIDE=Map.of("sub ani",3,"sub ani with xy",5,"sub ani with xyz",6);
    private static final Set<String> AI_TESTS=Set.of("[event]","[target state]","[hp]","[last result]");

    static ScriptPropertyDocument parse(String path,String kind,String text,boolean binary) throws IOException {
        if(kind.equals("attack")||kind.equals("animation-layers"))
            return ScriptPropertyDocument.parse(text,binary,(sections,b)->new Format(kind,
                    s->kind.equals("attack")?attack(s,b):layers(path,s,b)));
        var src=SourceDocument.parse(text);
        if(!src.diagnostics().isEmpty())throw new IOException(src.diagnostics().getFirst().message());
        var rows=new ArrayList<Cell>();var unmapped=new LinkedHashSet<String>();
        if(kind.equals("ai")) ai(path,src,binary,rows,unmapped);
        else actions(path,src,binary,rows,unmapped);
        return new ScriptPropertyDocument(src,binary,kind,List.copyOf(rows),List.copyOf(unmapped));
    }
    private static void addRows(List<Cell> rows,Set<String> unmapped,String tag,List<Cell> fields) {
        if(fields.isEmpty())unmapped.add(tag);else rows.addAll(fields);
    }
    private static void actions(String path,SourceDocument doc,boolean binary,List<Cell> rows,Set<String> unmapped)throws IOException{
        String scope="",last="";int ordinal=0;
        for(var s:doc.sections()){
            String tag=s.tag();
            String previous=last;last=tag;
            if(scope.equals("behavior")&&tag.equals("trigger")){
                if(s.values().size()==1)addRows(rows,unmapped,tag,map(s,binary,"行为 "+ordinal,List.of(field("触发器编号",NONNEG))));
                else unmapped.add("behavior/trigger");
                continue;
            }
            if(SCOPES.contains(tag)){
                if(!scope.isEmpty())throw new IOException("动作分段发生嵌套："+tag);
                scope=tag;ordinal++;continue;
            }
            if(tag.startsWith("/")&&SCOPES.contains(tag.substring(1))){
                if(!tag.equals("/"+scope))throw new IOException("动作分段不匹配："+tag);
                scope="";continue;
            }
            if(tag.startsWith("/"))continue;
            var specs=new ArrayList<Spec>();
            String group=switch(scope){case "motion"->"动作";case "trigger"->"触发";case "behavior"->"行为";default->"其他";};
            group+=" "+ordinal;
            if(scope.equals("motion")&&tag.equals("base ani"))specs.add(new Spec("基础动画",ANI,path));
            else if(scope.equals("motion")&&SUB_STRIDE.containsKey(tag)){
                int stride=SUB_STRIDE.get(tag);
                if(s.values().size()%stride==0)for(int i=0;i<s.values().size()/stride;i++){
                    String n="子动画 "+(i+1)+" · ";
                    specs.add(new Spec(n+"路径",ANI,path));specs.add(field(n+"起始帧",NONNEG));specs.add(field(n+"图层",INT));
                    for(int axis=0;axis<stride-3;axis++)specs.add(field(n+List.of("X","Y","Z").get(axis),INT));
                }
            } else if(scope.equals("trigger")&&tag.equals("frame")){
                specs.add(field("起始帧",NONNEG));specs.add(field("结束帧",NONNEG));
            } else if(scope.equals("trigger")&&tag.equals("check time")) specs.add(field("检查间隔",NONNEG));
            else if(scope.equals("trigger")&&tag.equals("me")&&previous.equals("do behavior"))
                specs.add(field("执行本体行为编号",NONNEG));
            else if(scope.equals("behavior")&&tag.equals("pos")&&s.values().size()==3){
                for(String axis:List.of("X","Y","Z"))specs.add(field("坐标 "+axis,INT));
            }
            addRows(rows,unmapped,tag,map(s,binary,group,specs));
        }
        if(!scope.isEmpty())throw new IOException("动作分段缺少结束标签："+scope);
    }
    private static List<Cell> attack(Section s,boolean binary){
        String tag=s.tag(),group="攻击属性";var specs=new ArrayList<Spec>();
        if(ATTACK_INTS.containsKey(tag))specs.add(field(ATTACK_INTS.get(tag),INT));
        else if(ATTACK_ENUM.containsKey(tag))specs.add(field(ATTACK_ENUM.get(tag),ENUM));
        else switch(tag){
            case "hit wav" -> specs.add(field("命中音效",TEXT));
            case "hit info" -> {
                group="命中表现";specs.add(field("打击类型",ENUM));specs.add(field("出血表现",ENUM));
                specs.add(field("命中参数 3",INT));specs.add(field("命中参数 4",numeric(s.values(),3,binary)));
            }
            case "active status" -> {
                group="异常状态";specs.add(field("状态类型",ENUM));specs.add(field("状态参数 1",INT));
                specs.add(field("状态参数 2",INT));specs.add(field("状态参数 3",INT));
            }
            default -> {return List.of();}
        }
        return map(s,binary,group,specs);
    }
    private static Kind numeric(List<Token> values,int i,boolean binary){
        if(i>=values.size())return INT;
        String raw=values.get(i).raw();
        return (binary?raw.endsWith("f"):!raw.matches("[+-]?[0-9]+"))?FLOAT:INT;
    }
    private static List<Cell> layers(String path,Section s,boolean binary) {
        var v=s.values();var specs=new ArrayList<Spec>();
        String tag=s.tag(),group;
        if(tag.equals("use animation") && v.size()==2 && v.get(1).kind()==SourceDocument.Kind.STRING){
            group="动画定义 · "+v.get(1).value();
            specs.add(new Spec("动画路径",ANI,path));specs.add(null);
        } else if(tag.equals("add")&&v.size()==3&&v.get(2).kind()==SourceDocument.Kind.STRING){
            group="图层 · "+v.get(2).value();
            specs.add(field("起始帧",NONNEG));specs.add(field("叠加层号",INT));specs.add(null);
        } else return List.of();
        return map(s,binary,group,specs);
    }
    private static String branchLabel(String branch){return switch(branch){case "true"->"成功";case "false"->"失败";default->"";};}
    private static void ai(String path,SourceDocument doc,boolean binary,List<Cell> rows,Set<String> unmapped)throws IOException{
        boolean inside=false;String branch="";
        for(var s:doc.sections()){
            if(s.tag().equals("ai pattern")){
                if(inside)throw new IOException("AI 模式不能嵌套");
                inside=true;branch="";
                if(!s.values().isEmpty()) quotedAi(s,binary,rows,unmapped);
                continue;
            }
            if(s.tag().equals("/ai pattern")){if(!inside)throw new IOException("AI 模式缺少开头");inside=false;continue;}
            if(!inside){unmapped.add(s.tag());continue;}
            if(s.tag().equals("true")||s.tag().equals("false")){branch=s.tag();continue;}
            if(s.tag().equals("think")||s.tag().equals("/think")){branch="";continue;}
            if(s.tag().startsWith("/"))continue;
            List<Spec> specs=switch(s.tag()) {
                case "return"->List.of(field(branchLabel(branch)+"返回值",INT));
                case "return str"->List.of(field(branchLabel(branch)+"返回名称",TEXT));
                case "import ai"->List.of(new Spec(branchLabel(branch)+"引用 AI",AI_PATH,path));
                case "hp","event","target state","last result" -> {
                    var v=s.values();
                    if(v.size()==2 && v.getFirst().kind()==SourceDocument.Kind.STRING
                            &&Set.of("==","!=","<",">","<=",">=","%>=","%<=").contains(v.getFirst().value()))
                        yield Arrays.asList(null,field(s.tag()+" "+v.getFirst().value()+" 比较值",numeric(v,1,binary)));
                    yield List.of();
                }
                case "check use skill"->List.of(field("检查技能编号",NONNEG));
                default->List.of();
            };
            addRows(rows,unmapped,s.tag(),map(s,binary,"行为分支",specs));
        }
        if(inside)throw new IOException("AI 模式缺少结束标签");
    }
    private static void quotedAi(Section s,boolean binary,List<Cell> rows,Set<String> unmapped){
        String branch="";var v=s.values();
        for(int i=0;i<v.size();i++){
            var command=v.get(i);
            if(command.kind()!=SourceDocument.Kind.STRING){unmapped.add("ai pattern");continue;}
            String name=command.value().toLowerCase(Locale.ROOT);
            if(name.equals("[true]")||name.equals("[false]")) {branch=name.substring(1,name.length()-1);continue;}
            int n=0;Spec spec=null;
            if((name.equals("[return]")||name.equals("[return str]")) && i+1<v.size()){
                n=1;spec=field(branchLabel(branch)+(name.equals("[return]")?"返回值":"返回名称"),name.equals("[return]")?INT:TEXT);
            } else if(name.equals("[think]")&&i+3<v.size()&&AI_TESTS.contains(v.get(i+1).value().toLowerCase(Locale.ROOT))
                    &&Set.of("==","!=","<",">","<=",">=","%>=","%<=").contains(v.get(i+2).value())){
                n=3;branch="";spec=field(v.get(i+1).value()+" "+v.get(i+2).value()+" 比较值",numeric(v,i+3,binary));
            }
            if(spec==null){if(name.startsWith("["))unmapped.add(name);continue;}
            var value=v.get(i+n);var slice=new Section(s.tag(),s.occurrence(),s.heading(),List.of(value),value.range().end());
            addRows(rows,unmapped,name,map(slice,binary,"行为分支",List.of(spec)));i+=n;
        }
    }

    /** Swap only adjacent complete records. Whitespace and each surrounding section stay in place. */
    static ScriptEdit move(ScriptPropertyDocument doc,int row,int direction)throws IOException{
        if(doc.binary())throw new IOException("二进制脚本的记录重排需要保留 token 身份");
        if(direction!=1&&direction!=-1)throw new IOException("请选择相邻记录");
        int at=doc.cells().get(row).token().range().start();
        List<Section> sections=doc.source().sections();
        for(int i=0;i<sections.size();i++){
            var s=sections.get(i);
            if(at<s.heading().range().end()||at>=s.end())continue;
            if(doc.kind().equals("action")&&SUB_STRIDE.containsKey(s.tag())){
                int stride=SUB_STRIDE.get(s.tag()), current=-1;
                for(int j=0;j<s.values().size();j++)if(s.values().get(j).range().start()==at)current=j/stride;
                int next=current+direction;
                if(current<0||next<0||(next+1)*stride>s.values().size())break;
                return swap(doc.source(),span(s.values(),current*stride,stride),span(s.values(),next*stride,stride));
            }
            if(doc.kind().equals("animation-layers")&&s.tag().equals("add")){
                int j=i+direction;if(j<0||j>=sections.size())break;
                var next=sections.get(j);
                if(!next.tag().equals("add")||layers("",next,false).size()!=2)break;
                return swap(doc.source(),span(s.values(),0,3),span(next.values(),0,3));
            }
            break;
        }
        throw new IOException("请选择有相邻记录的子动画或叠加图层");
    }
    private static SourceDocument.Range span(List<Token> tokens,int from,int n){
        return new SourceDocument.Range(tokens.get(from).range().start(),tokens.get(from+n-1).range().end());
    }
    private static ScriptEdit swap(SourceDocument source,SourceDocument.Range a,SourceDocument.Range b)throws IOException{
        String middle=source.text().substring(Math.min(a.start(),b.start()),Math.max(a.end(),b.end()));
        if(middle.contains("//")||middle.contains("/*")||middle.contains("#"))throw new IOException("相邻记录间有注释，请先确认注释归属");
        return new ScriptEdit("调整动画记录顺序",source.text(),List.of(source.replacement(a,source.slice(b)),source.replacement(b,source.slice(a))));
    }
}
