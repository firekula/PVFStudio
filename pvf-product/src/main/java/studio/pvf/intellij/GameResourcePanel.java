package studio.pvf.intellij;

import studio.pvf.preview.AnimationLayer;
import studio.pvf.preview.GamePreview;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import static studio.pvf.intellij.GameResources.*;

/** Browse the actual painted layers or the full set of referenced files. All jumps use PVF identities. */
final class GameResourcePanel extends JPanel implements AutoCloseable {
    private static final int LINK=76;
    private final Consumer<AnimationLayer> jump;
    private final Consumer<String> open;
    private final JToggleButton layers=tab("当前画面","game-resource-layers"),
            files=tab("关联文件","game-resource-files"),tips=tab("提示","game-resource-notes");
    private final JPanel body=new JPanel(new CardLayout());
    private final JLabel hint=new JLabel(),empty=new JLabel("",SwingConstants.CENTER);
    private final JTextArea warnings=paragraph(),imagePath=paragraph();
    private final JLabel enlarged=new JLabel("",SwingConstants.CENTER);
    private final Rows rows=new Rows();
    private final JList<Row> list=new JList<>(rows){
        @Override public String getToolTipText(MouseEvent event){
            int i=hit(event.getPoint());if(i<0)return null;
            var row=rows.getElementAt(i);
            if(ownerAt(row,event.getPoint()))return "打开 "+row.target.owner();
            var thumb=images.get(row.target);
            String note=thumb==null?"":thumb.message();
            return row.target.path()+(note.isBlank()?"":"   ·   "+note);
        }
    };
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{
        var t=new Thread(r,"pvf-resource-thumbnails");t.setDaemon(true);return t;
    });
    private final Map<Target,Thumbnail> images=new LinkedHashMap<>(128,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<Target,Thumbnail> eldest){return size()>128;}
    };
    private volatile long revision;
    private boolean busy,inspecting;
    private int hover=-1;
    private GameResources data;
    private GamePreview.Rendered frame;
    private String source="";

    record Row(Target target,GamePreview.Draw draw,int count){
        AnimationLayer layer(){return draw==null?null:draw.layer();}
    }
    private record SourceFrame(String path,int frame,String image,int sprite,String label){}

    /** Repeated particles share one editable source frame. Keep separate variants and poses distinct. */
    static List<Row> visibleLayers(GamePreview.Rendered frame,Map<String,Target> parts){
        var rows=new LinkedHashMap<SourceFrame,Row>();
        for(var draw:frame.draws()){
            var layer=draw.layer();
            if(layer==null)continue;
            var sprite=draw.prepared().source();
            var key=new SourceFrame(layer.path(),layer.frameIndex(),sprite.img(),sprite.requestedFrame(),draw.label());
            var prior=rows.get(key);
            if(prior!=null){
                rows.put(key,new Row(prior.target(),prior.draw(),prior.count()+1));
            }else{
                var part=parts.get(layer.key());
                if(part==null)part=new Target(layer.label(),layer.path(),"",null,List.of(),-1);
                rows.put(key,new Row(part,draw,1));
            }
        }
        return List.copyOf(rows.values());
    }
    private static final class Rows extends AbstractListModel<Row>{
        List<Row> items=List.of();
        public int getSize(){return items.size();}
        public Row getElementAt(int i){return items.get(i);}
        void replace(List<Row> next){
            int before=items.size(),after=next.size();
            items=next;
            if(before>after)fireIntervalRemoved(this,after,before-1);
            if(before<after)fireIntervalAdded(this,before,after-1);
            if(Math.min(before,after)>0)fireContentsChanged(this,0,Math.min(before,after)-1);
        }
    }

    GameResourcePanel(Runnable freeze,Consumer<AnimationLayer> jump,Consumer<String> open){
        super(new BorderLayout(0,6));this.jump=jump;this.open=open;
        setName("game-resource-details");
        setBorder(BorderFactory.createEmptyBorder(8,9,8,9));
        var bar=new JPanel(new GridLayout(1,3,4,0));
        var group=new ButtonGroup();
        for(var button:List.of(layers,files,tips)){
            group.add(button);bar.add(button);
            button.addActionListener(e->{inspecting=false;refresh();if(rows.getSize()>0)list.ensureIndexIsVisible(0);});
        }
        layers.setSelected(true);
        list.setName("game-resource-list");list.setCellRenderer(new Renderer());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFixedCellHeight(82);list.setFixedCellWidth(160);list.setBackground(EditorStyle.surface());
        ToolTipManager.sharedInstance().registerComponent(list);
        var mouse=new MouseAdapter(){
            @Override public void mouseExited(MouseEvent e){hover=-1;list.repaint();}
            @Override public void mousePressed(MouseEvent e){
                if(layers.isSelected()&&SwingUtilities.isLeftMouseButton(e)&&hit(e.getPoint())>=0)freeze.run();
            }
            @Override public void mouseMoved(MouseEvent e){
                int i=hit(e.getPoint());
                if(i==hover)return;
                hover=i;list.setCursor(Cursor.getPredefinedCursor(i<0?Cursor.DEFAULT_CURSOR:Cursor.HAND_CURSOR));list.repaint();
            }
            @Override public void mouseClicked(MouseEvent e){
                if(!SwingUtilities.isLeftMouseButton(e)||e.getClickCount()!=1)return;
                int i=hit(e.getPoint());
                if(i>=0)activate(i,ownerAt(rows.getElementAt(i),e.getPoint()));
            }
        };
        list.addMouseListener(mouse);list.addMouseMotionListener(mouse);
        list.registerKeyboardAction(e->activate(list.getSelectedIndex(),false),KeyStroke.getKeyStroke("ENTER"),WHEN_FOCUSED);
        list.registerKeyboardAction(e->activate(list.getSelectedIndex(),true),KeyStroke.getKeyStroke("shift ENTER"),WHEN_FOCUSED);
        var scroll=pane(list);
        scroll.getViewport().addChangeListener(e->loadVisible());
        addHierarchyListener(e->{if((e.getChangeFlags()&HierarchyEvent.SHOWING_CHANGED)!=0&&isShowing())refresh();});
        var image=new JPanel(new BorderLayout(0,8));
        var back=new JButton("返回关联文件",EditorStyle.symbol("back"));EditorStyle.button(back,EditorStyle.Tone.QUIET);
        back.setName("game-resource-back");back.addActionListener(e->{inspecting=false;refresh();});
        enlarged.setName("game-resource-image");image.add(back,BorderLayout.NORTH);image.add(enlarged);image.add(imagePath,BorderLayout.SOUTH);
        body.add(scroll,"list");body.add(empty,"empty");body.add(pane(warnings),"notes");body.add(image,"image");
        hint.setForeground(EditorStyle.muted());hint.setFont(hint.getFont().deriveFont(12f));
        hint.setName("game-resource-hint");hint.putClientProperty("html.disable",true);
        empty.setForeground(EditorStyle.muted());empty.putClientProperty("html.disable",true);
        add(bar,BorderLayout.NORTH);add(body);add(hint,BorderLayout.SOUTH);
    }
    private static JTextArea paragraph(){
        var text=new JTextArea();text.setEditable(false);text.setLineWrap(true);text.setWrapStyleWord(true);
        text.setBorder(BorderFactory.createEmptyBorder(9,10,9,10));text.setForeground(EditorStyle.ink());
        text.setFont(UIManager.getFont("Label.font"));return text;
    }
    private static JScrollPane pane(JComponent c){
        var pane=new JScrollPane(c,ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        pane.setBorder(null);pane.getVerticalScrollBar().setUnitIncrement(22);return pane;
    }
    private static JToggleButton tab(String title,String name){
        var b=new JToggleButton(title);b.setName(name);EditorStyle.button(b,EditorStyle.Tone.QUIET);
        b.setBorder(BorderFactory.createEmptyBorder(6,3,6,3));return b;
    }
    private void showPage(String page,String message){
        ((CardLayout)body.getLayout()).show(body,page);hint.setText(message);hint.setToolTipText(message);
    }
    void clear(String message){
        revision++;data=null;frame=null;busy=false;inspecting=false;hover=-1;
        list.setCursor(Cursor.getDefaultCursor());
        rows.replace(List.of());images.clear();enlarged.setIcon(null);
        empty.setText(message);showPage("empty","");
    }
    void install(String path,GameResources resources,GamePreview.Rendered current){
        boolean changed=!source.equals(path);
        source=path;data=resources;frame=current;
        if(changed)layers.setSelected(true);
        if(current==null&&layers.isSelected())files.setSelected(true);
        if(isShowing())refresh();
    }
    void frame(GamePreview.Rendered value){
        frame=value;
        if(data!=null&&isShowing()&&layers.isSelected())refresh();
    }
    void returnToLayer(String key){
        layers.setSelected(true);refresh();
        for(int i=0;i<rows.getSize();i++){
            var layer=rows.getElementAt(i).layer();
            if(layer!=null&&layer.key().equals(key)){list.setSelectedIndex(i);list.ensureIndexIsVisible(i);return;}
        }
    }
    private void refresh(){
        if(data==null||inspecting)return;
        if(tips.isSelected()){
            var notes=new LinkedHashSet<>(data.notes());
            if(frame!=null)notes.addAll(frame.warnings());
            String text=String.join("\n\n",notes);
            warnings.setText(text.isBlank()?"当前组合没有资源提示。":text);
            warnings.setCaretPosition(0);
            showPage("notes","属性为配置值，随机品级和角色加成由游戏计算。");return;
        }
        boolean live=layers.isSelected();
        List<Row> next=live?(frame==null?List.of():visibleLayers(frame,data.parts()))
                :data.files().stream().map(t->new Row(t,null,1)).toList();
        rows.replace(next);
        if(next.isEmpty()){
            empty.setText(live?"此刻没有可见图层，可查看关联文件":"没有可用的关联文件");
            showPage("empty","资源缺失原因可在「提示」中查看");return;
        }
        String message=live?next.size()+" 个图层   ·   点击定位当前帧":next.size()+" 个引用   ·   点击打开文件或预览图片";
        showPage("list",message);
        if(!live)loadVisible();
    }
    private void loadVisible(){
        if(data==null||busy||!isShowing()||!files.isSelected()||inspecting||!list.isShowing())return;
        int start=Math.max(0,list.getFirstVisibleIndex()),end=Math.min(rows.getSize(),Math.max(start+8,list.getLastVisibleIndex()+2));
        var batch=new ArrayList<Target>();
        for(int i=start;i<end&&batch.size()<16;i++){
            Row row=rows.getElementAt(i);
            if(row.draw==null&&!images.containsKey(row.target))batch.add(row.target);
        }
        if(batch.isEmpty())return;
        busy=true;long ticket=revision;var snapshot=data;
        worker.execute(()->{
            var loaded=new HashMap<Target,Thumbnail>();
            for(var target:batch){
                if(ticket!=revision)return;
                loaded.put(target,snapshot.thumbnail(target));
            }
            SwingUtilities.invokeLater(()->{
                if(ticket!=revision)return;
                busy=false;images.putAll(loaded);list.repaint();loadVisible();
            });
        });
    }
    private int hit(Point p){
        int i=list.locationToIndex(p);
        return i>=0&&list.getCellBounds(i,i).contains(p)?i:-1;
    }
    private boolean ownerAt(Row row,Point p){return !row.target.owner().isEmpty()&&p.x>=list.getWidth()-LINK;}
    private void activate(int i,boolean owner){
        if(data==null||i<0||i>=rows.getSize())return;
        var row=rows.getElementAt(i);
        if(owner){
            if(!row.target.owner().isBlank())open.accept(row.target.owner());
        }else if(row.layer()!=null)jump.accept(row.layer());
        else if(row.target.image())inspect(row.target);
        else open.accept(row.target.path());
    }
    private void inspect(Target target){
        inspecting=true;long ticket=revision;
        var snapshot=data;
        imagePath.setText(target.path()+"  #"+target.imageIndex());
        enlarged.setText("正在读取原图…");enlarged.setIcon(null);
        showPage("image","客户端贴图  ·  只读预览");
        int size=Math.clamp(Math.min(body.getWidth()-24,body.getHeight()-150),60,280);
        worker.execute(()->{
            try{
                if(snapshot.sprites()==null)throw new java.io.IOException("请先选择贴图目录");
                var sprite=snapshot.sprites().sprite(target.path(),target.imageIndex());
                var icon=ContentImages.thumbnail(sprite.image(),size);
                String caption=sprite.img()+"  #"+sprite.requestedFrame()+"\n"+sprite.image().getWidth()+" × "+sprite.image().getHeight()
                        +"    "+sprite.pack().getFileName();
                SwingUtilities.invokeLater(()->{
                    if(ticket!=revision||!inspecting)return;
                    imagePath.setText(caption);enlarged.setText("");enlarged.setIcon(icon);
                });
            }catch(Exception unavailable){
                SwingUtilities.invokeLater(()->{
                    if(ticket!=revision||!inspecting)return;
                    enlarged.setText("图片不可用");imagePath.append("\n"+unavailable.getMessage());
                });
            }
        });
    }
    @Override public void close(){
        clear("");worker.shutdown();ToolTipManager.sharedInstance().unregisterComponent(list);
    }

    private final class Renderer extends JPanel implements ListCellRenderer<Row>{
        private final JLabel title=label(),path=label(),detail=label(),link=label();
        private final Picture picture=new Picture();
        Renderer(){
            super(new BorderLayout(9,0));
            setBorder(BorderFactory.createEmptyBorder(6,6,6,6));
            var text=new JPanel(new GridLayout(3,1));text.setOpaque(false);
            title.setFont(title.getFont().deriveFont(Font.BOLD,14f));detail.setFont(detail.getFont().deriveFont(12f));
            path.setFont(path.getFont().deriveFont(12f));path.setForeground(EditorStyle.muted());
            text.add(title);text.add(path);text.add(detail);
            link.setForeground(EditorStyle.jade());link.setHorizontalAlignment(SwingConstants.CENTER);
            link.setPreferredSize(new Dimension(LINK-7,24));picture.setPreferredSize(new Dimension(64,64));
            add(picture,BorderLayout.WEST);add(text);add(link,BorderLayout.EAST);
        }
        private JLabel label(){var l=new JLabel();l.putClientProperty("html.disable",true);return l;}
        @Override public Component getListCellRendererComponent(JList<? extends Row> owner,Row row,int i,boolean selected,boolean focused){
            var value=row.target;var layer=row.layer();var thumb=images.get(value);
            picture.row=row;
            String label=layer==null?value.label():row.count()>1?row.draw.label():layer.label();
            title.setText(label+"   "+value.filename());
            title.setForeground(hover==i?EditorStyle.jade():EditorStyle.ink());path.setText(value.path());
            String caption=value.parameters();
            if(layer!=null)caption="第 "+(layer.frameIndex()+1)+" 帧"+(caption.isEmpty()?"":"   ·   "+caption);
            if(row.count()>1)caption+="   ·   重复 "+row.count()+" 次";
            if(layer==null&&thumb!=null&&thumb.icon()==null)caption=thumb.message();
            detail.setText(caption.isEmpty()?"打开来源文件":caption);
            detail.setForeground(layer!=null?EditorStyle.jade():EditorStyle.muted());
            link.setVisible(!value.owner().isEmpty());
            link.setText(value.owner().endsWith(".chr")?"职业 ↗":"装备 ↗");
            setBackground(selected?EditorStyle.selected():i==hover?EditorStyle.raised():EditorStyle.surface());
            return this;
        }
    }
    private final class Picture extends JComponent{
        Row row;
        @Override protected void paintComponent(Graphics graphics){
            var g=(Graphics2D)graphics.create();
            try{
                int w=getWidth(),h=getHeight();
                g.setColor(new Color(14,25,37));g.fillRoundRect(0,0,w,h,10,10);
                if(row.draw!=null){
                    var sprite=row.draw.prepared();
                    if((long)sprite.image().getWidth()*sprite.image().getHeight()<=4096&&ContentImages.transparent(sprite.image())){
                        g.setColor(new Color(170,188,203));g.setFont(g.getFont().deriveFont(12f));
                        g.drawString("透明帧",(w-g.getFontMetrics().stringWidth("透明帧"))/2,h/2+5);
                        return;
                    }
                    var bounds=sprite.bounds(row.draw.mirrored());
                    double scale=Math.min(4,Math.min((w-6)/Math.max(1,bounds.getWidth()),(h-6)/Math.max(1,bounds.getHeight())));
                    sprite.paint(g,w*.5-bounds.getCenterX()*scale,h*.5-bounds.getCenterY()*scale,scale,row.draw.mirrored(),1);
                }else{
                    var thumb=images.get(row.target);
                    var icon=thumb==null?null:thumb.icon();
                    if(icon!=null)icon.paintIcon(this,g,(w-icon.getIconWidth())/2,(h-icon.getIconHeight())/2);
                    else{
                        String text=thumb==null?"…":thumb.message().equals("无可见图像")?"透明帧":StudioContents.extension(row.target.path());
                        g.setColor(new Color(170,188,203));g.drawString(text,(w-g.getFontMetrics().stringWidth(text))/2,h/2+5);
                    }
                }
            }finally{g.dispose();}
        }
    }
}
