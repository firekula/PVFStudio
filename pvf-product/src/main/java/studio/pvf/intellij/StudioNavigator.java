package studio.pvf.intellij;

import studio.pvf.preview.GameScript;
import studio.pvf.preview.NpkResources;
import javax.swing.*;
import javax.swing.event.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.*;
import static studio.pvf.intellij.StudioContents.*;

/** Content browsing is secondary to the real PVF path and doesn't replace the file tree. */
final class StudioNavigator extends JPanel implements AutoCloseable {
    private final Consumer<String> open;
    private final Consumer<Map<Kind,Integer>> totals;
    private final JPanel cards=new JPanel(new CardLayout());
    private final JToggleButton content=tab("内容","studio-content","grid"),files=tab("文件","studio-files","folder");
    private final JTextField search=new JTextField(){
        @Override protected void paintComponent(Graphics g){
            super.paintComponent(g);
            if(getText().isEmpty()){
                var fm=g.getFontMetrics(getFont());g.setColor(EditorStyle.muted());
                g.drawString("名称、编号或路径",4,(getHeight()-fm.getHeight())/2+fm.getAscent());
            }
        }
    };
    private final JButton clear=new JButton();
    private final JButton chooseArt=new JButton("选择贴图目录");
    private final JLabel note=new JLabel("打开 PVF 后可按类别浏览");
    private record Category(Kind kind,int count){
        @Override public String toString(){return (kind==null?"全部内容":kind.title)+"   ·   "+count;}
    }
    private final JComboBox<Category> categories=new JComboBox<>();
    private final JList<String> list=new JList<>(){
        @Override public String getToolTipText(MouseEvent e){
            int i=hit(e.getPoint());
            if(i<0)return null;
            var path=getModel().getElementAt(i);
            return NavigationGameTooltip.supported(path)?null:path;
        }
    };
    private final Map<String,Icon> images=new LinkedHashMap<>(256,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,Icon> eldest){return size()>256;}
    };
    private record Document(String name,String alternate,Icon image,Color nameColor){}
    private final Map<String,Document> documents=new HashMap<>();
    private NpkResources resources;
    private boolean updatingCategories;
    private Runnable activeUpdated=()->{};
    private Consumer<Map<Kind,Icon>> artworkChanged=icons->{};
    private final Map<Kind,Icon> artwork=new EnumMap<>(Kind.class);
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"pvf-content-library");t.setDaemon(true);return t;
    });
    private final javax.swing.Timer refresh=new javax.swing.Timer(155,e->rebuild(true));
    private final Map<Kind,List<String>> groups=new EnumMap<>(Kind.class);
    private final Set<String> resolved=new HashSet<>();
    private final Deque<String> scan=new ArrayDeque<>();
    private final LinkedHashSet<String> wanted=new LinkedHashSet<>();
    private Map<String,Item> items=Map.of();
    private Set<String> drafts=Set.of(),unsaved=Set.of();
    private volatile long revision;
    private GameScript.Lookup lookup;
    private String active="",query="";
    private Kind filter;
    private boolean reading,loading;
    private int hover=-1;
    private long renderedAt;
    StudioNavigator(JPanel tree, Consumer<String> open, Consumer<Map<Kind,Integer>> totals){
        super(new BorderLayout());this.open=open;this.totals=totals;
        setName("studio-navigation");setMinimumSize(new Dimension(198,180));setBackground(EditorStyle.rail());
        var tabs=new JPanel(new GridLayout(1,2,5,0));tabs.setOpaque(false);
        var group=new ButtonGroup();group.add(content);group.add(files);content.setSelected(true);
        content.addActionListener(e->{
            var current=item(active);
            if(current!=null&&filter!=null&&current.kind()!=filter&&query.isEmpty())browse(current.kind());
            else showContent(true);
        });
        files.addActionListener(e->showContent(false));
        tabs.add(content);tabs.add(files);tabs.setBorder(BorderFactory.createEmptyBorder(10,11,9,11));add(tabs,BorderLayout.NORTH);
        var body=new JPanel(new BorderLayout(0,7));body.setOpaque(false);
        body.setBorder(BorderFactory.createEmptyBorder(0,9,9,9));
        var tools=new JPanel(new BorderLayout(0,5));tools.setOpaque(false);
        var field=new JPanel(new BorderLayout(4,0));field.setBackground(EditorStyle.surface());
        field.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(EditorStyle.border(),1,true),
                BorderFactory.createEmptyBorder(1,8,1,4)));
        search.setName("studio-search");search.setBorder(BorderFactory.createEmptyBorder(4,3,4,0));
        search.setOpaque(false);search.setForeground(EditorStyle.ink());search.setPreferredSize(new Dimension(125,31));
        search.setToolTipText("按名称、编号或路径搜索，回车打开第一项，Esc 清空");
        refresh.setRepeats(false);
        search.getDocument().addDocumentListener(new DocumentListener(){
            public void insertUpdate(DocumentEvent e){change();}
            public void removeUpdate(DocumentEvent e){change();}
            public void changedUpdate(DocumentEvent e){change();}
            private void change(){clear.setVisible(!search.getText().isEmpty());refresh.restart();}
        });
        search.addActionListener(e->{refresh.stop();rebuild(true);activate(firstFile());});
        search.registerKeyboardAction(e->{if(!search.getText().isEmpty())search.setText("");else browse(null);},KeyStroke.getKeyStroke("ESCAPE"),WHEN_FOCUSED);
        search.registerKeyboardAction(e->{list.requestFocusInWindow();list.setSelectedIndex(firstFile());},KeyStroke.getKeyStroke("DOWN"),WHEN_FOCUSED);
        var glass=new JLabel(EditorStyle.symbol("search"));glass.setForeground(EditorStyle.muted());field.add(glass,BorderLayout.WEST);
        EditorStyle.button(clear,EditorStyle.Tone.QUIET);clear.setIcon(EditorStyle.symbol("close"));clear.setToolTipText("清空搜索");
        clear.setVisible(false);clear.addActionListener(e->{search.setText("");search.requestFocusInWindow();});
        clear.setBorder(BorderFactory.createEmptyBorder(3,3,3,3));
        field.add(search);field.add(clear,BorderLayout.EAST);tools.add(field);
        categories.setName("studio-category");
        categories.setMaximumRowCount(15);categories.setToolTipText("按资源分类浏览，数字表示包内该分类的条目总数");
        categories.addActionListener(e->{
            if(updatingCategories||!(categories.getSelectedItem() instanceof Category value))return;
            filter=value.kind();refresh.stop();rebuild(true);
        });
        tools.add(categories,BorderLayout.SOUTH);body.add(tools,BorderLayout.NORTH);
        list.setFixedCellHeight(55);
        list.setName("studio-content-list");list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new Renderer());list.setBackground(EditorStyle.rail());list.setFixedCellWidth(165);
        list.setBorder(null);ToolTipManager.sharedInstance().registerComponent(list);
        list.registerKeyboardAction(e->activate(list.getSelectedIndex()),KeyStroke.getKeyStroke("ENTER"),WHEN_FOCUSED);
        var mouse=new MouseAdapter(){
            @Override public void mouseClicked(MouseEvent e){if(SwingUtilities.isLeftMouseButton(e)&&e.getClickCount()==1)activate(hit(e.getPoint()));}
            @Override public void mouseExited(MouseEvent e){highlight(-1);}
            @Override public void mouseMoved(MouseEvent e){highlight(hit(e.getPoint()));}
        };
        list.addMouseListener(mouse);list.addMouseMotionListener(mouse);
        var scroll=new JScrollPane(list,JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(null);scroll.getViewport().setBackground(getBackground());
        scroll.getViewport().addChangeListener(e->loadVisible());
        body.add(scroll);
        note.setForeground(EditorStyle.muted());note.setBorder(BorderFactory.createEmptyBorder(3,6,2,0));
        var footer=new JPanel(new BorderLayout(0,5));footer.setOpaque(false);
        chooseArt.setName("studio-select-art");chooseArt.setIcon(EditorStyle.symbol("folder"));
        chooseArt.setToolTipText("选择这个 PVF 对应的客户端、ImagePacks2 或 Sprite 目录");
        EditorStyle.button(chooseArt,EditorStyle.Tone.NORMAL);chooseArt.setVisible(false);
        footer.add(note);footer.add(chooseArt,BorderLayout.SOUTH);body.add(footer,BorderLayout.SOUTH);
        cards.add(body,"content");cards.add(tree,"files");add(cards);
    }
    private JToggleButton tab(String title,String name,String icon){
        var b=new JToggleButton(title);b.setName(name);b.setIcon(EditorStyle.symbol(icon));EditorStyle.button(b,EditorStyle.Tone.QUIET);
        b.setFont(b.getFont().deriveFont(Font.BOLD,13f));return b;
    }
    private void highlight(int i){
        if(hover==i)return;
        hover=i;list.setCursor(Cursor.getPredefinedCursor(i>=0?Cursor.HAND_CURSOR:Cursor.DEFAULT_CURSOR));list.repaint();
    }
    private int hit(Point at){
        int i=list.locationToIndex(at);
        if(i<0)return -1;
        var bounds=list.getCellBounds(i,i);return bounds!=null&&bounds.contains(at)?i:-1;
    }
    private int firstFile(){return list.getModel().getSize()>0?0:-1;}
    void activate(int i){
        if(i<0||i>=list.getModel().getSize()||!list.isEnabled())return;
        open.accept(list.getModel().getElementAt(i));
    }
    void showContent(boolean show){
        (show?content:files).setSelected(true);((CardLayout)cards.getLayout()).show(cards,show?"content":"files");
        if(show){
            if(query.isEmpty())focusActive();
            loadVisible();
        }
    }
    void browse(Kind kind){
        showContent(true);filter=kind;search.setText("");refresh.stop();updateCategories();rebuild(true);
    }
    private void updateCategories(){
        updatingCategories=true;
        try{
            var model=new DefaultComboBoxModel<Category>();
            model.addElement(new Category(null,items.size()));
            if(!groups.containsKey(filter))filter=null;
            for(var entry:groups.entrySet()){
                var value=new Category(entry.getKey(),entry.getValue().size());
                model.addElement(value);
                if(value.kind()==filter)model.setSelectedItem(value);
            }
            categories.setModel(model);
        }finally{updatingCategories=false;}
    }
    Item item(String path){
        Item item=items.get(path);var doc=documents.get(path);
        return item==null||doc==null?item:item.named(doc.name(),doc.alternate(),doc.nameColor());
    }
    Icon image(String path){
        var doc=documents.get(path);
        return doc==null?images.get(path):doc.image();
    }
    void onChooseArt(Runnable action){chooseArt.addActionListener(e->action.run());}
    void showDocument(String path,studio.pvf.preview.GameItemInfo info,java.awt.image.BufferedImage icon){
        if(!active.equals(path)||lookup==null)return;
        documents.put(path,new Document(info.name(),info.english(),ContentImages.thumbnail(icon,34),
                (Kind.of(path)==Kind.EQUIPMENT||Kind.of(path)==Kind.ITEM)?new Color(info.nameRgb()):null));
        list.repaint();
    }
    void onActiveUpdated(Runnable listener){activeUpdated=listener;}
    void onArtwork(Consumer<Map<Kind,Icon>> listener){artworkChanged=listener;}
    private void clearImages(){
        images.clear();documents.clear();artwork.clear();artworkChanged.accept(Map.of());
    }
    void resourcesChanged(NpkResources indexed){
        if(resources==indexed)return;
        resources=indexed;clearImages();list.repaint();rebuild(false);activeUpdated.run();
    }
    void installTooltips(NavigationGameTooltip hover){
        hover.install(list,point->{
            int i=hit(point);
            return i<0?null:new NavigationGameTooltip.Row(list.getModel().getElementAt(i),list.getCellBounds(i,i));
        });
    }
    void enabled(boolean ready){
        list.setEnabled(ready);search.setEnabled(ready);categories.setEnabled(ready);chooseArt.setEnabled(ready);
    }
    private boolean chapterTwo;
    void mount(Supplier<Set<String>> paths,GameScript.Lookup source,boolean second){
        chapterTwo=second;mount(paths,source);
    }
    void mount(Supplier<Set<String>> paths, GameScript.Lookup source){
        long version=++revision;
        boolean first=lookup==null;
        lookup=source;clearImages();reading=false;loading=true;resolved.clear();wanted.clear();scan.clear();groups.clear();items=Map.of();
        if(first){filter=null;search.setText("");showContent(true);}
        rebuild(true);
        worker.execute(()->{
            if(revision!=version)return;
            try{
                var data=catalog(paths.get(),source);
                var sorted=new EnumMap<Kind,List<String>>(Kind.class);
                data.values().forEach(row->sorted.computeIfAbsent(row.kind(),k->new ArrayList<>()).add(row.path()));
                SwingUtilities.invokeLater(()->{
                    if(revision!=version)return;
                    items=data;groups.putAll(sorted);loading=false;updateCategories();
                    var counts=new EnumMap<Kind,Integer>(Kind.class);groups.forEach((k,v)->counts.put(k,v.size()));
                    totals.accept(Map.copyOf(counts));rebuild(true);
                });
            }catch(RuntimeException failed){
                SwingUtilities.invokeLater(()->{if(revision==version){loading=false;note.setText("目录读取失败，请使用文件页");note.setToolTipText(failed.getMessage());}});
            }
        });
    }
    void reset(){
        revision++;lookup=null;resources=null;clearImages();groups.clear();items=Map.of();wanted.clear();resolved.clear();scan.clear();reading=false;loading=false;
        refresh.stop();active="";filter=null;search.setText("");showContent(true);updateCategories();rebuild(true);
    }
    void selected(String path,Set<String> modified,Set<String> saved){
        boolean changed=!Objects.equals(path,active);
        if(!changed&&unsaved.equals(modified)&&drafts.equals(saved))return;
        active=path;unsaved=modified;drafts=saved;
        documents.keySet().removeIf(p->!active.equals(p)&&!unsaved.contains(p));
        if(changed){
            if(query.isEmpty())focusActive();
            loadVisible();
        }
        list.repaint();
    }
    private void focusActive(){
        if(active.isEmpty()||!items.containsKey(active))return;
        list.setSelectedValue(active,content.isSelected());
    }
    private void rebuild(boolean restart){
        query=search.getText().strip();
        String[] words=query.toLowerCase(Locale.ROOT).split("\\s+");
        String exactId=Arrays.stream(words).filter(s->s.startsWith("#")&&s.length()>1)
                .map(s->s.substring(1)).findFirst().orElse(null);
        var rows=new ArrayList<String>();
        if(restart)scan.clear();
        for(var group:groups.entrySet()){
            var kind=group.getKey();
            if(filter!=null&&filter!=kind)continue;
            if(query.isEmpty()){rows.addAll(group.getValue());continue;}
            for(String path:group.getValue()){
                var value=item(path);
                if(exactId!=null&&!exactId.equals(value.number()))continue;
                if(value.matches(words))rows.add(path);
                if(restart&&kind.hasNames()&&!resolved.contains(path))scan.add(path);
            }
        }
        hover=-1;
        var current=list.getSelectedValue();
        list.setListData(rows.toArray(String[]::new));
        if(!restart&&current!=null&&rows.contains(current))list.setSelectedValue(current,false);
        else if(query.isEmpty()&&rows.contains(active))focusActive();
        else if(!rows.isEmpty())list.ensureIndexIsVisible(0);
        chooseArt.setVisible(lookup!=null&&!loading&&resources==null);
        note.setText(loading?"正在整理内容…":lookup==null?"打开 PVF 后可按类别浏览":items.isEmpty()?"包内没有条目":
                !scan.isEmpty()?"已找到 "+rows.size()+" 项，正在读取名称…":
                rows.isEmpty()?"没有匹配项":"共 "+rows.size()+" 项"+(resources==null?"   ·   未加载贴图":""));
        loadVisible();
    }
    private void want(String path){
        if(items.containsKey(path)&&(!resolved.contains(path)||resources!=null&&!images.containsKey(path)))wanted.add(path);
    }
    private void loadVisible(){
        if(lookup==null||items.isEmpty())return;
        wanted.clear();want(active);
        int first=Math.max(0,list.getFirstVisibleIndex());
        int end=Math.min(list.getModel().getSize(),Math.max(first+14,list.getLastVisibleIndex()+3));
        for(int i=first;i<end&&i<first+100;i++)want(list.getModel().getElementAt(i));
        if(resources!=null)for(var kind:SHORTCUTS){
            if(artwork.containsKey(kind))continue;
            var paths=groups.getOrDefault(kind,List.of());
            int samples=Math.min(5,paths.size());
            for(int i=0;i<samples;i++){
                String path=paths.get((int)((long)i*paths.size()/samples));
                if(!images.containsKey(path)){want(path);break;}
            }
        }
        loadBatch();
    }
    private void loadBatch(){
        if(reading||lookup==null)return;
        var batch=new LinkedHashMap<String,Item>();
        var visible=new HashSet<String>();
        var named=new HashSet<String>();
        for(var it=wanted.iterator();it.hasNext()&&batch.size()<28;){
            String path=it.next();it.remove();
            if(resolved.contains(path))named.add(path);
            if(resources!=null&&!images.containsKey(path))visible.add(path);
            batch.put(path,items.get(path));
        }
        // A visible page must be returned before the long tail of a global name search.
        int limit=batch.isEmpty()?192:batch.size();
        while(batch.size()<limit&&!scan.isEmpty()){
            var path=scan.removeFirst();
            if(!resolved.contains(path))batch.put(path,items.get(path));
        }
        if(batch.isEmpty())return;
        reading=true;long version=revision;var source=lookup;var indexed=resources;boolean second=chapterTwo;
        worker.execute(()->{
            var names=new ArrayList<Item>();
            var icons=new HashMap<String,Icon>();
            var strings=new GameScript.Strings(source,new ArrayList<>());
            for(var row:batch.values()){
                if(version!=revision)return;
                var value=named.contains(row.path())?row:row.readName(source,strings);
                names.add(value);
                if(visible.contains(row.path())){
                    Icon image=null;
                    try{image=ContentImages.thumbnail(ContentImages.read(value,source,indexed,second),34);}
                    catch(java.io.IOException|RuntimeException unavailable){ /* Missing art keeps the explicit file type. */ }
                    icons.put(row.path(),image);
                }
            }
            SwingUtilities.invokeLater(()->{
                if(version!=revision)return;
                reading=false;
                for(var row:names){resolved.add(row.path());items.put(row.path(),row);}
                if(indexed==resources){
                    images.putAll(icons);
                    int previous=artwork.size();
                    for(var row:names)if(SHORTCUTS.contains(row.kind())&&icons.get(row.path())!=null)
                        artwork.putIfAbsent(row.kind(),icons.get(row.path()));
                    if(artwork.size()!=previous)artworkChanged.accept(Map.copyOf(artwork));
                }
                if(batch.containsKey(active))activeUpdated.run();
                long now=System.nanoTime();
                if(!query.isEmpty()&&(scan.isEmpty()||now-renderedAt>=300_000_000L)){
                    renderedAt=now;rebuild(false);
                }else{list.repaint();loadVisible();}
            });
        });
    }
    @Override public void close(){
        revision++;lookup=null;refresh.stop();worker.shutdown();
        ToolTipManager.sharedInstance().unregisterComponent(list);
    }
    private final class Renderer extends JPanel implements ListCellRenderer<String>{
        private String path;
        private boolean over,focus;
        private final JLabel title=new JLabel(),subtitle=new JLabel(),badge=new JLabel(),end=new JLabel();
        Renderer(){
            super(new BorderLayout(9,0));setOpaque(false);
            var labels=new JPanel(new BorderLayout(0,1));labels.setOpaque(false);
            for(var l:List.of(title,subtitle,end))l.putClientProperty("html.disable",true);
            title.setFont(title.getFont().deriveFont(Font.BOLD,13f));subtitle.setFont(subtitle.getFont().deriveFont(11.5f));
            subtitle.setForeground(EditorStyle.muted());labels.add(title);labels.add(subtitle,BorderLayout.SOUTH);
            badge.setHorizontalAlignment(SwingConstants.CENTER);
            badge.setPreferredSize(new Dimension(36,36));badge.setFont(badge.getFont().deriveFont(Font.BOLD,10f));
            badge.setForeground(EditorStyle.muted());
            add(badge,BorderLayout.WEST);add(labels);add(end,BorderLayout.EAST);
            setBorder(BorderFactory.createEmptyBorder(5,9,5,7));
        }
        @Override public Component getListCellRendererComponent(JList<? extends String> owner,String value,int i,boolean selected,boolean focused){
            path=value;over=hover==i;focus=focused;
            var current=item(value);
            Icon image=image(value);
            badge.setIcon(image);badge.setText(image==null?extension(value):"");
            title.setText(current==null?stem(value):current.title());
            subtitle.setText(current==null?"":current.subtitle());
            title.setForeground(current!=null&&current.nameColor()!=null?current.nameColor():
                    active.equals(value)?EditorStyle.jade():EditorStyle.ink());
            boolean changed=unsaved.contains(value);
            end.setText(changed?"●":drafts.contains(value)?"○":"");
            end.setForeground(changed?EditorStyle.amber():EditorStyle.muted());
            return this;
        }
        @Override protected void paintComponent(Graphics graphics){
            Graphics2D g=(Graphics2D)graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            boolean selected=active.equals(path);
            if(selected||over||focus){
                g.setColor(selected?EditorStyle.selected():EditorStyle.raised());g.fillRoundRect(0,1,getWidth(),getHeight()-2,10,10);
                if(selected){g.setColor(EditorStyle.jade());g.fillRoundRect(0,5,3,getHeight()-10,3,3);}
            }
            if(focus){g.setColor(EditorStyle.jade());g.drawRoundRect(1,1,getWidth()-3,getHeight()-3,9,9);}
            g.dispose();
        }
    }
}
