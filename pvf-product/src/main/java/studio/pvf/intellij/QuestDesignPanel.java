package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import java.awt.BorderLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.swing.*;

final class QuestDesignPanel extends CatalogFieldsPanel<QuestDesignPanel.Quest> {
    record Field(String section,String label,Token token,boolean editable) { }
    record Reward(String kind, Token item,Token count,Token job,Token growth) {
        Token token(int column) {
            return switch (column) { case 1 -> item; case 2 -> count; case 3 -> job; case 4 -> growth; default -> null; };
        }
    }
    record Quest(SourceDocument source,List<Reward> rewards,List<Field> conditions,List<Field> setup,
                 List<Field> messages,List<String> notes,String type,boolean binary) {
        Quest {
            rewards = List.copyOf(rewards);
            conditions = List.copyOf(conditions);
            setup = List.copyOf(setup);
            messages = List.copyOf(messages);
            notes = List.copyOf(notes);
        }
        ScriptEdit editReward(int row,int column,String value) throws IOException {
            var token = rewards.get(row).token(column);
            if (token == null) throw new IOException("该条奖励未设置此字段。");
            int min = switch (column) { case 1 -> 0; case 2 -> 1; default -> -1; };
            return integerEdit(source,token,value,min,Integer.MAX_VALUE,"任务奖励");
        }
        ScriptEdit editField(Field field,String value) throws IOException {
            if (!field.editable()) throw new IOException("该字段格式有待核对。");
            if(integer(field.token()))return integerEdit(source,field.token(),value,Integer.MIN_VALUE,Integer.MAX_VALUE,"任务" + field.label());
            return source.replace("修改任务"+field.label(),field.token().range(),NativeField.scalarLiteral(field.token(),value,binary));
        }
    }
    private static final Set<String> META = Set.of("npc index","complete npc index","level","grow type","job change quest",
            "grade","job","type","reward type","sub type","creature level","creature kind","difficulty","delete npc index");
    private static final Set<String> DEPENDENCIES = Set.of("pre required quest","collision quest","int data","appear map");
    private static final Set<String> MESSAGES = Set.of("name","depend message","condition message","solve message");
    private static final Set<String> ITEM_REWARDS = Set.of("reward int data","reward selection int data");
    private static final String[] CLEAR_FIELDS = {"地下城编号","难度","物品编号","数量","概率","数量上限"};
    private static final String[] MONSTER_FIELDS = {"怪物编号","地下城编号","难度","物品编号","数量","概率","数量上限"};

    static String kind(String path) { return path.toLowerCase(Locale.ROOT).endsWith(".qst") ? "quest" : ""; }
    static QuestDesignPanel create(String path,Apply apply,boolean binaryScript) {
        if (kind(path).isEmpty()) throw new IllegalArgumentException("未识别的任务文件：" + path);
        return new QuestDesignPanel(apply,binaryScript);
    }

    static Quest read(String text,boolean binary) throws IOException {
        var source = SourceDocument.parse(text);
        if (!source.diagnostics().isEmpty()) throw new IOException(source.diagnostics().getFirst().message());
        String type = scalar(source,"type");
        String rewardType = scalar(source,"reward type");
        var conditions = new ArrayList<Field>();
        var setup = new ArrayList<Field>();
        var messages = new ArrayList<Field>();
        var notes = new ArrayList<String>();
        var rewards = new ArrayList<Reward>();
        var sections = source.sections();
        for (int i = 0; i < sections.size(); i++) {
            var section = sections.get(i);
            String tag = section.tag();
            if (tag.startsWith("/") || section.values().isEmpty()) continue;
            boolean closed = i+1 < sections.size() && sections.get(i+1).tag().equals("/"+tag);
            if (ITEM_REWARDS.contains(tag)) {
                if (!closed || !(rewardType.isEmpty() || rewardType.equals("item")) || !parseRewards(section,rewards))
                    notes.add("[" + tag + "] 未识别为完整物品奖励记录");
            } else if (DEPENDENCIES.contains(tag)) {
                for (int n = 0; n < section.values().size(); n++) {
                    var t = section.values().get(n);
                    String label = switch (tag) {
                        case "pre required quest" -> "前置任务编号";
                        case "collision quest" -> "互斥任务编号";
                        case "int data" -> type.equals("meet npc") && section.values().size()==1 ? "NPC 编号" : "目标参数 " + (n+1);
                        default -> "地图条件参数 " + (n+1);
                    };
                    conditions.add(new Field(tag,label,t,integer(t)));
                }
            } else if (tag.equals("clear reward item") || tag.equals("monster reward item") || tag.equals("depend give item")) {
                var labels = switch(tag) {
                    case "clear reward item" -> CLEAR_FIELDS;
                    case "monster reward item" -> MONSTER_FIELDS;
                    default -> new String[]{"发放物品编号","数量"};
                };
                if (closed && verifiedRows(text,section.values(),labels.length,binary)) {
                    for (int n=0;n<section.values().size();n++)
                        conditions.add(new Field(tag,"第 "+(n/labels.length+1)+" 条 · "+labels[n%labels.length],section.values().get(n),true));
                } else notes.add("[" + tag + "] 记录宽度或 token 有待核对");
            } else if (META.contains(tag)) {
                for (int n=0;n<section.values().size();n++) {
                    var t = section.values().get(n);
                    String label = switch(tag) {
                        case "level" -> n==0?"最低等级":n==1?"最高等级":"等级参数 "+(n+1);
                        case "npc index" -> "接取 NPC";
                        case "complete npc index" -> "交付 NPC";
                        case "grow type" -> "职业成长类型";
                        case "job" -> "职业";
                        case "grade" -> "任务品级";
                        case "reward type" -> "奖励类型";
                        case "type" -> "任务类型";
                        default -> tag;
                    };
                    setup.add(new Field(tag,label,t,true));
                }
            } else if (MESSAGES.contains(tag)) {
                String label=switch(tag){case "name"->"任务名称";case "depend message"->"接取文案";case "condition message"->"目标文案";default->"完成文案";};
                for(var t:section.values()) messages.add(new Field(tag,label,t,true));
            } else notes.add("[" + tag + "] 保留原区段");
        }
        return new Quest(source,rewards,conditions,setup,messages,notes,type,binary);
    }

    private static String scalar(SourceDocument source,String tag) {
        var list = source.sections(tag);
        if (list.isEmpty()) return "";
        if (list.size()!=1 || list.getFirst().values().size()!=1) return "（多值）";
        String value=list.getFirst().values().getFirst().value();
        return (value.startsWith("[") && value.endsWith("]") ? value.substring(1,value.length()-1):value)
                .strip().toLowerCase(Locale.ROOT);
    }

    private static boolean parseRewards(SourceDocument.Section section,List<Reward> rewards) {
        var tokens = section.values();
        var batch = new ArrayList<Reward>();
        String kind = section.tag().equals("reward int data") ? "固定" : "可选";
        for (int i=0;i<tokens.size();) {
            var item=tokens.get(i++);
            if (!integer(item)) return false;
            Token job=null, growth=null;
            if (i<tokens.size() && tokens.get(i).value().equalsIgnoreCase("[job]")) {
                if (i+2>=tokens.size()) return false;
                job=tokens.get(++i); growth=tokens.get(++i); i++;
                if (!integer(job) || !integer(growth)) return false;
            }
            if (i>=tokens.size() || !integer(tokens.get(i))) return false;
            batch.add(new Reward(kind,item,tokens.get(i++),job,growth));
        }
        rewards.addAll(batch);
        return true;
    }

    private static boolean verifiedRows(String source,List<Token> tokens,int width,boolean binary) {
        if (tokens.size()%width!=0 || !tokens.stream().allMatch(CatalogFieldsPanel::integer)) return false;
        if (binary) return true;
        int rowStart=0;
        for (int i=1;i<=tokens.size();i++) {
            if (i<tokens.size()) {
                var gap=source.substring(tokens.get(i-1).range().end(),tokens.get(i).range().start());
                if (!gap.contains("\n") && !gap.contains("\r")) continue;
            }
            if (i-rowStart!=width) return false;
            rowStart=i;
        }
        return true;
    }

    private final boolean binary;
    private final JLabel type = new JLabel();
    private final JTextArea notes = new JTextArea();
    private QuestDesignPanel(Apply apply,boolean binary) {
        super("quest",apply);
        this.binary=binary;
        type.setBorder(BorderFactory.createEmptyBorder(3,4,3,4));
        add(type,BorderLayout.NORTH);
        var tabs=new JTabbedPane();
        var rewards=grid("resource-values",new String[]{"奖励组","物品编号","数量","职业","成长类型"},
                ()->model.rewards().size(),(r,c)->{
                    var row=model.rewards().get(r);
                    if (c==0) return row.kind() + (row.item().raw().equals("0") ? " · 金币":" · 物品");
                    var token=row.token(c);
                    return token==null ? "—" : token.raw();
                },(r,c)->model.rewards().get(r).token(c)==null ? null : value->model.editReward(r,c,value));
        tabs.addTab("任务奖励",new JScrollPane(rewards));
        tabs.addTab("目标与条件",new JScrollPane(fieldGrid("quest-conditions",()->model.conditions())));
        tabs.addTab("接取与交付",new JScrollPane(fieldGrid("quest-setup",()->model.setup())));
        tabs.addTab("文案引用",new JScrollPane(fieldGrid("quest-messages",()->model.messages())));
        notes.setEditable(false);
        notes.setLineWrap(true);
        tabs.addTab("区段说明",new JScrollPane(notes));
        add(tabs,BorderLayout.CENTER);
    }
    private JTable fieldGrid(String id,java.util.function.Supplier<List<Field>> fields) {
        return grid(id,new String[]{"区段","用途","原生值"},()->fields.get().size(),(r,c)->{
            var field=fields.get().get(r);
            return switch(c) { case 0 -> field.section(); case 1 -> field.label(); default -> displayedField(field.token()); };
        },(r,c)->{
            var field=fields.get().get(r);
            return c==2 && field.editable() ? value->model.editField(field,value) : null;
        });
    }
    private String displayedField(Token token){
        try{return NativeField.scalarValue(token,binary);}
        catch(IOException invalid){return token.raw();}
    }
    @Override String designTitle() { return "任务设计"; }
    @Override Quest parse(String text) throws IOException { return read(text,binary); }
    @Override protected String statusText() { return "奖励 " + model.rewards().size() + " 条 · 条件字段 " + model.conditions().size() + " 个"; }
    @Override protected void modelChanged() {
        type.setText(model==null ? "" : "任务类型  "+model.type());
        notes.setText(model==null ? "" : String.join("\n",model.notes()));
        notes.setCaretPosition(0);
    }
}
