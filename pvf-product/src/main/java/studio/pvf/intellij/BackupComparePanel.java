package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import javax.swing.*;

final class BackupComparePanel extends CatalogFieldsPanel<BackupComparePanel.Comparison> {
    record Field(String position,SourceDocument.Token token,String backup,String active) {}
    record Comparison(SourceDocument source,List<Field> fields,boolean binary,String peer,boolean present) {
        ScriptEdit edit(int row,String value)throws IOException {
            var f=fields.get(row);
            if(f.token()==null)throw new IOException("备份中缺少该字段");
            return source.replace("修改备份 "+f.position(),f.token().range(),NativeField.literal(f.token(),value,binary));
        }
    }
    private final boolean binary;
    private final String peer;
    private final ResourcePreviewPanel.TextLookup lookup;
    BackupComparePanel(String path,Apply apply,boolean binary,ResourcePreviewPanel.TextLookup lookup) {
        super("backup-compare",apply);this.binary=binary;this.lookup=lookup;peer=path.substring(0,path.length()-4);
        var grid=grid("resource-values",new String[]{"原生位置","生效文件","备份文件","差异"},
                ()->model.fields().size(),(row,c)->{
                    var f=model.fields().get(row);
                    return switch(c){case 0->f.position();case 1->f.active()==null?"—":f.active();
                        case 2->f.backup()==null?"—":f.backup();default->java.util.Objects.equals(f.active(),f.backup())?"相同":"不同";};
                },(r,c)->{
                    var t=model.fields().get(r).token();
                    if(c!=2 || t==null || t.kind()!=SourceDocument.Kind.STRING &&
                            !t.raw().matches("[+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?[fF]?"))return null;
                    return v->model.edit(r,v);
                });
        var sorter=new javax.swing.table.TableRowSorter<>(grid.getModel());grid.setRowSorter(sorter);
        var changes=new JCheckBox("只看差异");
        changes.addActionListener(e->{if(finishEditing())sorter.setRowFilter(changes.isSelected()?RowFilter.regexFilter("不同",3):null);});
        var header=new JPanel(new BorderLayout());header.add(new JLabel("对照 "+peer));header.add(changes,BorderLayout.EAST);
        add(header,BorderLayout.NORTH);add(new JScrollPane(grid));
    }
    private static LinkedHashMap<String,SourceDocument.Token> index(SourceDocument source) {
        var map=new LinkedHashMap<String,SourceDocument.Token>();
        for(var sec:source.sections())for(int i=0;i<sec.values().size();i++)
            map.put(sec.tag()+" ["+(sec.occurrence()+1)+"] · "+(i+1),sec.values().get(i));
        return map;
    }
    @Override String designTitle(){return "备份版本比对";}
    @Override protected void modelChanged(){}
    @Override protected String statusText(){return model.present()?"只修改备份文件列":"同目录未找到 "+peer;}
    @Override Comparison parse(String text)throws IOException{
        var doc=SourceDocument.parse(text);
        if(!doc.diagnostics().isEmpty())throw new IOException(doc.diagnostics().getFirst().message());
        String current=lookup.read(peer);
        var active=index(SourceDocument.parse(current==null?"":current));
        var rows=new ArrayList<Field>();
        for(var entry:index(doc).entrySet()){
            var other=active.remove(entry.getKey());
            String value=NativeField.display(entry.getValue(),binary);
            rows.add(new Field(entry.getKey(),entry.getValue(),value,other==null?null:other.value()));
        }
        active.forEach((k,v)->rows.add(new Field(k,null,null,v.value())));
        return new Comparison(doc,List.copyOf(rows),binary,peer,current!=null);
    }
}
