package studio.pvf.intellij;

import studio.pvf.preview.EmbeddedPvfImage;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import java.util.List;
import java.util.concurrent.CancellationException;

/** Paged, lazy byte editors. String decoding, IMG inflation and frame pixels run in workers. */
final class BinaryResourcePanel extends ResourceDesignPanel<BinaryResourceAsset.State> {
    private static final int PAGE=128;
    private final BinaryResourceAsset asset;
    private final Apply apply;
    private final Rows rows=new Rows();
    private final JTable grid;
    private final JLabel status=new JLabel(), summary=new JLabel();
    private final JTextField query=new JTextField(12), color=new JTextField("FFFFFFFF",8);
    private final JSpinner index;
    private final Canvas canvas=new Canvas();
    private final JCheckBox logical=new JCheckBox("逻辑画布",true);
    private record Slot(String display,String hex,int size,boolean decodable){}
    private final Map<Integer,Slot> captions=new HashMap<>();
    private BinaryResourceAsset.State state;
    private SwingWorker<?,?> pageJob,imageJob,searchJob;
    private int offset,loaded,frame,x,y;
    private long stamp;
    private boolean writable,committing;

    BinaryResourcePanel(BinaryResourceAsset asset,Apply apply){
        this.asset=asset;this.apply=apply;grid=new JTable(rows);setName("resource-design-"+asset.kind());
        setLayout(new BorderLayout(4,4));setBorder(BorderFactory.createEmptyBorder(6,6,6,6));
        index=new JSpinner(new SpinnerNumberModel(0,0,Math.max(0,entryCount()-1),1));index.setName("binary-slot-index");
        var top=new JPanel(new BorderLayout(4,2));top.add(summary,BorderLayout.NORTH);
        var nav=new JPanel(new FlowLayout(FlowLayout.LEADING,4,0));
        nav.add(new JLabel(asset.table==null?"帧号":"槽位编号"));nav.add(index);
        var jump=new JButton("定位");jump.addActionListener(e->jump((Integer)index.getValue()));nav.add(jump);
        var prev=new JButton("上一页");prev.addActionListener(e->jump(Math.max(0,offset-PAGE)));nav.add(prev);
        var next=new JButton("下一页");next.addActionListener(e->jump(Math.min(entryCount()-1,offset+PAGE)));nav.add(next);
        if(asset.table!=null){
            query.setName("string-table-search");nav.add(query);
            var find=new JButton("查找下一个");find.addActionListener(e->find());query.addActionListener(e->find());nav.add(find);
            var edit=new JButton("编辑全文");edit.addActionListener(e->editFullString());nav.add(edit);
        }
        top.add(nav,BorderLayout.CENTER);add(top,BorderLayout.NORTH);
        grid.setName("resource-values");grid.setFillsViewportHeight(true);grid.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        grid.getTableHeader().setReorderingAllowed(false);grid.setDefaultEditor(String.class,new Editor());
        var scroll=new JScrollPane(grid);
        if(asset.image==null)add(scroll,BorderLayout.CENTER);
        else{
            grid.setToolTipText("可更改链接帧号、颜色格式、裁剪尺寸和压缩。裁剪保留左上角，新增像素透明，降低色深会量化颜色。");
            var preview=new JPanel(new BorderLayout());canvas.setName("pvf-image-pixels");preview.add(canvas);
            var brush=new JPanel(new FlowLayout(FlowLayout.LEADING,4,0));
            logical.addActionListener(e->canvas.repaint());brush.add(logical);
            brush.add(new JLabel("ARGB"));color.setName("pvf-image-color");brush.add(color);
            var paint=new JButton("写入选中像素");paint.setName("pvf-image-paint");paint.addActionListener(e->paintPixel());brush.add(paint);
            preview.add(brush,BorderLayout.SOUTH);
            var split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,preview,scroll);split.setResizeWeight(.65);split.setDividerLocation(200);
            add(split,BorderLayout.CENTER);
            grid.getSelectionModel().addListSelectionListener(e->{if(!e.getValueIsAdjusting()&&grid.getSelectedRow()>=0)selectFrame(offset+grid.getSelectedRow());});
        }
        add(status,BorderLayout.SOUTH);
    }
    private int entryCount(){return asset.table==null?asset.image.size():asset.table.size();}
    @Override String designTitle(){return asset.table==null?"图像帧与像素":"共享字符串槽位";}
    @Override BinaryResourceAsset.State parse(String text)throws IOException{return asset.parse(text);}
    @Override void install(BinaryResourceAsset.State next,long version,boolean canWrite,String error){
        if(grid.isEditing()&&!committing&&(version!=stamp||!canWrite))grid.getCellEditor().cancelCellEditing();
        stamp=version;writable=next!=null&&canWrite;
        if(state!=next){state=next;loadPage(frame);}
        if(error!=null&&!error.isBlank())status.setText(error);
    }
    @Override boolean finishEditing(){return !grid.isEditing()||grid.getCellEditor().stopCellEditing();}
    @Override public void removeNotify(){
        cancel(pageJob);cancel(imageJob);cancel(searchJob);super.removeNotify();
    }
    @Override public void addNotify(){
        super.addNotify();if(state!=null)loadPage(frame);
    }
    private static void cancel(SwingWorker<?,?> job){if(job!=null)job.cancel(true);}
    void showStringSlot(int id) {
        if (asset.table != null) jump(id);
    }

    private void jump(int id) {
        if(id<0||id>=entryCount()||!finishEditing())return;
        offset=id/PAGE*PAGE;frame=id;index.setValue(id);loadPage(id);
    }
    private void loadPage(int select){
        cancel(pageJob);cancel(imageJob);
        int start=offset,n=Math.min(PAGE,entryCount()-start);
        var snapshot=state;
        captions.clear();loaded=0;rows.fireTableDataChanged();
        summary.setText((asset.image==null?"共享字符串 · 修改槽位会影响所有使用它的脚本":"IMG v"+asset.image.version()+" · 实体帧修改同时影响引用帧")
                +"   "+(n==0?"0":start+"–"+(start+n-1))+" / "+entryCount());
        if(snapshot==null||n<=0)return;
        if(asset.table==null){loaded=n;rows.fireTableDataChanged();selectRow(select);return;}
        pageJob=new SwingWorker<Map<Integer,Slot>,Void>(){
            @Override protected Map<Integer,Slot> doInBackground()throws Exception{
                var page=new HashMap<Integer,Slot>();
                for(int i=start;i<start+n&&!isCancelled();i++){
                    byte[] bytes=asset.slotBytes(snapshot,i);
                    String hex=HexFormat.ofDelimiter(" ").withUpperCase().formatHex(bytes);
                    try{
                        String caption=studio.pvf.workspace.TextCodec.decode(bytes,asset.charset);
                        page.put(i,new Slot(caption,hex,bytes.length,true));
                    }catch(java.nio.charset.CharacterCodingException invalid){
                        page.put(i,new Slot("（请在原始字节列查看或编辑）",hex,bytes.length,false));
                    }
                }
                return page;
            }
            @Override protected void done(){
                if(isCancelled()||state!=snapshot||offset!=start)return;
                try{captions.putAll(get());loaded=n;rows.fireTableDataChanged();selectRow(select);}
                catch(Exception error){failure(error);}
            }
        };pageJob.execute();
    }
    private void selectRow(int absolute){
        int r=absolute-offset;
        if(r>=0&&r<loaded){grid.setRowSelectionInterval(r,r);grid.scrollRectToVisible(grid.getCellRect(r,0,true));}
    }
    private void find(){
        cancel(searchJob);String needle=query.getText();if(needle.isEmpty()||state==null||entryCount()==0)return;
        var snapshot=state;int start=grid.getSelectedRow()<0?offset:offset+grid.getSelectedRow()+1;
        searchJob=new SwingWorker<Integer,Void>(){
            @Override protected Integer doInBackground(){
                for(int step=0;step<entryCount()&&!isCancelled();step++){
                    int id=(int)(((long)start+step)%entryCount());
                    try{if(asset.slotText(snapshot,id).contains(needle))return id;}catch(IOException ignored){}
                }return -1;
            }
            @Override protected void done(){
                if(isCancelled()||state!=snapshot)return;
                try{int id=get();if(id>=0)jump(id);else status.setText("未找到匹配的字符串");}catch(Exception error){failure(error);}
            }
        };searchJob.execute();
    }
    private void selectFrame(int id){
        cancel(imageJob);frame=id;index.setValue(id);
        canvas.image=null;canvas.repaint();var snapshot=state;
        if(snapshot==null)return;
        imageJob=new SwingWorker<BufferedImage,Void>(){
            @Override protected BufferedImage doInBackground()throws Exception {
                if(snapshot.pixels().isEmpty()&&snapshot.geometry().keySet().stream().noneMatch(k->k.axis()>=EmbeddedPvfImage.WIDTH_FIELD))
                    return asset.image.pixels(id);
                var updated=EmbeddedPvfImage.open(asset.image.render(snapshot.geometry(),snapshot.pixels()));
                return updated.pixels(id);
            }
            @Override protected void done(){
                if(isCancelled()||state!=snapshot||frame!=id)return;
                try{canvas.image=get();x=Math.min(x,canvas.image.getWidth()-1);y=Math.min(y,canvas.image.getHeight()-1);
                    canvas.repaint();sampleColor();}catch(Exception error){failure(error);}
            }
        };imageJob.execute();
    }
    private void sampleColor(){
        if(canvas.image==null)return;
        color.setText(String.format(Locale.ROOT,"%08X",canvas.image.getRGB(x,y)));
        status.setText("帧 "+frame+"   像素 ("+x+", "+y+")");
    }
    private void editFullString(){
        int row=grid.getSelectedRow();
        if(row<0||!writable||state==null||!finishEditing())return;
        int id=offset+row;
        var slot=captions.get(id);
        if(slot==null)return;
        String before=slot.decodable()?slot.display():"";var snapshot=state;long version=stamp;
        var input=new JTextArea(before,10,42);
        if(JOptionPane.showConfirmDialog(this,new JScrollPane(input),"编辑字符串 #"+id,
                JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION||before.equals(input.getText()))return;
        try{
            if(state!=snapshot||stamp!=version||!writable)throw new IOException("字节快照已更新，请重新选择槽位");
            apply.apply(version,asset.change(snapshot.text(),"S "+id,input.getText()));
        }catch(IOException error){failure(error);}
    }
    private void paintPixel(){
        if(state==null||canvas.image==null||!writable||!finishEditing())return;
        try{apply.apply(stamp,asset.change(state.text(),"P "+frame+" "+x+" "+y,color.getText().trim()));}
        catch(IOException error){failure(error);}
    }
    private void failure(Exception error){
        if(error instanceof CancellationException)return;
        Throwable cause=error.getCause();status.setText(cause==null?error.getMessage():cause.getMessage());
    }
    private final class Rows extends AbstractTableModel {
        private final String[] cols={"帧","颜色/链接","裁剪尺寸","偏移 X","偏移 Y","画布宽","画布高","压缩"};
        @Override public int getRowCount(){return loaded;}
        @Override public int getColumnCount(){return asset!=null&&asset.table!=null?4:cols.length;}
        @Override public String getColumnName(int c){return asset!=null&&asset.table!=null?List.of("编号","字符串","字节数","原始字节（十六进制）").get(c):cols[c];}
        @Override public Class<?> getColumnClass(int c){return String.class;}
        @Override public Object getValueAt(int r,int c){
            int id=offset+r;if(c==0)return Integer.toString(id);
            if(asset.table!=null){
                var slot=captions.get(id);
                if(slot==null)return "";
                return switch(c){case 1->slot.display();case 2->Integer.toString(slot.size());default->slot.hex();};
            }
            try{
                var f=asset.image.info(id,state.geometry());
                if(c==1)return f.target()>=0?"→ "+f.target():switch(f.type()){case 14->"ARGB1555";case 15->"ARGB4444";default->"BGRA8888";};
                if(f.target()>=0)return "—";
                if(c==2)return f.width()+" × "+f.height();
                if(c==7)return f.mode()==5?"原始":"zlib";
                return Integer.toString(switch(c){case 3->f.x();case 4->f.y();case 5->f.canvasWidth();default->f.canvasHeight();});
            }catch(IOException error){return error.getMessage();}
        }
        @Override public boolean isCellEditable(int row,int c){
            if(!writable||row>=loaded)return false;
            if(asset.table!=null){
                var slot=captions.get(offset+row);
                return slot!=null&&(c==3||c==1&&slot.decodable()&&!slot.display().contains("\n")&&!slot.display().contains("\r"));
            }
            try{return c==1 || (c>=2 && asset.image.info(offset+row).target()<0);}catch(IOException e){return false;}
        }
    }
    private final class Editor extends DefaultCellEditor {
        private long version;private BinaryResourceAsset.State snapshot;private String key,previous;private int frameId,column;
        Editor(){super(new JTextField());}
        @Override public Component getTableCellEditorComponent(JTable t,Object value,boolean selected,int r,int c){
            version=stamp;snapshot=state;previous=Objects.toString(value,"");int id=offset+r;frameId=id;column=c;
            key=asset.table!=null?(c==3?"B ":"S ")+id:"F "+id+" "+(c-3);
            return super.getTableCellEditorComponent(t,value,selected,r,c);
        }
        @Override public boolean stopCellEditing(){
            try{
                if(!writable||state!=snapshot||version!=stamp)throw new IOException("字节快照已更新，请重新选择字段");
                String value=getCellEditorValue().toString();
                if(!value.equals(previous)){committing=true;apply.apply(version,asset.image==null?asset.change(snapshot.text(),key,value):asset.changeFrame(snapshot,frameId,column,value));}
                return super.stopCellEditing();
            }catch(IOException error){failure(error);return false;}finally{committing=false;}
        }
    }
    private final class Canvas extends JPanel {
        BufferedImage image;
        Canvas(){setBackground(new Color(45,48,53));
            addMouseListener(new MouseAdapter(){@Override public void mousePressed(MouseEvent e){
                if(image==null)return;Rectangle box=boundsOfImage();if(!box.contains(e.getPoint()))return;
                x=(int)((long)(e.getX()-box.x)*image.getWidth()/box.width);
                y=(int)((long)(e.getY()-box.y)*image.getHeight()/box.height);sampleColor();repaint();
            }});
        }
        private Rectangle boundsOfImage(){
            return layoutFrame()[0];
        }
        private Rectangle[] layoutFrame(){
            int xx=0,yy=0,cw=image.getWidth(),ch=image.getHeight();
            if(logical.isSelected()&&state!=null)try{
                var info=asset.image.info(asset.image.resolve(frame,state.geometry()),state.geometry());
                xx=info.x();yy=info.y();cw=info.canvasWidth();ch=info.canvasHeight();
            }catch(IOException ignored){}
            int left=Math.min(0,xx),top=Math.min(0,yy),right=Math.max(cw,xx+image.getWidth()),bottom=Math.max(ch,yy+image.getHeight());
            double scale=Math.min((double)Math.max(1,getWidth()-16)/(right-left),(double)Math.max(1,getHeight()-16)/(bottom-top));
            int x0=(getWidth()-(int)((right-left)*scale))/2-(int)(left*scale);
            int y0=(getHeight()-(int)((bottom-top)*scale))/2-(int)(top*scale);
            return new Rectangle[]{new Rectangle(x0+(int)(xx*scale),y0+(int)(yy*scale),Math.max(1,(int)(image.getWidth()*scale)),Math.max(1,(int)(image.getHeight()*scale))),
                    new Rectangle(x0,y0,Math.max(1,(int)(cw*scale)),Math.max(1,(int)(ch*scale)))};
        }
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);if(image==null)return;
            var g=(Graphics2D)graphics.create();try{
                var rects=layoutFrame();var b=rects[0];var outline=rects[1];
                g.setColor(Color.DARK_GRAY);g.fill(outline);g.setColor(Color.WHITE);g.draw(outline);g.clip(b);
                for(int yy=b.y;yy<b.y+b.height;yy+=12)for(int xx=b.x;xx<b.x+b.width;xx+=12){
                    g.setColor((((xx-b.x)/12+(yy-b.y)/12)%2==0)?Color.GRAY:Color.LIGHT_GRAY);g.fillRect(xx,yy,12,12);
                }
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g.drawImage(image,b.x,b.y,b.width,b.height,null);g.setColor(Color.YELLOW);
                g.drawRect(b.x+(int)((long)x*b.width/image.getWidth()),b.y+(int)((long)y*b.height/image.getHeight()),
                        Math.max(1,b.width/image.getWidth()-1),Math.max(1,b.height/image.getHeight()-1));
            }finally{g.dispose();}
        }
    }
}
