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

    enum Operation {
        EARLIER("前移一帧"), LATER("后移一帧"), DUPLICATE("复制所选帧"), REMOVE("删除所选帧");
        final String label;
        Operation(String label){this.label=label;}
        boolean available(int row,int count){
            if(row<0||row>=count)return false;
            return switch(this){case EARLIER->row>0;case LATER->row+1<count;case DUPLICATE->count<65535;case REMOVE->count>1;};
        }
    }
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
            if(token.equals(doc.sections("frame max").getFirst().values().getFirst()))return resize(integer(value));
            return doc.replace("修改动画参数",token.range(),NativeField.scalarLiteral(token,value,escaped));
        }
        ScriptEdit arrange(int row,Operation operation)throws IOException {
            if(!operation.available(row,frames.size()))throw new IOException("当前帧不能执行此操作");
            var order=new ArrayList<Integer>(frames.size()+1);
            for(int i=0;i<frames.size();i++)order.add(i);
            switch(operation){
                case EARLIER->java.util.Collections.swap(order,row,row-1);
                case LATER->java.util.Collections.swap(order,row,row+1);
                case DUPLICATE->order.add(row+1,row);
                case REMOVE->order.remove(row);
            }
            var headers=doc.sections().stream().filter(s->s.tag().matches("frame\\d+")).toList();
            var spans=new ArrayList<SourceDocument.Range>(frames.size());
            for(int i=0;i<frames.size();i++){
                Section head=headers.get(i);
                List<Section> sections=frames.get(i).sections();
                Section last=sections.isEmpty()?head:sections.getLast();
                var end=(last.values().isEmpty()?last.heading():last.values().getLast()).range().end();
                spans.add(new SourceDocument.Range(head.heading().range().end(),end));
            }
            // Frame numbers and separators belong to their timeline slots. Move all frame parameters together.
            String text=doc.text();
            var edits=new ArrayList<ScriptEdit>();
            for(int i=0;i<Math.min(order.size(),frames.size());i++){
                int original=order.get(i);
                if(original==i)continue;
                var from=spans.get(original);
                edits.add(doc.replace(operation.label,spans.get(i),text.substring(from.start(),from.end())));
            }
            if(order.size()!=frames.size())edits.add(resize(order.size()));
            return edits.isEmpty()?new ScriptEdit(operation.label,text,List.of()):ScriptEdit.combine(operation.label,edits);
        }
        ScriptEdit resize(int requested)throws IOException {
            if(requested<1 || requested>65535)throw new IOException("帧数须在 1 到 65535 之间");
            String text=doc.text();
            Token count=doc.sections("frame max").getFirst().values().getFirst();
            var edits=new ArrayList<ScriptEdit.Replacement>();
            edits.add(new ScriptEdit.Replacement(count.range().start(),count.range().end(),count.raw(),Integer.toString(requested)));
            if(requested==frames.size())return new ScriptEdit("调整动画帧数",text,edits);
            List<Token> headers=doc.sections().stream().filter(s->s.tag().matches("frame\\d+")).map(Section::heading).toList();
            int lastEnd=doc.tokens().getLast().range().end();
            if(requested<frames.size()){
                int start=headers.get(requested).range().start();
                if(start>0&&text.charAt(start-1)=='\n')start--;
                if(start>0&&text.charAt(start-1)=='\r')start--;
                edits.add(new ScriptEdit.Replacement(start,lastEnd,text.substring(start,lastEnd),""));
            }else{
                String nl=text.contains("\r\n")?"\r\n":text.contains("\r")?"\r":"\n";
                Token last=headers.getLast();
                String header=last.raw(),body=text.substring(last.range().end(),lastEnd);
                var index=java.util.regex.Pattern.compile("\\d+(?=\\s*\\]$)").matcher(header);
                if(!index.find())throw new IOException("末帧标题缺少可延续的帧号");
                StringBuilder suffix=new StringBuilder();
                for(int i=frames.size();i<requested;i++){
                    String num=Integer.toString(i);
                    suffix.append(nl).append(header,0,index.start())
                            .append("0".repeat(Math.max(0,index.group().length()-num.length()))).append(num)
                            .append(header,index.end(),header.length()).append(body);
                }
                edits.add(new ScriptEdit.Replacement(lastEnd,lastEnd,"",suffix.toString()));
            }
            return new ScriptEdit("调整动画帧数",text,edits);
        }
    }
    private static int integer(String value) throws IOException {
        try { return Integer.parseInt(value); }
        catch(NumberFormatException e){throw new IOException("请输入 32 位整数");}
    }
    private static String display(Token token,boolean escaped) {
        if (token==null)return "—";
        try{return NativeField.scalarValue(token,escaped);}
        catch(IOException invalid){return token.raw();}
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
    private int nextSelection=-1;
    private final java.util.EnumMap<Operation,JButton> frameActions=new java.util.EnumMap<>(Operation.class);

    AnimationDesignPanel(Apply apply, boolean escaped, IntConsumer previewFrame) {
        this.apply=apply;this.escaped=escaped;this.previewFrame=previewFrame;
        setLayout(new BorderLayout(6,6));
        setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
        strip.setLayoutOrientation(JList.HORIZONTAL_WRAP);
        strip.setVisibleRowCount(1);strip.setFixedCellWidth(116);strip.setFixedCellHeight(32);
        strip.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        var ruler=new JScrollPane(strip);ruler.setBorder(BorderFactory.createTitledBorder("帧时间轴"));
        ruler.setPreferredSize(new Dimension(300,76));
        var track=new JPanel(new BorderLayout());
        var actions=new JPanel(new FlowLayout(FlowLayout.LEADING,4,0));
        for(var operation:Operation.values()){
            var button=new JButton(operation.label);
            button.setName("animation-"+operation.name().toLowerCase(java.util.Locale.ROOT));
            button.setEnabled(false);button.addActionListener(e->arrangeSelection(operation));
            actions.add(button);frameActions.put(operation,button);
        }
        track.add(ruler,BorderLayout.CENTER);track.add(actions,BorderLayout.SOUTH);add(track,BorderLayout.NORTH);
        timeline=table(false); properties=table(true);
        var lower=new JPanel(new BorderLayout());
        lower.add(globals,BorderLayout.NORTH);lower.add(new JScrollPane(properties),BorderLayout.CENTER);
        globals.setName("animation-global-fields");
        globals.setToolTipText("修改 FRAME MAX 会从末尾移除帧，或复制末帧以补足新的帧数。");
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
    boolean selectSourceFrame(int index) {
        if(model==null || index<0 || index>=model.frames().size() || !finishEditing())return false;
        adjusting=true;
        try {
            globals.setSelected(false);
            strip.setSelectedIndex(index);
            strip.ensureIndexIsVisible(index);
            timeline.setRowSelectionInterval(index,index);
            timeline.scrollRectToVisible(timeline.getCellRect(index,0,true));
            refreshParameters();
        } finally { adjusting=false; }
        previewFrame.accept(index);
        return true;
    }
    private void arrangeSelection(Operation operation){
        if(!writable||model==null||!finishEditing())return;
        int row=timeline.getSelectedRow();
        try{
            var edit=model.arrange(row,operation);
            nextSelection=switch(operation){case EARLIER->row-1;case LATER,DUPLICATE->row+1;case REMOVE->Math.min(row,model.frames().size()-2);};
            apply.apply(stamp,edit);
        }catch(IOException invalid){nextSelection=-1;status.setText(invalid.getMessage());}
    }
    private void refreshFrameActions(){
        int count=model==null?0:model.frames().size();
        frameActions.forEach((op,button)->button.setEnabled(writable&&op.available(timeline.getSelectedRow(),count)));
    }
    private void refreshParameters() {
        refreshFrameActions();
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
                return c==2;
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
            int selected=nextSelection>=0?nextSelection:timeline.getSelectedRow();
            nextSelection=-1;model=next;adjusting=true;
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
        refreshFrameActions();
        status.setText(error==null||error.isBlank()?"选择帧以检查属性；可在资源预览中播放。":error);
    }
    @Override boolean finishEditing(){
        for(JTable t:List.of(timeline,properties))if(t.isEditing()&&!t.getCellEditor().stopCellEditing())return false;
        return true;
    }
}
