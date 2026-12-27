package studio.pvf.intellij;

import studio.pvf.sceneedit.SourceDocument.Section;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import static studio.pvf.intellij.ScriptPropertyDocument.*;

/** Learning requirements plus the original MP endpoints and their in-game tooltip interpolation. */
final class SkillDesignPanel extends PropertySheetPanel {
    private final Curve curve = new Curve();
    private final JSlider level = new JSlider(1,1,1);
    private final JLabel value = new JLabel();
    private java.util.function.IntConsumer levelChanged=n->{};
    private boolean syncing;
    private int requested=1;
    private ScriptPropertyDocument current;
    SkillDesignPanel(String path,Apply apply,boolean binaryScript) {
        super("skill",apply,binaryScript);
        curve.setName("skill-cost-curve"); curve.setPreferredSize(new Dimension(180,58));
        level.setName("skill-preview-level");
        EditorStyle.slider(level);
        level.setToolTipText("按技能等级预览 MP 消耗");
        level.addChangeListener(e->{
            updatePreview();
            if(!syncing&&!level.getValueIsAdjusting()){
                requested=level.getValue();levelChanged.accept(requested);
            }
        });
        var heading=new JPanel(new BorderLayout());
        var title=new JLabel("消耗试算");title.setFont(title.getFont().deriveFont(Font.BOLD));
        heading.add(title);heading.add(new JLabel("仅预览"),BorderLayout.EAST);
        overview.add(heading,BorderLayout.NORTH);
        value.setFont(value.getFont().deriveFont(Font.BOLD,14f));value.setName("skill-cost-at-level");
        value.setForeground(EditorStyle.jade());
        overview.setBorder(BorderFactory.createEmptyBorder(8,0,4,0));
        var control=new JPanel(new BorderLayout(6,0));control.add(level,BorderLayout.CENTER);control.add(value,BorderLayout.EAST);
        overview.add(curve,BorderLayout.CENTER); overview.add(control,BorderLayout.SOUTH);
    }
    @Override ScriptPropertyDocument parse(String text) throws IOException {return parseSkill(text,binary).withNativeFields();}
    static ScriptPropertyDocument parseSkill(String text,boolean binary) throws IOException {
        var model=ScriptPropertyDocument.parse(text,binary,(sections,b)->new Format("skill",s->readSkill(s,b)),true);
        var cells=new ArrayList<>(model.cells());
        var covered=new java.util.HashSet<studio.pvf.sceneedit.SourceDocument.Range>();
        for(var c:cells)covered.add(c.token().range());
        String mode="";
        for(var section:model.source().sections()) {
            String tag=section.tag();
            if(tag.equals("dungeon")||tag.equals("pvp"))mode=tag.equals("dungeon")?"地下城":"决斗场";
            if(tag.equals("/dungeon")||tag.equals("/pvp"))mode="";
            if(mode.isEmpty())continue;
            var scoped=readSkill(section,binary);
            if(tag.equals("level info") && !section.values().isEmpty()) {
                var data=section.values();
                int width;
                try { width=Integer.parseInt(data.getFirst().raw()); } catch(NumberFormatException invalid){continue;}
                if(width<=0 || (data.size()-1)%width!=0)continue;
                for(int i=0;i<data.size();i++) {
                    var t=data.get(i);
                    if(!covered.add(t.range()))continue;
                    String label=i==0?"每级参数个数":"等级 "+((i-1)/width+1)+" · 参数 "+((i-1)%width+1);
                    cells.add(new Cell(mode+" · 等级数据",label,NativeField.scalarValue(t,binary),field(label,Kind.NATIVE),t));
                }
            } else for(var cell:scoped)if(covered.add(cell.token().range()))
                cells.add(new Cell(mode+" · "+cell.group(),cell.label(),cell.value(),cell.spec(),cell.token()));
        }
        return new ScriptPropertyDocument(model.source(),binary,model.kind(),List.copyOf(cells),model.unhandled());
    }
    private static List<Cell> readSkill(Section s,boolean binary) {
        var values=s.values(); var specs=new ArrayList<Spec>();String group="学习条件";
        switch(s.tag()) {
            case "name","name2" -> {
                return EquipmentDocument.readFields(s,binary).stream()
                        .map(c->new Cell("技能信息",c.label(),c.value(),c.spec(),c.token())).toList();
            }
            case "required level" -> specs.add(field("学习等级",Kind.NONNEG));
            case "required level range" -> specs.add(field("学习等级间隔",Kind.NONNEG));
            case "maximum level" -> specs.add(field("等级上限",Kind.POSITIVE));
            case "type" -> { group="技能信息";specs.add(field("技能类别",Kind.ENUM)); }
            case "skill class" -> { group="技能信息";specs.add(field("技能分类",Kind.INT)); }
            case "purchase cost","skill fitness growtype","growtype maximum level" -> {
                String key=s.tag().equals("purchase cost")?"学习 SP":s.tag().equals("skill fitness growtype")?"适用转职":"转职等级上限";
                for (int i=0;i<values.size();i++) specs.add(field(key+" · "+(i+1),Kind.NONNEG));
            }
            case "pre required skill","consume item" -> {
                boolean pre=s.tag().equals("pre required skill");
                if(values.size()%2!=0)return List.of();
                group=pre?"前置技能":"消耗物品";
                for (int i=1;i<=values.size()/2;i++) {
                    String name=(pre?"前置 ":"物品 ")+i+" · ";
                    specs.add(field(name+"编号",pre?Kind.NONNEG:Kind.RESULT_ID));
                    specs.add(field(name+(pre?"等级":"数量"),Kind.POSITIVE));
                }
            }
            case "consume mp","cool time","casting time","cast time" -> {
                if(values.size()>2)return List.of();
                group="施放参数";String name=s.tag().equals("consume mp")?"MP 消耗":s.tag().equals("cool time")?"冷却（ms）":"施放时间（ms）";
                for(int i=0;i<values.size();i++)specs.add(field(name+(values.size()==1?"":i==0?" · 首级":" · 末级"),Kind.NONNEG));
            }
            case "icon" -> {
                if(values.size()%2!=0)return List.of();
                group="图标";
                for(int i=1;i<=values.size()/2;i++) {
                    specs.add(field("图标 "+i+" · 路径",Kind.PATH)); specs.add(field("图标 "+i+" · 帧号",Kind.NONNEG));
                }
            }
            default -> {return List.of();}
        }
        return map(s,binary,group,specs);
    }
    private static int number(ScriptPropertyDocument model,String name,int fallback) {
        for (var cell:model.cells()) if (cell.label().equals(name)) return Integer.parseInt(cell.value());
        return fallback;
    }
    static int mpAt(ScriptPropertyDocument model,int level) {
        int max=number(model,"等级上限",1);
        int first=number(model,"MP 消耗 · 首级",number(model,"MP 消耗",-1));
        int last=number(model,"MP 消耗 · 末级",first);
        if(max<=1 || first<0) return first;
        int bounded=Math.min(max,Math.max(1,level));
        return (int)Math.round(first+((double)last-first)*(bounded-1)/(max-1));
    }
    void onPreviewLevel(java.util.function.IntConsumer listener){levelChanged=listener;}
    void previewLevel(int next){
        requested=next;syncing=true;
        try{level.setValue(Math.min(next,level.getMaximum()));}
        finally{syncing=false;}
        updatePreview();
    }
    @Override void refreshOverview(ScriptPropertyDocument model) {
        current=model;
        syncing=true;
        try{level.setMaximum(Math.max(1,number(model,"等级上限",1)));}
        finally{syncing=false;}
        overview.setVisible(mpAt(model,1)>=0);
        previewLevel(requested);
    }
    private void updatePreview() {
        if(current!=null) {
            value.setText("Lv"+level.getValue()+" · "+mpAt(current,level.getValue())+" MP");
            curve.repaint();
        }
    }
    private final class Curve extends JComponent {
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if(current==null) return;
            int max=number(current,"等级上限",1), lo=mpAt(current,1), hi=mpAt(current,max);
            if(lo<0)return;
            Graphics2D gg=(Graphics2D)g.create();
            try {
                int width=Math.max(1,getWidth()-16),height=Math.max(1,getHeight()-12);
                int top=Math.min(lo,hi),range=Math.max(1,Math.max(lo,hi)-top);
                int y1=height+5-(int)Math.round((lo-top)*(double)height/range);
                int y2=height+5-(int)Math.round((hi-top)*(double)height/range);
                int x=8+(int)Math.round(width*(level.getValue()-1.0)/Math.max(1.0,max-1.0));
                int y=height+5-(int)Math.round((mpAt(current,level.getValue())-top)*(double)height/range);
                gg.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                gg.setPaint(new GradientPaint(0,0,new Color(66,193,158,90),0,height+5,new Color(66,193,158,5)));
                gg.fillPolygon(new int[]{8,8+width,8+width,8},new int[]{y1,y2,height+5,height+5},4);
                gg.setColor(new Color(122,136,141,110));gg.drawLine(8,height+5,width+8,height+5);
                gg.drawLine(x,y,x,height+5);
                gg.setColor(new Color(45,177,140));gg.setStroke(new BasicStroke(2));
                gg.drawLine(8,y1,width+8,y2);gg.fillOval(x-4,y-4,9,9);
            } finally {gg.dispose();}
        }
    }
}
