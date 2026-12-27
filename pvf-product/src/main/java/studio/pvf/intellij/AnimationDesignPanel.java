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
    private static final List<String> COLUMNS = List.of("帧", "图像文件", "图号", "毫秒", "X", "Y");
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
    private final JLabel status=new JLabel(),summary=new JLabel();
    private final JToggleButton listView=new JToggleButton("帧列表"),detailView=new JToggleButton("当前帧属性");
    private AbstractButton previousMode=listView;
    private final JPanel pages=new JPanel(new CardLayout());
    private StudioThumbnails images;
    private int playhead=-1;
    private long duration;
    private final JCheckBox globals=new JCheckBox("全局参数");
    private final DefaultListModel<String> stripNames=new DefaultListModel<>();
    private int[] variants={0,0};
    private boolean clickedSelected=true;
    private final JList<String> strip=new JList<>(stripNames){
        @Override protected void processMouseEvent(java.awt.event.MouseEvent e){
            if(e.getID()==java.awt.event.MouseEvent.MOUSE_PRESSED)
                clickedSelected=locationToIndex(e.getPoint())==getSelectedIndex();
            super.processMouseEvent(e);
            if(e.getID()==java.awt.event.MouseEvent.MOUSE_CLICKED)clickedSelected=true;
        }
    };
    private List<Parameter> parameters=List.of();
    private boolean writable,committing,adjusting;
    private long stamp;
    private int nextSelection=-1;
    private final java.util.EnumMap<Operation,JButton> frameActions=new java.util.EnumMap<>(Operation.class);

    AnimationDesignPanel(Apply apply, boolean escaped, IntConsumer previewFrame) {
        this.apply=apply;this.escaped=escaped;this.previewFrame=previewFrame;
        setLayout(new BorderLayout(6,8));
        setBackground(EditorStyle.surface());setBorder(BorderFactory.createEmptyBorder(11,12,6,11));
        strip.setName("animation-filmstrip");strip.setLayoutOrientation(JList.HORIZONTAL_WRAP);
        strip.setVisibleRowCount(1);strip.setFixedCellWidth(105);strip.setFixedCellHeight(113);
        strip.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        strip.setCellRenderer(new FrameTile());strip.setBackground(EditorStyle.surface());
        var ruler=new JScrollPane(strip,ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER,ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        ruler.setBorder(null);ruler.setPreferredSize(new Dimension(260,132));
        ruler.getHorizontalScrollBar().setUnitIncrement(52);
        var track=new JPanel(new BorderLayout(0,6));
        var top=new JPanel(new BorderLayout());
        var heading=new JLabel("帧序列",EditorStyle.symbol("film"),SwingConstants.LEFT);
        heading.setForeground(EditorStyle.jade());heading.setFont(heading.getFont().deriveFont(Font.BOLD,14f));
        summary.setForeground(EditorStyle.muted());summary.setName("animation-summary");
        top.add(heading,BorderLayout.WEST);top.add(summary,BorderLayout.EAST);track.add(top,BorderLayout.NORTH);
        var actions=new JPanel(new GridLayout(1,4,6,0));
        String[] labels={"前移","后移","复制帧","删除帧"};
        String[] icons={"back","forward","copy","delete"};
        for(var operation:Operation.values()){
            var button=new JButton(labels[operation.ordinal()],EditorStyle.symbol(icons[operation.ordinal()]));
            EditorStyle.button(button,operation==Operation.REMOVE?EditorStyle.Tone.DELETE:EditorStyle.Tone.NORMAL);
            button.setName("animation-"+operation.name().toLowerCase(java.util.Locale.ROOT));
            button.setToolTipText(operation.label);
            button.setBorder(BorderFactory.createEmptyBorder(6,3,6,3));
            button.setEnabled(false);button.addActionListener(e->arrangeSelection(operation));
            actions.add(button);frameActions.put(operation,button);
        }
        track.add(ruler);track.add(actions,BorderLayout.SOUTH);add(track,BorderLayout.NORTH);
        timeline=table(false);properties=table(true);
        var lower=new JPanel(new BorderLayout(0,5));
        var modes=new JPanel(new FlowLayout(FlowLayout.LEADING,3,0));
        var group=new ButtonGroup();
        timeline.setRowHeight(40);properties.setRowHeight(38);
        listView.setName("animation-list-view");detailView.setName("animation-frame-view");
        globals.setName("animation-global-fields");
        globals.setToolTipText("修改帧数会从末尾移除帧，或复制末帧补足帧数。");
        pages.add(new JScrollPane(timeline),"list");pages.add(new JScrollPane(properties),"properties");
        listView.setSelected(true);
        for(AbstractButton button:List.of(listView,detailView,globals)){
            EditorStyle.button(button,EditorStyle.Tone.QUIET);
            group.add(button);modes.add(button);
            button.addActionListener(e->{
                if(!finishEditing()){
                    previousMode.setSelected(true);return;
                }
                previousMode=button;
                ((CardLayout)pages.getLayout()).show(pages,button==listView?"list":"properties");
                refreshParameters();
            });
        }
        lower.add(modes,BorderLayout.NORTH);lower.add(pages);add(lower);add(status,BorderLayout.SOUTH);
        status.setForeground(EditorStyle.muted());
        EditorStyle.surfacePanels(this);
        timeline.getSelectionModel().addListSelectionListener(e->{
            if(!adjusting&&!e.getValueIsAdjusting()&&timeline.getSelectedRow()>=0){
                int row=timeline.getSelectedRow();
                strip.setSelectedIndex(row);strip.ensureIndexIsVisible(row);refreshParameters();
                previewFrame.accept(row);
            }
        });
        strip.addListSelectionListener(e->{
            if(!adjusting&&!e.getValueIsAdjusting()&&strip.getSelectedIndex()>=0){
                if(!finishEditing()){
                    adjusting=true;
                    try{strip.setSelectedIndex(timeline.getSelectedRow());}finally{adjusting=false;}
                    return;
                }
                int row=strip.getSelectedIndex();
                if(timeline.getSelectedRow()!=row){
                    timeline.setRowSelectionInterval(row,row);
                    timeline.scrollRectToVisible(timeline.getCellRect(row,0,true));
                }
            }
        });
        strip.addMouseListener(new java.awt.event.MouseAdapter(){
            @Override public void mouseClicked(java.awt.event.MouseEvent event){
                if(!SwingUtilities.isLeftMouseButton(event))return;
                int index=strip.locationToIndex(event.getPoint());
                if(index<0||!strip.getCellBounds(index,index).contains(event.getPoint())||!finishEditing())return;
                if(clickedSelected && event.getClickCount()==1 && index==timeline.getSelectedRow())previewFrame.accept(index);
                if(event.getClickCount()==2)detailView.doClick(0);
            }
        });
    }
    void thumbnails(StudioThumbnails thumbnails){images=thumbnails;strip.repaint();}
    void setVariants(int[] values){
        if(java.util.Arrays.equals(variants,values))return;
        variants=values.clone();
        strip.repaint();
    }
    int selectedFrame(){return timeline.getSelectedRow();}
    void onPlayback(int index,boolean playing){
        if(model==null||index<0||index>=model.frames().size())return;
        playhead=index;strip.repaint();
        if(playing||timeline.isEditing()||properties.isEditing()||adjusting||index==timeline.getSelectedRow())return;
        adjusting=true;
        try{
            strip.setSelectedIndex(index);strip.ensureIndexIsVisible(index);
            timeline.setRowSelectionInterval(index,index);
            timeline.scrollRectToVisible(timeline.getCellRect(index,0,true));
            refreshParameters();
        }finally{adjusting=false;}
    }

    private void updateSummary(){
        if(model==null){summary.setText("");return;}
        summary.setText("第 "+(timeline.getSelectedRow()+1)+" / "+model.frames().size()+" 帧    ·    "
                +(duration<0?"部分时长缺失":duration+" ms"));
    }
    private static String parameter(Parameter p,int column,String raw){
        String tag=p.section().tag();
        if(column==2)return raw;
        if(column==1){
            if(p.section().values().size()==1)return "—";
            String[] names=switch(tag){
                case "image" -> new String[]{"文件","图号"};
                case "image pos","image rate" -> new String[]{"X","Y"};
                case "rgba" -> new String[]{"红","绿","蓝","透明度"};
                case "attack box","damage box" -> new String[]{"X","Y","Z","宽","深","高"};
                default -> new String[0];
            };
            return p.index()<names.length?names[p.index()]:raw;
        }
        return switch(tag){
            case "frame max" -> "总帧数";
            case "loop" -> "循环";
            case "shadow" -> "阴影";
            case "image" -> "贴图";
            case "image pos" -> "位置";
            case "image rate" -> "缩放";
            case "image rotate" -> "旋转（弧度）";
            case "rgba" -> "颜色";
            case "delay" -> "时长（毫秒）";
            case "interpolation" -> "插值";
            case "damage type" -> "受击类型";
            case "attack box" -> "攻击框";
            case "damage box" -> "受击框";
            case "graphic effect" -> "混合效果";
            case "play sound" -> "音效";
            default -> raw;
        };
    }
    private final class FrameTile extends JPanel implements ListCellRenderer<String>{
        private int index;
        private boolean selected;
        private String delay;
        FrameTile(){setOpaque(false);}
        @Override public Component getListCellRendererComponent(JList<? extends String> list,String value,int row,boolean active,boolean focus){
            index=row;selected=active;delay=value;
            if(model!=null&&row>=0&&row<model.frames().size()){
                var frame=model.frames().get(row);
                setToolTipText(frame.label()+"   ·   "+display(frame.cell(1),escaped)+"   #"+display(frame.cell(2),escaped));
            }
            return this;
        }
        @Override protected void paintComponent(Graphics graphics){
            if(model==null||index<0||index>=model.frames().size())return;
            Graphics2D g=(Graphics2D)graphics.create();
            try{
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                int w=getWidth()-7,h=getHeight()-3;
                g.setColor(selected?EditorStyle.selected():EditorStyle.rail());g.fillRoundRect(1,1,w,h,11,11);
                g.setColor(selected?EditorStyle.jade():EditorStyle.border());g.drawRoundRect(1,1,w,h,11,11);
                g.setFont(strip.getFont().deriveFont(Font.BOLD,11.5f));
                g.setColor(selected?EditorStyle.jade():EditorStyle.muted());g.drawString("#"+(index+1),9,17);
                if(index==playhead){g.setColor(EditorStyle.jade());g.fillOval(w-15,9,7,7);}
                var frame=model.frames().get(index);
                String file=display(frame.cell(1),escaped);
                int id=studio.pvf.preview.GameScript.integer(display(frame.cell(2),escaped),-1);
                var result=images==null?null:images.image(file,id,62,variants);
                if(result!=null&&result.icon()!=null){
                    var icon=result.icon();icon.paintIcon(this,g,(w-icon.getIconWidth())/2,21);
                }else{
                    String text=result==null?"未载入贴图":result.note();
                    g.setColor(EditorStyle.muted());g.setFont(strip.getFont().deriveFont(11f));
                    g.drawString(text,Math.max(4,(w-g.getFontMetrics().stringWidth(text))/2),56);
                }
                g.setColor(selected?EditorStyle.jade():EditorStyle.ink());g.setFont(strip.getFont().deriveFont(12f));
                g.drawString(delay,Math.max(4,(w-g.getFontMetrics().stringWidth(delay))/2),h-8);
            }finally{g.dispose();}
        }
    }
    boolean selectSourceFrame(int index) {
        if(model==null || index<0 || index>=model.frames().size() || !finishEditing())return false;
        adjusting=true;
        try {
            listView.setSelected(true);previousMode=listView;((CardLayout)pages.getLayout()).show(pages,"list");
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
        updateSummary();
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
            public String getColumnName(int c){return detail?List.of("属性","分量","当前值").get(c):COLUMNS.get(c);}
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
        int[] widths=detail?new int[]{152,74,245}:new int[]{55,163,61,77,63,63};
        for(int col=0;col<widths.length;col++)table.getColumnModel().getColumn(col).setPreferredWidth(widths[col]);
        ResourceStyle.values(table,(row,col)->{
            String value=String.valueOf(table.getValueAt(row,col));
            if(detail)return parameter(parameters.get(row),col,value);
            if(col==0)return "#"+(row+1);
            if(col==1)return value.substring(Math.max(value.lastIndexOf('/'),value.lastIndexOf('\\'))+1);
            return value;
        });
        table.setDefaultEditor(Object.class,new DefaultCellEditor(new JTextField()){
            {setClickCountToStart(1);}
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
                stripNames.clear();duration=0;playhead=-1;
                if(model!=null){
                    var names=new ArrayList<String>(model.frames().size());
                    for(Frame f:model.frames()){
                        String delay=display(f.cell(3),false);
                        names.add(delay+" ms");
                        if(duration>=0)try{int n=integer(delay);duration=n<0?-1:duration+n;}catch(IOException invalid){duration=-1;}
                    }
                    stripNames.addAll(names);
                }
                ((AbstractTableModel)timeline.getModel()).fireTableDataChanged();
                if(!stripNames.isEmpty()){
                    int row=Math.clamp(selected,0,stripNames.size()-1);
                    strip.setSelectedIndex(row);timeline.setRowSelectionInterval(row,row);strip.ensureIndexIsVisible(row);
                }
                refreshParameters();
            }finally{adjusting=false;}
        }
        refreshFrameActions();
        status.setText(error==null||error.isBlank()?"单击定位画面   ·   双击查看帧属性   ·   回车应用":error);
        status.setToolTipText(status.getText());
    }
    @Override boolean finishEditing(){
        for(JTable t:List.of(timeline,properties))if(t.isEditing()&&!t.getCellEditor().stopCellEditing())return false;
        return true;
    }
}
