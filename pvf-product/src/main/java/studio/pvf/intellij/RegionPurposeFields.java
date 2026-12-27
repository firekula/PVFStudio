package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Section;
import studio.pvf.sceneedit.SourceDocument.Token;
import java.io.IOException;
import java.util.*;

/** Window, control and event properties found in native UI scripts. */
final class RegionPurposeFields {
    private RegionPurposeFields(){}
    private static final Map<String,String> UI=Map.ofEntries(
        Map.entry("type","窗口类型"),Map.entry("horizontal alignment","水平对齐"),Map.entry("vertical alignment","垂直对齐"),
        Map.entry("horizontal distance","水平间距"),Map.entry("vertical distance","垂直间距"),Map.entry("tile type","界面平铺类型"),
        Map.entry("size","宽|高"),Map.entry("title guide link","标题帮助链接"),Map.entry("title string","标题文字"),
        Map.entry("title accesorry type","标题装饰类型"),Map.entry("title string start","标题文字起点"),
        Map.entry("parent","父控件"),Map.entry("parent tab","父分页|页号"),Map.entry("parent radio","父单选组|项号"),
        Map.entry("common action","动作路径"),Map.entry("int option","选项名|整数值"),Map.entry("string option","选项名|文字值"),
        Map.entry("ui path","子界面路径|控件 ID"),Map.entry("user option","选项名|选项值"),
        Map.entry("variable","变量名|变量参数"),Map.entry("alpha","透明度"),Map.entry("no","记录编号"),
        Map.entry("pos","位置 X|位置 Y"),Map.entry("status pos","状态位置 X|状态位置 Y"),Map.entry("reward pos","奖励编号|位置 X|位置 Y"),
        Map.entry("reward button pos","奖励按钮 X|奖励按钮 Y"),Map.entry("reward idx","奖励索引"),
        Map.entry("imagepack","图集路径"),Map.entry("starting frame","起始图帧"),Map.entry("tile offset","图块偏移"),
        Map.entry("tile width","图块宽度"),Map.entry("tile height","图块高度"),Map.entry("title bar","标题栏参数"),
        Map.entry("draggable","允许拖动"),Map.entry("close button","关闭按钮"),Map.entry("box img","宝箱图像路径|宝箱图帧"),
        Map.entry("title","标题"),Map.entry("isnew","新活动标记"),Map.entry("isopen","活动开放标记"),
        Map.entry("startcontrolidx","起始控件索引"),Map.entry("content ui","内容界面路径"),Map.entry("message","消息编号"),
        Map.entry("text","正文|文字样式"),Map.entry("hyper text","链接文字|链接样式"),Map.entry("godir","方向|动作参数|动作路径"),
        Map.entry("check unable type","检查类型|检查项数量|检查项"),Map.entry("img path","图像路径"),Map.entry("index","图帧索引"));
    private static final List<String> TEXT_PARAMS=List.of("dnf.str 文字编号","最大文字宽度","文字对齐","轮廓","粗体","分行","文字红","文字绿","文字蓝");
    static final String STRINGS="字符串参数个数", INTS="整数参数个数", NEW_CONTROL="新建控件名", NEW_IMAGE="新建图像路径", EVENT_UI="内容界面路径";
    static String textParameter(int slot){return slot<TEXT_PARAMS.size()?TEXT_PARAMS.get(slot):"整数参数 "+(slot+1);}

    static String controlParameter(List<Token> values,int index) {
        if(index==4)return STRINGS;
        int strings;
        try{strings=Integer.parseInt(values.get(4).raw());}catch(NumberFormatException e){return "控件参数 "+(index-3);}
        if(strings<0 || strings>values.size()-5)return "控件参数 "+(index-3);
        String type=values.getFirst().value().toLowerCase(Locale.ROOT);
        int countAt=5+strings;
        if(index<countAt) {
            if(index==5 && Set.of("[image]","[button]","[animation]").contains(type))return type.equals("[animation]")?"动画路径":"IMG 路径";
            return "字符串参数 "+(index-4);
        }
        if(index==countAt)return INTS;
        int slot=index-countAt-1;
        if(type.equals("[text]")&&slot<TEXT_PARAMS.size())return TEXT_PARAMS.get(slot);
        if(type.equals("[button]"))return "状态帧 "+(slot+1);
        if(type.equals("[image]")&&slot==0)return "图帧";
        if(type.equals("[control]")&&slot<2)return slot==0?"控件宽度":"控件高度";
        return "整数参数 "+(slot+1);
    }

    static void window(RegionDesignPanel.Builder b,List<Section> sections)throws IOException {
        String group="窗口";int event=0;
        for(var s:sections){
            var v=s.values();
            if(s.tag().equals("unit")){group="活动记录 "+(++event);continue;}
            if(s.tag().equals("/unit")){group="窗口";continue;}
            if(s.tag().equals("ui controls")){group=v.size()>1?"控件 "+NativeField.scalarValue(v.get(1),b.binary):"控件";continue;}
            if(s.tag().equals("/ui controls")){group="窗口";continue;}
            String labels=UI.get(s.tag());
            if(labels==null)continue;
            if(s.tag().equals("type")&&group.startsWith("活动记录 "))labels="活动类型|类型参数";
            String[] names=labels.split("\\|");
            for(int i=0;i<v.size();i++){
                String label=names[Math.min(i,names.length-1)];
                if(i>=names.length || names.length==1 && v.size()>1)label+=" "+(i+1);
                b.add(group+" · "+s.tag(),label,v.get(i));
            }
        }
    }
    static void town(RegionDesignPanel.Builder b,List<Section> sections)throws IOException {
        for(var s:sections){
            String title=switch(s.tag()){
                case "name"->"城镇名";case "limit level"->"等级限制";case "need level"->"所需等级";
                case "need quest"->"所需任务 ID";case "only server parsing dungeon what must be cleared"->"服务端通关地下城 ID";
                default->null;
            };
            if(title!=null){for(var t:s.values())b.add("城镇资料",title,t);continue;}
            var v=s.values();
            if(!s.tag().equals("area") || v.size()<2)continue;
            String group="区域 "+v.getFirst().value();
            for(int i=2;i<v.size();i++){
                Token t=v.get(i);String mode=t.value().toLowerCase(Locale.ROOT);
                if(mode.equals("[minimap rect]")||mode.equals("[/minimap rect]"))continue;
                if(t.kind()!=SourceDocument.Kind.STRING)continue;
                b.add(group,"区域类型",t);
                if(mode.equals("[pub]") && i+2<v.size() && CatalogFieldsPanel.integer(v.get(i+1)) && CatalogFieldsPanel.integer(v.get(i+2))){
                    b.add(group,"酒馆参数 1",v.get(i+1));b.add(group,"酒馆参数 2",v.get(i+2));
                }
            }
        }
    }

    static void empty(RegionDesignPanel.Builder b,SourceDocument source,String path)throws IOException{
        if(!source.tokens().isEmpty() && !(source.sections().size()==2 && source.tokens().size()==2
                && source.sections().getFirst().tag().equals("ui controls") && source.sections().getLast().tag().equals("/ui controls")))return;
        int at=source.text().length();
        for(var s:source.sections())if(s.tag().equals("ui controls")){at=s.heading().range().end();break;}
        var point=new SourceDocument.Range(at,at);
        var token=new Token(SourceDocument.Kind.STRING,"``",point);
        if(path.endsWith("/eventnoticedatalist.ui")){
            b.add("空公告清单 · 使用同包活动清单模板",EVENT_UI,token);return;
        }
        String label=path.endsWith("/randomimagelist.ui")?NEW_IMAGE:NEW_CONTROL;
        if(label.equals(NEW_CONTROL))
            b.fields.add(new RegionDesignPanel.Field("空界面 · 新建记录","默认控件类型",token,"[control]"));
        b.add("空界面 · 新建记录",label,token);
    }

    static ScriptEdit areaType(SourceDocument source,RegionDesignPanel.Field field,String next,boolean binary)throws IOException{
        Map<String,Integer> widths=Map.of("normal",0,"gate",2,"pub",2,"dungeon gate",1,"safe zone against a",0,"safe zone against b",0);
        String value=next.strip().toLowerCase(Locale.ROOT);
        if(value.startsWith("[")&&value.endsWith("]"))value=value.substring(1,value.length()-1);
        if(!widths.containsKey(value))throw new IOException("支持 normal、gate、pub、dungeon gate、safe zone against a / b");
        for(var s:source.sections()){
            var v=s.values();int at=v.indexOf(field.token());
            if(!s.tag().equals("area")||at<0)continue;
            List<Token> params=new ArrayList<>();
            for(int i=at+1;i<v.size()&&CatalogFieldsPanel.integer(v.get(i));i++)params.add(v.get(i));
            int count=widths.get(value);
            var changes=new ArrayList<ScriptEdit.Replacement>();
            changes.add(source.replacement(field.token().range(),NativeField.scalarLiteral(field.token(),"["+value+"]",binary)));
            if(count>params.size()){
                int p=params.isEmpty()?field.token().range().end():params.getLast().range().end();
                changes.add(new ScriptEdit.Replacement(p,p,""," 0".repeat(count-params.size())));
            }else for(int i=count;i<params.size();i++)changes.add(source.replacement(params.get(i).range(),""));
            return new ScriptEdit("修改城镇区域类型",source.text(),changes);
        }
        throw new IOException("未找到所选城镇区域");
    }

    static ScriptEdit initialize(SourceDocument source,RegionDesignPanel.Field field,String value,boolean binary)throws IOException{
        if(value.isBlank())throw new IOException("请输入新记录的名称");
        String quoted=NativeField.scalarLiteral(field.token(),value,binary),nl=source.newline(),body;
        if(field.label().equals(EVENT_UI)){
            if(!value.toLowerCase(Locale.ROOT).endsWith(".ui"))throw new IOException("请输入活动内容的 UI 路径");
            studio.pvf.core.PvfArchive.normalizePath(value);
            body=String.join(nl,"","[unit]","[title] ``","[type] `event` 0","[isNew] 0","[isOpen] 1",
                    "[startControlIdx] 0","[content ui] "+quoted,"[/unit]","");
        }else if(field.label().equals(NEW_IMAGE)){
            if(!value.toLowerCase(Locale.ROOT).endsWith(".img"))throw new IOException("请选择 IMG 路径");
            body=nl+"[image]"+nl+"[img path] "+quoted+nl+"[index] 0"+nl+"[/image]"+nl;
        }else{
            body=nl+"`[control]` "+quoted+" 0 0 0 2 0 0"+nl;
            if(source.sections().isEmpty())body=nl+"[ui controls]"+body+"[/ui controls]"+nl;
        }
        return source.replace("新建界面记录",field.token().range(),body);
    }

    static ScriptEdit resize(SourceDocument source,RegionDesignPanel.Field field,String value)throws IOException{
        for(var section:source.sections()){
            var v=section.values();int idx=v.indexOf(field.token());
            if(!section.tag().equals("ui controls")||idx<0)continue;
            int old=NativeField.integer(field.value()), count=NativeField.integer(value);
            if(old<0||old>v.size()-idx-1||count<0||count>65535)throw new IOException("请输入 0–65535 范围内的有效参数数");
            List<ScriptEdit.Replacement> changes=new ArrayList<>();
            changes.add(source.replacement(field.token().range(),Integer.toString(count)));
            if(count>old){
                int at=v.get(idx+old).range().end();
                changes.add(new ScriptEdit.Replacement(at,at,"",(field.label().equals(STRINGS)?" ``":" 0").repeat(count-old)));
            }else for(int i=count;i<old;i++)changes.add(source.replacement(v.get(idx+1+i).range(),""));
            return new ScriptEdit("调整控件参数列表",source.text(),changes);
        }
        throw new IOException("未找到所选控件");
    }
}
