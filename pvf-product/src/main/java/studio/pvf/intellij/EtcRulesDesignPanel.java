package studio.pvf.intellij;

import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;

/** Each rule selects its native grouping: reinforcement stages, level pools, reward bands, gun subtypes or servers. */
final class EtcRulesDesignPanel extends CatalogFieldsPanel<EtcRuleDocument> {
    private final String kind, title;
    private final boolean binary;
    private final JComboBox<String> sections=new JComboBox<>();
    private final JTable values;
    private final Plot plot=new Plot();
    private final JTextArea diagnostics=new JTextArea();
    private final JLabel selection=new JLabel(" ");
    private boolean installing;
    private int sheetIndex=-1;
    private List<String> columns=List.of("序位");
    private final JTabbedPane tabs=new JTabbedPane();
    private final RemainingEtcFields otherFields;

    static String kind(String path) {
        return switch(path.replace('\\','/').toLowerCase(Locale.ROOT)) {
            case "etc/upgrade.etc" -> "upgrade";
            case "etc/worlddrop.etc" -> "world-drop";
            case "etc/itemdropinfo_clearreward.etc" -> "clear-reward";
            case "etc/gunnerdefaultguninfo.etc" -> "gun-defaults";
            case "etc/pvpchannellist.etc" -> "pvp-channels";
            default -> ExtendedRuleSchema.kind(path.replace('\\','/').toLowerCase(Locale.ROOT));
        };
    }
    static EtcRulesDesignPanel create(String path,Apply apply,boolean binaryScript) {
        String kind=kind(path);
        if(kind.isEmpty()) throw new IllegalArgumentException("未识别的规则文件："+path);
        return new EtcRulesDesignPanel(kind,apply,binaryScript);
    }
    private EtcRulesDesignPanel(String kind,Apply apply,boolean binary) {
        super(kind,apply);
        this.kind=kind;
        this.binary=binary;
        title=switch(kind) {
            case "upgrade" -> "装备强化"; case "world-drop" -> "世界掉落"; case "clear-reward" -> "通关翻牌";
            case "gun-defaults" -> "枪械默认参数"; case "pvp-channels" -> "决斗场频道";
            default -> ExtendedRuleSchema.TYPES.get(kind).title();
        };
        String group=switch(kind) {
            case "upgrade" -> "阶段 / 费用表"; case "world-drop" -> "等级掉落池"; case "clear-reward" -> "奖励分档";
            case "gun-defaults" -> "枪型 / 参数组"; case "pvp-channels" -> "服务器频道组";
            default -> ExtendedRuleSchema.TYPES.get(kind).selector();
        };
        var toolbar=new JPanel(new FlowLayout(FlowLayout.LEADING,6,0));
        toolbar.add(new JLabel(group));
        toolbar.add(sections);
        sections.setName("etc-rule-groups");
        sections.addActionListener(e -> {
            if(installing) return;
            int next=sections.getSelectedIndex();
            if(next!=sheetIndex && !finishEditing()) {
                installing=true;
                try { sections.setSelectedIndex(sheetIndex); } finally { installing=false; }
                return;
            }
            showSheet(next);
        });
        values=grid("resource-values",()->columns,()->sheet()==null?0:sheet().rows().size(),(r,c)->
                c==0 ? sheet().rowLabel(r) : model.display(sheet().rows().get(r).get(c-1)),(r,c)-> {
            int groupIndex=sheetIndex;
            return c==0?null:value->model.change(groupIndex,r,c-1,value);
        });
        values.getSelectionModel().addListSelectionListener(e -> updateSelection());
        plot.setName("etc-rule-chart");
        plot.setPreferredSize(new Dimension(260,150));
        var sheetView=new JPanel(new BorderLayout(4,4));
        var split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(values),plot);
        split.setResizeWeight(0.70);
        split.setDividerLocation(0.70);
        sheetView.add(toolbar,BorderLayout.NORTH);
        sheetView.add(split,BorderLayout.CENTER);
        sheetView.add(selection,BorderLayout.SOUTH);
        tabs.addTab(title,sheetView);
        diagnostics.setEditable(false);
        diagnostics.setLineWrap(true);
        tabs.addTab("区段说明",new JScrollPane(diagnostics));
        otherFields=new RemainingEtcFields(this);
        tabs.addTab("其他原生字段",otherFields);
        add(tabs,BorderLayout.CENTER);
    }

    private EtcRuleDocument.Sheet sheet() {
        return model==null || sheetIndex<0 || sheetIndex>=model.sheets().size()?null:model.sheets().get(sheetIndex);
    }
    @Override String designTitle() { return title; }
    @Override EtcRuleDocument parse(String text) throws IOException { return EtcRuleDocument.parse(kind,text,binary); }
    @Override protected void modelChanged() {
        if(model!=null){
            otherFields.install(model.source(),binary,model.extraFields());
            tabs.setEnabledAt(2,!model.extraFields().isEmpty());
            if(model.sheets().isEmpty()&&!model.extraFields().isEmpty())tabs.setSelectedIndex(2);
            else if(tabs.getSelectedIndex()==2&&model.extraFields().isEmpty())tabs.setSelectedIndex(0);
        }
        int previous=sheetIndex;
        installing=true;
        try {
            sections.removeAllItems();
            if(model!=null) for(var sheet:model.sheets()) sections.addItem(sheet.title());
            if(sections.getItemCount()>0) sections.setSelectedIndex(Math.max(0,Math.min(previous,sections.getItemCount()-1)));
            showSheet(sections.getSelectedIndex());
        } finally { installing=false; }
        diagnostics.setText(model==null?"":String.join("\n",model.notes()));
        diagnostics.setCaretPosition(0);
        tabs.setTitleAt(1,model==null || model.notes().isEmpty()?"区段说明":"区段说明（"+model.notes().size()+"）");
    }
    @Override protected String statusText() {
        return model.sheets().isEmpty()?"没有可识别的"+title+"记录，请查看区段说明。":"共 "+model.sheets().size()+" 个原生参数组";
    }
    private void showSheet(int index) {
        sheetIndex=index;
        var s=sheet();
        var next=new ArrayList<String>();
        next.add(kind.equals("upgrade") && s!=null && s.title().equals("强化阶段")?"强化阶段":"序位");
        if(s!=null) next.addAll(s.columns());
        columns=List.copyOf(next);
        ((AbstractTableModel)values.getModel()).fireTableStructureChanged();
        values.setAutoResizeMode(columns.size()>7?JTable.AUTO_RESIZE_OFF:JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        if (s!=null) for(int i=0;i<columns.size();i++) values.getColumnModel().getColumn(i).setPreferredWidth(Math.max(78,columns.get(i).length()*15));
        if(s!=null && !s.rows().isEmpty()) values.setRowSelectionInterval(0,0);
        updateSelection();
    }
    private void updateSelection() {
        var s=sheet();
        int r=values.getSelectedRow();
        if(s==null||r<0||r>=s.rows().size()) selection.setText(" ");
        else {
            int c=s.plotColumn()<0?0:s.plotColumn();
            selection.setText(s.title()+"  ·  "+s.rowLabel(r)+"  ·  "+s.columns().get(c)+"  "+model.display(s.rows().get(r).get(c)));
        }
        plot.repaint();
    }

    private final class Plot extends JPanel {
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            var s=sheet();
            if(s==null||s.rows().isEmpty()) return;
            var pen=(Graphics2D)g.create();
            try {
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                int x=16, y=22, width=getWidth()-2*x, height=getHeight()-y-25;
                if(width<20 || height<16) return;
                int c=s.plotColumn();
                if(c<0) {
                    pen.setColor(getForeground());
                    pen.drawString(s.title(),x,y);
                    int r=Math.max(0,values.getSelectedRow());
                    for(int j=0;j<s.columns().size() && y+17<getHeight();j++) {
                        y+=17;
                        pen.drawString(s.columns().get(j)+"   "+model.display(s.rows().get(r).get(j)),x,y);
                    }
                    return;
                }
                double[] numbers=new double[s.rows().size()];
                double min=0,max=0;
                for(int i=0;i<numbers.length;i++) {
                    String raw=s.rows().get(i).get(c).raw();
                    try { numbers[i]=Float.parseFloat(raw); }
                    catch(NumberFormatException ignored) { return; }
                    min=Math.min(min,numbers[i]); max=Math.max(max,numbers[i]);
                }
                pen.setColor(getForeground());
                pen.drawString(s.columns().get(c)+"   "+String.format(Locale.ROOT,"%.3g",min)+" – "+String.format(Locale.ROOT,"%.3g",max),x,y-5);
                pen.drawLine(x,y+height,x+width,y+height);
                pen.setColor(seriesColor(this));
                pen.setStroke(new BasicStroke(2));
                int oldX=x,oldY=y+height;
                for(int i=0;i<numbers.length;i++) {
                    int px=x+(int)(width*(i/(double)Math.max(1,numbers.length-1)));
                    int py=y+height-(int)(height*(numbers[i]-min)/(max>min?max-min:1));
                    if(i>0) pen.drawLine(oldX,oldY,px,py);
                    if(i==values.getSelectedRow() || numbers.length==1) pen.fillOval(px-3,py-3,6,6);
                    oldX=px;oldY=py;
                }
                pen.setColor(getForeground());
                pen.drawString(s.rowLabel(0),x,y+height+17);
                String last=s.rowLabel(numbers.length-1);
                pen.drawString(last,x+width-pen.getFontMetrics().stringWidth(last),y+height+17);
            } finally { pen.dispose(); }
        }
    }
}
