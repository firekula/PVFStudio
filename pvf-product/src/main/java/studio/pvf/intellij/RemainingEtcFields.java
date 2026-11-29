package studio.pvf.intellij;

import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import studio.pvf.sceneedit.ScriptEdit;
import javax.swing.*;
import java.awt.BorderLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Vector;

/** Native fields owned by this resource which did not fit a published table layout. */
final class RemainingEtcFields extends JPanel {
    record Group(String label,List<Token> values,boolean terminated) {
        Group(String label,List<Token> values){this(label,values,false);}
        @Override public String toString(){return label;}
    }
    static List<Group> collect(SourceDocument doc,BitSet known,String purpose){
        var out=new ArrayList<Group>();
        int first=doc.sections().isEmpty()?doc.text().length():doc.sections().getFirst().heading().range().start();
        if(first>0)append(out,"文件头",doc.tokens().stream().takeWhile(v->v.range().start()<first).toList(),known,false,false);
        for(var s:doc.sections()){
            // -1 is a delimiter in the world-drop pool and is never an item ID.
            boolean delimiters=purpose.equals("world-drop")&&s.tag().equals("world drop");
            boolean material=purpose.equals("npc-materials")&&RemainingEtcPanel.materialIndex(s.tag());
            append(out,s.heading().raw()+" · "+(s.occurrence()+1),s.values(),known,delimiters,material);
        }
        return List.copyOf(out);
    }
    private static void append(List<Group> result,String name,List<Token> values,BitSet known,boolean delimiters,boolean material){
        var extra=values.stream().filter(t->!known.get(t.range().start())&&!(delimiters&&t.raw().equals("-1"))
                &&!(material&&RemainingEtcPanel.materialMarker(t))).toList();
        if(!extra.isEmpty())result.add(new Group(name,extra,delimiters||material));
    }
    static ScriptEdit write(NativeSectionsPanel.Outline doc,Token t,String value)throws IOException{
        if(t.raw().matches("<[0-9]+::[^<>\\s]+>")&&!value.matches("<[0-9]+::[^<>\\s]+>"))
            throw new IOException("文本引用需要保留 <编号::名称> 格式");
        return doc.edit(t,value);
    }

    private final JComboBox<Group> groups=new JComboBox<>();
    private final JTable values;
    private NativeSectionsPanel.Outline source;
    private boolean loading;
    private Group selected;
    RemainingEtcFields(CatalogFieldsPanel<?> owner){
        super(new BorderLayout(4,4));
        groups.setName("etc-additional-sections");
        groups.setPrototypeDisplayValue(new Group("[native section] · 0000",List.of()));
        values=owner.grid("resource-values",new String[]{"序位","原生类型","值"},()->selected==null?0:selected.values.size(),
            (r,c)->{
                var token=selected.values.get(r);
                if(c==0)return Integer.toString(r+1);
                if(c==1)return token.kind()==SourceDocument.Kind.STRING?"字符串":token.raw().startsWith("@")?
                        token.raw().split("\\(",2)[0]:token.raw().matches("<[0-9]+::.*>")?"文本引用":"原生值";
                try{return source.value(token);}catch(IOException invalid){return token.raw();}
            },(r,c)->{
                if(c!=2)return null;
                var doc=source;var current=selected;var token=current.values.get(r);
                return next->{
                    if(current.terminated&&token.raw().matches("[+-]?\\d+")&&NativeField.integer(next)==-1)
                        throw new IOException("-1 为本组记录的结束标记");
                    return write(doc,token,next);
                };
            });
        groups.addActionListener(event->{
            if(loading)return;
            Group next=(Group)groups.getSelectedItem();
            if(next!=selected&&!owner.finishEditing()){
                loading=true;
                try{groups.setSelectedItem(selected);}finally{loading=false;}
                return;
            }
            selected=next;owner.refresh(values);
        });
        add(groups,BorderLayout.NORTH);add(new JScrollPane(values));
    }
    void install(SourceDocument doc,boolean binary,List<Group> next){
        source=new NativeSectionsPanel.Outline(doc,List.of(),binary);
        int previous=groups.getSelectedIndex();
        loading=true;
        try{
            groups.setModel(new DefaultComboBoxModel<>(new Vector<>(next)));
            if(!next.isEmpty())groups.setSelectedIndex(Math.clamp(previous,0,next.size()-1));
            selected=(Group)groups.getSelectedItem();
        }finally{loading=false;}
    }
}
