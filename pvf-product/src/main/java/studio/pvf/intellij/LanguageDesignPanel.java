package studio.pvf.intellij;

import studio.pvf.workspace.NativeLanguageCodec;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

/** Read-only lexical outline and source excerpt with edits bound to one selected statement. */
final class LanguageDesignPanel extends CatalogFieldsPanel<LanguageSourceDocument> {
    private final boolean lua;
    private final JTree outline=new JTree();
    private final JTextArea excerpt=new JTextArea();
    private final JTable fields;
    private final JLabel where=new JLabel(" ");
    private final JButton multiline=new JButton("编辑字符串…");
    private TreePath selection;
    private int current=-1;
    private boolean updating;

    static String kind(String path) {
        if(path.toLowerCase(Locale.ROOT).endsWith(".lua"))return "lua";
        return NativeLanguageCodec.isSquirrel(path)?"squirrel":"";
    }
    static LanguageDesignPanel create(String path,Apply apply) {
        String kind=kind(path);
        if(kind.isEmpty())throw new IllegalArgumentException("无法识别的源脚本："+path);
        return new LanguageDesignPanel(kind,apply);
    }
    private record Leaf(int index,String title){@Override public String toString(){return title;}}
    private LanguageDesignPanel(String id,Apply apply) {
        super(id,apply);lua=id.equals("lua");
        outline.setName("language-scope-tree");
        outline.setRootVisible(false);outline.setShowsRootHandles(true);
        fields=grid("resource-values",new String[]{"序号","字段类型","原生值"},()->entry()==null?0:entry().fields().size()+1,(r,c)->{
            if(r==entry().fields().size())return switch(c){case 0->"";case 1->entry().role().equals("文件注释")?"注释正文":"语句正文";default->entry().source();};
            var f=entry().fields().get(r);
            return switch(c){case 0->Integer.toString(r+1);case 1->f.type();default->f.value();};
        },(r,c)->{
            if(r==entry().fields().size())return c==2?entered->model.editStatement(entry(),entered):null;
            var f=entry().fields().get(r);
            return c==2 && !multiline(f.value())?entered->model.edit(f,entered):null;
        });
        fields.getSelectionModel().addListSelectionListener(e->updateButton());
        outline.addTreeSelectionListener(e->{
            if(updating)return;
            var node=outline.getLastSelectedPathComponent();
            if(!(node instanceof DefaultMutableTreeNode tree) || !(tree.getUserObject() instanceof Leaf leaf))return;
            if(!finishEditing()){
                updating=true;
                try {outline.setSelectionPath(selection);}finally{updating=false;}
                return;
            }
            current=leaf.index();selection=outline.getSelectionPath();updateView();
        });
        excerpt.setName("language-statement-source");excerpt.setEditable(false);
        excerpt.setFont(new java.awt.Font(java.awt.Font.MONOSPACED,java.awt.Font.PLAIN,13));
        var separator=new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(fields),new JScrollPane(excerpt));
        separator.setResizeWeight(.56);separator.setDividerLocation(.56);
        var body=new JPanel(new BorderLayout(5,5));body.add(where,BorderLayout.NORTH);body.add(separator);
        multiline.setName("language-edit-string");multiline.addActionListener(e->editString());
        var actions=new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING));actions.add(multiline);body.add(actions,BorderLayout.SOUTH);
        var split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(outline),body);
        split.setResizeWeight(.34);split.setDividerLocation(.34);add(split,BorderLayout.CENTER);
    }
    @Override String designTitle(){return lua?"Lua 语句":"Squirrel 语句";}
    @Override LanguageSourceDocument parse(String source) throws IOException {return LanguageSourceDocument.parse(source,lua,true);}
    @Override protected String statusText(){
        return model.statements().isEmpty()?"源码没有可定位的语句。":model.statements().size()+" 条语句 · "+model.allFields().size()+" 个可编辑字段";
    }
    private LanguageSourceDocument.Statement entry() {
        return model==null||current<0||current>=model.statements().size()?null:model.statements().get(current);
    }
    @Override protected void modelChanged() {
        updating=true;
        try {
            var root=new DefaultMutableTreeNode(designTitle());var groups=new HashMap<String,DefaultMutableTreeNode>();
            boolean hasEditable=false;
            TreePath old=null,defaultPath=null;
            if(model!=null){
                var statements=model.statements();
                for(int i=0;i<statements.size();i++){
                    var item=statements.get(i);var parent=root;String path="";
                    for(String scope:item.scope()){
                        path+=scope+'\0';
                        var group=groups.get(path);
                        if(group==null){group=new DefaultMutableTreeNode(scope);parent.add(group);groups.put(path,group);}
                        parent=group;
                    }
                    String text=item.source().lines().findFirst().orElse("").strip();
                    if(text.length()>55)text=text.substring(0,52)+"…";
                    var leaf=new DefaultMutableTreeNode(new Leaf(i,item.line()+" · "+item.role()+"  "+text));parent.add(leaf);
                    var nodePath=new TreePath(leaf.getPath());
                    if(i==current)old=nodePath;
                    boolean literal=item.fields().stream().anyMatch(field->field.lexical()!=LanguageSourceDocument.Type.WORD);
                    if(defaultPath==null || !hasEditable && literal){
                        defaultPath=nodePath;
                        hasEditable=literal;
                    }
                }
            }
            outline.setModel(new DefaultTreeModel(root));
            selection=old==null?defaultPath:old;
            current=selection==null?-1:((Leaf)((DefaultMutableTreeNode)selection.getLastPathComponent()).getUserObject()).index();
            if(selection!=null){outline.setSelectionPath(selection);outline.scrollPathToVisible(selection);}
            updateView();
        }finally{updating=false;}
    }
    private void updateView(){
        refresh(fields);var statement=entry();
        excerpt.setText(statement==null?"":statement.source());excerpt.setCaretPosition(0);
        where.setText(statement==null?" ":statement.role()+" · 第 "+statement.line()+" 行");
        if(statement!=null && !statement.fields().isEmpty())fields.setRowSelectionInterval(0,0);
        updateButton();
    }
    private void updateButton(){
        var st=entry();int row=fields.getSelectedRow();
        multiline.setEnabled(isWritable() && st!=null && row>=0 && row<st.fields().size()
                && switch(st.fields().get(row).lexical()){case QUOTED,LONG,VERBATIM->true;default->false;});
    }
    private static boolean multiline(String s){return s.indexOf('\r')>=0||s.indexOf('\n')>=0;}
    private void editString(){
        if(!finishEditing()||!isWritable())return;
        var st=entry();int row=fields.getSelectedRow();
        if(st==null||row<0||row>=st.fields().size())return;
        var field=st.fields().get(row);var baseline=model;long stamp=version();
        var text=new JTextArea(field.value(),12,54);var scroll=new JScrollPane(text);
        scroll.setPreferredSize(new Dimension(520,230));
        if(JOptionPane.showConfirmDialog(this,scroll,"原生字符串（保留转义和引号样式）",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        if(text.getText().equals(field.value()))return;
        try{applyDialogEdit(baseline,stamp,baseline.edit(field,text.getText()));}
        catch(IOException bad){message.setText(bad.getMessage());}
    }
}
