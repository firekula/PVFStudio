package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import studio.pvf.workspace.BinaryScriptCodec;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Ordered, source-backed records. Each resource defines its own sheets, columns and native strides. */
final class RecordBookDesignPanel extends CatalogFieldsPanel<RecordBookDesignPanel.Book> {
    record Row(String owner,List<Token> tokens,List<String> values) {}
    record Book(SourceDocument source,Map<String,List<Row>> sheets,Set<String> remaining,boolean binary) {
        ScriptEdit edit(Row row,int column,String value) throws IOException {
            Token tok=row.tokens().get(column);
            String nativeValue = binary && tok.kind()==SourceDocument.Kind.STRING ? BinaryScriptCodec.quote(value)
                    : NativeField.literal(tok,value,binary);
            return source.replace("修改"+row.owner(),tok.range(),nativeValue);
        }
    }
    private final RecordBookProfiles.Profile profile;
    private final boolean binary;
    private final JTabbedPane tabs=new JTabbedPane();
    RecordBookDesignPanel(String id,Apply apply,boolean binary) {
        super(id,apply);
        this.profile=RecordBookProfiles.get(id);this.binary=binary;
        for(var sheet:profile.sheets()) {
            String[] columns=new String[sheet.columns().size()+1];
            columns[0]="记录";for(int i=1;i<columns.length;i++)columns[i]=sheet.columns().get(i-1);
            var grid=grid("resource-values",columns,()->model.sheets().get(sheet.tag()).size(),(r,c)->{
                Row row=model.sheets().get(sheet.tag()).get(r);
                return c==0 ? row.owner() : row.values().get(c-1);
            },(r,c)->{
                if(c==0)return null;
                Row row=model.sheets().get(sheet.tag()).get(r);
                if(!editable(row.tokens().get(c-1)))return null;
                return value->model.edit(row,c-1,value);
            });
            grid.setRowHeight(26);
            tabs.addTab(sheet.title(),new JScrollPane(grid));
        }
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        add(tabs);
        var title=new JLabel(profile.title());title.setBorder(BorderFactory.createEmptyBorder(3,3,3,3));
        add(title,BorderLayout.NORTH);
    }
    private static boolean editable(Token token) {
        return token.kind()==SourceDocument.Kind.STRING || token.raw().matches("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?[fF]?");
    }
    @Override Book parse(String text)throws IOException {
        return read(profile,text,binary);
    }
    static Book read(RecordBookProfiles.Profile profile,String text,boolean binary)throws IOException {
        var source=SourceDocument.parse(text);
        if(!source.diagnostics().isEmpty())throw new IOException(source.diagnostics().getFirst().message());
        var rows=new LinkedHashMap<String,List<Row>>();
        var definitions=new LinkedHashMap<String,RecordBookProfiles.Sheet>();
        for(var sheet:profile.sheets()) {rows.put(sheet.tag(),new ArrayList<>());definitions.put(sheet.tag(),sheet);}
        var unmapped=new LinkedHashSet<String>();
        for(var s:source.sections()) {
            if(s.tag().startsWith("/") || s.values().isEmpty())continue;
            var sheet=definitions.get(s.tag());
            if(sheet==null || s.values().size()%sheet.columns().size()!=0){unmapped.add(s.tag());continue;}
            int width=sheet.columns().size();
            for(int i=0;i<s.values().size();i+=width) {
                List<Token> range=s.values().subList(i,i+width);
                var values=new ArrayList<String>();
                for(var t:range){
                    String value=NativeField.display(t,binary);
                    if (binary && t.kind()==SourceDocument.Kind.ATOM && t.raw().endsWith("f") && editable(t))
                        value=value.substring(0,value.length()-1);
                    values.add(value);
                }
                String owner=sheet.title()+" "+(s.occurrence()+1)+(s.values().size()>width?" · "+(i/width+1):"");
                rows.get(sheet.tag()).add(new Row(owner,List.copyOf(range),List.copyOf(values)));
            }
        }
        rows.replaceAll((k,v)->List.copyOf(v));
        return new Book(source,Map.copyOf(rows),Set.copyOf(unmapped),binary);
    }
    @Override String designTitle(){return profile.title();}
    @Override protected void modelChanged(){
        if(model==null)return;
        int first=-1;
        for(int i=0;i<profile.sheets().size();i++){
            var sheet=profile.sheets().get(i);
            int count=model.sheets().get(sheet.tag()).size();
            tabs.setTitleAt(i,sheet.title()+" ("+count+")");
            tabs.setEnabledAt(i,count>0);
            if(first<0 && count>0)first=i;
        }
        if(first>=0 && !tabs.isEnabledAt(tabs.getSelectedIndex()))tabs.setSelectedIndex(first);
    }
    @Override protected String statusText() {
        return model.remaining().isEmpty() ? profile.title() : "待映射原生区段："+String.join("、",model.remaining());
    }
}
