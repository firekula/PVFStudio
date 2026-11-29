package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import studio.pvf.workspace.BinaryScriptCodec;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Source-order inspector for native records, including parts outside a purpose-specific schema. */
final class NativeSectionsPanel extends CatalogFieldsPanel<NativeSectionsPanel.Outline> {
    private static final Pattern WORD=Pattern.compile("@(\\d+)\\((-?\\d+)\\)");
    record Group(String title,List<Token> tokens) { @Override public String toString(){return title;} }
    record Outline(SourceDocument source,List<Group> groups,boolean binary) {
        String value(Token t)throws IOException {
            if(t.kind()==SourceDocument.Kind.STRING)return NativeField.display(t,binary);
            var word=WORD.matcher(t.raw());return binary && word.matches()?word.group(2):t.raw();
        }
        ScriptEdit edit(Token token,String next)throws IOException {
            String raw=token.raw();
            var word=WORD.matcher(raw);
            String encoded;
            if(binary && word.matches())encoded="@"+word.group(1)+"("+NativeField.integer(next)+")";
            else if(token.kind()==SourceDocument.Kind.STRING && binary)encoded=BinaryScriptCodec.quote(next);
            else if(token.kind()==SourceDocument.Kind.STRING ||
                    raw.matches("[+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?[fF]?")){
                String value=next;
                if(token.kind()!=SourceDocument.Kind.STRING && raw.endsWith("f"))value=next.replaceFirst("[fF]$","");
                encoded=NativeField.literal(token,value,binary);
            }
            else {
                if(binary || next.isBlank() || next.contains("//") || next.contains("/*") || next.contains("#") ||
                        next.chars().anyMatch(c->Character.isWhitespace(c)||Character.isISOControl(c)||c=='['||c==']'||c==34||c==96))
                    throw new IOException("请输入同一类型的原生单值");
                encoded=next;
            }
            return source.replace("修改原生字段",token.range(),encoded);
        }
    }
    private final boolean binary;
    private final DefaultListModel<Group> names=new DefaultListModel<>();
    private final JList<Group> groups=new JList<>(names);
    private final JTable fields;
    NativeSectionsPanel(Apply apply,boolean binary) {
        super("native-fields",apply);this.binary=binary;
        fields=grid("resource-values",new String[]{"序号","原生类型","值"},()->selected().size(),
                (r,c)->{
                    var t=selected().get(r);
                    if(c==0)return String.valueOf(r+1);
                    if(c==1){
                        var word=WORD.matcher(t.raw());
                        return t.kind()==SourceDocument.Kind.STRING?"字符串":word.matches()?"token "+word.group(1):
                                t.raw().matches("[+-]?\\d+")?"整数":t.raw().endsWith("f")?"浮点数":"原生单值";
                    }
                    try{return model.value(t);}catch(IOException invalid){return t.raw();}
                },(r,c)->{if(c!=2)return null;var token=selected().get(r);return v->model.edit(token,v);});
        groups.setSelectionModel(new DefaultListSelectionModel(){
            @Override public void setSelectionInterval(int anchor,int lead){
                if(!fields.isEditing() || finishEditing())super.setSelectionInterval(anchor,lead);
            }
        });
        groups.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        groups.addListSelectionListener(e->{if(!e.getValueIsAdjusting())refresh(fields);});
        var scroller=new JScrollPane(groups);scroller.setPreferredSize(new Dimension(180,250));
        var split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,scroller,new JScrollPane(fields));
        split.setResizeWeight(.22);add(split);
    }
    private List<Token> selected(){var group=groups.getSelectedValue();return group==null?List.of():group.tokens();}
    @Override Outline parse(String text)throws IOException {
        var doc=SourceDocument.parse(text);
        if(!doc.diagnostics().isEmpty())throw new IOException(doc.diagnostics().getFirst().message());
        var list=new ArrayList<Group>();
        int first=doc.sections().isEmpty()?text.length():doc.sections().getFirst().heading().range().start();
        if(first>0) {
            var prefix=doc.tokens().stream().takeWhile(t->t.range().start()<first).toList();
            if(!prefix.isEmpty())list.add(new Group("文件头",prefix));
        }
        for(var s:doc.sections())list.add(new Group(s.heading().raw()+" · "+(s.occurrence()+1),s.values()));
        return new Outline(doc,List.copyOf(list),binary);
    }
    @Override String designTitle(){return "原生区段";}
    @Override protected String statusText(){return model.groups().size()+" 个区段，按原始顺序显示";}
    @Override protected void modelChanged(){
        int row=groups.getSelectedIndex();names.clear();
        if(model!=null)for(var g:model.groups())names.addElement(g);
        if(!names.isEmpty())groups.setSelectedIndex(Math.clamp(row,0,names.size()-1));
    }
}
