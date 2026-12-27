package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Source-order inspector for native records, including parts outside a purpose-specific schema. */
final class NativeSectionsPanel extends CatalogFieldsPanel<NativeSectionsPanel.Outline> {
    record Group(String title,Token heading,List<Token> tokens) { @Override public String toString(){return title;} }
    record Outline(SourceDocument source,List<Group> groups,boolean binary) {
        ScriptEdit insert(Group group,String literal)throws IOException {
            String input=literal.strip();
            var tokenized=SourceDocument.parse(input);
            if(!tokenized.diagnostics().isEmpty() || tokenized.tokens().size()!=1 ||
                    tokenized.tokens().getFirst().kind()==SourceDocument.Kind.TAG || !tokenized.tokens().getFirst().raw().equals(input))
                throw new IOException("请输入一个完整的原生值");
            if(binary && !NativeField.TYPED_WORD.matcher(input).matches() && !input.matches("[+-]?\\d+|[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?[fF]") && !input.startsWith("\u0060"))
                throw new IOException("B0 需要整数、带 f 的浮点数、反引号字符串或原生 token");
            if(group.tokens.isEmpty() && group.heading==null){
                String text=source.text();int end=text.length();
                String sep=end==0 || text.endsWith("\r") || text.endsWith("\n")?"":source.newline();
                return source.replace("添加原生字段",new SourceDocument.Range(end,end),sep+input+source.newline());
            }
            int end=group.tokens.isEmpty()?group.heading.range().end():group.tokens.getLast().range().end();
            return source.replace("添加原生字段",new SourceDocument.Range(end,end),"\t"+input);
        }
        ScriptEdit heading(Group group,String name,boolean add)throws IOException {
            String tag=name.strip();
            if(tag.isBlank() || tag.startsWith("/") || tag.chars().anyMatch(c->c=='['||c==']'||Character.isISOControl(c)))
                throw new IOException("请输入有效的原生区段名称");
            if(add){
                int end=source.text().length();String nl=source.newline();
                return source.replace("添加原生区段",new SourceDocument.Range(end,end),(end==0?"":nl)+"["+tag+"]"+nl);
            }
            if(group==null||group.heading==null || group.heading.value().startsWith("/"))throw new IOException("请选择开始标签");
            var edits=new ArrayList<ScriptEdit>();
            edits.add(source.replace("修改原生标签",group.heading.range(),"["+tag+"]"));
            String current=group.heading.value();int nested=0;
            for(var section:source.sections()){
                var token=section.heading();
                if(token.range().start()<=group.heading.range().start())continue;
                if(current.equalsIgnoreCase(token.value()))nested++;
                if(("/"+current).equalsIgnoreCase(token.value()) && nested--==0){
                    edits.add(source.replace("修改结束标签",token.range(),"[/"+tag+"]"));break;
                }
            }
            return ScriptEdit.combine("重命名原生区段",edits);
        }


        String value(Token token)throws IOException { return NativeField.scalarValue(token,binary); }
        ScriptEdit edit(Token token,String next)throws IOException {
            return source.replace("修改原生字段",token.range(),NativeField.scalarLiteral(token,next,binary));
        }
    }
    private final boolean binary;
    private final DefaultListModel<Group> names=new DefaultListModel<>();
    private final JList<Group> groups=new JList<>(names);
    private final JTable fields;
    final WdmReferenceCells wdmCells;
    private java.util.Map<SourceDocument.Range,WdmReferenceFields.Kind> wdmRoles=java.util.Map.of();
    NativeSectionsPanel(Apply apply,boolean binary) { this(apply,binary,false); }
    NativeSectionsPanel(Apply apply,boolean binary,boolean wdm) {
        super("native-fields",apply);this.binary=binary;
        fields=grid("resource-values",new String[]{"序号","原生类型","值"},()->selected().size(),
                (r,c)->{
                    var t=selected().get(r);
                    if(c==0)return String.valueOf(r+1);
                    if(c==1){
                        var word=NativeField.TYPED_WORD.matcher(t.raw());
                        return t.kind()==SourceDocument.Kind.STRING?"字符串":word.matches()?"token "+word.group(1):
                                t.raw().matches("[+-]?\\d+")?"整数":t.raw().endsWith("f")?"浮点数":"原生单值";
                    }
                    try{return model.value(t);}catch(IOException invalid){return t.raw();}
                },(r,c)->{if(c!=2)return null;var token=selected().get(r);if(!model.source().safe(token.range()))return null;
                    return wdmRoles.containsKey(token.range())?v->WdmReferenceFields.edit(model.source(),token,v):v->model.edit(token,v);});
        wdmCells=wdm?new WdmReferenceCells(fields,row->wdmRoles.get(selected().get(row).range())):null;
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
        var toolbar=new JPanel(new FlowLayout(FlowLayout.LEADING,4,0));
        for(var action:Action.values()){
            var button=new JButton(switch(action){case APPEND->"添加字段";case REMOVE->"删除字段";case RENAME->"重命名区段";case SECTION->"添加区段";});
            button.setName("native-"+action.name().toLowerCase(java.util.Locale.ROOT));
            button.addActionListener(e->editStructure(action));toolbar.add(button);
        }
        add(toolbar,BorderLayout.NORTH);
    }
    private enum Action { APPEND, REMOVE, RENAME, SECTION }
    private void editStructure(Action action) {
        if(!isWritable() || !finishEditing())return;
        var snapshot=model;long stamp=version();
        var group=groups.getSelectedValue();
        try {
            ScriptEdit edit;
            if(action==Action.REMOVE){
                int index=fields.getSelectedRow();
                if(group==null || index<0)throw new IOException("请选择要删除的字段");
                edit=snapshot.source.replace("删除原生字段",group.tokens.get(index).range(),"");
            } else if(action==Action.APPEND){
                if(group==null)throw new IOException("请选择区段");
                String literal=JOptionPane.showInputDialog(this,"输入原生单值（整数、浮点数或带引号的字符串）");
                if(literal==null)return;
                edit=snapshot.insert(group,literal);
            }else{
                String name=(String)JOptionPane.showInputDialog(this,"区段名称","原生区段",JOptionPane.PLAIN_MESSAGE,null,null,
                        action==Action.RENAME && group!=null && group.heading!=null?group.heading.value():"");
                if(name==null)return;
                edit=snapshot.heading(group,name,action==Action.SECTION);
            }
            applyDialogEdit(snapshot,stamp,edit);
        }catch(IOException invalid){message.setText(invalid.getMessage());}
    }


    private List<Token> selected(){var group=groups.getSelectedValue();return group==null?List.of():group.tokens();}
    @Override Outline parse(String text)throws IOException {
        var doc=SourceDocument.parse(text);
        var list=new ArrayList<Group>();
        int first=doc.sections().isEmpty()?text.length():doc.sections().getFirst().heading().range().start();
        if(first>0) {
            var prefix=doc.tokens().stream().takeWhile(t->t.range().start()<first).toList();
            if(!prefix.isEmpty())list.add(new Group("文件头",null,prefix));
        }
        for(var s:doc.sections())list.add(new Group(s.heading().raw()+" · "+(s.occurrence()+1),s.heading(),s.values()));
        if(list.isEmpty())list.add(new Group("文件头",null,List.of()));
        return new Outline(doc,List.copyOf(list),binary);
    }
    @Override String designTitle(){return "原生区段";}
    @Override protected String statusText(){return model.groups().size()+" 个区段"+(model.source().diagnostics().isEmpty()?"":" · "+model.source().diagnostics().getFirst().message());}
    @Override protected void modelChanged(){
        if(wdmCells!=null) {
            var roles=new java.util.HashMap<SourceDocument.Range,WdmReferenceFields.Kind>();
            if(model!=null)for(var slot:WdmReferenceFields.scan(model.source().sections()))roles.put(slot.token().range(),slot.kind());
            wdmRoles=roles;
        }
        int row=groups.getSelectedIndex();names.clear();
        if(model!=null)for(var g:model.groups())names.addElement(g);
        if(!names.isEmpty())groups.setSelectedIndex(Math.clamp(row,0,names.size()-1));
    }
}
