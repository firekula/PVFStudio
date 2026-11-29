package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import java.awt.*;

final class TrackDesignPanel extends CatalogFieldsPanel<TrackDesignPanel.Track> {
    record Value(String lane,String command,String parameter,String value,SourceDocument.Token token) {}
    record Track(SourceDocument source,List<Value> values,boolean binary) {
        ScriptEdit edit(int row,String value)throws IOException {
            Value p=values.get(row);
            if(p.command().equals("点数量"))throw new IOException("点数量由原生记录数决定");
            return source.replace("修改"+p.command(),p.token().range(),NativeField.literal(p.token(),value,binary));
        }
    }
    private final String kind;
    private final boolean binary;
    private final DefaultListModel<String> marks=new DefaultListModel<>();
    private final JList<String> timeline=new JList<>(marks);
    private List<Integer> startRows=List.of();
    TrackDesignPanel(String kind,Apply apply,boolean binary) {
        super(kind,apply);
        this.kind=kind;this.binary=binary;
        var table=grid("resource-values",new String[]{"轨道","命令或记录","参数","值"},()->model.values().size(),
                (r,c)->{var p=model.values().get(r);return switch(c){case 0->p.lane();case 1->p.command();case 2->p.parameter();default->p.value();};},
                (r,c)->c==3 && !model.values().get(r).command().equals("点数量") ? v->model.edit(r,v) : null);
        timeline.setLayoutOrientation(JList.HORIZONTAL_WRAP);timeline.setVisibleRowCount(1);
        timeline.setFixedCellWidth(165);timeline.setFixedCellHeight(36);
        timeline.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        timeline.addListSelectionListener(e->{
            int n=timeline.getSelectedIndex();
            if(!e.getValueIsAdjusting() && n>=0 && n<startRows.size() && table.getRowCount()>startRows.get(n) && finishEditing()) {
                int row=startRows.get(n);table.setRowSelectionInterval(row,row);table.scrollRectToVisible(table.getCellRect(row,3,true));
            }
        });
        var strip=new JScrollPane(timeline);strip.setBorder(BorderFactory.createTitledBorder(designTitle()));
        strip.setPreferredSize(new Dimension(280,86));add(strip,BorderLayout.NORTH);add(new JScrollPane(table));
    }
    @Override String designTitle(){return kind.equals("camera")?"镜头指令轨":"特效点序列";}
    @Override protected String statusText(){return marks.size()+" 段";}
    @Override protected void modelChanged(){
        marks.clear();var starts=new ArrayList<Integer>();String prev="";
        if(model!=null)for(int i=0;i<model.values().size();i++){
            var step=model.values().get(i);String name=step.lane()+" · "+step.command();
            if(!name.equals(prev)){starts.add(i);marks.addElement(name);prev=name;}
        }
        startRows=List.copyOf(starts);
    }
    @Override Track parse(String text)throws IOException{
        var doc=SourceDocument.parse(text);
        if(!doc.diagnostics().isEmpty())throw new IOException(doc.diagnostics().getFirst().message());
        var values=new ArrayList<Value>();
        String lane="";int count=-1,points=0;
        for(var s:doc.sections()){
            var tokens=s.values();
            if(kind.equals("camera")){
                switch(s.tag()){
                    case "move camera" -> lane="移动";
                    case "zoom camera" -> lane="缩放";
                    case "/zoom camera","/move camera" -> lane="";
                    default -> {
                        if(lane.isEmpty() || !List.of("move","zoom","recover","pause").contains(s.tag()))continue;
                        String command=s.tag()+" #"+(s.occurrence()+1);
                        for(int i=0;i<tokens.size();i++)add(values,lane,command,"参数 "+(i+1),tokens.get(i));
                    }
                }
            }else if(s.tag().equals("point count") && tokens.size()==1){
                count=NativeField.integer(tokens.getFirst().raw());add(values,"设置","点数量","原生总数",tokens.getFirst());
            }else if(s.tag().equals("is loop") && tokens.size()==1)add(values,"设置","循环","原生值",tokens.getFirst());
            else if(s.tag().equals("point datas")){
                if(tokens.size()%5!=0)throw new IOException("特效点每条需要三个整数和两个浮点数");
                for(int i=0;i<tokens.size();i++){
                    if(i%5==0)points++;
                    if(i%5<3)NativeField.integer(tokens.get(i).raw());
                    add(values,"特效点","点 "+points,i%5<3?"整数 "+(i%5+1):"浮点 "+(i%5-2),tokens.get(i));
                }
            }
        }
        if(!kind.equals("camera") && count!=points)throw new IOException("数量字段与点记录个数不一致");
        if(values.isEmpty())throw new IOException("缺少已识别的轨道记录");
        return new Track(doc,List.copyOf(values),binary);
    }
    private void add(List<Value> target,String lane,String command,String field,SourceDocument.Token tok)throws IOException{
        String raw=tok.raw();
        if(!raw.matches("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?[fF]?"))throw new IOException(command+" 需要数值");
        target.add(new Value(lane,command,field,raw.replaceFirst("[fF]$",""),tok));
    }
}
