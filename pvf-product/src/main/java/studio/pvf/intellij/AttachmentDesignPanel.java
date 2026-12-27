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
    private StaticAttachmentAsset attachment;
    private final JLabel linkTarget=new JLabel();
    private final List<JButton> lineButtons=new ArrayList<>();
    private final java.util.function.Supplier<String> nativeText;
    @FunctionalInterface interface NativeTextApply {
        void apply(long version,String originalRaw,String changedRaw) throws IOException;
    }
    private final NativeTextApply nativeApply;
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
    AttachmentDesignPanel(StaticAttachmentAsset asset,Apply apply){
        this(asset.path,apply);this.attachment=asset;
    }
    AttachmentDesignPanel(String path,Apply apply,java.util.function.Supplier<String> nativeText) {
        this(kind(path),path,apply,nativeText);
    }
    AttachmentDesignPanel(String kind,String path,Apply apply,java.util.function.Supplier<String> nativeText) {
        this(kind,path,apply,nativeText,null);
    }
    AttachmentDesignPanel(String kind,String path,Apply apply,java.util.function.Supplier<String> nativeText,NativeTextApply nativeApply) {
        super(kind,apply);
        this.nativeText=nativeText;
        this.nativeApply=nativeApply;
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
        },(r,c)->{
            if(id.equals("plain-text") && c==1)return value->model.editLineEnding(r,value);
            var type=model.rows().get(r).type();
            if(id.equals("xml") && c==1 && type==AttachmentDocument.Field.ATTRIBUTE)return value->model.editXmlName(r,value);
            return c==2 && (id.equals("xml") || type!=AttachmentDocument.Field.NODE)?value->model.edit(r,value):null;
        });
        if(id.equals("plain-text") && nativeApply!=null)installNativeLineEndingEditor();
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
                if(id.equals("rar")){
                    var actions=new JPanel(new FlowLayout(FlowLayout.CENTER,4,0));
                    var open=new JButton("查看与编辑成员");open.setName("rar-open-member");open.addActionListener(e->memberAction(false));
                    var replace=new JButton("导入成员文件…");replace.setName("rar-import-member");replace.addActionListener(e->memberAction(true));
                    actions.add(open);actions.add(replace);header.add(actions,BorderLayout.CENTER);
                }
                add(split(JSplitPane.HORIZONTAL_SPLIT,directory,fields,.28),BorderLayout.CENTER);
            }
            case "shortcut"->{
                var details=new JPanel(new BorderLayout(0,4));
                linkTarget.setBorder(BorderFactory.createTitledBorder("链接目标"));
                details.add(linkTarget,BorderLayout.NORTH);details.add(fields,BorderLayout.CENTER);
                add(details,BorderLayout.CENTER);
            }
            default->add(fields,BorderLayout.CENTER);
        }
    }

    private void memberAction(boolean importing){
        if(attachment==null||!isWritable()||!finishEditing())return;
        int selection=table.getSelectedRow();
        if(selection<0){message.setText("请先选择要打开的文件成员");return;}
        var snapshot=model;long stamp=version();String group=snapshot.rows().get(selection).group();
        int pos=-1;
        for(int i=0;i<snapshot.rows().size();i++){
            var row=snapshot.rows().get(i);
            if(row.group().equals(group)&&row.label().equals("成员内容")&&row.type()==AttachmentDocument.Field.METADATA){pos=i;break;}
        }
        if(pos<0){message.setText("请选择有独立内容的普通文件成员");return;}
        java.nio.file.Path file;
        if(importing){
            var choose=new JFileChooser();choose.setDialogTitle("选择此成员的新内容");
            if(choose.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;file=choose.getSelectedFile().toPath();
        }else file=null;
        int row=pos;message.setText(importing?"正在读取文件…":"正在展开并核对成员 CRC32…");
        new SwingWorker<byte[],Void>(){
            @Override protected byte[] doInBackground()throws Exception{
                if(file==null)return attachment.readMember(snapshot.source(),group);
                try(var input=java.nio.file.Files.newInputStream(file)){
                    byte[] bytes=input.readNBytes(64*1024*1024+1);
                    if(bytes.length>64*1024*1024)throw new IOException("文件超过 64 MiB 的交互编辑上限");return bytes;
                }
            }
            @Override protected void done(){
                try{
                    byte[] bytes=get();
                    if(snapshot!=model||version()!=stamp)throw new IOException("成员已变化，请重新选择");
                    byte[] next=importing?bytes:RarMemberDialog.edit(AttachmentDesignPanel.this,group,bytes,attachment.charset);
                    if(next!=null&&(importing||!java.util.Arrays.equals(bytes,next))){
                        var edit=snapshot.edit(row,java.util.HexFormat.of().formatHex(next));
                        applyDialogEdit(snapshot,stamp,edit);
                    }else message.setText(statusText());
                }catch(Exception failure){
                    Throwable reason=failure.getCause()==null?failure:failure.getCause();
                    message.setText(reason.getMessage());
                }
            }
        }.execute();
    }
    private static JSplitPane split(int type,JComponent left,JComponent right,double ratio){
        var split=new JSplitPane(type,left,right);split.setResizeWeight(ratio);split.setDividerLocation(ratio);return split;
    }

    private void installNativeLineEndingEditor() {
        var input=new JTextField();
        input.setToolTipText("LF、CRLF、CR；最后一行可输入「末行」以移除行尾");
        table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(input) {
            private long originalVersion;
            private int row;
            private String raw, initial;
            private boolean applying;
            @Override public java.awt.Component getTableCellEditorComponent(JTable host,Object value,boolean selected,int r,int c) {
                originalVersion=version();raw=nativeText.get();row=host.convertRowIndexToModel(r);initial=value.toString();
                return super.getTableCellEditorComponent(host,value,selected,r,c);
            }
            @Override public boolean stopCellEditing() {
                if(applying)return true;
                try {
                    String ending=getCellEditorValue().toString();
                    if(!initial.equals(ending)) {
                        if(!isWritable()||originalVersion!=version())throw new IOException("原始文本已变化，请重新选择行尾");
                        var changes=AttachmentDocument.parse("plain-text",raw).editLineEnding(row,ending);
                        applying=true;
                        nativeApply.apply(originalVersion,raw,changes.applyTo(raw));
                    }
                    return super.stopCellEditing();
                } catch(IOException invalid) {
                    message.setText(invalid.getMessage());return false;
                } finally {applying=false;}
            }
            @Override public void cancelCellEditing(){if(!applying)super.cancelCellEditing();}
        });
    }

    @Override String designTitle(){
        return switch(id){case "xml"->"XML 节点";case "rich-text"->"富文本文档";case "tool-config"->"工具配置";
            case "rar"->"RAR 成员目录";case "executable"->"PE 映像与节";case "shortcut"->"快捷方式属性";default->"纯文本文档";};
    }
    @Override AttachmentDocument parse(String text)throws IOException {
        var editing=AttachmentDocument.parse(id,text);
        if(attachment==null||text.equals(attachment.projection()))return editing;
        // Derived sizes, checksums and target properties must follow the unsaved edits as well.
        String actual=studio.pvf.workspace.StaticAttachmentCodec.decode(attachment.path,attachment.encoded(text),attachment.charset);
        var current=AttachmentDocument.parse(id,actual);
        if(current.rows().size()!=editing.rows().size())throw new IOException("附件字段布局发生变化");
        var rows=new ArrayList<AttachmentDocument.Row>();
        for(int i=0;i<editing.rows().size();i++){
            var row=editing.rows().get(i);var display=current.rows().get(i);
            rows.add(row.type()==AttachmentDocument.Field.NODE?new AttachmentDocument.Row(row.group(),display.label(),display.display(),row.start(),row.end(),row.type()):row);
        }
        return new AttachmentDocument(id,text,List.copyOf(rows),editing.rtfCharset());
    }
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
                if(id.equals("executable")&&(i==0||row.label().equals("节名称")))
                    references.addElement(new Jump(i==0?"映像元数据":row.group()+" · "+row.display(),i));
            }
        }else if(id.equals("shortcut")){
            String target=model==null?"":model.rows().stream().filter(row->row.label().equals("目标路径")||row.label().equals("本机目标路径")||row.label().equals("相对路径"))
                    .map(AttachmentDocument.Row::display).filter(s->!s.isEmpty()).findFirst().orElse("链接头未附带目标字符串");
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
                for(var row:model.rows().reversed())if(row.type()==AttachmentDocument.Field.RTF_HEX ||
                        row.type()==AttachmentDocument.Field.RTF_TEXT&&row.display().chars().anyMatch(ch->ch>=128)) {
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
            case "xml"->"双击元素名、属性名、属性值或正文编辑，左侧树定位元素";
            case "rich-text"->"文字代码页 "+model.rtfCharset().displayName();
            case "rar"->"选择文件成员可查看、改名或替换内容，保存时更新成员大小与 CRC32";
            case "executable"->"选择节可修改节名称，映像元数据包含版本及 COFF 时间戳";
            case "shortcut"->"目标路径同步写入本地链接信息与 Shell 项列表，文件时间使用 UTC";
            default->"双击正文或行尾编辑；行尾可输入 LF、CRLF、CR，末行可移除行尾";
        };
    }
}
