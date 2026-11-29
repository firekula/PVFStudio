package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Section;
import studio.pvf.sceneedit.SourceDocument.Token;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

final class AnimationDesignPanel extends ResourceDesignPanel<AnimationDesignPanel.Animation> {
    private static final List<String> COLUMNS = List.of("帧", "IMG 路径", "图像帧号", "时长 (ms)", "X", "Y");
    private static final List<String> TAGS = List.of("", "image", "image", "delay", "image pos", "image pos");
    private static final int[] POSITIONS = {0, 0, 1, 0, 0, 1};

    record Frame(String label, List<Section> sections) {
        Token cell(int column) {
            List<Section> matches = sections.stream().filter(s -> s.tag().equals(TAGS.get(column))).toList();
            int position = POSITIONS[column];
            if (matches.size()!=1 || matches.getFirst().values().size()<=position) return null;
            return matches.getFirst().values().get(position);
        }
    }
    record Animation(SourceDocument doc, List<Section> global, List<Frame> frames) {
        ScriptEdit editFrame(int row, int col, String value, boolean escaped) throws IOException {
            Token token=frames.get(row).cell(col);
            if (token==null) throw new IOException("该帧没有唯一的原生字段");
            if (col==3 && integer(value)<0) throw new IOException("时长不能小于零");
            if (col>1) integer(value);
            return editValue(token,value,escaped);
        }
        ScriptEdit editValue(Token token,String value,boolean escaped) throws IOException {
            String literal;
            if (token.kind()==SourceDocument.Kind.STRING) {
                char quote=token.raw().charAt(0);
                if(value.contains("\n")||value.contains("\r")||value.indexOf('\0')>=0||(!escaped&&value.indexOf(quote)>=0))
                    throw new IOException("字符串含有不支持的字符");
                literal=quote+(escaped?value.replace("\\","\\\\").replace("\u0060","\\\u0060"):value)+quote;
            } else if (token.raw().matches("[+-]?\\d+")) {
                integer(value); literal=value;
            } else if (isFloat(token.raw()) && isFloat(value)) {
                boolean suffix=token.raw().endsWith("f");
                literal=value.replaceFirst("[fF]$","")+(suffix?"f":"");
            } else throw new IOException("此参数的原生类型不能安全写入");
            return doc.replace("修改动画参数",token.range(),literal);
        }
    }
    private static int integer(String value) throws IOException {
        try { return Integer.parseInt(value); }
        catch(NumberFormatException e){throw new IOException("请输入 32 位整数");}
    }
    private static boolean isFloat(String text) {
        if (!text.matches("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?[fF]?"))return false;
        try {return Float.isFinite(Float.parseFloat(text));}catch(NumberFormatException ignored){return false;}
    }
    private static String display(Token token,boolean escaped) {
        if (token==null)return "—";
        if (escaped && token.kind()==SourceDocument.Kind.STRING)
            return token.value().replace("\\\\","\\").replace("\\\u0060","\u0060");
        return token.value();
    }
    static Animation read(String text) throws IOException {
        var doc=SourceDocument.parse(text);
        if(!doc.diagnostics().isEmpty())throw new IOException(doc.diagnostics().getFirst().message());
        var global=new ArrayList<Section>();var frames=new ArrayList<Frame>();
        List<Section> current=global;
        String label=null;
        for (Section s:doc.sections()) {
            if (s.tag().matches("frame\\d+")) {
                if (label!=null) frames.add(new Frame(label,List.copyOf(current)));
                if (integer(s.tag().substring(5))!=frames.size()) throw new IOException("帧号不连续："+s.heading().raw());
                label=s.heading().value();
                current=new ArrayList<>();
            } else current.add(s);
        }
        if (label!=null)frames.add(new Frame(label,List.copyOf(current)));
        var count=doc.sections("frame max");
        if (frames.isEmpty() || count.size()!=1 || count.getFirst().values().size()!=1 ||
                integer(count.getFirst().values().getFirst().raw())!=frames.size())
            throw new IOException("帧数与 FRAME MAX 不一致");
        return new Animation(doc,List.copyOf(global),List.copyOf(frames));
    }
    private record Parameter(Section section,int index) {Token token(){return section.values().get(index);}}
    private final Apply apply;
    private final boolean escaped;
    private final IntConsumer previewFrame;
    private Animation model;
    private final JTable timeline,properties;
    private final JLabel status=new JLabel();
    private final JCheckBox globals=new JCheckBox("全局参数");
    private final DefaultListModel<String> stripNames=new DefaultListModel<>();
    private final JList<String> strip=new JList<>(stripNames);
    private List<Parameter> parameters=List.of();
    private boolean writable,committing,adjusting;
    private long stamp;

    AnimationDesignPanel(Apply apply, boolean escaped, IntConsumer previewFrame) {
        this.apply=apply;this.escaped=escaped;this.previewFrame=previewFrame;
        setLayout(new BorderLayout(6,6));
        setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
        strip.setLayoutOrientation(JList.HORIZONTAL_WRAP);
        strip.setVisibleRowCount(1);strip.setFixedCellWidth(116);strip.setFixedCellHeight(32);
        strip.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        var ruler=new JScrollPane(strip);ruler.setBorder(BorderFactory.createTitledBorder("帧时间轴"));
        ruler.setPreferredSize(new Dimension(300,78));add(ruler,BorderLayout.NORTH);
        timeline=table(false); properties=table(true);
        var lower=new JPanel(new BorderLayout());
        lower.add(globals,BorderLayout.NORTH);lower.add(new JScrollPane(properties),BorderLayout.CENTER);
        var split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(timeline),lower);
        split.setResizeWeight(.45);add(split,BorderLayout.CENTER);add(status,BorderLayout.SOUTH);
        timeline.getSelectionModel().addListSelectionListener(e->{
            if(!adjusting&&!e.getValueIsAdjusting()&&timeline.getSelectedRow()>=0){
                int row=timeline.getSelectedRow();
                strip.setSelectedIndex(row);strip.ensureIndexIsVisible(row);refreshParameters();
                previewFrame.accept(row);
            }
        });
        strip.addListSelectionListener(e->{
            if(!adjusting&&!e.getValueIsAdjusting()&&strip.getSelectedIndex()>=0 && finishEditing()){
                int row=strip.getSelectedIndex();
                if(timeline.getSelectedRow()!=row){
                    timeline.setRowSelectionInterval(row,row);
                    timeline.scrollRectToVisible(timeline.getCellRect(row,0,true));
                }
            }
        });
        globals.addActionListener(e->refreshParameters());
    }
    private void refreshParameters() {
        int row=timeline.getSelectedRow();
        List<Section> sections=model==null?List.of():globals.isSelected()?model.global():
                row>=0&&row<model.frames().size()?model.frames().get(row).sections():List.of();
        var listed=new ArrayList<Parameter>();
        for (Section s:sections) for(int i=0;i<s.values().size();i++) listed.add(new Parameter(s,i));
        parameters=List.copyOf(listed);
        ((AbstractTableModel)properties.getModel()).fireTableDataChanged();
    }
    private JTable table(boolean detail) {
        var tm=new AbstractTableModel(){
            public int getRowCount(){return model==null?0:detail?parameters.size():model.frames().size();}
            public int getColumnCount(){return detail?3:COLUMNS.size();}
            public String getColumnName(int c){return detail?List.of("原生字段","参数序号","值").get(c):COLUMNS.get(c);}
            public Object getValueAt(int r,int c){
                if(detail){
                    Parameter p=parameters.get(r);
                    return c==0?p.section.heading().value():c==1?p.index+1:display(p.token(),escaped);
                }
                Frame f=model.frames().get(r);
                return c==0?f.label():display(f.cell(c),escaped);
            }
            public boolean isCellEditable(int r,int c){
                if(!writable)return false;
                if(!detail)return c>0&&model.frames().get(r).cell(c)!=null;
                Parameter p=parameters.get(r);
                return c==2&&!p.section.tag().equals("frame max")
                        &&(p.token().kind()==SourceDocument.Kind.STRING || isFloat(p.token().raw()));
            }
        };
        JTable table=new JTable(tm);
        table.setName(detail?"animation-frame-fields":"resource-values");table.setRowHeight(25);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);table.getTableHeader().setReorderingAllowed(false);
        if(!detail)table.getColumnModel().getColumn(1).setPreferredWidth(200);
        table.setDefaultEditor(Object.class,new DefaultCellEditor(new JTextField()){
            Animation original;
            Token token;
            String before;
            long version;
            int row,col;
            @Override public Component getTableCellEditorComponent(JTable t,Object value,boolean selected,int r,int c){
                original=model;version=stamp;row=r;col=c;token=detail?parameters.get(r).token():null;before=value.toString();
                return super.getTableCellEditorComponent(t,value,selected,r,c);
            }
            @Override public boolean stopCellEditing(){
                if(committing)return false;
                try{
                    committing=true;
                    String value=getCellEditorValue().toString();
                    if(!value.equals(before))apply.apply(version,detail?original.editValue(token,value,escaped):
                            original.editFrame(row,col,value,escaped));
                    return super.stopCellEditing();
                }catch(IOException e){status.setText(e.getMessage());return false;}
                finally{committing=false;}
            }
        });
        return table;
    }
    @Override String designTitle(){return "帧动画";}
    @Override Animation parse(String text)throws IOException{return read(text);}
    @Override void install(Animation next,long version,boolean canWrite,String error){
        writable=canWrite;
        if(!committing&&stamp!=version)for(JTable t:List.of(timeline,properties))
            if(t.isEditing())t.getCellEditor().cancelCellEditing();
        stamp=version;
        if(next!=model){
            int selected=timeline.getSelectedRow();model=next;adjusting=true;
            try {
                stripNames.clear();
                if(model!=null)for(Frame f:model.frames())
                    stripNames.addElement(f.label()+" · "+display(f.cell(3),false)+" ms");
                ((AbstractTableModel)timeline.getModel()).fireTableDataChanged();
                if(!stripNames.isEmpty()){
                    int row=Math.clamp(selected,0,stripNames.size()-1);
                    strip.setSelectedIndex(row);timeline.setRowSelectionInterval(row,row);
                }
                refreshParameters();
            }finally{adjusting=false;}
        }
        status.setText(error==null||error.isBlank()?"选择帧以检查属性；可在资源预览中播放。":error);
    }
    @Override boolean finishEditing(){
        for(JTable t:List.of(timeline,properties))if(t.isEditing()&&!t.getCellEditor().stopCellEditing())return false;
        return true;
    }
}
