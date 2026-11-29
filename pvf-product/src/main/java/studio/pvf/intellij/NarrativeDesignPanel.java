package studio.pvf.intellij;

import java.awt.*;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

final class NarrativeDesignPanel extends CatalogFieldsPanel<NarrativeDocument> {
    private final String kind,title;
    private final boolean binary;
    private final JTree outline=new JTree();
    private final JTable values;
    private final Preview preview=new Preview();
    private final JTextArea notes=new JTextArea();
    private final JLabel caption=new JLabel(" ");
    private final JButton textEdit=new JButton("编辑全文…");
    private int current=-1;
    private TreePath currentPath;
    private boolean rebuilding;

    static String kind(String path) {
        String name=path.replace('\\','/').toLowerCase(Locale.ROOT);
        if(name.endsWith(".tlk")) return "talk";
        if(name.endsWith(".wrd")) return "word";
        if(name.endsWith(".gdata") || name.endsWith(".gdata_")) return "tutorial-page";
        if((name.startsWith("etc/pvppracticecombo/") || name.startsWith("etc/linksystem/")) && name.endsWith(".rep")) return "practice-replay";
        return "";
    }
    static NarrativeDesignPanel create(String path,Apply apply,boolean binaryScript) {
        String id=kind(path);
        if(id.isEmpty()) throw new IllegalArgumentException("未识别的文件："+path);
        return new NarrativeDesignPanel(id,apply,binaryScript);
    }
    private NarrativeDesignPanel(String id,Apply apply,boolean binary) {
        super(id,apply);
        kind=id; this.binary=binary;
        title=switch(kind){case "talk"->"剧情对话";case "word"->"情境台词";case "tutorial-page"->"教程图文页";default->"练习回放";};
        outline.setName("narrative-outline");
        outline.setRootVisible(false);
        outline.setShowsRootHandles(true);
        outline.addTreeSelectionListener(event->{
            if(rebuilding) return;
            Object node=outline.getLastSelectedPathComponent();
            if(!(node instanceof DefaultMutableTreeNode tree) || !(tree.getUserObject() instanceof Leaf leaf)) return;
            if(!finishEditing()) {
                rebuilding=true;
                try { outline.setSelectionPath(currentPath); } finally { rebuilding=false; }
                return;
            }
            currentPath=outline.getSelectionPath();
            showUnit(leaf.index());
        });
        values=grid("resource-values",new String[]{"原生字段","值"},()->unit()==null?0:unit().fields().size(),(r,c)->{
            var f=unit().fields().get(r);
            return c==0?f.label():model.display(f);
        },(r,c)->{
            int original=current;
            var f=unit().fields().get(r);
            String text=model.display(f);
            return c==1 && f.form()!=NarrativeDocument.Form.READ_ONLY && !text.contains("\n") && !text.contains("\r")
                    ? value->model.edit(original,r,value):null;
        });
        values.getSelectionModel().addListSelectionListener(e->updateTextButton());
        textEdit.setName("narrative-long-text");
        textEdit.addActionListener(e->editText());
        var rowHead=new JPanel(new BorderLayout());
        rowHead.add(caption,BorderLayout.CENTER);
        rowHead.add(textEdit,BorderLayout.EAST);
        var form=new JPanel(new BorderLayout());
        form.add(rowHead,BorderLayout.NORTH);
        form.add(new JScrollPane(values),BorderLayout.CENTER);
        preview.setName("narrative-preview");
        preview.setPreferredSize(new Dimension(320,170));
        var right=new JSplitPane(JSplitPane.VERTICAL_SPLIT,form,preview);
        right.setResizeWeight(0.55);
        right.setDividerLocation(0.55);
        var split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(outline),right);
        split.setResizeWeight(0.28);
        split.setDividerLocation(215);
        var tabs=new JTabbedPane();
        tabs.addTab(title,split);
        notes.setEditable(false); notes.setLineWrap(true);
        tabs.addTab("区段说明",new JScrollPane(notes));
        add(tabs,BorderLayout.CENTER);
    }
    private record Leaf(int index,String label) { @Override public String toString(){return label;} }
    private NarrativeDocument.Unit unit() {
        return model!=null && current>=0 && current<model.units().size()?model.units().get(current):null;
    }
    @Override String designTitle(){return title;}
    @Override NarrativeDocument parse(String text)throws IOException{return NarrativeDocument.parse(kind,text,binary);}
    @Override protected String statusText(){return "可查看 "+model.units().size()+" 组记录 · "+model.notes().size()+" 条区段说明";}
    @Override protected void modelChanged(){
        int previous=current;
        current=-1; currentPath=null;
        var root=new DefaultMutableTreeNode(title);
        var groups=new HashMap<String,DefaultMutableTreeNode>();
        rebuilding=true;
        try {
            if(model!=null) for(int i=0;i<model.units().size();i++) {
                var block=model.units().get(i);
                var group=groups.computeIfAbsent(block.group(),k->{var n=new DefaultMutableTreeNode(k);root.add(n);return n;});
                var leaf=new DefaultMutableTreeNode(new Leaf(i,block.name()));
                group.add(leaf);
                if(i==Math.max(0,Math.min(previous,model.units().size()-1))) currentPath=new TreePath(leaf.getPath());
            }
            outline.setModel(new DefaultTreeModel(root));
            if(currentPath!=null) {
                outline.setSelectionPath(currentPath);
                outline.scrollPathToVisible(currentPath);
                var node=(DefaultMutableTreeNode)currentPath.getLastPathComponent();
                current=((Leaf)node.getUserObject()).index();
            }
        } finally { rebuilding=false; }
        showUnit(current);
        notes.setText(model==null?"":String.join("\n",model.notes()));
        notes.setCaretPosition(0);
    }
    private void showUnit(int i) {
        current=i;
        refresh(values);
        caption.setText(unit()==null?" ":unit().group()+"  /  "+unit().name());
        if(unit()!=null && !unit().fields().isEmpty())values.setRowSelectionInterval(0,0);
        updateTextButton();
        preview.repaint();
    }
    private void updateTextButton() {
        int r=values.getSelectedRow();
        textEdit.setEnabled(isWritable() && unit()!=null && r>=0 && r<unit().fields().size()
                && unit().fields().get(r).form()==NarrativeDocument.Form.TEXT);
    }
    private void editText() {
        if(!finishEditing() || unit()==null || !isWritable())return;
        int r=values.getSelectedRow(),i=current;
        if(r<0)return;
        var original=model;long stamp=version();
        String text=original.display(unit().fields().get(r));
        var area=new JTextArea(text,12,54);
        area.setLineWrap(true);area.setWrapStyleWord(true);
        if(JOptionPane.showConfirmDialog(this,new JScrollPane(area),unit().fields().get(r).label(),
                JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION || text.equals(area.getText()))return;
        try {applyDialogEdit(original,stamp,original.edit(i,r,area.getText()));}
        catch(IOException ex){message.setText(ex.getMessage());}
    }

    private final class Preview extends JPanel {
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);
            var selected=unit();if(selected==null)return;
            var g=(Graphics2D)graphics.create();
            try{
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(getForeground());
                if(kind.equals("practice-replay")) drawStage(g);
                else if(kind.equals("tutorial-page"))drawPage(g,selected.group());
                else drawLines(g,selected);
            }finally{g.dispose();}
        }
        private int coordinate(NarrativeDocument.Unit u,int index,int fallback) {
            try {return Integer.parseInt(u.fields().get(index).token().raw());}
            catch(RuntimeException ignored){return fallback;}
        }
        private void drawStage(Graphics2D g) {
            double maxX=1,maxY=1,minX=0,minY=0;
            for(var u:model.units()) if(u.tag().equals("my position")||u.tag().equals("apc position")){
                int x=coordinate(u,0,0),y=coordinate(u,1,0);
                minX=Math.min(minX,x);minY=Math.min(minY,y);maxX=Math.max(maxX,x);maxY=Math.max(maxY,y);
            }
            g.drawString("初始站位  ·  X / Y",10,18);
            var border=UIManager.getColor("Separator.foreground");
            g.setColor(border==null?Color.GRAY:border);g.drawRect(10,28,Math.max(1,getWidth()-20),Math.max(1,getHeight()-40));
            for(var u:model.units()) if(u.tag().equals("my position")||u.tag().equals("apc position")){
                int x=coordinate(u,0,0),y=coordinate(u,1,0);
                int px=18+(int)((x-minX)/(maxX-minX)*Math.max(1,getWidth()-106));
                int py=44+(int)((y-minY)/(maxY-minY)*Math.max(1,getHeight()-64));
                g.setColor(values.getSelectionBackground());g.fillOval(px-4,py-4,8,8);g.setColor(getForeground());
                g.drawString(u.name()+" "+x+","+y,px+6,py+4);
            }
        }
        private void drawPage(Graphics2D g,String page){
            g.drawString(page+"  ·  图文块位置",8,16);
            int width=Math.max(1,getWidth()-24),height=Math.max(1,getHeight()-36);
            double scale=Math.min(width/380.0,height/345.0);
            for(var u:model.units()) if(u.group().equals(page) && (u.tag().equals("image")||u.tag().equals("text")||u.tag().equals("link"))){
                int at=u.tag().equals("image")?1:0;
                int x=12+(int)(coordinate(u,at,0)*scale),y=32+(int)(coordinate(u,at+1,0)*scale);
                String label=u.name();
                for(var f:u.fields())if(f.form()==NarrativeDocument.Form.TEXT){label+="  "+model.display(f).lines().findFirst().orElse("");break;}
                g.setColor(u==unit()?values.getSelectionBackground():getForeground());
                g.drawRect(x,y-10,5,9);g.drawString(label,x+9,y);
            }
        }
        private void drawLines(Graphics2D g,NarrativeDocument.Unit selected){
            g.drawString(selected.group()+"  /  "+selected.name(),10,19);
            int y=40;
            if(kind.equals("talk")){
                for(var u:model.units())if(u.group().equals(selected.group()) && y<=getHeight()){
                    g.setColor(u==selected?values.getSelectionBackground():getForeground());g.drawString(u.name(),18,y);y+=18;
                }
            }else{
                for(var f:selected.fields())if(y<=getHeight()){
                    g.drawString(model.display(f).lines().findFirst().orElse(""),18,y);y+=19;
                }
            }
        }
    }
}
