package studio.pvf.intellij;

import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.workspace.IndependentDropEncoding;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

final class IndependentDropDesignPanel extends CatalogFieldsPanel<IndependentDropDesignPanel.Pool> {
    record Row(Token item,Token parameter) {}
    record Pool(SourceDocument source,List<Row> rows,int end) {
        Pool {rows=List.copyOf(rows);}
        ScriptEdit cell(int row,int column,String input) throws IOException {
            if(rows.isEmpty() && row==0 && column==0)return append(input,"1");
            if(row<0||row>=rows.size()||column<0||column>1)throw new IOException("请选择掉落组中的原始记录。");
            String value=number(input,column==0);
            Token target=column==0?rows.get(row).item():rows.get(row).parameter();
            return source.replace(column==0?"更换掉落物品":"修改掉落分配值",target.range(),value);
        }
        ScriptEdit append(String item,String parameter) throws IOException {
            String line=number(item,true)+" "+number(parameter,false)+source.newline();
            int at=end<0?source.text().length():end;
            String lead=at>0&&!Character.isWhitespace(source.text().charAt(at-1))?source.newline():"";
            if(end<0)line="[list]"+source.newline()+line+"[/list]"+source.newline();
            return source.replace("添加掉落物品",new SourceDocument.Range(at,at),lead+line);
        }
        ScriptEdit remove(int row){
            var record=rows.get(row);
            return new ScriptEdit("删除掉落物品",source.text(),List.of(source.replacement(record.item().range(),""),
                    source.replacement(record.parameter().range(),"")));
        }
        private static String number(String value,boolean item) throws IOException {
            try{int v=Integer.parseInt(value.strip());if(v>=(item?1:0))return Integer.toString(v);}
            catch(NumberFormatException invalid){/* Same message for overflow and invalid input. */}
            throw new IOException(item?"物品编号必须为正的 32 位整数。":"分配值必须为非负的 32 位整数。");
        }
    }
    static String kind(String path){return IndependentDropEncoding.isPool(path)?"independent-drop":"";}
    static IndependentDropDesignPanel create(String path,Apply apply,boolean binary){
        if(kind(path).isEmpty())throw new IllegalArgumentException("无法识别独立掉落组："+path);
        return new IndependentDropDesignPanel(path,apply);
    }
    static Pool read(String text) throws IOException {
        var src=SourceDocument.parse(text);
        if(!src.diagnostics().isEmpty())throw new IOException(src.diagnostics().getFirst().message());
        if(src.tokens().isEmpty())return new Pool(src,List.of(),-1);
        var groups=src.sections();
        if(groups.size()!=2||!groups.getFirst().tag().equals("list")||!groups.getLast().tag().equals("/list")
                ||!groups.getLast().values().isEmpty() || src.tokens().getFirst()!=groups.getFirst().heading())
            throw new IOException("掉落组需要完整且唯一的 [list] 与 [/list] 区段。");
        var v=groups.getFirst().values();
        if(v.size()%2!=0)throw new IOException("掉落物品缺少配对的分配值。");
        var rows=new ArrayList<Row>();
        for(int i=0;i<v.size();i+=2){
            Pool.number(v.get(i).raw(),true);Pool.number(v.get(i+1).raw(),false);
            rows.add(new Row(v.get(i),v.get(i+1)));
        }
        return new Pool(src,rows,groups.getLast().heading().range().start());
    }

    private final JTable table;
    private final JLabel info=new JLabel(" ");
    private final JButton addRow=new JButton("添加物品…"),removeRow=new JButton("删除所选记录");
    private final Bars plot=new Bars();
    private IndependentDropDesignPanel(String path,Apply apply){
        super("independent-drop",apply);
        String name=path.replace('\\','/');name=name.substring(name.lastIndexOf('/')+1);
        var toolbar=new JPanel(new FlowLayout(FlowLayout.LEADING));
        toolbar.add(new JLabel("独立掉落组  "+name));toolbar.add(addRow);toolbar.add(removeRow);
        add(toolbar,BorderLayout.NORTH);
        table=grid("resource-values",new String[]{"物品编号","原生分配值"},()->Math.max(1,model.rows().size()),(r,c)->{
            if(model.rows().isEmpty())return "";
            var row=model.rows().get(r);return (c==0?row.item():row.parameter()).raw();
        },(r,c)->model.rows().isEmpty() && c!=0?null:value->model.cell(r,c,value));
        table.getSelectionModel().addListSelectionListener(e->updateInfo());
        var detail=new JPanel(new BorderLayout());detail.add(info,BorderLayout.NORTH);detail.add(plot);
        var split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(table),detail);split.setResizeWeight(.64);
        split.setDividerLocation(.64);add(split,BorderLayout.CENTER);
        addRow.setName("independent-drop-add");removeRow.setName("independent-drop-remove");
        addRow.addActionListener(e->append());
        removeRow.addActionListener(e->{
            if(!finishEditing()||model==null||!isWritable())return;
            int r=table.getSelectedRow();if(r<0||r>=model.rows().size())return;
            try{applyDialogEdit(model,version(),model.remove(r));}catch(IOException ex){message.setText(ex.getMessage());}
        });
    }
    @Override String designTitle(){return "独立掉落组";}
    @Override Pool parse(String text)throws IOException{return read(text);}
    @Override protected void modelChanged(){updateInfo();}
    @Override protected String statusText(){
        return model.rows().isEmpty()?"在第一行输入物品编号，可建立掉落组。":model.rows().size()+" 条掉落记录 · 分配值采用原生单位";
    }
    private void updateInfo(){
        int row=table.getSelectedRow();boolean valid=model!=null&&row>=0&&row<model.rows().size();
        addRow.setEnabled(isWritable());removeRow.setEnabled(isWritable()&&valid);
        if(valid){
            Row selected=model.rows().get(row);long duplicates=model.rows().stream().filter(r->r.item().raw().equals(selected.item().raw())).count();
            info.setText("第 "+(row+1)+" 条 · 物品 "+selected.item().raw()+" · 在本组出现 "+duplicates+" 次");
        }else info.setText("原生分配值");
        plot.repaint();
    }
    private void append(){
        if(!finishEditing()||model==null||!isWritable())return;
        var saved=model;long stamp=version();
        var item=new JTextField(12);var value=new JTextField("1",8);
        var form=new JPanel(new GridLayout(0,2,5,5));
        form.add(new JLabel("物品编号"));form.add(item);form.add(new JLabel("分配值"));form.add(value);
        if(JOptionPane.showConfirmDialog(this,form,"添加掉落物品",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        try{applyDialogEdit(saved,stamp,saved.append(item.getText(),value.getText()));}
        catch(IOException ex){message.setText(ex.getMessage());}
    }
    private final class Bars extends JPanel{
        Bars(){setName("independent-drop-distribution");setPreferredSize(new Dimension(260,110));}
        @Override protected void paintComponent(Graphics g){
            super.paintComponent(g);if(model==null||model.rows().isEmpty())return;
            int count=model.rows().size(),width=Math.max(1,getWidth()-16),height=Math.max(1,getHeight()-14);
            int peak=model.rows().stream().mapToInt(r->Integer.parseInt(r.parameter().raw())).max().orElse(1);
            for(int i=0;i<count;i++){
                int h=(int)((long)Integer.parseInt(model.rows().get(i).parameter().raw())*height/Math.max(peak,1));
                g.setColor(i==table.getSelectedRow()?seriesColor(this):getForeground());
                g.fillRect(8+i*width/count,height-h,Math.max(1,width/count-1),Math.max(1,h));
            }
        }
    }
}
