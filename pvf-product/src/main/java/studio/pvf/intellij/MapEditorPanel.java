package studio.pvf.intellij;

import studio.pvf.preview.*;
import studio.pvf.sceneedit.*;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;
import java.util.function.*;

/** Inspector, assets and tile sequences all edit the same guarded MAP source. */
final class MapEditorPanel extends JPanel {
    private String path;
    private final DungeonEditorPanel.Edit edit;
    private final LongSupplier currentVersion;
    private final Consumer<String> openDefinition;
    private final Consumer<SourceDocument.Range> reveal;
    private final Runnable previewChanged;
    private final SceneResourceBrowser browser;
    private final JPanel previewHost=new JPanel(new BorderLayout()),properties=new JPanel();
    private final DefaultListModel<MapEntry> objects=new DefaultListModel<>();
    private final JList<MapEntry> objectList=new JList<>(objects);
    private final SceneHierarchy hierarchy=new SceneHierarchy(objectList,this::surfaces);
    private void surfaces(){
        if(model!=null&&writable&&finishEditing())change(()->SceneSurfaces.choose(this,model,catalog));
    }
    private final JLabel status=new JLabel("正在解析…"),selectedLabel=new JLabel("选择对象或资源");
    private final Map<String,JTextField> fields=new LinkedHashMap<>();
    private final List<JComponent> writes=new ArrayList<>();
    private final JTable tiles=new JTable();
    private final JPanel library=new JPanel(new BorderLayout(0,7)),media=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
    private final JPanel shelf=new JPanel(new BorderLayout(9,6)),coordinates=new JPanel(new GridLayout(1,3,10,0));
    private final JPanel editor=new JPanel(new BorderLayout(9,0)),propertyActions=new JPanel(new FlowLayout(FlowLayout.RIGHT,5,0));
    private final JScrollPane inspector=new JScrollPane(properties);
    private final JToggleButton scenePage=toggle("场景编辑","map-scene"),assetsPage=toggle("添加素材","map-show-assets"),
            propertiesPage=toggle("对象属性","map-show-properties"),grid=toggle("网格","map-grid"),preview=toggle("预览地图","map-preview");
    private final JComboBox<MapEntry> objectPicker=new JComboBox<>();
    private final JLabel count=new JLabel(),scope=new JLabel();
    private final Map<String,String> initialValues=new LinkedHashMap<>();
    private String initialPayload="";
    private Map<EntryId,String> names=Map.of();
    private String namesSource="";
    private int page;
    private boolean first=true,firstView=true,rebuilding;
    private final JCheckBox background=new JCheckBox("作为循环背景"),upper=new JCheckBox("上层背景");
    private final JComboBox<String> layer=new JComboBox<>(new String[]{"normal","bottom","distantback","middleback","closeback","close"});
    private final JTextArea payload=new JTextArea(5,18);
    private MapDocument model;
    private SceneCatalog catalog;
    private MapCanvasController control;
    private SceneCanvas canvas;
    private long version;
    private boolean writable,changing;
    private EntryId selected;
    private Runnable stateChanged=() -> {};
    void onStateChanged(Runnable listener){stateChanged=listener;}
    private String pendingText;
    private EntryId pendingSelection;
    private static String fingerprint(MapEntry e) { return e==null?"":e.type()+"|"+e.tokens().stream().map(t -> t.kind()+":"+t.value()).collect(java.util.stream.Collectors.joining("|")); }
    void selectHellPillar(){if(model==null)return;var special=model.entries().stream().filter(e -> e.type()==MapEntry.Type.SPECIAL&&e.tokens().stream().anyMatch(t -> ScriptDialect.flag(t.value()).equals("hellparty"))).findFirst();if(special.isPresent())selectEntry(special.get().id());else model.entries().stream().filter(e -> e.type()==MapEntry.Type.SPECIAL&&e.tokens().stream().anyMatch(t -> ScriptDialect.flag(t.value()).equals("monster"))).findFirst().ifPresent(e -> selectEntry(e.id()));}
    EntryId selection() { return selected; }
    void selectSourceOffset(int offset) { if(model!=null&&!hasChanges())model.entries().stream().filter(e -> offset>=e.range().start()&&offset<e.range().end()).findFirst().ifPresent(e -> selectEntry(e.id())); }
    private SceneViewState view;
    private Map<String,String> restoredState;
    private Function<List<String>,List<String>> tileColumnPicker=this::pickExtendedColumn;
    MapEditorPanel(String path,DungeonEditorPanel.Edit edit,LongSupplier currentVersion,Consumer<String> openDefinition,
                   Consumer<SourceDocument.Range> reveal,Runnable previewChanged) {
        super(new BorderLayout(4,4)); this.path=path; this.edit=edit; this.currentVersion=currentVersion; this.openDefinition=openDefinition; this.reveal=reveal; this.previewChanged=previewChanged;
        browser=new SceneResourceBrowser(path);
        setName("map-editor");setBackground(EditorStyle.surface());
        setBorder(BorderFactory.createEmptyBorder(0,12,6,12));
        var header=new JPanel(new BorderLayout(12,4));header.setOpaque(false);
        var toolbar=new JPanel(new BorderLayout(5,1));toolbar.setOpaque(false);
        var pages=new JPanel(new FlowLayout(FlowLayout.LEFT,3,0));pages.setOpaque(false);
        var modes=new ButtonGroup();
        for(var b:List.of(scenePage,assetsPage,propertiesPage)){pages.add(b);modes.add(b);}
        scenePage.addActionListener(e->showPage(0));
        assetsPage.addActionListener(e->showPage(1));
        propertiesPage.addActionListener(e->showPage(2));
        media.setOpaque(false);media.setName("map-media");
        var switches=new JPanel(new FlowLayout(FlowLayout.RIGHT,3,0));switches.setOpaque(false);
        grid.addActionListener(e->{if(canvas!=null)canvas.repaint();});grid.setIcon(EditorStyle.symbol("grid"));
        preview.setIcon(EditorStyle.symbol("eye"));
        preview.addActionListener(e->{
            if(!finishEditing()){preview.setSelected(false);return;}
            showPage(0);
        });
        var fit=button("适应画面","map-fit",()->{
            if(canvas!=null){canvas.resetView();canvas.zoom=0;canvas.repaint();stateChanged.run();}
        });
        EditorStyle.button(fit,EditorStyle.Tone.NORMAL);fit.setToolTipText("重新居中并显示地图全景");
        switches.add(fit);switches.add(grid);switches.add(preview);
        toolbar.add(pages,BorderLayout.WEST);toolbar.add(media);toolbar.add(switches,BorderLayout.EAST);
        header.add(toolbar);header.setBorder(BorderFactory.createEmptyBorder(6,0,3,0));
        add(header,BorderLayout.NORTH);
        library.setName("map-library");library.setBackground(EditorStyle.surface());
        library.setBorder(BorderFactory.createEmptyBorder(6,0,2,4));library.setPreferredSize(new Dimension(268,280));
        var libraryTabs=new JTabbedPane();libraryTabs.setName("map-asset-tabs");EditorStyle.tabs(libraryTabs);
        libraryTabs.addTab("素材库",browser);library.add(libraryTabs);
        previewHost.add(hierarchy,BorderLayout.WEST);
        objectList.setName("map-object-list");objectList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        objectPicker.setRenderer(new ObjectLabel());
        objectList.addListSelectionListener(e->{
            if(changing||e.getValueIsAdjusting())return;
            if(!finishEditing()){syncSelection();return;}
            selectEntry(objectList.getSelectedValue()==null?null:objectList.getSelectedValue().id());
        });
        var insert=new JPanel(new GridLayout(0,1,4,4));insert.setOpaque(false);
        var ani=new JPanel(new GridLayout(2,1,0,3));ani.setOpaque(false);ani.add(layer);
        var flags=new JPanel(new GridLayout(1,2));flags.add(background);flags.add(upper);ani.add(flags);
        layer.setToolTipText("动画所在图层");background.setText("循环背景");upper.setText("上层");
        layer.setRenderer(choiceRenderer("layer"));
        var place=action("点击放置","map-place-tool",()->{
            if(control==null||!finishEditing())return;
            if(browser.selected()!=null&&browser.selected().category()==SceneResourceBrowser.Category.TILE){
                addSelectedAt(0,0);return;
            }
            control.placeAt(point->addSelectedAt(point.getX(),point.getY()-SceneCoordinates.ORIGIN_Y));
        });
        EditorStyle.button(place,EditorStyle.Tone.ACCENT);
        insert.add(place);
        var addCenter=action("放到中心","map-add-selected",()->addSelectedAt(visibleCenter().getX(),visibleCenter().getY()));
        insert.add(addCenter);
        var source=button("打开资源","map-open-asset",()->{var asset=browser.selected();if(asset!=null)openDefinition.accept(asset.path());});
        var sequence=action("地块序列…","map-tile-sequence",()->{if(finishEditing())editTiles();});
        for(var button:List.of(addCenter,source,sequence))EditorStyle.button(button,EditorStyle.Tone.NORMAL);
        browser.onCategory(type->{
            boolean tiles=type==SceneResourceBrowser.Category.TILE;
            ani.setVisible(type==SceneResourceBrowser.Category.ANIMATION);addCenter.setVisible(!tiles);
            place.setText(tiles?"追加地块":"点击放置");sequence.setVisible(tiles);
            library.revalidate();
        });
        var group=new JPanel(new GridLayout(1,2,4,0));group.setOpaque(false);group.add(source);group.add(sequence);
        var options=new JPanel(new BorderLayout(0,5));options.setOpaque(false);
        options.add(ani,BorderLayout.NORTH);options.add(insert);options.add(group,BorderLayout.SOUTH);
        library.add(options,BorderLayout.SOUTH);
        properties.setLayout(new BoxLayout(properties,BoxLayout.Y_AXIS));properties.setBorder(BorderFactory.createEmptyBorder(8,10,6,10));
        properties.setBackground(EditorStyle.surface());inspector.setName("map-inspector");inspector.setPreferredSize(new Dimension(275,290));
        inspector.setBorder(BorderFactory.createMatteBorder(0,1,0,0,EditorStyle.border()));
        inspector.getViewport().setBackground(EditorStyle.surface());
        editor.setOpaque(false);editor.add(library,BorderLayout.WEST);editor.add(previewHost);editor.add(inspector,BorderLayout.EAST);add(editor);
        var bottom=new JPanel(new BorderLayout(0,4));bottom.setOpaque(false);
        shelf.setName("map-quick-edit");shelf.setOpaque(false);shelf.setBorder(BorderFactory.createEmptyBorder(5,4,3,4));
        var list=new JPanel(new BorderLayout(9,0));list.setOpaque(false);
        count.setForeground(EditorStyle.muted());list.add(count,BorderLayout.WEST);
        objectPicker.setName("map-objects");objectPicker.setPreferredSize(new Dimension(190,32));list.add(objectPicker);
        objectPicker.addActionListener(e->{
            if(changing)return;
            if(!finishEditing()){syncSelection();return;}
            if(objectPicker.getSelectedItem() instanceof MapEntry entry)selectEntry(entry.id());
        });
        var quick=new JPanel(new GridLayout(1,2,18,0));quick.setOpaque(false);coordinates.setOpaque(false);
        quick.add(list);quick.add(coordinates);shelf.add(quick);
        propertyActions.setOpaque(false);shelf.add(propertyActions,BorderLayout.EAST);
        scope.setName("map-reference-scope");scope.setText("修改影响所有引用房间  ·  引用统计未完成");
        scope.setToolTipText("直接修改 MAP 会影响所有引用它的副本。只改一个房间时，请从副本页进入并选择「仅改本房间」。");
        scope.setForeground(EditorStyle.muted());scope.setIcon(EditorStyle.symbol("link"));
        status.setName("map-editor-status");status.setForeground(EditorStyle.muted());
        status.setToolTipText("重复点击轮换重叠对象。鼠标中键或空格加拖动可平移，Esc 取消。");
        var info=new JPanel(new BorderLayout(8,0));info.setOpaque(false);info.add(status);info.add(scope,BorderLayout.EAST);
        bottom.add(shelf);bottom.add(info,BorderLayout.SOUTH);add(bottom,BorderLayout.SOUTH);
        showPage(0);fillProperties();
    }
    private static JToggleButton toggle(String title,String name){
        var button=new JToggleButton(title);button.setName(name);EditorStyle.button(button,EditorStyle.Tone.QUIET);return button;
    }
    private final class ObjectLabel extends DefaultListCellRenderer {
        @Override public Component getListCellRendererComponent(JList<?> list,Object value,int i,boolean active,boolean focus){
            super.getListCellRendererComponent(list,value,i,active,focus);putClientProperty("html.disable",true);
            if(value instanceof MapEntry entry){
                setText(RoomDrawing.label(names,entry)+"  ·  "+(entry.id().recordOrdinal()+1));
                setToolTipText(getText());
            }else setText("选择对象");
            return this;
        }
    }
    private void showPage(int next){
        boolean pure=preview.isSelected();
        page=next;
        scenePage.setSelected(next==0);assetsPage.setSelected(next==1);propertiesPage.setSelected(next==2);
        for(var b:List.of(scenePage,assetsPage,propertiesPage,grid))b.setVisible(!pure);
        preview.setText(pure?"返回编辑":"预览地图");
        hierarchy.setVisible(!pure&&next!=1);
        library.setVisible(!pure&&next==1);inspector.setVisible(!pure&&next==2);
        shelf.setVisible(!pure);scope.setVisible(!pure);
        if(canvas!=null&&control!=null){control.cancel();refreshController();}
        revalidate();repaint();
    }
    @Override public void doLayout(){
        boolean compact=getWidth()<920;
        grid.setText(compact?"":"网格");grid.setToolTipText("网格");
        assetsPage.setText(compact?"素材":"添加素材");propertiesPage.setText(compact?"属性":"对象属性");
        super.doLayout();
    }
    JPanel media(){return media;}
    private void syncSelection(){
        changing=true;
        try{
            int index=-1;
            for(int i=0;i<objects.size();i++)if(objects.get(i).id().equals(selected)){index=i;break;}
            hierarchy.select(index);
            objectPicker.setSelectedIndex(index);
        }finally{changing=false;}
    }
    private static JButton button(String title,String name,Runnable run) { JButton b=new JButton(title); b.setName(name); b.setAlignmentX(LEFT_ALIGNMENT); b.addActionListener(e -> run.run()); return b; }
    private JButton action(String title,String name,Runnable run) { var b=button(title,name,run); writes.add(b); return b; }
    SceneResourceBrowser browser() { return browser; }
    JPanel previewHost() { return previewHost; }
    void tileColumnPicker(Function<List<String>,List<String>> picker) { tileColumnPicker=picker; }
    void setCatalog(SceneCatalog value) { catalog=value; browser.setCatalog(value); }
    void attach(SceneCanvas value) {
        if(canvas!=value){
            detach();
            canvas=value;
            control=new MapCanvasController(canvas,currentVersion,this::selectEntry,(stamp,id,x,y,z)->{
                if(finishEditing()&&model!=null)applyPrepared(stamp,model.move(id,x,y,z));
            });
            for(var direction:DungeonScript.Direction.values()){
                String action="map-move-"+direction;
                value.getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(direction.name()),action);
                value.getActionMap().put(action,new AbstractAction(){
                    @Override public void actionPerformed(java.awt.event.ActionEvent e){
                        var item=entry();
                        if(item!=null&&!preview.isSelected()&&finishEditing()&&canvas==value)
                            change(()->model.move(item.id(),item.x()+direction.dx,item.y()+direction.dy,item.z()));
                    }
                });
            }
        }
        canvas.roomMode=true;
        if(model==null)return;
        if(firstView&&writable){
            firstView=false;
            // Room operations can have populated and revised a hidden MAP tab before its first visit.
            if(selected==null&&restoredState==null)selectEntry(initialSelection());
        }
        refreshController();
        if(!Objects.equals(control.selected(),selected))control.select(selected);
        restoreView(canvas);
    }
    void detach(){
        if(canvas==null)return;
        captureView(canvas);
        if(control!=null)control.cancel();
        canvas.interaction=null;canvas.roomOverlay=null;canvas.roomMode=false;
        for(var direction:DungeonScript.Direction.values()){
            var stroke=KeyStroke.getKeyStroke(direction.name());
            String action="map-move-"+direction;
            if(action.equals(canvas.getInputMap(WHEN_FOCUSED).get(stroke)))canvas.getInputMap(WHEN_FOCUSED).remove(stroke);
            canvas.getActionMap().remove(action);
        }
        canvas=null;control=null;
    }
    private void refreshController(){
        if(canvas==null||control==null||model==null)return;
        boolean edit=writable&&!preview.isSelected()&&!hasChanges();
        control.install(model,version,edit);
        canvas.interaction=edit?control:null;
        var drawing=new RoomDrawing(canvas,null,model,names,model.entries().stream().filter(e->e.type()!=MapEntry.Type.BACKGROUND).toList());
        canvas.roomOverlay=g->drawing.paint(g,selected,preview.isSelected(),grid.isSelected());
        if(canvas.scene==null){canvas.world=drawing.bounds();canvas.error="";}
        canvas.repaint();
    }
    void setNames(String text,Map<EntryId,String> labels){
        namesSource=text;names=labels;
        objectPicker.repaint();hierarchy.refresh(labels);
        var item=entry();if(item!=null)selectedLabel.setText(RoomDrawing.label(names,item));
        refreshController();
    }
    void captureView(SceneCanvas value) { view=SceneViewState.capture(value); }
    void captureLayout() { if(canvas!=null)captureView(canvas); }
    void restoreView(SceneCanvas value) {
        if(view!=null)view.apply(value);
    }
    void install(MapDocument value,long stamp,boolean canWrite,String error) {
        if(value!=null&&!path.equals(value.path())){path=value.path();browser.setSource(path);}
        String previous=fingerprint(entry());int previousCount=model==null?-1:model.entries().size();
        var last=model;
        model=value;version=stamp;writable=canWrite;
        status.setText(error.isBlank()?"拖动对象或用方向键微调  ·  空格拖动画布  ·  滚轮缩放":error);
        status.setToolTipText(error.isBlank()?status.getToolTipText():error);
        if(model==null){
            if(canvas!=null){canvas.interaction=null;canvas.roomOverlay=null;canvas.repaint();}
            writes.forEach(c -> c.setEnabled(false));return;
        }
        if(!namesSource.equals(model.source().text()))names=Map.of();
        if(last!=null&&last.source().text().equals(model.source().text())&&hasChanges()){
            writes.forEach(c -> c.setEnabled(canWrite));refreshController();return;
        }
        changing=true;objects.clear();objects.addAll(model.entries());
        objectPicker.setModel(new DefaultComboBoxModel<>(model.entries().toArray(MapEntry[]::new)));
        hierarchy.refresh(names);count.setText("对象  "+objects.size());changing=false;
        if(pendingText!=null&&pendingText.equals(model.source().text()))selected=pendingSelection;
        else if(selected!=null&&(previousCount!=model.entries().size()||!previous.equals(fingerprint(entry()))))selected=null;
        if(first&&canWrite){
            first=false;
            if(selected==null&&(restoredState==null||!restoredState.containsKey("sourceTokens")))selected=initialSelection();
        }
        if(canWrite){pendingText=null;pendingSelection=null;}
        if(control!=null){control.install(model,stamp,canWrite);if(!Objects.equals(control.selected(),selected))control.select(selected);}
        if(restoredState!=null){var state=restoredState;restoredState=null;restoreState(state);}
        syncSelection();fillProperties();refreshController();
        if(!model.diagnostics().isEmpty()) { status.setText("解析提示："+String.join("；",model.diagnostics().stream().limit(3).toList())); status.setToolTipText(String.join("\n",model.diagnostics())); }
        previewChanged.run();
    }
    private EntryId initialSelection(){
        return model.entries().stream().filter(e->e.type()!=MapEntry.Type.BACKGROUND)
                .map(MapEntry::id).findFirst().orElse(null);
    }
    void selectEntry(EntryId id) {
        selected=id;stateChanged.run();
        if(control!=null&&!Objects.equals(control.selected(),id))control.select(id);
        syncSelection();
        fillProperties();
    }
    private String sourceFingerprint(){try{var digest=java.security.MessageDigest.getInstance("SHA-256");for(var token:model.source().tokens()){digest.update(token.kind().name().getBytes(java.nio.charset.StandardCharsets.UTF_8));digest.update((byte)0);digest.update(token.value().getBytes(java.nio.charset.StandardCharsets.UTF_8));digest.update((byte)0);}return java.util.HexFormat.of().formatHex(digest.digest());}catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}}
    Map<String,String> captureState() {
        if(canvas!=null&&canvas.interaction==control)captureView(canvas);
        var state=new HashMap<String,String>();if(view!=null)view.save(state);var e=entry();
        if(e!=null){state.put("sourceTokens",sourceFingerprint());state.put("section",e.id().section());state.put("occurrence",Integer.toString(e.id().sectionOccurrence()));state.put("ordinal",Integer.toString(e.id().recordOrdinal()));state.put("fingerprint",fingerprint(e));}return Map.copyOf(state);
    }
    void restoreState(Map<String,String> state) {
        if(state.containsKey("sourceTokens"))firstView=false;
        view=SceneViewState.read(state);if(model==null){restoredState=state;return;}
        if(state.containsKey("sourceTokens"))selectEntry(null);
        try{if(!sourceFingerprint().equals(state.get("sourceTokens")))throw new IllegalArgumentException("源 token 已变化");var id=new EntryId(state.get("section"),Integer.parseInt(state.get("occurrence")),Integer.parseInt(state.get("ordinal")));
            var match=model.entries().stream().filter(e -> e.id().equals(id)&&fingerprint(e).equals(state.get("fingerprint"))).findFirst();match.ifPresent(e -> selectEntry(e.id()));
        }catch(RuntimeException invalid){}if(canvas!=null&&canvas.interaction==control)restoreView(canvas);
    }
    private MapEntry entry() { return model==null||selected==null?null:model.entries().stream().filter(e -> e.id().equals(selected)).findFirst().orElse(null); }
    private Point2D visibleCenter() {
        if(canvas==null)return new Point2D.Double(112,120);
        var point=canvas.viewToWorld(new Point2D.Double(canvas.getWidth()/2.,canvas.getHeight()/2.),1);
        return new Point2D.Double(Math.rint(point.getX()),Math.rint(point.getY()-SceneCoordinates.ORIGIN_Y));
    }
    void addSelectedAt(double x,double y) {
        if(model==null||catalog==null||!writable||!finishEditing())return; var asset=browser.selected(); if(asset==null)return;
        change(() -> {
            if(asset.category()==SceneResourceBrowser.Category.TILE) {
                if(!browser.tileTypeKnown())throw new java.io.IOException("TIL 原生类型尚未读取或解析失败，请查看资源详情后重试");
                var basic=new ArrayList<>(model.tiles(false).stream().map(MapDocument.TileEntry::reference).toList()); int width=basic.size();
                var extended=model.tiles(true).stream().map(MapDocument.TileEntry::reference).toList(); var after=new ArrayList<String>();
                if(browser.selectedExtendedTile()){
                    if(width==0)throw new java.io.IOException("请先添加基础地块列");
                    var row=tileColumnPicker.apply(Collections.nCopies(width,catalog.relative(path,asset.path())));if(row==null)return null;
                    if(row.size()!=width)throw new java.io.IOException("扩展行须与基础列等宽");after.addAll(extended);after.addAll(row);return model.replaceTileGrid(basic,after);
                }
                if(!extended.isEmpty()) {
                    if(width==0||extended.size()%width!=0)throw new java.io.IOException("请先在地块序列中补齐现有扩展行");
                    List<String> defaults=new ArrayList<>();for(int row=0;row<extended.size()/width;row++)defaults.add(extended.get(row*width+width-1));
                    var selected=tileColumnPicker.apply(List.copyOf(defaults)); if(selected==null)return null;
                    if(selected.size()!=defaults.size())throw new java.io.IOException("每个扩展行须选择一个新列地块");
                    for(int row=0;row<selected.size();row++){after.addAll(extended.subList(row*width,(row+1)*width));after.add(selected.get(row));}
                }
                basic.add(catalog.relative(path,asset.path())); return model.replaceTileGrid(basic,after);
            }
            if(asset.category()==SceneResourceBrowser.Category.ANIMATION)return model.addAnimation(catalog.relative(path,asset.path()),(String)layer.getSelectedItem(),background.isSelected(),upper.isSelected(),Math.rint(x),Math.rint(y),0);
            EntityScript.Kind kind=asset.category()==SceneResourceBrowser.Category.MONSTER?EntityScript.Kind.MONSTER:asset.category()==SceneResourceBrowser.Category.NPC?EntityScript.Kind.NPC:EntityScript.Kind.PASSIVE;
            return model.addEntity(kind,asset.id(),Math.rint(x),Math.rint(y),0);
        });
    }
    private List<String> pickExtendedColumn(List<String> defaults) {
        var choices=catalog.filesUnder(path,".til").stream().map(p -> {try{return catalog.relative(path,p);}catch(Exception e){return p;}}).toArray(String[]::new);
        JPanel form=new JPanel(new GridLayout(0,2,4,4)); List<JComboBox<String>> cells=new ArrayList<>();
        for(int row=0;row<defaults.size();row++){form.add(new JLabel("扩展单元 "+(row+1)));var cell=new JComboBox<>(choices);cell.setSelectedItem(defaults.get(row));cells.add(cell);form.add(cell);}
        if(JOptionPane.showConfirmDialog(this,form,"新增基础列：选择每个扩展行的地块",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return null;
        return cells.stream().map(c -> (String)c.getSelectedItem()).toList();
    }
    private static final Map<String,String> LABELS=Map.ofEntries(
            Map.entry("id","全局编号"),Map.entry("x","X"),Map.entry("y","Y"),Map.entry("z","Z"),
            Map.entry("reference","动画路径"),Map.entry("facing","朝向"),Map.entry("autoLevel","自动等级"),
            Map.entry("level","等级或偏移"),Map.entry("randomDrops","随机掉落"),Map.entry("fixedDrops","固定掉落"),
            Map.entry("copyType","复制方式"),Map.entry("monsterType","怪物类型"),Map.entry("npcId","NPC 编号"),
            Map.entry("layer","图层"),Map.entry("order","背景顺序"));
    static final Map<String,List<String>> CHOICES=Map.of(
            "facing",List.of("left","right"),"order",List.of("below","upper"),
            "copyType",List.of("fixed","half","ratio"),"monsterType",List.of("normal","boss","champion","super champion"),
            "layer",List.of("normal","bottom","distantback","middleback","closeback","close"));
    private static final Map<String,String> OPTIONS=Map.ofEntries(
            Map.entry("left","朝左"),Map.entry("right","朝右"),Map.entry("below","下层"),Map.entry("upper","上层"),
            Map.entry("fixed","固定"),Map.entry("half","一半"),Map.entry("ratio","按比例"),Map.entry("normal","普通"),
            Map.entry("boss","首领"),Map.entry("champion","精英"),Map.entry("super champion","超级精英"),
            Map.entry("bottom","地面"),Map.entry("distantback","远景"),Map.entry("middleback","中景"),
            Map.entry("closeback","近景背景"),Map.entry("close","前景"));
    static String propertyLabel(String key){return key.equals("contentCount")?"内容数量":LABELS.getOrDefault(key,key);}
    static String optionLabel(String key,String raw){
        return key.equals("layer")&&raw.equals("normal")?"常规图层":OPTIONS.getOrDefault(raw,raw);
    }
    static ListCellRenderer<Object> choiceRenderer(String key){
        return new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> list,Object value,int i,boolean selected,boolean focus){
                String raw=String.valueOf(value);
                String name=optionLabel(key,raw);
                var c=super.getListCellRendererComponent(list,name,i,selected,focus);
                setToolTipText(raw);return c;
            }
        };
    }
    private JComponent propertyControl(String key,JTextField value){
        var choices=CHOICES.get(key);if(choices==null)return value;
        String initial=ScriptDialect.flag(value.getText());
        if(!choices.contains(initial))return value;
        var select=new JComboBox<>(choices.toArray(String[]::new));
        select.setRenderer(choiceRenderer(key));select.setSelectedItem(initial);
        select.setName(value.getName());select.setEnabled(writable);writes.add(select);
        select.setMaximumSize(new Dimension(Integer.MAX_VALUE,32));
        select.addActionListener(e->{
            String chosen=(String)select.getSelectedItem();
            value.setText(initial.equals(chosen)?initialValues.get(key):chosen);
        });
        select.registerKeyboardAction(e->revertProperties(),KeyStroke.getKeyStroke("ESCAPE"),WHEN_FOCUSED);
        return select;
    }
    private boolean hasChanges(){
        if(rebuilding||fields.isEmpty())return false;
        for(var field:fields.entrySet())if(!Objects.equals(initialValues.get(field.getKey()),field.getValue().getText()))return true;
        return payload.getParent()!=null&&SwingUtilities.isDescendingFrom(payload,properties)&&!payload.getText().equals(initialPayload);
    }
    boolean finishEditing(){
        if(!hasChanges())return true;
        status.setText("请先应用或还原当前对象的修改");
        return false;
    }
    private void fieldInput(){
        if(rebuilding)return;
        boolean pending=hasChanges();
        if(canvas!=null&&control!=null){
            if(pending){control.cancel();canvas.interaction=null;}
            else if(writable&&!preview.isSelected())canvas.interaction=control;
        }
        status.setText(pending?"回车应用，Esc 还原  ·  未应用的输入不会写入草稿":"拖动对象或用方向键微调  ·  空格拖动画布  ·  滚轮缩放");
    }
    private final javax.swing.event.DocumentListener watch=new javax.swing.event.DocumentListener(){
        public void insertUpdate(javax.swing.event.DocumentEvent e){fieldInput();}
        public void removeUpdate(javax.swing.event.DocumentEvent e){fieldInput();}
        public void changedUpdate(javax.swing.event.DocumentEvent e){fieldInput();}
    };
    private JTextField property(String key,String text){
        var field=new JTextField(text,4);
        field.setName("map-prop-"+key);field.setMaximumSize(new Dimension(Integer.MAX_VALUE,32));
        field.setEditable(writable);fields.put(key,field);initialValues.put(key,text);
        field.addActionListener(e->applyProperties());
        field.registerKeyboardAction(e->revertProperties(),KeyStroke.getKeyStroke("ESCAPE"),WHEN_FOCUSED);
        field.getDocument().addDocumentListener(watch);
        return field;
    }
    private void applyProperties(){
        if(entry()==null||!writable)return;
        if(SwingUtilities.isDescendingFrom(payload,properties)&&!payload.getText().equals(initialPayload)){
            status.setText("请先应用容器内容，或按还原取消");return;
        }
        change(this::propertyEdit);
    }
    private void revertProperties(){fillProperties();fieldInput();refreshController();}
    private void duplicate(){
        if(selected==null||!finishEditing())return;
        var original=selected;
        try{
            applyPrepared(version,model.copy(original),new EntryId(original.section(),original.sectionOccurrence(),original.recordOrdinal()+1));
        }catch(Exception failure){status.setText("无法复制 · "+failure.getMessage());}
    }
    private void fillProperties() {
        rebuilding=true;
        writes.removeIf(c -> SwingUtilities.isDescendingFrom(c,properties)||SwingUtilities.isDescendingFrom(c,propertyActions));
        properties.removeAll();fields.clear();coordinates.removeAll();propertyActions.removeAll();initialValues.clear();
        payload.getDocument().removeDocumentListener(watch);
        var entry=entry();
        selectedLabel.setText(entry==null?"在画布上选择对象":RoomDrawing.label(names,entry));
        selectedLabel.setFont(selectedLabel.getFont().deriveFont(Font.BOLD,15f));selectedLabel.setForeground(EditorStyle.jade());
        properties.add(selectedLabel);properties.add(Box.createVerticalStrut(8));
        if(entry!=null) {
            for(String key:List.of("id","reference","x","y","z","facing","autoLevel","level","randomDrops","fixedDrops","copyType","monsterType","npcId","layer","order")){
                if(!entry.fields().containsKey(key))continue;
                var field=property(key,entry.properties().getOrDefault(key,""));
                var label=new JLabel(propertyLabel(key));label.setForeground(EditorStyle.muted());
                if(Set.of("x","y","z").contains(key)){
                    var row=new JPanel(new BorderLayout(5,0));row.setOpaque(false);
                    row.add(label,BorderLayout.WEST);row.add(field);coordinates.add(row);
                    if(key.equals("z"))field.setToolTipText("离地高度");
                }else{
                    properties.add(label);properties.add(Box.createVerticalStrut(3));
                    properties.add(propertyControl(key,field));properties.add(Box.createVerticalStrut(10));
                }
            }
            if(entry.fields().containsKey("traitCount")) {
                properties.add(new JLabel("精英特性编号（逗号分隔）"));
                properties.add(property("traits",String.join(", ",entry.tokens().subList(entry.fields().get("traitCount")+1,entry.tokens().size()).stream().map(SourceDocument.Token::value).toList())));
            }
            var commit=action("应用","map-apply-properties",this::applyProperties);EditorStyle.button(commit,EditorStyle.Tone.ACCENT);
            propertyActions.add(commit);
            var revert=button("还原","map-revert-properties",this::revertProperties);EditorStyle.button(revert,EditorStyle.Tone.QUIET);propertyActions.add(revert);
            var copy=action("复制","map-clone-entry",this::duplicate);EditorStyle.button(copy,EditorStyle.Tone.NORMAL);copy.setIcon(EditorStyle.symbol("copy"));propertyActions.add(copy);
            var delete=action("删除","map-delete-entry",()->{
                if(!finishEditing())return;
                if(isShowing()&&JOptionPane.showConfirmDialog(this,"从共享地图删除 "+RoomDrawing.label(names,entry)+"？",
                        "删除地图对象",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
                try{applyPrepared(version,model.remove(selected),null);}
                catch(Exception failure){status.setText("无法删除 · "+failure.getMessage());}
            });
            EditorStyle.button(delete,EditorStyle.Tone.DELETE);delete.setIcon(EditorStyle.symbol("delete"));propertyActions.add(delete);
            if(entry.type()==MapEntry.Type.GATE){copy.setVisible(false);delete.setVisible(false);}
            var actions=new JPanel(new FlowLayout(FlowLayout.LEFT,3,0));actions.setOpaque(false);
            actions.add(button("定位源码","map-reveal-source",()->{if(finishEditing())reveal.accept(entry.range());}));
            actions.add(button("打开定义","map-open-definition",this::definition));
            actions.setMaximumSize(new Dimension(Integer.MAX_VALUE,38));properties.add(actions);
            if(entry.type()!=MapEntry.Type.GATE&&entry.type()!=MapEntry.Type.ANIMATION&&entry.type()!=MapEntry.Type.BACKGROUND) {
                JTextArea note=new JTextArea("碰撞和动作可在全局定义中修改。修改全局定义会影响所有使用此编号的地图。");
                note.setEditable(false);note.setLineWrap(true);note.setWrapStyleWord(true);note.setOpaque(false);note.setRows(3);
                note.setForeground(EditorStyle.muted());note.setMaximumSize(new Dimension(Integer.MAX_VALUE,74));properties.add(note);
            }
            if(entry.type()==MapEntry.Type.SPECIAL) {
                properties.add(new JLabel("容器内容（类型和原始参数）"));
                initialPayload=contents(entry);payload.setText(initialPayload);payload.setName("map-special-contents");
                payload.setEditable(writable);payload.getDocument().addDocumentListener(watch);properties.add(new JScrollPane(payload));
                properties.add(button("打开 hellparty.etc","map-open-hellparty",()->openDefinition.accept("etc/hellparty.etc")));
                properties.add(action("应用容器内容","map-apply-contents",()->{
                    if(fields.entrySet().stream().anyMatch(f->!initialValues.get(f.getKey()).equals(f.getValue().getText()))){
                        status.setText("请分别修改容器和普通属性");return;
                    }
                    change(()->model.setSpecialContents(selected,parseContents(payload.getText())));
                }));
            }
        }else{
            var add=button("＋ 添加素材","map-add-first",()->showPage(1));EditorStyle.button(add,EditorStyle.Tone.ACCENT);propertyActions.add(add);
        }
        for(Component c:properties.getComponents())if(c instanceof JComponent component)component.setAlignmentX(LEFT_ALIGNMENT);
        writes.forEach(c -> c.setEnabled(writable));properties.revalidate();properties.repaint();
        rebuilding=false;shelf.revalidate();shelf.repaint();
    }
    private ScriptEdit propertyEdit() throws Exception {
        var changes=new ArrayList<ScriptEdit.Replacement>();var original=entry();
        for(var field:fields.entrySet())if(!field.getKey().equals("traits")&&!field.getValue().getText().equals(original.properties().get(field.getKey())))changes.addAll(model.setField(selected,field.getKey(),field.getValue().getText()).replacements());
        String targetType=fields.containsKey("monsterType")?ScriptDialect.flag(fields.get("monsterType").getText()):"";
        if(fields.containsKey("traits")&&(targetType.equals("champion")||targetType.equals("super champion"))){
            String raw=fields.get("traits").getText().trim();var traits=raw.isBlank()?List.<Integer>of():Arrays.stream(raw.split("[,，\\s]+")).map(Integer::valueOf).toList();
            if(traits.size()>64||traits.stream().anyMatch(n -> n<0))throw new java.io.IOException("特性编号须非负，最多 64 项");
            int countIndex=original.fields().get("traitCount");var previous=original.tokens().subList(countIndex+1,original.tokens().size()).stream().map(t -> Integer.valueOf(t.value())).toList();
            if(!previous.equals(traits))changes.add(model.source().replacement(new SourceDocument.Range(original.tokens().get(countIndex).range().start(),original.range().end()),traits.size()+(traits.isEmpty()?"":" "+String.join(" ",traits.stream().map(Object::toString).toList()))));
        }
        return new ScriptEdit("修改对象属性",model.source().text(),changes);
    }
    private void definition() {
        var entry=entry(); if(entry==null||catalog==null)return;
        String target;
        if(!entry.reference().isBlank())target=catalog.resolve(path,entry.reference());
        else { var kind=entry.type()==MapEntry.Type.NPC?EntityScript.Kind.NPC:entry.type()==MapEntry.Type.MONSTER?EntityScript.Kind.MONSTER:EntityScript.Kind.PASSIVE; target=catalog.entities(kind).get(entry.definitionId()); }
        if(target!=null)openDefinition.accept(target);
    }
    private static String contents(MapEntry entry) {
        var tokens=entry.tokens(); int i=entry.fields().get("contentCount")+1; List<String> lines=new ArrayList<>();
        while(i<tokens.size()) {
            String kind=ScriptDialect.flag(tokens.get(i++).value()); List<String> values=new ArrayList<>();
            if(kind.equals("hellparty")){while(i<tokens.size()&&!ScriptDialect.flag(tokens.get(i).value()).equals("/hellparty"))values.add(tokens.get(i++).value());i++;}
            else for(int n=0;n<5&&i<tokens.size();n++)values.add(tokens.get(i++).value());
            lines.add(kind+" "+String.join(" ",values));
        }
        return String.join("\n",lines);
    }
    private static List<MapDocument.SpecialContent> parseContents(String text) {
        List<MapDocument.SpecialContent> values=new ArrayList<>();
        for(String line:text.lines().filter(l -> !l.isBlank()).toList()){var fields=line.trim().split("\\s+"); values.add(new MapDocument.SpecialContent(fields[0],Arrays.asList(fields).subList(1,fields.length)));}
        return values;
    }
    private void editTiles() {
        if(model==null)return;
        JTextArea basic=new JTextArea(String.join("\n",model.tiles(false).stream().map(MapDocument.TileEntry::reference).toList()),5,22);
        JTextArea extended=new JTextArea(String.join("\n",model.tiles(true).stream().map(MapDocument.TileEntry::reference).toList()),5,22);
        JPanel form=new JPanel(new GridLayout(1,2,6,0)); JPanel a=new JPanel(new BorderLayout()),b=new JPanel(new BorderLayout());
        a.add(new JLabel("基础 TIL：每行一项"),BorderLayout.NORTH);a.add(new JScrollPane(basic)); b.add(new JLabel("扩展 TIL：逐行排列，列数须一致"),BorderLayout.NORTH);b.add(new JScrollPane(extended));form.add(a);form.add(b);
        var tableModel=new AbstractTableModel(){public int getColumnCount(){return model.tiles(false).size();}public int getRowCount(){return 1+(int)Math.ceil((double)model.tiles(true).size()/Math.max(1,getColumnCount()));}public Object getValueAt(int row,int col){var list=model.tiles(row>0);int index=row==0?col:(row-1)*getColumnCount()+col;return index<list.size()?list.get(index).reference():"";}};
        tiles.setModel(tableModel);tiles.setCellSelectionEnabled(true);tiles.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);tiles.setRowHeight(36);
        for(int i=0;i<tiles.getColumnCount();i++)tiles.getColumnModel().getColumn(i).setPreferredWidth(160);
        JPanel dialog=new JPanel(new BorderLayout(4,4));dialog.add(new JLabel("首行为基础地块，后续为扩展行；移动列会同步移动所有扩展行。"),BorderLayout.NORTH);dialog.add(new JScrollPane(tiles));dialog.add(form,BorderLayout.SOUTH);dialog.setPreferredSize(new Dimension(660,380));
        Object[] choices={"应用序列","当前列左移","当前列右移","替换单元","删除整列","取消"};int choice=JOptionPane.showOptionDialog(this,dialog,"MAP 地块序列",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,choices,choices[0]);
        if(choice==0)change(() -> model.replaceTileGrid(basic.getText().lines().filter(l -> !l.isBlank()).map(String::trim).toList(),extended.getText().lines().filter(l -> !l.isBlank()).map(String::trim).toList()));
        if(choice==3&&tiles.getSelectedColumn()>=0&&browser.selected()!=null&&browser.selected().category()==SceneResourceBrowser.Category.TILE){
            int col=tiles.getSelectedColumn(),row=tiles.getSelectedRow();change(() -> {var bases=new ArrayList<>(model.tiles(false).stream().map(MapDocument.TileEntry::reference).toList());var ext=new ArrayList<>(model.tiles(true).stream().map(MapDocument.TileEntry::reference).toList());if(row==0)bases.set(col,catalog.relative(path,browser.selected().path()));else ext.set((row-1)*bases.size()+col,catalog.relative(path,browser.selected().path()));return model.replaceTileGrid(bases,ext);});
        }
        if(choice==4&&tiles.getSelectedColumn()>=0){int col=tiles.getSelectedColumn();change(() -> {var bases=new ArrayList<>(model.tiles(false).stream().map(MapDocument.TileEntry::reference).toList());int width=bases.size();bases.remove(col);var ext=new ArrayList<String>();var before=model.tiles(true);for(int i=0;i<before.size();i++)if(i%width!=col)ext.add(before.get(i).reference());return model.replaceTileGrid(bases,ext);});}
        if((choice==1||choice==2)&&tiles.getSelectedColumn()>=0){int from=tiles.getSelectedColumn(),to=from+(choice==1?-1:1);change(() -> model.moveTileColumn(from,to));}
    }
    private void applyPrepared(long stamp,ScriptEdit prepared) throws Exception {
        applyPrepared(stamp,prepared,selected);
    }
    private void applyPrepared(long stamp,ScriptEdit prepared,EntryId focus) throws Exception {
        pendingText=prepared.applyTo(model.source().text());pendingSelection=focus;
        if(pendingText.equals(prepared.baseline())){pendingText=null;pendingSelection=null;revertProperties();return;}
        try{edit.apply(stamp,prepared);}catch(Exception failure){pendingText=null;pendingSelection=null;throw failure;}
    }
    @FunctionalInterface private interface Command { ScriptEdit make() throws Exception; }
    private void change(Command command) {
        if(!writable||model==null)return;
        try{var prepared=command.make();if(prepared!=null)applyPrepared(version,prepared);}
        catch(Exception failure){status.setText("无法应用："+failure.getMessage());status.setToolTipText(status.getText());}
    }
}
