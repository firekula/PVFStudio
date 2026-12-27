package studio.pvf.intellij;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** One document per resource. Character definitions and growth share the same native CHR. */
final class ActorDesignPanel extends PropertySheetPanel {
    private static final Map<String,String> TYPES=Map.of("chr","character","lay","layers","mob","monster","npc","npc",
            "cre","creature","pet","pet","obj","object","aic","ai-character");
    private final String path, family;
    private final JComboBox<String> view=new JComboBox<>(new String[]{"角色定义","职业成长"});
    private final NpcProfile profile;
    private final DefaultListModel<Jump> links=new DefaultListModel<>();
    private final JList<Jump> linkList=new JList<>(links);
    private final Metrics metrics=new Metrics();
    private final JCheckBox invisible=new JCheckBox("处理时隐藏 NPC");
    private ScriptPropertyDocument snapshot;
    ActorStrings strings=ActorStrings.EMPTY;
    private ActorText text=ActorText.EMPTY;
    private record Jump(int row,String title) {
        @Override public String toString(){return title;}
    }

    static String kind(String path) {
        if(path.toLowerCase(Locale.ROOT).endsWith(".obj(diff)"))return "object";
        if(path.toLowerCase(Locale.ROOT).endsWith(".mob(diff)"))return "monster";
        int period=path.lastIndexOf('.');
        return period<0?"":TYPES.getOrDefault(path.substring(period+1).toLowerCase(Locale.ROOT),"");
    }
    ActorDesignPanel(String path,Apply apply,boolean binaryScript) {
        super(kind(path),apply,binaryScript);
        this.path=path;family=kind(path);
        profile=family.equals("npc")?new NpcProfile(this,invisible):null;
        if (family.equals("character")) {
            view.setName("actor-role-view");
            view.addActionListener(e->{
                if(!finishEditing())return;
                refreshGroups(); if(snapshot!=null)refreshOverview(snapshot);
            });
            overview.add(view,BorderLayout.NORTH);
        }
        switch(family) {
            case "npc" -> {
                invisible.setName("npc-invisible-on-proc");invisible.setToolTipText("[set invisible on proc]");
                invisible.addActionListener(e->{
                    if(snapshot==null || !finishEditing())return;
                    try{applyDocumentEdit(snapshot,invisibility(snapshot,invisible.isSelected()));}
                    catch(IOException invalid){report(invalid.getMessage());invisible.setSelected(!invisible.isSelected());}
                });
            }
            case "monster","creature","pet" -> {
                metrics.setName("actor-metrics");
                metrics.setPreferredSize(new Dimension(180,53));
                overview.add(metrics,BorderLayout.CENTER);
            }
            default -> {
                linkList.setName("actor-bindings");
                linkList.setVisibleRowCount(2);
                linkList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
                linkList.addListSelectionListener(e->{
                    var jump=linkList.getSelectedValue();
                    if(!e.getValueIsAdjusting()&&jump!=null)revealProperty(jump.row());
                });
                overview.add(new JScrollPane(linkList),BorderLayout.CENTER);
            }
        }
    }
    NpcProfile profile(){return profile;}
    ScriptPropertyDocument snapshot(){return snapshot;}
    void showText(ActorText data){
        text=data;
        if(profile!=null)profile.show(data);
        values().repaint();
    }
    @Override String displayValue(String raw){return strings.labels().getOrDefault(raw,text.label(raw));}
    JComboBox<String> roleView() { return view; }
    @Override boolean showsGroup(String group) {
        return !"character".equals(family) || group.startsWith("成长 · ")=="职业成长".equals(view.getSelectedItem());
    }
    @Override ScriptPropertyDocument parse(String text) throws IOException { return parseActor(path,text,binary).withNativeFields(); }
    static ScriptPropertyDocument parseActor(String path,String text,boolean binary) throws IOException {
        String id=kind(path);
        if(id.isEmpty())throw new IOException("未识别的角色资源扩展名");
        return ActorFields.parse(id,text,binary);
    }

    static studio.pvf.sceneedit.ScriptEdit invisibility(ScriptPropertyDocument document,boolean enable)throws IOException {
        var source=document.source();
        var tags=source.sections("set invisible on proc");
        if(tags.size()>1 || !tags.isEmpty() && !tags.getFirst().values().isEmpty())throw new IOException("该 NPC 的隐藏标记含有额外数据");
        if(enable==!tags.isEmpty())throw new IOException("隐藏标记已变化");
        if(!enable)return source.replace("取消隐藏标记",tags.getFirst().heading().range(),"");
        int end=source.text().length();String newline=source.newline();
        String prefix=end==0 || source.text().endsWith("\n") || source.text().endsWith("\r")?"":newline;
        return source.replace("添加隐藏标记",new studio.pvf.sceneedit.SourceDocument.Range(end,end),prefix+"[set invisible on proc]"+newline);
    }
    @Override void install(ScriptPropertyDocument model,long version,boolean writable,String error){
        if(model!=snapshot){text=ActorText.EMPTY;strings=ActorStrings.EMPTY;}
        super.install(model,version,writable,error);
        if(model==null && profile==null)snapshot=null;
        if(family.equals("npc")){
            if(model==null&&snapshot!=null){snapshot=null;profile.reset();profile.show(ActorText.EMPTY);}
            var flags=model==null?List.<studio.pvf.sceneedit.SourceDocument.Section>of():model.source().sections("set invisible on proc");
            invisible.setSelected(!flags.isEmpty());
            invisible.setEnabled(writable && model!=null && (flags.isEmpty() || flags.size()==1 && flags.getFirst().values().isEmpty()));
        }
    }

    @Override void refreshOverview(ScriptPropertyDocument model) {
        snapshot=model;
        links.clear(); if(profile!=null)profile.reset();
        var cells=model.cells();var measured=new ArrayList<Measure>();
        for(int i=0;i<cells.size();i++) {
            var c=cells.get(i);
            switch(family) {
                case "npc" -> {
                    if(c.group().equals("面像")&&c.label().endsWith("路径")&&i+1<cells.size()) {
                        profile.add(c.label().split(" · ")[0],c.value(),cells.get(i+1).value(),i);
                    }
                }
                case "monster","creature","pet" -> {
                    boolean metric=switch(family){
                        case "monster" -> c.label().startsWith("等级")||c.label().endsWith("抗性 1");
                        case "creature" -> List.of("初始等级","最高等级","进化等级","携带等级","进阶技能习得等级").contains(c.label());
                        default -> c.group().equals("移动参数")&&c.label().contains("速度");
                    };
                    if(metric&&measured.size()<8)measured.add(new Measure(c.label(),Integer.parseInt(c.value()),i));
                }
                case "layers","object","ai-character","character" -> {
                    boolean link=switch(family) {
                        case "layers" -> c.label().equals("图层序号") || c.label().equals("待机");
                        case "object" -> c.group().equals("攻击定义")||c.group().equals("动作绑定");
                        case "ai-character" -> c.group().equals("行为脚本")||c.group().equals("输入序列");
                        default -> showsGroup(c.group()) && (c.group().equals("动作绑定")||
                                c.group().startsWith("成长 · ")&&(c.label().equals("HP 上限")||c.label().startsWith("转职名称")));
                    };
                    if(link)links.addElement(new Jump(i,c.group()+"   "+c.label()+"   "+c.value()));
                }
            }
        }
        metrics.setMeasures(measured);
        linkList.setVisible(!links.isEmpty());
        if(linkList.getParent()!=null && linkList.getParent().getParent() instanceof JScrollPane pane) pane.setVisible(!links.isEmpty());
        overview.revalidate();overview.repaint();
    }

    private record Measure(String label,int value,int row){}
    private final class Metrics extends JComponent {
        private List<Measure> measures=List.of();
        Metrics() {
            addMouseListener(new java.awt.event.MouseAdapter(){
                @Override public void mousePressed(java.awt.event.MouseEvent event){
                    if(!measures.isEmpty())revealProperty(measures.get(Math.min(measures.size()-1,event.getX()*measures.size()/Math.max(1,getWidth()))).row());
                }
            });
        }
        void setMeasures(List<Measure> values){
            measures=List.copyOf(values);setVisible(!values.isEmpty());repaint();
        }
        @Override protected void paintComponent(Graphics g){
            super.paintComponent(g); if(measures.isEmpty())return;
            int column=Math.max(1,getWidth()/measures.size());
            long maximum=measures.stream().mapToLong(m->Math.abs((long)m.value())).max().orElse(1);
            int line=getFontMetrics(getFont()).getHeight();
            for(int i=0;i<measures.size();i++){
                var item=measures.get(i);int x=i*column+3;
                Graphics2D cell=(Graphics2D)g.create(x,0,Math.max(1,column-5),getHeight());
                try{
                    cell.setColor(getForeground());cell.drawString(item.label(),0,line);cell.drawString(Integer.toString(item.value()),0,line*2);
                    cell.setColor(new Color(62,159,142));int w=(int)((column-7)*Math.abs((long)item.value())/Math.max(1L,maximum));
                    cell.fillRect(0,line*2+3,Math.max(1,w),3);
                }finally{cell.dispose();}
            }
        }
    }
}
