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
    private static final Set<String> META = Set.of("npc index","complete npc index","level","grow type","job change quest","exposed by npc",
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
                        case "int data" -> QuestValues.goal(type,scalar(source,"sub type"),n,section.values().size());
                        default -> section.values().size()==1?"地图编号":section.values().size()==4
                                ?List.of("地下城编号","房间限制","替换地图编号","出现概率（%）").get(n):"地图条件参数 "+(n+1);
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
                        case "sub type" -> "目标子类型";
                        case "exposed by npc" -> "由 NPC 展示";
                        case "job change quest" -> "成长任务类别";
                        case "delete npc index" -> "移除 NPC";
                        case "creature level" -> "宠物等级";
                        case "creature kind" -> "宠物类型";
                        case "difficulty" -> "难度";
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
    private final JButton giver = new JButton(), receiver = new JButton();
    private final JLabel type = new JLabel(), objective = new JLabel();
    private StudioThumbnails images;
    private java.util.function.Consumer<String> open=path->{};
    private QuestBrief brief;
    private final JTextArea notes = new JTextArea();
    private QuestDesignPanel(Apply apply,boolean binary) {
        super("quest",apply);
        this.binary=binary;
        var header=new JPanel(new BorderLayout(12,0));
        header.setBackground(EditorStyle.rail());
        header.setBorder(BorderFactory.createEmptyBorder(10,10,10,10));
        var task=new JPanel(new BorderLayout(0,3));task.setOpaque(false);
        type.setForeground(EditorStyle.jade());
        objective.setName("quest-objective");objective.putClientProperty("html.disable",true);
        objective.setFont(objective.getFont().deriveFont(java.awt.Font.BOLD,14f));
        objective.setForeground(EditorStyle.ink());
        task.add(type,BorderLayout.NORTH);task.add(objective);
        giver.setName("quest-giver");receiver.setName("quest-receiver");
        for(var button:List.of(giver,receiver)){
            EditorStyle.button(button,EditorStyle.Tone.NORMAL);
            button.setPreferredSize(new java.awt.Dimension(161,52));
            button.setEnabled(false);
            button.addActionListener(e->{
                if(!finishEditing() || brief==null)return;
                var npc=button==giver?brief.start():brief.end();
                if(!npc.path().isBlank())open.accept(npc.path());
            });
        }
        header.add(giver,BorderLayout.WEST);header.add(task);header.add(receiver,BorderLayout.EAST);
        add(header,BorderLayout.NORTH);
        var tabs=new JTabbedPane();
        var rewards=grid("resource-values",new String[]{"奖励组","物品名称与编号","数量","职业","成长类型"},
                ()->model.rewards().size(),(r,c)->{
                    var row=model.rewards().get(r);
                    if (c==0) return row.kind() + (row.item().raw().equals("0") ? " · 金币":" · 物品");
                    var token=row.token(c);
                    return token==null ? "—" : token.raw();
                },(r,c)->model.rewards().get(r).token(c)==null ? null : value->model.editReward(r,c,value));
        ResourceStyle.values(rewards,(r,c)->{
            String raw=String.valueOf(rewards.getValueAt(r,c));
            if(c==1&&brief!=null)return brief.names().getOrDefault("item:"+raw,raw);
            return QuestValues.label(options("resource-values",rewards.convertRowIndexToModel(r),c),raw);
        });
        rewards.getColumnModel().getColumn(1).setPreferredWidth(205);
        tabs.addTab("任务奖励",new JScrollPane(rewards));
        tabs.addTab("目标与条件",new JScrollPane(fieldGrid("quest-conditions",()->model.conditions())));
        tabs.addTab("接取与交付",new JScrollPane(fieldGrid("quest-setup",()->model.setup())));
        tabs.addTab("文案引用",new JScrollPane(fieldGrid("quest-messages",()->model.messages())));
        notes.setEditable(false);
        notes.setLineWrap(true);
        tabs.addTab("区段说明",new JScrollPane(notes));
        add(tabs,BorderLayout.CENTER);
    }
    @Override protected List<Option> options(String id,int row,int col){
        if(id.equals("resource-values")){
            if(col==4 && brief!=null && model.rewards().get(row).job()!=null)
                return brief.growth().getOrDefault(model.rewards().get(row).job().value(),QuestValues.GROW);
            return col==3?QuestValues.JOBS:col==4?QuestValues.GROW:List.of();
        }
        if(col!=2||model==null||id.equals("quest-messages"))return List.of();
        var f=(id.equals("quest-setup")?model.setup():model.conditions()).get(row);
        if(QuestValues.category(f).equals("npc")&&brief!=null)return brief.people();
        if(f.label().endsWith("难度"))return QuestValues.DIFFICULTY;
        if(f.section().equals("sub type"))return model.type().equals("condition under clear")?QuestValues.CLEAR:QuestValues.SUBTYPE;
        if(f.section().equals("grow type")&&brief!=null)
            return brief.growth().getOrDefault("["+scalar(model.source(),"job")+"]",QuestValues.GROW);
        return QuestValues.ENUMS.getOrDefault(f.section(),List.of());
    }
    private JTable fieldGrid(String id,java.util.function.Supplier<List<Field>> fields) {
        var table=grid(id,new String[]{"区段","用途","当前值"},()->fields.get().size(),(r,c)->{
            var field=fields.get().get(r);
            return switch(c) { case 0 -> field.section(); case 1 -> field.label(); default -> displayedField(field.token()); };
        },(r,c)->{
            var field=fields.get().get(r);
            return c==2 && field.editable() ? value->model.editField(field,value) : null;
        });
        ResourceStyle.values(table,(row,col)->{
            String value=String.valueOf(table.getValueAt(row,col));
            if(col==0)return switch(value){
                case "pre required quest"->"前置任务";case "collision quest"->"互斥任务";
                case "int data"->"完成目标";case "clear reward item"->"通关掉落";
                case "monster reward item"->"怪物掉落";case "depend give item"->"接取发放";
                case "appear map"->"出现地图";default->id.equals("quest-setup")?"接取与交付":value;};
            if(col!=2)return value;
            if(value.equals("-1")&&fields.get().get(table.convertRowIndexToModel(row)).section().equals("appear map"))return "未指定  #-1";
            String translated=QuestValues.label(options(id,table.convertRowIndexToModel(row),col),value);
            if(!translated.equals(value)||brief==null)return translated;
            var field=fields.get().get(table.convertRowIndexToModel(row));
            return switch(field.section()){
                case "npc index" -> contact(brief.start(),value);
                case "complete npc index" -> contact(brief.end(),value);
                default -> brief.names().getOrDefault(QuestValues.category(field)+":"+value,brief.messages().getOrDefault(value,value));
            };
        });
        return table;
    }
    private static String contact(QuestBrief.Person npc,String raw){
        return npc.path().isBlank()?raw:npc.name()+"   #"+raw;
    }

    void connect(StudioThumbnails images,java.util.function.Consumer<String> open){
        this.images=images;this.open=open;
    }
    void showBrief(QuestBrief data){
        brief=data;
        showContact(giver,"接取",data.start());
        showContact(receiver,"交付",data.end());
        if(!data.objective().isBlank()){
            objective.setText(data.objective().replace('\n',' '));
            objective.setToolTipText(data.objective());
        }
        repaint();
    }
    private void showContact(JButton button,String action,QuestBrief.Person person){
        button.setText(action+"   "+person.name());
        button.setEnabled(!person.path().isBlank());
        button.setToolTipText(person.path().isBlank()?person.name():"打开 "+person.name()+"   #"+person.id()+"   "+person.path());
        var ref=person.portrait();
        button.setIcon(images==null || ref==null || ref.animation()?null:new Icon(){
            public int getIconWidth(){return 32;}
            public int getIconHeight(){return 32;}
            public void paintIcon(java.awt.Component c,java.awt.Graphics g,int x,int y){
                var result=images.image(ref.path(),ref.index(),32);
                if(result.icon()!=null)result.icon().paintIcon(c,g,x,y);
            }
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
        brief=null;
        for(var button:List.of(giver,receiver)){
            button.setEnabled(false);button.setIcon(null);button.setToolTipText(null);
            button.setText(button==giver?"接取 NPC":"交付 NPC");
        }
        String kind=model==null?"":switch(model.type()){
            case "meet npc" -> "拜访 NPC";
            case "hunt monster" -> "击败怪物";
            case "clear map" -> "通关地图";
            case "seeking" -> "收集物品";
            case "condition under clear" -> "按条件通关";
            case "pvp rank" -> "决斗等级";
            default -> model.type();
        };
        type.setText(kind.isBlank()?"任务目标":kind+"    ·    任务目标");
        objective.setText(model==null?"":"查看下方「目标与条件」");
        objective.setToolTipText(null);
        notes.setText(model==null ? "" : String.join("\n",model.notes()));
        notes.setCaretPosition(0);
    }
}
