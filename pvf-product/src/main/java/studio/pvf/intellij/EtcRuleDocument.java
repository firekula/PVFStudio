package studio.pvf.intellij;

import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import studio.pvf.sceneedit.ScriptEdit;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Native record layouts for named ETC rule families. All edits target one original token. */
final class EtcRuleDocument {
    record Sheet(String title,List<String> columns,List<List<Token>> rows,List<String> labels,int plotColumn) {
        Sheet {
            columns=List.copyOf(columns);
            rows=rows.stream().map(List::copyOf).toList();
            labels=List.copyOf(labels);
        }
        String rowLabel(int r) { return labels.isEmpty() ? Integer.toString(r+1) : labels.get(r); }
    }

    private final SourceDocument source;
    private final boolean binary;
    private List<Sheet> sheets=new ArrayList<>();
    private List<String> notes=new ArrayList<>();
    private List<RemainingEtcFields.Group> extraFields=List.of();

    private EtcRuleDocument(SourceDocument source,boolean binary) { this.source=source; this.binary=binary; }

    static EtcRuleDocument parse(String kind,String text,boolean binary) throws IOException {
        var source=SourceDocument.parse(text);
        if (!source.diagnostics().isEmpty()) throw new IOException(source.diagnostics().getFirst().message());
        var doc=new EtcRuleDocument(source,binary);
        var extended=new ExtendedRuleSchema(kind,doc);
        String gunType=null;
        for (var s:source.sections()) {
            if (s.tag().startsWith("/") || s.values().isEmpty()) {
                extended.boundary(s.tag());
                continue;
            }
            int previous=doc.sheets.size();
            try {
                switch (kind) {
                    case "upgrade" -> doc.upgrade(s);
                    case "world-drop" -> {
                        if (s.tag().equals("world drop")) doc.world(s.values()); else doc.unsupported(s);
                    }
                    case "clear-reward" -> doc.clear(s);
                    case "gun-defaults" -> {
                        if (s.tag().equals("sub type")) {
                            require(s.values().size()==1 && integer(s.values().getFirst()),"枪型编号不完整");
                            gunType=s.values().getFirst().raw();
                        } else if (gunType!=null) doc.gun(gunType,s);
                        else doc.unsupported(s);
                    }
                    case "pvp-channels" -> {
                        if (s.tag().equals("pvp channel info")) doc.channels(s.values()); else doc.unsupported(s);
                    }
                    default -> extended.read(s);
                }
            } catch (IOException badSection) {
                doc.sheets.subList(previous,doc.sheets.size()).clear();
                doc.notes.add("[" + s.tag() + "] " + badSection.getMessage());
            }
        }
        var known=new java.util.BitSet();
        for(var sheet:doc.sheets)for(var row:sheet.rows())for(var t:row)known.set(t.range().start());
        doc.extraFields=RemainingEtcFields.collect(source,known,kind);
        doc.sheets=List.copyOf(doc.sheets);
        doc.notes=List.copyOf(doc.notes);
        return doc;
    }

    List<Sheet> sheets() { return sheets; }
    List<String> notes() { return notes; }
    List<RemainingEtcFields.Group> extraFields(){return extraFields;}
    SourceDocument source(){return source;}

    String display(Token token) {
        if (!binary || token.kind()!=SourceDocument.Kind.STRING) return token.value();
        String s=token.value();
        var text=new StringBuilder();
        for (int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            if (c=='\\' && i+1<s.length()) {
                c=s.charAt(++i);
                c=switch(c){case 'n'->'\n';case 'r'->'\r';case 't'->'\t';case '0'->'\0';default->c;};
            }
            text.append(c);
        }
        return text.toString();
    }

    ScriptEdit change(int sheetIndex,int rowIndex,int colIndex,String entered) throws IOException {
        var sheet=sheets.get(sheetIndex);
        var token=sheet.rows().get(rowIndex).get(colIndex);
        String input=entered.strip(), encoded;
        String field=sheet.columns().get(colIndex);
        if (field.startsWith("单字节") || field.startsWith("双字节")) {
            int number=characterCode(input);
            int max=field.startsWith("单字节")?255:65535;
            require(number>=0 && number<=max,"字符码超出所选字节宽度。");
            if (sheet.columns().size()==2){
                int other=characterCode(sheet.rows().get(rowIndex).get(1-colIndex).raw());
                require(colIndex==0?number<=other:number>=other,"字符范围起点必须小于等于终点。");
            }
            encoded=token.raw().regionMatches(true,0,"0x",0,2)
                    ? String.format(java.util.Locale.ROOT,"0x%0"+Math.min(8,token.raw().length()-2)+"X",number)
                    : Integer.toString(number);
        } else if (token.kind()==SourceDocument.Kind.STRING) {
            require(!entered.contains("\n") && !entered.contains("\r") && !entered.contains("\0"),"请输入单行名称或引用。");
            char quote=token.raw().charAt(0);
            require(binary || entered.indexOf(quote)<0,"文本包含原生字符串分隔符。");
            String content=binary?entered.replace("\\","\\\\").replace("`","\\`").replace("\t","\\t"):entered;
            encoded=quote+content+quote;
            require(SourceDocument.parse(encoded).diagnostics().isEmpty(),"字符串分隔符不完整。");
        } else if (binary ? integer(token) : !decimalField(sheet.columns().get(colIndex),token)) {
            try {
                int number=Integer.parseInt(input);
                if(sheet.title().startsWith("材料索引 · ")&&number==-1)throw new IOException("-1 为材料索引的结束标记");
                if(field.equals("稀有候选数")){
                    int maximum=source.sections().stream().filter(s->!s.values().isEmpty()&&s.values().getFirst()==token)
                            .mapToInt(s->(s.values().size()-1)/2).findFirst().orElse(-1);
                    require(number>=0&&number<=maximum,"稀有候选数超出该部位的候选数。");
                }
                String col=sheet.columns().get(colIndex);
                if(col.equals("物品编号")) require(number>0,"物品编号必须为正整数，-1 为等级池边界。");
                if(Set.of("权重","金币费用","等级","材料数量","最低段位","最高段位").contains(col))
                    require(number>=0,"该参数必须为非负整数。");
                encoded=Integer.toString(number);
            }
            catch(NumberFormatException bad) { throw new IOException("请输入 32 位整数。"); }
        } else {
            if (input.endsWith("f")) input=input.substring(0,input.length()-1);
            try {
                float value=Float.parseFloat(input);
                require(Float.isFinite(value),"浮点参数超出了原生范围。");
            } catch(NumberFormatException bad) { throw new IOException("请输入有限数值。"); }
            encoded=input+(binary?"f":"");
        }
        return source.replace("修改"+sheet.title()+" · "+sheet.columns().get(colIndex), token.range(),encoded);
    }
    private static int characterCode(String text) throws IOException {
        try {return text.regionMatches(true,0,"0x",0,2)?Integer.parseUnsignedInt(text.substring(2),16):Integer.parseInt(text);}
        catch(NumberFormatException invalid){throw new IOException("请输入十进制或 0x 十六进制字符码。");}
    }

    private static boolean decimalField(String column,Token t) {
        return !integer(t)||column.contains("倍率")||column.contains("系数")||column.contains("增量");
    }
    private static boolean integer(Token t) { return CatalogFieldsPanel.integer(t); }
    private static boolean numeric(Token t) {
        if (t.kind()!=SourceDocument.Kind.ATOM) return false;
        try { return Float.isFinite(Float.parseFloat(t.raw())); } catch(NumberFormatException invalid) { return false; }
    }
    private static void require(boolean check,String message) throws IOException { if(!check) throw new IOException(message); }
    void unsupported(SourceDocument.Section s) { notes.add("["+s.tag()+"] 原始区段保留"); }
    void add(String title,String[] cols,List<List<Token>> rows,List<String> labels,int plot) {
        if (!rows.isEmpty()) sheets.add(new Sheet(title,Arrays.asList(cols),rows,labels,plot));
    }
    private static List<List<Token>> chunks(List<Token> tokens,int width) throws IOException {
        require(width>0 && tokens.size()%width==0,"记录长度与字段宽度不匹配");
        var rows=new ArrayList<List<Token>>();
        for(int i=0;i<tokens.size();i+=width) rows.add(tokens.subList(i,i+width));
        return rows;
    }
    private void numericTable(String title,String[] cols,List<Token> tokens,int plot) throws IOException {
        require(tokens.stream().allMatch(EtcRuleDocument::numeric),"包含未识别的非数值项");
        add(title,cols,chunks(tokens,cols.length),List.of(),plot);
    }

    private void upgrade(SourceDocument.Section s) throws IOException {
        var values=s.values();
        switch(s.tag()) {
            case "table" -> {
                String[] early={"武器增量","防具增量","防具系数","饰品增量","饰品系数","失败权重","惩罚类型","原始整数 8","材料编号","材料数量"};
                int width;
                if(binary) {
                    boolean ten=values.size()%10==0, seventeen=values.size()%17==0;
                    require(ten!=seventeen,"无法唯一确定 10 列或 17 列布局");
                    width=ten?10:17;
                } else {
                    width=lineSize(values);
                    require(width==10 || width==17,"该版强化行宽尚未核实");
                    require(linesHaveWidth(values,width),"同一区段的强化行宽不同");
                }
                String[] cols=early;
                if(width==17) {
                    cols=new String[17];
                    for(int j=0;j<cols.length;j++) cols[j]="原始列 "+(j+1);
                }
                numericTable("强化阶段",cols,values,width==10?5:0);
            }
            case "cost" -> numericTable("基础费用",new String[]{"金币费用"},values,0);
            case "cost weights by rarity" -> numericTable("稀有度费用",new String[]{"费用系数"},values,0);
            case "stat weights by rarity" -> numericTable("稀有度属性",new String[]{"属性系数"},values,0);
            case "type" -> numericTable("装备类型费用",new String[]{"类型系数"},values,0);
            case "cost weight by upgrade level" -> numericTable("强化等级费用",new String[]{"强化等级","费用系数"},values,1);
            case "repair cost rate by upgrade level" -> numericTable("强化后修理费",new String[]{"修理费率"},values,0);
            case "notice","level" -> numericTable("强化 · "+s.tag(),new String[]{"原始值"},values,0);
            default -> unsupported(s);
        }
    }

    private boolean nextLine(Token a,Token b) {
        var gap=source.text().substring(a.range().end(),b.range().start());
        return gap.indexOf('\n')>=0 || gap.indexOf('\r')>=0;
    }
    private int lineSize(List<Token> values) {
        int i=1;
        while(i<values.size()&&!nextLine(values.get(i-1),values.get(i))) i++;
        return i;
    }
    private boolean linesHaveWidth(List<Token> values,int width) {
        for(int j=1;j<values.size();j++) if(nextLine(values.get(j-1),values.get(j))!=(j%width==0)) return false;
        return true;
    }

    private void world(List<Token> v) throws IOException {
        require(v.stream().allMatch(EtcRuleDocument::integer),"掉落条目应为整数记录");
        for(int i=0;i<v.size();) {
            require(i+2<v.size(),"缺少等级或结束标记");
            var level=v.get(i++); var rate=v.get(i++);
            var rows=new ArrayList<List<Token>>();
            while(i<v.size()&&!v.get(i).raw().equals("-1")) {
                require(i+1<v.size(),"物品编号缺少配对的权重");
                rows.add(List.of(level,rate,v.get(i),v.get(i+1)));
                i+=2;
            }
            require(i<v.size(),"等级池缺少 -1 结束标记");
            i++;
            String title="等级 "+level.raw()+" 掉落池";
            if(rows.isEmpty()) add(title,new String[]{"等级","等级掉落值"},List.of(List.of(level,rate)),List.of(),1);
            else add(title,new String[]{"等级","等级掉落值","物品编号","权重"},rows,List.of(),3);
        }
    }

    private void clear(SourceDocument.Section s) throws IOException {
        var v=s.values();
        switch(s.tag()) {
            case "drop prob" -> {
                for(int i=0;i<v.size();) {
                    Token category=v.get(i++);
                    require(category.kind()==SourceDocument.Kind.STRING,"缺少概率分类名称");
                    int start=i;
                    while(i<v.size() && v.get(i).kind()!=SourceDocument.Kind.STRING) i++;
                    numericTable("概率分档 · "+display(category),new String[]{"最低等级","最高等级","原始概率"},v.subList(start,i),2);
                }
            }
            case "gold card cost table" -> numericTable("金牌翻牌费用",new String[]{"等级","金币费用"},v,1);
            case "item drop ref table" -> numericTable("掉落参考表",new String[]{"等级","参考值 1","参考值 2"},v,2);
            case "party member drop bonusrate" -> numericTable("队伍人数加成",new String[]{"队伍倍率"},v,0);
            case "dungeon difficulty gold drop bonusrate" -> numericTable("难度金币加成",new String[]{"金币倍率"},v,0);
            case "dungeon difficulty drop bonusrate" -> numericTable("难度掉落加成",new String[]{"难度加成原值"},v,0);
            case "basis of rarity dicision" -> numericTable("稀有度阈值",new String[]{"累计阈值"},v,0);
            case "drop item type prob" -> numericTable("物品类型分布",new String[]{"原始概率"},v,0);
            case "gold card create rate" -> numericTable("金牌生成",new String[]{"生成倍率"},v,0);
            case "drop kind prob","drop prob count" -> numericTable("掉落 · "+s.tag(),new String[]{"原始值"},v,0);
            default -> unsupported(s);
        }
    }

    private void gun(String subType,SourceDocument.Section s) throws IOException {
        String name="枪型 "+subType;
        if(s.tag().equals("integer")) {
            require(s.values().stream().allMatch(EtcRuleDocument::integer),"枪型参数中含有非整数");
            var labels=new ArrayList<String>();
            for(int i=0;i<s.values().size();i++) labels.add(switch(i) {
                case 3->"射击响应";case 4->"射后间隔";case 5->"装填";case 9->"拔枪";default->"参数 "+(i+1);
            });
            add(name+" · 动作参数",new String[]{"参数原值"},chunks(s.values(),1),labels,0);
        } else if(s.tag().equals("string")) {
            require(s.values().stream().allMatch(t->t.kind()==SourceDocument.Kind.STRING),"字符串引用布局待核对");
            var labels=new ArrayList<String>();
            for(int i=0;i<s.values().size();i++) labels.add(i==0?"上射粒子":i==1?"下射粒子":"引用 "+(i+1));
            add(name+" · 资源引用",new String[]{"资源引用或名称"},chunks(s.values(),1),labels,-1);
        } else unsupported(s);
    }

    private void channels(List<Token> v) throws IOException {
        for(int i=0;i<v.size();) {
            require(i+1<v.size() && integer(v.get(i)) && integer(v.get(i+1)),"服务器分组头无效");
            Token server=v.get(i++); int count=Integer.parseInt(v.get(i++).raw());
            require(count>=0 && count<=(v.size()-i)/4,"频道数量与正文不符");
            var rows=new ArrayList<List<Token>>(); int width=0;
            for(int j=0;j<count;j++) {
                require(i+3<v.size() && v.get(i).kind()==SourceDocument.Kind.STRING,"频道名称未识别");
                int end=i+4;
                boolean extended=i+10<v.size() && v.get(i+10).kind()==SourceDocument.Kind.STRING
                        && v.subList(i+1,i+10).stream().allMatch(EtcRuleDocument::integer);
                if(extended) end=i+11;
                require(v.subList(i+1,extended?i+10:end).stream().allMatch(EtcRuleDocument::integer),"频道参数中存在未知 token");
                require(width==0 || width==end-i,"当前服务器内有多种记录宽度");
                width=end-i;
                rows.add(v.subList(i,end)); i=end;
            }
            String[] columns=width==11?new String[]{"频道名称","原始列 2","原始列 3","原始列 4","原始列 5","原始列 6","原始列 7","原始列 8","原始列 9","原始列 10","频道说明"}
                    :new String[]{"频道名称","最低段位","最高段位","频道类型"};
            add("服务器 "+server.raw()+" · "+count+" 个频道",columns,rows,List.of(),width==4?2:-1);
        }
    }
}
