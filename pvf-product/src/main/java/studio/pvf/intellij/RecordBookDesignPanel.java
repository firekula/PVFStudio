package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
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
    record Book(SourceDocument source,Map<String,List<Row>> sheets,Set<String> remaining,boolean binary,
                List<RemainingEtcFields.Group> extras) {
        ScriptEdit edit(Row row,int column,String value) throws IOException {
            Token tok=row.tokens().get(column);
            return RemainingEtcFields.write(new NativeSectionsPanel.Outline(source,List.of(),binary),tok,value);
        }
    }
    private final RecordBookProfiles.Profile profile;
    private final boolean binary;
    private final JTabbedPane tabs=new JTabbedPane();
    private final RemainingEtcFields otherFields;
    RecordBookDesignPanel(String id,Apply apply,boolean binary) {
        super(id,apply);
        this.profile=RecordBookProfiles.get(id);this.binary=binary;
        for(var sheet:profile.sheets()) {
            String[] columns=new String[sheet.columns().size()+1];
            columns[0]="记录";for(int i=1;i<columns.length;i++)columns[i]=sheet.columns().get(i-1);
            var grid=grid("resource-values",columns,()->seed(sheet)?1:model.sheets().get(sheet.tag()).size(),(r,c)->{
                if(seed(sheet))return c==0?"新增":"";
                Row row=model.sheets().get(sheet.tag()).get(r);
                return c==0 ? row.owner() : row.values().get(c-1);
            },(r,c)->{
                if(c==0)return null;
                if(seed(sheet))return value->EventGiftSeed.add(model.source(),binary,sheet.tag(),value);
                Row row=model.sheets().get(sheet.tag()).get(r);
                return value->model.edit(row,c-1,value);
            });
            grid.setRowHeight(26);
            tabs.addTab(sheet.title(),new JScrollPane(grid));
        }
        otherFields=new RemainingEtcFields(this);
        tabs.addTab("其他原生字段",otherFields);
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        add(tabs);
        var title=new JLabel(profile.title());title.setBorder(BorderFactory.createEmptyBorder(3,3,3,3));
        add(title,BorderLayout.NORTH);
    }
    private boolean seed(RecordBookProfiles.Sheet sheet){
        return model!=null && profile.id().equals("event-gift") && model.sheets().get(sheet.tag()).isEmpty()
                && EventGiftSeed.available(model.source(),sheet.tag());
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
        var known=new java.util.BitSet();
        var nativeFields=new NativeSectionsPanel.Outline(source,List.of(),binary);
        for(var s:source.sections()) {
            if(s.tag().startsWith("/") || s.values().isEmpty())continue;
            var sheet=definitions.get(s.tag());
            if(sheet==null || s.values().size()%sheet.columns().size()!=0){unmapped.add(s.tag());continue;}
            int width=sheet.columns().size();
            for(int i=0;i<s.values().size();i+=width) {
                List<Token> range=s.values().subList(i,i+width);
                var values=new ArrayList<String>();
                for(var t:range){
                    known.set(t.range().start());
                    String value=nativeFields.value(t);
                    if (binary && t.kind()==SourceDocument.Kind.ATOM && t.raw().endsWith("f") && editable(t))
                        value=value.substring(0,value.length()-1);
                    values.add(value);
                }
                String owner=sheet.title()+" "+(s.occurrence()+1)+(s.values().size()>width?" · "+(i/width+1):"");
                rows.get(sheet.tag()).add(new Row(owner,List.copyOf(range),List.copyOf(values)));
            }
        }
        rows.replaceAll((k,v)->List.copyOf(v));
        return new Book(source,Map.copyOf(rows),Set.copyOf(unmapped),binary,RemainingEtcFields.collect(source,known,profile.id()));
    }
    @Override String designTitle(){return profile.title();}
    @Override protected void modelChanged(){
        if(model==null)return;
        otherFields.install(model.source,binary,model.extras);
        int extraPage=tabs.indexOfComponent(otherFields);
        tabs.setEnabledAt(extraPage,!model.extras.isEmpty());
        int first=-1;
        for(int i=0;i<profile.sheets().size();i++){
            var sheet=profile.sheets().get(i);
            int count=model.sheets().get(sheet.tag()).size();
            tabs.setTitleAt(i,sheet.title()+" ("+count+")");
            tabs.setEnabledAt(i,count>0 || seed(sheet));
            if(first<0 && (count>0 || seed(sheet)))first=i;
        }
        if(!tabs.isEnabledAt(tabs.getSelectedIndex())){
            if(first>=0)tabs.setSelectedIndex(first);
            else if(!model.extras.isEmpty())tabs.setSelectedIndex(extraPage);
        }
    }
    @Override protected String statusText() {
        return profile.title()+(model.extras.isEmpty()?"":" · 其他原生字段 "+model.extras.size()+" 组");
    }
}
