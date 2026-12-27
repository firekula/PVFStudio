package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The chaos monster table has 11 native words per monster in the sampled text and B0 layouts. */
final class ParameterTableDesignPanel extends CatalogFieldsPanel<ParameterTableDesignPanel.Matrix> {
    record Matrix(SourceDocument source,List<List<Token>> rows) {
        ScriptEdit change(int row,int col,String input)throws IOException {
            return integerEdit(source,rows.get(row).get(col),input,Integer.MIN_VALUE,Integer.MAX_VALUE,"参数值");
        }
    }
    static String kind(String path) {
        if(!path.startsWith("monster/"))return "";
        return switch(path.substring(path.lastIndexOf('/')+1)) {
            case "chaosmonsterbaseparameter.tbl","monsterbaseparameter.tbl","summonmonsterbaseparameter.tbl",
                 "warroommonsterbaseparameter.tbl" -> "parameter-table";
            default -> "";
        };
    }
    ParameterTableDesignPanel(Apply apply) {
        super("parameter-table",apply);
        String[] columns=new String[11];columns[0]="怪物 ID";
        for(int i=1;i<columns.length;i++)columns[i]="参数 "+i;
        var table=grid("resource-values",columns,()->model.rows().size(),(r,c)->model.rows().get(r).get(c).raw(),
                (r,c)->v->model.change(r,c,v));
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        for(int i=0;i<columns.length;i++)table.getColumnModel().getColumn(i).setPreferredWidth(i==0?100:70);
        var search=new JTextField();search.setToolTipText("按怪物编号筛选");
        var sorter=new javax.swing.table.TableRowSorter<>(table.getModel());table.setRowSorter(sorter);
        search.addActionListener(e->{
            String id=search.getText().strip();
            if(finishEditing())sorter.setRowFilter(id.isEmpty()?null:RowFilter.regexFilter("^"+java.util.regex.Pattern.quote(id)+"$",0));
        });
        var head=new JPanel(new BorderLayout(6,0));head.add(new JLabel("怪物编号"),BorderLayout.WEST);head.add(search);
        add(head,BorderLayout.NORTH);add(new JScrollPane(table));
    }
    @Override Matrix parse(String text)throws IOException{
        var doc=SourceDocument.parse(text);
        if(!doc.diagnostics().isEmpty())throw new IOException(doc.diagnostics().getFirst().message());
        var tokens=doc.tokens();
        if(tokens.isEmpty()||tokens.size()%11!=0||!tokens.stream().allMatch(CatalogFieldsPanel::integer))
            throw new IOException("当前表需要每行一个怪物编号和十个整数参数");
        var rows=new ArrayList<List<Token>>();
        for(int i=0;i<tokens.size();i+=11)rows.add(List.copyOf(tokens.subList(i,i+11)));
        return new Matrix(doc,List.copyOf(rows));
    }
    @Override String designTitle(){return "怪物基础参数";}
    @Override protected void modelChanged(){}
    @Override protected String statusText(){return model.rows().size()+" 条怪物记录";}
}
