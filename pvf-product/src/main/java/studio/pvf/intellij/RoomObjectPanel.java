package studio.pvf.intellij;

import studio.pvf.preview.DungeonScript.Direction;
import studio.pvf.preview.DungeonScript.Position;
import studio.pvf.preview.EntityScript;
import studio.pvf.preview.SceneCoordinates;
import studio.pvf.sceneedit.EntryId;
import studio.pvf.sceneedit.MapEntry;
import studio.pvf.sceneedit.SceneCatalog;
import studio.pvf.sceneedit.ScriptEdit;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Room tools operate on the MAP that supplied the displayed scene. Navigation never writes. */
final class RoomObjectPanel extends JPanel {
    @FunctionalInterface interface Commit { void apply(RoomMapEdit edit, boolean local) throws Exception; }
    @FunctionalInterface private interface Command { ScriptEdit get() throws Exception; }
    private record Item(MapEntry entry,String title) {
        public String toString() { return title+"  ·  "+(entry.id().recordOrdinal()+1); }
    }
    private record Scope(int maze, Position room, int id, String path, boolean local) {
        boolean matches(RoomMapEdit.Target target) {
            return target!=null&&maze==target.maze()&&room.equals(target.position())&&id==target.id()&&path.equals(target.path());
        }
    }
    private final Consumer<Position> navigate;
    private final Consumer<String> status;
    private final BooleanSupplier canEdit;
    private final CardLayout pages=new CardLayout();
    private final JPanel cards=new JPanel(pages);
    private final JComboBox<Item> objects=named(new JComboBox<>(),"room-objects");
    private final JList<MapEntry> rows=named(new JList<>(),"room-object-list");
    private final SceneHierarchy hierarchy=new SceneHierarchy(rows,this::surfaces);
    private final JToggleButton listToggle=named(new JToggleButton("对象",true),"room-list-toggle");
    private void surfaces(){
        if(!finishEditing()||!ready())return;
        var origin=target;
        try{
            var change=SceneSurfaces.choose(this,target.document(),catalog);
            if(change!=null&&origin==target)propose(()->change,"替换远景或地面",lastSelected);
        }catch(IOException ex){status.accept(ex.getMessage());}
    }
    private final JTextField x=coordinate("x"),y=coordinate("y"),z=coordinate("z");
    private final JButton add=button("＋ 添加","room-add",this::addObject);
    private final JButton copy=button("复制","room-copy",this::copyObject);
    private final JButton remove=button("删除","room-delete",this::deleteObject);
    private final JButton move=button("应用","room-apply",this::moveObject);
    private final JButton restore=button("还原","room-revert",this::restoreCoordinates);
    private final JButton scope=button("","room-scope",this::scopeDetails);
    private final JButton local=button("仅改本房间","room-only",()->commit(true));
    private final JButton shared=button("编辑共享地图","room-shared",()->commit(false));
    private final JLabel hint=new JLabel();
    private final JLabel prompt=named(new JLabel(),"room-proposal");
    private final JLabel summary=named(new JLabel(),"room-object-summary");
    private final JPanel decision=new JPanel(new CardLayout());
    private final JButton cancelChoice=button("取消","room-cancel",this::cancel);
    private final JButton details=button("详情","room-details",this::toggleDetails);
    private final RoomObjectDetails inspector=new RoomObjectDetails(this::toggleDetails);
    private Boolean showDetails;
    private boolean roomPage=true;
    private record Move(double x,double y,double z,ScriptEdit edit,PlacementPreview.Shift shift){}
    private Map<EntryId,Move> moves=Map.of();
    private record Property(EntryId id,String key){}
    private record FieldChange(String value,ScriptEdit edit){}
    private Map<Property,FieldChange> fields=Map.of();
    private record State(RoomMapEdit edit,EntryId selection,Map<EntryId,Move> moves,Map<Property,FieldChange> fields,String title){}
    private final java.util.Deque<State> undo=new java.util.ArrayDeque<>(),redo=new java.util.ArrayDeque<>();
    private Runnable changed=()->{};
    void onHistory(Runnable callback){changed=callback;}
    private State state(){return new State(pending,pendingSelection,moves,fields,prompt.getText());}
    private void resetHistory(){undo.clear();redo.clear();fields=Map.of();changed.run();}
    private void remember(){
        undo.push(state());if(undo.size()>100)undo.removeLast();redo.clear();
    }
    boolean available(boolean forward){return !waiting&&!dirty&&!inspector.dirty()&&target!=null&&write&&!(forward?redo:undo).isEmpty();}
    boolean history(boolean forward){
        if(!available(forward))return false;
        State before=state(),after=(forward?redo:undo).pop();
        (forward?undo:redo).push(before);
        pending=after.edit();pendingSelection=after.selection();moves=after.moves();fields=after.fields();
        prompt.setText(after.title());prompt.setToolTipText(after.title());
        controller.cancel();stageMoves();
        var id=forward?after.selection():before.selection();
        if(id!=null&&target.document().entries().stream().anyMatch(e->e.id().equals(id)))controller.select(id);
        else restoreCoordinates();
        updateMode();status.accept("");changed.run();return true;
    }
    private final JLabel empty=new JLabel();
    private final JToggleButton preview=named(new JToggleButton("预览房间"),"room-preview");
    private final JToggleButton grid=named(new JToggleButton("网格"),"room-grid");
    private final EnumMap<Direction,JButton> exits=new EnumMap<>(Direction.class);
    private final JPanel tools=new JPanel(new FlowLayout(FlowLayout.RIGHT,4,0));
    private SceneCatalog catalog;
    private SceneCanvas canvas;
    private MapCanvasController controller;
    private RoomMapEdit.Target target;
    private RoomMapEdit.Target inputSource;
    private DungeonPanel.Selection selection;
    private RoomMapEdit pending;
    private Scope confirmed;
    private EntryId lastSelected,pendingSelection;
    private String lastPath="";
    private long version;
    private boolean updating,write,waiting,dirty;
    private Commit handler=(edit,local)->{throw new IOException("尚未连接工作区");};

    RoomObjectPanel(Consumer<Position> navigate, Consumer<String> status, BooleanSupplier canEdit) {
        super(new BorderLayout(6,3));this.navigate=navigate;this.status=status;this.canEdit=canEdit;
        setName("room-design");setBorder(BorderFactory.createEmptyBorder(5,8,5,6));
        inspector.onEdit(this::enableActions,this::restoreCoordinates);
        summary.addMouseListener(new java.awt.event.MouseAdapter(){
            @Override public void mouseClicked(java.awt.event.MouseEvent e){
                if(SwingUtilities.isLeftMouseButton(e))inspector.openResource();
            }
        });
        EditorStyle.button(listToggle,EditorStyle.Tone.NORMAL);
        listToggle.addActionListener(e->syncDetails());tools.add(listToggle);
        rows.addListSelectionListener(e->{
            if(updating||e.getValueIsAdjusting()||controller==null)return;
            if(dirty){select(lastSelected);return;}
            var item=rows.getSelectedValue();
            controller.select(item==null?null:item.id());
        });
        tools.add(scope);tools.add(grid);tools.add(preview);
        EditorStyle.button(scope,EditorStyle.Tone.QUIET);
        EditorStyle.button(grid,EditorStyle.Tone.QUIET);grid.setIcon(EditorStyle.symbol("grid"));
        EditorStyle.button(preview,EditorStyle.Tone.NORMAL);preview.setIcon(EditorStyle.symbol("eye"));
        for(var action:List.of(add,move,local))EditorStyle.button(action,EditorStyle.Tone.ACCENT);
        for(var action:List.of(copy,shared))EditorStyle.button(action,EditorStyle.Tone.NORMAL);
        EditorStyle.button(remove,EditorStyle.Tone.DELETE);EditorStyle.button(restore,EditorStyle.Tone.QUIET);
        hint.setForeground(EditorStyle.muted());summary.setForeground(EditorStyle.muted());prompt.setForeground(EditorStyle.jade());
        EditorStyle.button(details,EditorStyle.Tone.NORMAL);
        EditorStyle.button(cancelChoice,EditorStyle.Tone.QUIET);
        cancelChoice.setToolTipText("放弃所有待确认的房间修改（Esc）");
        registerKeyboardAction(e->escape(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        preview.addActionListener(e->{
            if(!finishEditing()){preview.setSelected(!preview.isSelected());return;}
            updateMode();
        });
        grid.addActionListener(e->{if(canvas!=null)canvas.repaint();});
        var edit=new JPanel(new BorderLayout(0,2));
        var rows=new JPanel(new GridLayout(3,1,0,3));edit.add(rows);
        var first=new JPanel(new BorderLayout(6,0));
        first.add(new JLabel("对象"),BorderLayout.WEST);first.add(objects);
        var actions=new JPanel(new GridLayout(1,4,3,0));actions.add(details);actions.add(add);actions.add(copy);actions.add(remove);
        first.add(actions,BorderLayout.EAST);rows.add(first);
        var second=new JPanel(new BorderLayout(6,0));
        var fields=new JPanel(new GridLayout(1,3,6,0));
        for(var field:List.of(x,y,z)){
            var group=new JPanel(new BorderLayout(5,0));group.add(new JLabel(field.getName().substring(5).toUpperCase(Locale.ROOT)),BorderLayout.WEST);
            group.add(field);fields.add(group);field.addActionListener(e->moveObject());
            field.getDocument().addDocumentListener(new DocumentListener(){
                public void changedUpdate(DocumentEvent e){inputChanged();}
                public void insertUpdate(DocumentEvent e){inputChanged();}
                public void removeUpdate(DocumentEvent e){inputChanged();}
            });
            field.registerKeyboardAction(e->escape(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),WHEN_FOCUSED);
        }
        second.add(fields);
        var edits=new JPanel(new GridLayout(1,2,3,0));edits.add(move);edits.add(restore);second.add(edits,BorderLayout.EAST);
        rows.add(second);edit.add(hint,BorderLayout.SOUTH);
        objects.addActionListener(e->{
            if(updating||controller==null)return;
            if(dirty){select(lastSelected);status.accept("请先应用或还原坐标");return;}
            Item value=(Item)objects.getSelectedItem();controller.select(value==null?null:value.entry().id());
        });
        var scopePage=new JPanel(new BorderLayout(6,0));
        prompt.setFont(prompt.getFont().deriveFont(Font.BOLD));scopePage.add(prompt);
        var choices=new JPanel(new GridLayout(1,3,5,0));
        choices.add(local);choices.add(shared);choices.add(cancelChoice);scopePage.add(choices,BorderLayout.EAST);
        decision.add(summary,"summary");decision.add(scopePage,"scope");rows.add(decision);
        var view=new JPanel(new GridLayout(3,1,0,3));
        view.add(new JLabel("房间预览  ·  当前不会修改地图"));
        var links=new JPanel(new GridLayout(1,4,5,0));
        for(var direction:Direction.values()){
            var exit=button("向"+direction.label,"room-neighbor-"+direction.name().toLowerCase(Locale.ROOT),()->{
                if(selection!=null&&selection.layout().maze().connected(selection.room().position(),direction))
                    navigate.accept(selection.layout().maze().neighbor(selection.room().position(),direction));
            });
            links.add(exit);exits.put(direction,exit);
        }
        view.add(links);view.add(new JLabel("沿通路切换相邻房间，或点选左侧布局中的房间。"));
        cards.add(empty,"empty");cards.add(edit,"edit");cards.add(view,"view");
        add(cards);
        EditorStyle.surfacePanels(this);tools.setOpaque(false);
        copy.setIcon(EditorStyle.symbol("copy"));remove.setIcon(EditorStyle.symbol("delete"));
        setMinimumSize(new Dimension(290,105));
        detach("正在读取房间…");
    }
    JPanel tools(){return tools;}
    void installDetails(JPanel host) {
        host.add(hierarchy,BorderLayout.WEST);host.add(inspector,BorderLayout.EAST);
        host.addComponentListener(new java.awt.event.ComponentAdapter(){
            @Override public void componentResized(java.awt.event.ComponentEvent event){syncDetails();}
        });
    }
    void roomPage(boolean visible){roomPage=visible;syncDetails();}
    private void toggleDetails(){if(inspector.dirty()){status.accept("请先应用或还原对象属性");return;}showDetails=!inspector.isVisible();syncDetails();}
    private void syncDetails(){
        var host=inspector.getParent();
        boolean visible=host!=null&&roomPage&&target!=null&&!preview.isSelected()
                &&(showDetails==null?host.getWidth()>=1010||inspector.dirty():showDetails);
        hierarchy.setVisible(listToggle.isSelected()&&roomPage&&target!=null&&!preview.isSelected());
        inspector.setVisible(visible);
        details.setText(visible?"收起":"详情");
        details.setToolTipText(visible?"收起对象详情":"显示对象详情、资源路径和放置记录");
    }
    void onCommit(Commit handler){this.handler=handler;}
    void catalog(SceneCatalog value){catalog=value;refreshDetails();enableActions();}
    void writable(boolean value){write=value;enableActions();}
    boolean finishEditing(){
        if(waiting){status.accept("正在应用房间修改，请稍候");return false;}
        if(inspector.dirty()&&target!=null){status.accept("请先应用或还原对象属性");return false;}
        if(dirty){status.accept("请先应用或还原对象坐标");return false;}
        if(pending!=null){status.accept("房间有待确认的修改，请选「仅改本房间」「编辑共享地图」或按 Esc 取消");return false;}
        return true;
    }
    void resetScope(){confirmed=null;}
    void applied(RoomMapEdit change,int id,String path,boolean localCopy) {
        resetHistory();var t=change.target();
        confirmed=new Scope(t.maze(),t.position(),id,path,localCopy||confirmed!=null&&confirmed.local()&&confirmed.matches(t));
        if(localCopy)lastPath=path;
        lastSelected=pendingSelection;pendingSelection=null;
        waiting=false;moves=Map.of();
        suspend("正在刷新对象…");
    }
    void failed(String message){
        resetHistory();waiting=false;pendingSelection=null;moves=Map.of();
        if(target!=null){stageMoves();restoreCoordinates();}
        updateMode();status.accept(message);
    }
    void detach(String message){
        resetHistory();dirty=false;pending=null;inputSource=null;moves=Map.of();
        if(!waiting)pendingSelection=null;
        suspend(message);
    }
    void suspend(String message){
        if(canvas!=null){
            if(controller!=null)controller.cancel();
            if(canvas.interaction==controller)canvas.interaction=null;
            canvas.roomOverlay=null;canvas.cancelRoomEdit=null;canvas.placements.stage(Map.of());
            for(Direction d:Direction.values()){
                var key=arrow(d);
                if(("room-"+d.name()).equals(canvas.getInputMap(WHEN_FOCUSED).get(key)))canvas.getInputMap(WHEN_FOCUSED).remove(key);
                canvas.getActionMap().remove("room-"+d.name());
            }
            canvas.repaint();
        }
        canvas=null;controller=null;selection=null;target=null;hierarchy.setVisible(false);inspector.setVisible(false);
        empty.setText(message);empty.setToolTipText(message);
        pages.show(cards,"empty");tools.setVisible(false);
    }
    void attach(SceneCanvas view, DungeonPanel.Selection room,RoomMapEdit.Target data,long stamp,boolean editable) {
        if(canvas!=null)suspend("正在刷新地图…");
        if(!redo.isEmpty()&&redo.peek().edit()!=null&&(!sameSnapshot(redo.peek().edit().target(),data)||redo.peek().edit().version()!=stamp))resetHistory();
        if(pending!=null&&(!sameSnapshot(pending.target(),data)||pending.version()!=stamp)){
            resetHistory();pending=null;pendingSelection=null;moves=Map.of();status.accept("房间内容已变化，未执行待确认的修改");
        }
        if(dirty&&(inputSource==null||!sameSnapshot(inputSource,data)||stamp!=version||!editable)){
            dirty=false;inputSource=null;
            status.accept("房间内容已变化，已恢复地图中的坐标");
        }
        if(confirmed!=null&&(!confirmed.matches(data)||confirmed.local()&&data.uses().size()>1))confirmed=null;
        boolean same=lastPath.equals(data.path());
        if(!same){lastSelected=null;dirty=false;}
        lastPath=data.path();version=stamp;write=editable;target=data;canvas=view;selection=room;
        var entries=data.document().entries().stream().filter(e->e.type()!=MapEntry.Type.BACKGROUND).toList();
        var painting=new RoomDrawing(view,room,data,entries);
        if(view.scene==null){view.world=painting.bounds();view.error="";}
        controller=new MapCanvasController(view,()->version,this::select,(v,id,a,b,c)->{
            if(v==version&&target==data)proposeMove(id,a,b,c);
        });
        view.cancelRoomEdit=this::escape;stageMoves();
        view.roomOverlay=g->painting.paint(g,lastSelected,preview.isSelected(),grid.isSelected());
        updating=true;
        try{
            rows.setListData(entries.toArray(MapEntry[]::new));hierarchy.refresh(data.names());
            objects.removeAllItems();entries.forEach(entry->objects.addItem(new Item(entry,RoomDrawing.label(data,entry))));
        }finally{updating=false;}
        for(var d:Direction.values()){
            var maze=room.layout().maze();var p=room.room().position();var button=exits.get(d);
            button.setEnabled(maze.connected(p,d));button.setText("向"+d.label+(button.isEnabled()?"  "+maze.neighbor(p,d):""));
            String name="room-"+d.name();
            view.getInputMap(WHEN_FOCUSED).put(arrow(d),name);
            view.getActionMap().put(name,new AbstractAction(){
                @Override public void actionPerformed(ActionEvent e){
                    if(preview.isSelected()){if(button.isEnabled())button.doClick();return;}
                    MapEntry item=current();
                    if(item!=null&&ready()&&!dirty&&!inspector.dirty()){var at=position(item);proposeMove(item.id(),at.x()+d.dx,at.y()+d.dy,at.z());}
                }
            });
        }
        controller.install(data.document(),version,write);
        EntryId wanted=entries.stream().map(MapEntry::id).filter(id->id.equals(lastSelected)).findFirst()
                .orElse(entries.isEmpty()?null:entries.getFirst().id());
        controller.select(wanted);
        if(dirty)refreshDetails();
        updateMode();
    }
    private static boolean sameSnapshot(RoomMapEdit.Target a,RoomMapEdit.Target b){
        return a.maze()==b.maze()&&a.id()==b.id()&&a.position().equals(b.position())&&a.hell()==b.hell()
                &&a.boss()==b.boss()&&a.path().equals(b.path())&&a.dungeonText().equals(b.dungeonText())
                &&a.document().source().text().equals(b.document().source().text())&&a.choices().equals(b.choices());
    }
    private static KeyStroke arrow(Direction d){
        return KeyStroke.getKeyStroke(switch(d){case LEFT->KeyEvent.VK_LEFT;case RIGHT->KeyEvent.VK_RIGHT;
            case UP->KeyEvent.VK_UP;case DOWN->KeyEvent.VK_DOWN;},0);
    }
    private void select(EntryId id){
        updating=true;
        try{
            lastSelected=id;int found=-1;
            for(int i=0;i<objects.getItemCount();i++)if(objects.getItemAt(i).entry().id().equals(id)){found=i;break;}
            objects.setSelectedIndex(found);hierarchy.select(found);
        }finally{updating=false;}
        if(!dirty)restoreCoordinates();
    }
    private MapEntry current(){return objects.getSelectedItem() instanceof Item item?item.entry():null;}
    private boolean ready(){return target!=null&&write&&!waiting&&(pending==null||!moves.isEmpty()||!fields.isEmpty())&&!preview.isSelected();}
    private Move position(MapEntry entry){
        var move=moves.get(entry.id());
        return move!=null?move:new Move(entry.x(),entry.y(),entry.z(),null,PlacementPreview.Shift.ZERO);
    }
    private void stageMoves(){
        var shifts=new LinkedHashMap<EntryId,PlacementPreview.Shift>();
        moves.forEach((id,move)->shifts.put(id,move.shift()));
        hierarchy.updateMoves(shifts);canvas.placements.stage(shifts);
    }
    private void restoreCoordinates(){
        var item=current();var e=item==null?null:position(item);updating=true;
        try{
            x.setText(e==null?"":number(e.x()));y.setText(e==null?"":number(e.y()));z.setText(e==null?"":number(e.z()));
            dirty=false;inputSource=null;
        }finally{updating=false;}
        refreshDetails();enableActions();
    }
    private void refreshDetails(){
        if(target==null)return;
        var entry=current();
        var shift=entry==null?PlacementPreview.Shift.ZERO:position(entry).shift();
        var values=new LinkedHashMap<String,String>();
        if(entry!=null)fields.forEach((key,value)->{if(key.id().equals(entry.id()))values.put(key.key(),value.value());});
        var info=inspector.describe(target,entry,catalog,shift,canvas.scene,values,this::applyDetails);
        boolean linked=inspector.hasResource();
        summary.setForeground(linked?EditorStyle.jade():EditorStyle.muted());
        summary.setCursor(Cursor.getPredefinedCursor(linked?Cursor.HAND_CURSOR:Cursor.DEFAULT_CURSOR));
        summary.setText(info);summary.setToolTipText(linked?"点击打开资源 · "+info:info);
    }
    private void inputChanged(){
        if(updating||current()==null)return;
        var at=position(current());
        dirty=!x.getText().equals(number(at.x()))||!y.getText().equals(number(at.y()))||!z.getText().equals(number(at.z()));
        inputSource=dirty?target:null;
        enableActions();
    }
    private void updateMode(){
        if(target==null)return;
        boolean view=preview.isSelected();
        pages.show(cards,view?"view":"edit");
        ((CardLayout)decision.getLayout()).show(decision,pending==null?"summary":"scope");
        syncDetails();
        tools.setVisible(true);grid.setVisible(!view);
        preview.setText(view?"返回编辑":"预览房间");
        scope.setText(confirmed==null?"本副本 "+target.uses().size()+" 间引用":confirmed.local()?"本房间独立地图":"共享编辑 · "+target.uses().size()+" 间");
        scope.setToolTipText(references());enableActions();
        canvas.repaint();
    }
    private void enableActions(){
        if(target==null)return;
        var entry=current();
        boolean typing=inspector.dirty();
        boolean edit=ready()&&!typing,selected=entry!=null,structure=edit&&!dirty&&pending==null;
        inspector.writable(ready()&&!dirty);
        preview.setEnabled(!typing&&!waiting&&pending==null&&!dirty);
        add.setEnabled(structure&&catalog!=null);
        copy.setEnabled(structure&&selected&&entry.type()!=MapEntry.Type.GATE);remove.setEnabled(copy.isEnabled());
        details.setEnabled(selected||inspector.isVisible());
        rows.setEnabled(!typing&&!dirty&&!waiting);
        objects.setEnabled(!typing&&!dirty&&!waiting&&objects.getItemCount()>0);
        for(var field:List.of(x,y,z))field.setEnabled(edit&&selected);
        if(selected&&entry.type()==MapEntry.Type.GATE)z.setEnabled(false);
        move.setEnabled(edit&&dirty);restore.setEnabled(dirty);
        local.setEnabled(write&&!typing&&!waiting&&!dirty);shared.setEnabled(local.isEnabled());
        cancelChoice.setEnabled(!waiting);
        String tip=typing?"请在右侧应用属性，或按 Esc 还原输入":waiting?"正在应用房间修改…":dirty?"回车应用坐标，Esc 还原输入":
                pending!=null?"仅改本房间会复制地图并保存关联草稿。共享编辑会影响其他引用。Esc 取消。":
                !write?"地图只读 · 请检查当前文档":!selected?"选择对象，或添加后点击画布放置":
                "拖动对象或用方向键微调  ·  Z 为离地高度  ·  空格拖动画面";
        hint(tip);
        controller.install(target.document(),version,edit&&!dirty);
        canvas.interaction=preview.isSelected()||typing||dirty||waiting?null:controller;
    }
    private void hint(String text){hint.setText(text);hint.setToolTipText(text);}
    private void moveObject() {
        var entry=current();if(entry==null||!dirty)return;
        try{proposeMove(entry.id(),value(x),value(y),value(z));}
        catch(IOException failure){status.accept(failure.getMessage());}
    }
    private void proposeMove(EntryId id,double a,double b,double c){
        var entry=current();
        if(entry==null||!entry.id().equals(id))return;
        if(!ready()||!canEdit.getAsBoolean())return;
        try{
            var change=target.document().move(id,a,b,c);
            var next=new LinkedHashMap<>(moves);
            if(change.replacements().isEmpty())next.remove(id);
            else next.put(id,new Move(a,b,c,change,new PlacementPreview.Shift(a-entry.x(),b-entry.y(),c-entry.z())));
            stage(next,fields,id);
        }catch(IOException failure){status.accept("坐标未应用 · "+failure.getMessage());}
    }
    void onOpen(Consumer<String> open){inspector.onOpen(path->{if(finishEditing())open.accept(path);});}
    private void applyDetails(Map<String,String> values){
        var entry=current();
        if(entry==null||dirty||!ready()||!canEdit.getAsBoolean())return;
        var next=new LinkedHashMap<>(fields);
        try{
            for(var pair:values.entrySet()){
                var key=new Property(entry.id(),pair.getKey());
                if(pair.getValue().equals(entry.properties().get(pair.getKey())))next.remove(key);
                else next.put(key,new FieldChange(pair.getValue(),target.document().setField(entry.id(),pair.getKey(),pair.getValue())));
            }
            if(!fields.equals(next))stage(moves,next,entry.id());
        }catch(IOException ex){status.accept("属性未应用 · "+ex.getMessage());}
    }
    private void stage(Map<EntryId,Move> positions,Map<Property,FieldChange> props,EntryId id)throws IOException{
        var edits=new java.util.ArrayList<ScriptEdit>();
        positions.values().forEach(m->edits.add(m.edit()));
        props.values().forEach(p->edits.add(p.edit()));
        if(edits.isEmpty()){cancel();return;}
        var batch=edits.size()==1?edits.getFirst():ScriptEdit.combine("修改房间对象",edits);
        batch.applyTo(target.document().source().text());
        remember();moves=Map.copyOf(positions);fields=Map.copyOf(props);stageMoves();
        offer(batch,fields.isEmpty()?moveSummary():"修改 "+fields.size()+" 项属性"+(moves.isEmpty()?"":" · 移动 "+moves.size()+" 个对象"),id);
    }
    private String moveSummary(){
        if(moves.size()>1)return "已移动 "+moves.size()+" 个对象  ·  可继续调整";
        var remaining=moves.entrySet().iterator().next();
        var moved=target.document().entries().stream().filter(e->e.id().equals(remaining.getKey())).findFirst().orElseThrow();
        var at=remaining.getValue();
        return "移动 "+RoomDrawing.label(target,moved)+destination(at.x(),at.y(),at.z());
    }
    private static String destination(double a,double b,double c){
        return "  →  "+number(a)+", "+number(b)+", "+number(c);
    }
    private void copyObject(){
        var entry=current();if(entry==null)return;
        var id=entry.id();
        propose(()->target.document().copy(id),"复制 "+RoomDrawing.label(target,entry),
                new EntryId(id.section(),id.sectionOccurrence(),id.recordOrdinal()+1));
    }
    private void deleteObject(){
        var entry=current();if(entry==null)return;
        if(confirmed!=null&&JOptionPane.showConfirmDialog(this,"删除 "+RoomDrawing.label(target,entry)+"？",
                confirmed.local()?"从本房间删除":"从共享地图删除",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        propose(()->target.document().remove(entry.id()),"删除 "+RoomDrawing.label(target,entry),entry.id());
    }
    private void addObject(){
        if(!ready()||catalog==null)return;
        var whenOpened=target;
        var choice=RoomAssetPicker.pick(this,catalog);
        if(choice!=null&&target==whenOpened)place(choice.kind(),choice.id());
    }
    void place(EntityScript.Kind kind,int id){
        if(!ready()||pending!=null||catalog==null||dirty)return;
        String path=catalog.entities(kind).get(id);
        if(path==null||!catalog.paths().contains(path)){status.accept("对象不在当前资源包内，请重新选择");return;}
        var original=target;
        controller.placeAt(point->{
            double a=Math.rint(point.getX()),b=Math.rint(point.getY()-SceneCoordinates.ORIGIN_Y);
            if(original==target&&ready())propose(()->target.document().addEntity(kind,id,a,b,0),
                    "添加 "+kind.label()+" #"+id+destination(a,b,0),null);
        });
    }
    private void propose(Command command,String title,EntryId nextSelection){
        if(!ready()||pending!=null||!canEdit.getAsBoolean())return;
        try{
            var change=command.get();
            String result=change.applyTo(target.document().source().text());
            if(result.equals(change.baseline())){restoreCoordinates();return;}
            if(nextSelection==null&&studio.pvf.sceneedit.MapDocument.parse(target.path(),result).entries().size()>target.document().entries().size()){
                // addEntity appends a new native record. The section may itself be new.
                var existing=new java.util.HashSet<EntryId>();
                target.document().entries().forEach(entry->existing.add(entry.id()));
                nextSelection=studio.pvf.sceneedit.MapDocument.parse(target.path(),result).entries().stream()
                        .map(MapEntry::id).filter(id->!existing.contains(id)).findFirst()
                        .orElseThrow(()->new IOException("无法识别新增的对象记录"));
            }
            remember();offer(change,title,nextSelection);
        }catch(Exception error){status.accept("无法修改对象 · "+error.getMessage());}
    }
    private void offer(ScriptEdit change,String title,EntryId nextSelection){
        status.accept("");
        pendingSelection=nextSelection;
        pending=new RoomMapEdit(target,version,change);changed.run();
        restoreCoordinates();
        if(confirmed!=null&&confirmed.matches(target)){commit(false);return;}
        prompt.setText("待确认  ·  "+title);prompt.setToolTipText(title+"  ·  "+references());
        local.setToolTipText("同目录复制地图，注册编号并更新本房间"+(target.automatic()?"，将当前候选固定到本房间":"")+"。可整体撤销。");
        shared.setToolTipText("修改 "+target.path()+"，保存时会一起保存这张地图的草稿。");
        updateMode();
    }
    private void escape(){
        if(waiting||target==null)return;
        if(dirty||inspector.dirty())restoreCoordinates();
        else if(pending!=null)cancel();
        else if(controller!=null)controller.cancel();
    }
    private void cancel(){
        if(waiting||target==null)return;
        resetHistory();pending=null;pendingSelection=null;moves=Map.of();stageMoves();
        restoreCoordinates();updateMode();status.accept("");
        hint("已取消，本次操作没有修改地图  ·  可继续选择或拖动物件");
    }
    private void commit(boolean localCopy){
        if(pending==null||target==null||waiting||inspector.dirty()||dirty||!write||!canEdit.getAsBoolean())return;
        if(pending.version()!=version||!sameSnapshot(pending.target(),target)){
            cancel();status.accept("房间已变化，未应用修改，请重新选择对象");return;
        }
        if(!moves.isEmpty()&&current()!=null)pendingSelection=current().id();
        var change=pending;pending=null;waiting=true;updateMode();
        try{
            handler.apply(change,localCopy);
        }catch(Exception failure){
            waiting=false;pending=change;updateMode();
            status.accept("未应用房间修改 · "+failure.getMessage());
        }
    }
    private String references(){
        if(target==null)return "";
        return target.path()+"\n"+String.join("、",target.uses().stream().limit(20).toList())
                +(target.uses().size()>20?" 等 "+target.uses().size()+" 间":"")+"\n仅统计当前副本，其他副本也可能引用此地图。";
    }
    private void scopeDetails(){
        if(target==null)return;
        String text=references();
        if(confirmed==null||confirmed.local()){
            JOptionPane.showMessageDialog(this,text,"房间引用范围",JOptionPane.INFORMATION_MESSAGE);return;
        }
        if(JOptionPane.showConfirmDialog(this,text+"\n退出共享编辑，下次修改时重新选择范围？","共享编辑",
                JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION){resetScope();updateMode();}
    }
    private static String number(double n){return n==Math.rint(n)?Long.toString((long)n):Double.toString(n);}
    private static double value(JTextField input)throws IOException{
        try{
            String text=input.getText().trim();
            if(!text.matches("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)"))throw new NumberFormatException();
            double n=Double.parseDouble(text);
            if(!Double.isFinite(n))throw new NumberFormatException();
            return n;
        }catch(NumberFormatException e){input.requestFocusInWindow();throw new IOException("请输入有效的坐标数值");}
    }
    private static JTextField coordinate(String axis){return named(new JTextField(4),"room-"+axis);}
    private static JButton button(String text,String name,Runnable action){
        var button=named(new JButton(text),name);button.setMargin(new Insets(3,7,3,7));
        button.addActionListener(e->action.run());return button;
    }
    private static <T extends JComponent> T named(T c,String name){c.setName(name);return c;}
}
