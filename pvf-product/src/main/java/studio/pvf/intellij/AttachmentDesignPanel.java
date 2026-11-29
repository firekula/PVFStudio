package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import javax.swing.*;
import javax.swing.text.rtf.RTFEditorKit;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class AttachmentDesignPanel extends CatalogFieldsPanel<AttachmentDocument> {
    private final String id;
    private final JTable table;
    private final JTree nodes=new JTree();
    private final JTextPane page=new JTextPane();
    private final JLabel summary=new JLabel();
    private final DefaultListModel<Jump> references=new DefaultListModel<>();
    private final JList<Jump> referenceList=new JList<>(references);
    private final JLabel linkTarget=new JLabel();
    private final List<JButton> lineButtons=new ArrayList<>();
    private final java.util.function.Supplier<String> nativeText;
    private List<String> lineEndings=List.of();

    static String kind(String path) {
        String name=path.replace('\\','/').toLowerCase(Locale.ROOT);
        if(name.endsWith(".txt")||name.endsWith(".log"))return "plain-text";
        if(name.endsWith(".rtf"))return "rich-text";
        if(name.endsWith(".xml"))return "xml";
        if(name.endsWith(".rar"))return "rar";
        if(name.endsWith(".exe"))return "executable";
        if(name.endsWith(".lnk"))return "shortcut";
        return name.endsWith("/config.dat")&&name.contains("/animation/")?"tool-config":"";
    }

    AttachmentDesignPanel(String path,Apply apply) {
        this(path,apply,null);
    }
    AttachmentDesignPanel(String path,Apply apply,java.util.function.Supplier<String> nativeText) {
        this(kind(path),path,apply,nativeText);
    }
    AttachmentDesignPanel(String kind,String path,Apply apply,java.util.function.Supplier<String> nativeText) {
        super(kind,apply);
        this.nativeText=nativeText;
        id=kind;
        String[] columns=switch(id) {
            case "xml"->new String[]{"节点路径","节点字段","内容"};
            case "rich-text"->new String[]{"段落位置","文字或样式","内容"};
            case "tool-config"->new String[]{"分区","偏移","路径 / 十六进制字节"};
            case "rar"->new String[]{"成员","目录字段","值"};
            case "executable"->new String[]{"映像与节","PE 元数据","值"};
            case "shortcut"->new String[]{"区域","快捷方式字段","值"};
            default->new String[]{"行","行尾","正文"};
        };
        table=grid("resource-values",columns,()->id.equals("tool-config")?1:model.rows().size(),(r,c)->{
            var row=model.rows().get(r);
            if(id.equals("plain-text")&&c==1&&r<lineEndings.size())return lineEndings.get(r);
            return c==0?row.group():c==1?row.label():row.display();
        },(r,c)->c==2 && model.rows().get(r).type()!=AttachmentDocument.Field.NODE?value->model.edit(r,value):null);
        table.getColumnModel().getColumn(2).setPreferredWidth(230);
        var header=new JPanel(new BorderLayout());
        header.add(new JLabel(designTitle()),BorderLayout.WEST);
        header.add(summary,BorderLayout.EAST);
        add(header,BorderLayout.NORTH);
        var fields=new JScrollPane(table);
        switch(id) {
            case "xml"->{
                nodes.setName("xml-node-tree");nodes.setRootVisible(false);
                nodes.addTreeSelectionListener(e->{
                    if(nodes.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode node
                            && node.getUserObject() instanceof Jump jump && finishEditing()) {
                        table.setRowSelectionInterval(jump.row(),jump.row());
                        table.scrollRectToVisible(table.getCellRect(jump.row(),0,true));
                    }
                });
                add(split(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(nodes),fields,.26),BorderLayout.CENTER);
            }
            case "rich-text"->{
                page.setName("rtf-page-preview");page.setEditable(false);
                page.setBackground(new java.awt.Color(250,248,241));
                page.setForeground(new java.awt.Color(29,31,35));
                page.setMargin(new java.awt.Insets(6,8,6,8));
                var preview=new JScrollPane(page);preview.setBorder(BorderFactory.createTitledBorder("富文本版面"));
                add(split(JSplitPane.VERTICAL_SPLIT,preview,fields,.55),BorderLayout.CENTER);
            }
            case "plain-text"->{
                var actions=new JPanel(new FlowLayout(FlowLayout.CENTER,4,0));
                for(boolean insert:new boolean[]{true,false}) {
                    var button=new JButton(insert?"上方插入空行":"删除本行");
                    button.addActionListener(e->changeLine(insert));
                    actions.add(button);lineButtons.add(button);
                }
                header.add(actions,BorderLayout.CENTER);add(fields,BorderLayout.CENTER);
            }
            case "tool-config"->{
                var views=new JTabbedPane();views.setName("attachment-inspection-view");
                views.addTab("工具路径",fields);
                var raw=grid("resource-values",new String[]{"字节地址","字段","原始字节"},()->model.rows().size()-1,
                        (r,c)->{var data=model.rows().get(r+1);return c==0?"0x"+data.label():c==1?data.label():data.display();},
                        (r,c)->c==2?value->model.edit(r+1,value):null);
                var inspect=new JPanel(new BorderLayout());
                inspect.setName("resource-design-inspect");
                inspect.add(new JScrollPane(raw));views.addTab("结构待识别",inspect);
                add(views,BorderLayout.CENTER);
            }
            case "rar","executable"->{
                referenceList.setName(id.equals("rar")?"rar-member-directory":"pe-section-directory");
                referenceList.addListSelectionListener(e->{
                    Jump selected=referenceList.getSelectedValue();
                    if(!e.getValueIsAdjusting()&&selected!=null&&finishEditing()) {
                        table.setRowSelectionInterval(selected.row(),selected.row());
                        table.scrollRectToVisible(table.getCellRect(selected.row(),2,true));
                    }
                });
                var directory=new JScrollPane(referenceList);
                directory.setBorder(BorderFactory.createTitledBorder(id.equals("rar")?"压缩成员":"映像与节目录"));
                add(split(JSplitPane.HORIZONTAL_SPLIT,directory,fields,.28),BorderLayout.CENTER);
            }
            case "shortcut"->{
                var details=new JPanel(new BorderLayout(0,4));
                linkTarget.setBorder(BorderFactory.createTitledBorder("原始目标信息"));
                details.add(linkTarget,BorderLayout.NORTH);details.add(fields,BorderLayout.CENTER);
                add(details,BorderLayout.CENTER);
            }
            default->add(fields,BorderLayout.CENTER);
        }
    }

    private static JSplitPane split(int type,JComponent left,JComponent right,double ratio){
        var split=new JSplitPane(type,left,right);split.setResizeWeight(ratio);split.setDividerLocation(ratio);return split;
    }

    @Override String designTitle(){
        return switch(id){case "xml"->"XML 节点";case "rich-text"->"富文本文档";case "tool-config"->"工具配置";
            case "rar"->"RAR 成员目录";case "executable"->"PE 映像与节";case "shortcut"->"快捷方式属性";default->"纯文本文档";};
    }
    @Override AttachmentDocument parse(String text)throws IOException {return AttachmentDocument.parse(id,text);}
    private record Jump(String title,int row){ @Override public String toString(){return title;} }

    @Override protected void modelChanged() {
        if(id.equals("plain-text")&&model!=null&&nativeText!=null){
            var endings=new ArrayList<String>();
            java.util.regex.Matcher matches=java.util.regex.Pattern.compile("\\r\\n|\\r|\\n").matcher(nativeText.get());
            while(matches.find())endings.add(switch(matches.group()){case "\r\n"->"CRLF";case "\r"->"CR";default->"LF";});
            lineEndings=List.copyOf(endings);
        }
        for(var button:lineButtons)button.setEnabled(isWritable());
        summary.setText(model==null?"":model.rows().size()+(id.equals("plain-text")?" 行":" 项"));
        if(id.equals("rar")||id.equals("executable")){
            references.clear();
            if(model!=null)for(int i=0;i<model.rows().size();i++){
                var row=model.rows().get(i);
                if(id.equals("rar")&&row.label().equals("成员名"))references.addElement(new Jump(row.display(),i));
                if(id.equals("executable")&&(i==0||row.group().startsWith("节 ")))
                    references.addElement(new Jump(i==0?"映像元数据":row.group()+" · "+row.label(),i));
            }
        }else if(id.equals("shortcut")){
            String target=model==null?"":model.rows().stream().filter(row->row.label().equals("相对路径")||row.label().equals("说明"))
                    .map(AttachmentDocument.Row::display).findFirst().orElse("链接头未附带目标字符串");
            linkTarget.setText(target);linkTarget.setToolTipText(target);
        }
        if(id.equals("xml")) {
            var root=new DefaultMutableTreeNode();var depth=new ArrayList<DefaultMutableTreeNode>();depth.add(root);
            if(model!=null)for(int i=0;i<model.rows().size();i++) {
                var row=model.rows().get(i);
                if(row.type()!=AttachmentDocument.Field.NODE)continue;
                int indent=row.group().split("/").length;
                while(depth.size()>indent)depth.removeLast();
                var node=new DefaultMutableTreeNode(new Jump(row.display(),i));
                depth.getLast().add(node);depth.add(node);
            }
            nodes.setModel(new DefaultTreeModel(root));
            for(int i=0;i<nodes.getRowCount();i++)nodes.expandRow(i);
        } else if(id.equals("rich-text")) {
            var kit=new RTFEditorKit();var doc=kit.createDefaultDocument();
            if(model!=null)try {
                // Native hex escapes can use CP949/Big5. Supply Unicode equivalents to the Swing renderer.
                StringBuilder preview=new StringBuilder(model.source());
                for(var row:model.rows().reversed())if(row.type()==AttachmentDocument.Field.RTF_HEX) {
                    StringBuilder chars=new StringBuilder("{\\uc1 ");
                    row.display().chars().forEach(c->chars.append("\\u").append((short)c).append('?'));
                    preview.replace(row.start(),row.end(),chars.append('}').toString());
                }
                kit.read(new ByteArrayInputStream(preview.toString().getBytes(StandardCharsets.ISO_8859_1)),doc,0);
            } catch(Exception failure){page.setToolTipText(failure.getMessage());}
            page.setDocument(doc);page.setCaretPosition(0);
        }
    }
    private void changeLine(boolean insert) {
        if(!finishEditing()||model==null||!isWritable())return;
        int selected=table.getSelectedRow();
        if(selected<0)selected=0;
        var row=model.rows().get(selected);String source=model.source();
        int start=row.start(),end=start;String replacement="";
        if(insert)replacement=source.contains("\r\n")?"\r\n":source.contains("\r")?"\r":"\n";
        else {
            end=selected+1<model.rows().size()?model.rows().get(selected+1).start():source.length();
            if(end==row.end()&&selected>0)start=model.rows().get(selected-1).end();
        }
        try {
            applyDialogEdit(model,version(),new ScriptEdit(insert?"插入空行":"删除文本行",source,
                    List.of(new ScriptEdit.Replacement(start,end,source.substring(start,end),replacement))));
        }catch(IOException failure){message.setText(failure.getMessage());}
    }
    @Override protected String statusText(){
        return switch(id) {
            case "tool-config"->"路径占前 257 字节，其他字段按原始偏移写回";
            case "xml"->"选择左侧节点定位属性与文字";
            case "rich-text"->"文字代码页 "+model.rtfCharset().displayName();
            case "rar"->"编辑成员名会更新目录头及 CRC；压缩内容保留原字节";
            case "executable"->"映像版本来自 PE 可选头；节数据按原样保留";
            case "shortcut"->"显示字段来自 Shell Link 头；目标路径以原始值显示";
            default->"双击正文编辑所选行";
        };
    }
}
