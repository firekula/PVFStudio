package studio.pvf.intellij;

import studio.pvf.preview.*;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** One active player preview. Archive/IMG work never runs on EDT and cancellation never interrupts IO. */
final class GamePreviewPanel extends JPanel implements AutoCloseable {
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"pvf-game-preview");t.setDaemon(true);return t;});
    private final Supplier<NpkResources> resources;
    private final Runnable chooseResources;
    private final JComboBox<Choice> job=new JComboBox<>(),action=new JComboBox<>();
    private java.util.function.Consumer<AnimationLayer> editLayer=layer->{};
    private final LayerFramePicker layerPicker=new LayerFramePicker("game",this::openSelectedLayer);
    private LayerBookmark returning;
    private boolean highlightLayer;
    private final JPanel sourceTools=new JPanel(new BorderLayout(4,0));
    private final JComboBox<String> animationSources=new JComboBox<>();
    private final JButton editAnimation=new JButton("编辑所选 ANI");
    private final JButton openSkill=new JButton("打开关联技能");
    private final JComboBox<Object> effect=new JComboBox<>();
    private final JSpinner level=new JSpinner(new SpinnerNumberModel(1,1,1000,1));
    private final JLabel levelLabel=new JLabel("技能等级"),message=new JLabel("选择装备、装扮或技能");
    private final JButton play=new JButton("播放"),facing=new JButton("朝右"),choose=new JButton("选择资源目录");
    private final JComboBox<String> speed=new JComboBox<>(new String[]{"0.25×","0.5×","1×","2×","4×"});
    private final JComboBox<String> zoom=new JComboBox<>(new String[]{"角色视角","全效果","100%","200%","400%"});
    private final JCheckBox autoPlay=new JCheckBox("自动播放"),loop=new JCheckBox("循环播放",true);
    private final JButton previous=new JButton("◀"),next=new JButton("▶");
    private final JCheckBox attackBoxes=new JCheckBox("攻击框"), hurtBoxes=new JCheckBox("受击框");
    private final JCheckBox boxCoordinates=new JCheckBox("框坐标");
    private final JSlider timeline=new JSlider(1,1,1);
    private final JLabel time=new JLabel("帧 0 / 0");
    private final GameTooltipPanel info=new GameTooltipPanel();
    private final JEditorPane details=new JEditorPane("text/html","");
    private final JLabel itemIcon=new JLabel();
    private final DefaultListModel<Wear> wearing=new DefaultListModel<>();
    private final JList<Wear> outfit=new JList<>(wearing);
    private final Canvas canvas=new Canvas();
    private final JTabbedPane inspector=new JTabbedPane();
    private final JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
    private final javax.swing.Timer timer=new javax.swing.Timer(16,e->requestFrame());
    private final AnimationTimeline.Clock clock=new AnimationTimeline.Clock();
    private final Map<String,Map<String,String>> outfits=new HashMap<>();
    private final Map<String,String> rememberedEffects=new HashMap<>();
    private final Map<String,Integer> levels=new HashMap<>();
    private ResourcePreviewPanel.Source source;
    private Set<String> paths=Set.of();
    private GamePreview model;
    private volatile long generation;
    private boolean changing,closed,act1,mirrored,renderPending,renderAgain,playing,autoPlayPending;
    private String selectedJob="gunner",selectedAction="waiting motion",selectedEffect="";
    private Path settings;
    private long settingsGeneration,choiceRevision;
    private boolean resetSelectedSlot;
    private int selectedFrame=-1;
    private long cursorRevision;
    private boolean chapterTwo;
    private boolean dividerPlaced;
    record LayerBookmark(String path,String job,String action,String effect,int level,boolean mirrored,
                         int frame,boolean pinned,long withinFrame,long cycle,String layerKey,
                         int zoomIndex,double panX,double panY,double freeZoom) {}

    private record Choice(String key,String label){@Override public String toString(){return label;}}
    private record Wear(String slot,String path){@Override public String toString(){return slot+" · "+path.substring(path.lastIndexOf('/')+1);}}
    private record Loaded(GameItemInfo info,GamePreview preview,GamePreview.Rendered frame,String job,String slot,int maximum,int level,java.awt.image.BufferedImage icon,String iconWarning,List<String> animations,int selectedFrame,long position) {}

    GamePreviewPanel(Supplier<NpkResources> resources,Runnable chooseResources) {
        this(resources,chooseResources,p->{});
    }
    GamePreviewPanel(Supplier<NpkResources> resources,Runnable chooseResources,java.util.function.Consumer<String> openEntry) {
        super(new BorderLayout(0,4));this.resources=resources;this.chooseResources=chooseResources;setName("game-preview");setMinimumSize(new Dimension(260,260));
        JPanel header=new JPanel();header.setLayout(new BoxLayout(header,BoxLayout.Y_AXIS));
        JPanel controls=new JPanel(new Wrap(5,3));
        for(String key:CharacterAppearance.JOBS)job.addItem(new Choice(key,jobLabel(key)));
        job.setName("game-job");action.setName("game-action");level.setName("game-level");effect.setName("game-effect");choose.setName("game-choose-resources");
        controls.add(new JLabel("职业"));controls.add(job);controls.add(new JLabel("动作"));controls.add(action);controls.add(facing);controls.add(levelLabel);controls.add(level);controls.add(choose);header.add(controls);
        effect.setMaximumRowCount(12);effect.setToolTipText("配置明确引用的动画、对象初始视觉或已验证的技能配方");header.add(effect);effect.setVisible(false);
        animationSources.setName("game-animation-sources");editAnimation.setName("game-edit-animation");
        animationSources.setToolTipText("当前技能使用的 ANI 文件");
        animationSources.setPrototypeDisplayValue("character/fighter/animation/skill.ani");
        sourceTools.add(animationSources);
        JPanel sourceButtons=new JPanel(new FlowLayout(FlowLayout.RIGHT,3,0));
        sourceButtons.add(openSkill);sourceButtons.add(editAnimation);sourceTools.add(sourceButtons,BorderLayout.EAST);
        openSkill.addActionListener(e->{if(model!=null&&!model.boundSkill().isEmpty())openEntry.accept(model.boundSkill());});
        sourceTools.setVisible(false);header.add(sourceTools);
        header.add(layerPicker);
        layerPicker.onSelectionChanged(()->{highlightLayer=true;canvas.repaint();});
        editAnimation.addActionListener(e->{if(animationSources.getSelectedItem() instanceof String path && paths.contains(path))openEntry.accept(path);});
        message.setBorder(BorderFactory.createEmptyBorder(2,8,3,8));message.setPreferredSize(new Dimension(250,22));header.add(message);add(header,BorderLayout.NORTH);
        canvas.setMinimumSize(new Dimension(180,180));
        details.setName("game-resource-details");details.setEditable(false);
        JPanel information=new JPanel(new BorderLayout());itemIcon.setName("game-item-icon");itemIcon.setBorder(BorderFactory.createEmptyBorder(6,10,2,10));information.add(itemIcon,BorderLayout.NORTH);information.add(scroll(info));inspector.addTab("游戏说明",information);
        JPanel outfitPage=new JPanel(new BorderLayout(0,4));outfit.setName("game-outfit");outfitPage.add(new JScrollPane(outfit));
        JPanel outfitTools=new JPanel(new Wrap(3,3));JButton add=new JButton("选择穿戴…"),remove=new JButton("隐藏部位"),reset=new JButton("重置");
        add.setName("game-outfit-add");remove.setName("game-outfit-hide");reset.setName("game-outfit-reset");outfitTools.add(add);outfitTools.add(remove);outfitTools.add(reset);outfitPage.add(outfitTools,BorderLayout.SOUTH);
        inspector.addTab("穿戴搭配",outfitPage);inspector.addTab("资源",scroll(details));inspector.setMinimumSize(new Dimension(210,150));
        split.setLeftComponent(canvas);split.setRightComponent(inspector);split.setResizeWeight(.7);split.setBorder(null);add(split);
        JPanel footer=new JPanel();footer.setLayout(new BoxLayout(footer,BoxLayout.Y_AXIS));
        JPanel transport=new JPanel(new Wrap(4,2));previous.setName("game-previous");next.setName("game-next");play.setName("game-play");timeline.setName("game-timeline");
        autoPlay.setName("game-autoplay");loop.setName("game-loop");time.setName("game-frame-label");
        previous.setToolTipText("上一帧");next.setToolTipText("下一帧");
        attackBoxes.setName("game-attack-boxes");hurtBoxes.setName("game-hurt-boxes");
        boxCoordinates.setName("game-hit-box-coordinates");boxCoordinates.setVisible(false);
        attackBoxes.setToolTipText("显示当前帧的攻击判定范围（红色）。单击框查看坐标与尺寸。");
        hurtBoxes.setToolTipText("显示当前帧的角色和目标受击范围（蓝色、黄色）。单击框查看坐标与尺寸。");
        boxCoordinates.setToolTipText("同时显示所有判定框的坐标与尺寸。");
        transport.add(previous);transport.add(play);transport.add(next);transport.add(speed);transport.add(autoPlay);transport.add(loop);transport.add(zoom);
        transport.add(attackBoxes);transport.add(hurtBoxes);transport.add(boxCoordinates);transport.add(time);
        speed.setSelectedIndex(2);footer.add(transport);footer.add(timeline);add(footer,BorderLayout.SOUTH);
        job.addActionListener(e->{if(!changing){selectedJob=((Choice)job.getSelectedItem()).key();selectedAction="waiting motion";newPlayback();saveSettings();}});
        action.addActionListener(e->{if(!changing&&action.getSelectedItem() instanceof Choice choice){selectedAction=choice.key();if(source!=null&&source.path().endsWith(".skl"))selectedEffect="actor";newPlayback();saveSettings();}});
        effect.addActionListener(e->{
            if(changing)return;
            selectedEffect=effect.getSelectedItem() instanceof GameEffectRecipes.Effect item?item.key():"";
            if(source!=null){
                rememberedEffects.put(source.path(),selectedEffect);
            }
            newPlayback();
            saveSettings();
        });
        level.addChangeListener(e->{if(!changing){if(source!=null)levels.put(source.path(),((Number)level.getValue()).intValue());reload();saveSettings();}});choose.addActionListener(e->this.chooseResources.run());
        facing.addActionListener(e->{canvas.clearSelection();mirrored=!mirrored;facing.setText(mirrored?"朝左":"朝右");requestFrame();});
        play.addActionListener(e->{if(playing){autoPlayPending=false;pauseAtVisibleFrame();}else startPlayback();});
        previous.addActionListener(e->stepFrame(-1));next.addActionListener(e->stepFrame(1));
        autoPlay.addItemListener(e->{
            autoPlayPending=autoPlay.isSelected();
            if(autoPlayPending)startPendingPlayback();else pauseAtVisibleFrame();
        });
        loop.addItemListener(e->{
            if(model!=null && !loop.isSelected() && clock.milliseconds()>=model.playbackDuration())
                clock.seek(clock.milliseconds()%model.playbackDuration());
            requestFrame();
        });
        speed.addActionListener(e->clock.speed(switch(speed.getSelectedIndex()){case 0->.25;case 1->.5;case 3->2;case 4->4;default->1;}));
        timeline.addChangeListener(e->{if(!changing)seekFrame(timeline.getValue()-1);});
        zoom.addActionListener(e->{canvas.freeZoom=0;canvas.panX=0;canvas.panY=0;canvas.repaint();});
        ActionListener boxVisibility=e->{
            boxCoordinates.setVisible(showBoxes());
            canvas.clearSelection();
            transport.revalidate();
            requestFrame();
            canvas.repaint();
        };
        attackBoxes.addActionListener(boxVisibility);
        hurtBoxes.addActionListener(boxVisibility);
        boxCoordinates.addActionListener(e->canvas.repaint());
        add.addActionListener(e->chooseOutfit());remove.addActionListener(e->{if(outfit.getSelectedValue() instanceof Wear selected){outfits.computeIfAbsent(selectedJob,k->new HashMap<>()).put(selected.slot(),"");reload();saveSettings();}});
        reset.addActionListener(e->{outfits.remove(selectedJob);reload();saveSettings();});
        addComponentListener(new ComponentAdapter(){@Override public void componentResized(ComponentEvent e){responsive();}});
        addHierarchyListener(e->{
            if((e.getChangeFlags()&HierarchyEvent.SHOWING_CHANGED)==0)return;
            if(!isShowing()){
                autoPlayPending=autoPlayPending||playing&&autoPlay.isSelected();
                pause();
            }else{
                long ticket=generation;
                SwingUtilities.invokeLater(()->{if(!closed&&ticket==generation)startPendingPlayback();});
            }
        });
        select(job,selectedJob);level.setVisible(false);levelLabel.setVisible(false);timer.setRepeats(true);
    }
    void onEditLayer(java.util.function.Consumer<AnimationLayer> callback){editLayer=callback;}
    private void openSelectedLayer(AnimationLayer layer){
        if(!playing && layerPicker.isVisible() && model!=null && canvas.frame!=null && canvas.error.isEmpty() && paths.contains(layer.path())
                && canvas.frame.draws().stream().anyMatch(draw->layer.equals(draw.layer())))editLayer.accept(layer);
    }
    private void updateLayers(){
        if(playing || model==null || canvas.frame==null || !canvas.error.isEmpty()){
            layerPicker.setLayers(List.of(),false);
        }else{
            layerPicker.setLayers(canvas.frame.draws().stream().map(GamePreview.Draw::layer)
                    .filter(Objects::nonNull).filter(layer->paths.contains(layer.path())).toList(),true);
        }
    }
    LayerBookmark layerBookmark(){
        var layer=layerPicker.selected();
        if(playing || !layerPicker.isVisible() || source==null || model==null || canvas.frame==null || layer==null)return null;
        int frame=timeline.getValue()-1;
        long elapsed=canvas.frame.milliseconds(),duration=model.playbackDuration();
        long cycle=loop.isSelected() && selectedFrame<0 ? elapsed/duration : 0;
        long within=Math.max(0,elapsed-cycle*duration-model.frameStart(frame));
        return new LayerBookmark(source.path(),selectedJob,selectedAction,selectedEffect,levels.getOrDefault(source.path(),1),
                mirrored,frame,selectedFrame>=0,within,cycle,layer.key(),zoom.getSelectedIndex(),canvas.panX,canvas.panY,canvas.freeZoom);
    }
    void bindPlayback(PreviewPlaybackPreferences prefs){prefs.bind(autoPlay,loop);}
    private static JScrollPane scroll(JComponent pane){var result=new JScrollPane(pane);result.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);result.setBorder(null);return result;}
    private void responsive() {
        int orientation = getWidth() < 610 ? JSplitPane.VERTICAL_SPLIT : JSplitPane.HORIZONTAL_SPLIT;
        if (split.getOrientation() != orientation) {
            split.setOrientation(orientation);
            dividerPlaced = false;
        }
        if (!dividerPlaced && getWidth() > 0 && getHeight() > 0) {
            dividerPlaced = true;
            SwingUtilities.invokeLater(() -> {
                if (closed) return;
                double portion = .7;
                if (resourceEditor != null) {
                    int width = Math.max(1, split.getWidth() - split.getDividerSize());
                    portion = split.getOrientation() == JSplitPane.VERTICAL_SPLIT ? .48 :
                            Math.clamp(1 - 380.0 / width, .45, .7);
                }
                split.setResizeWeight(portion);
                split.setDividerLocation(portion);
            });
        }
        revalidate();
    }
    void mount(Path directory) {
        ++generation;pause();settings=directory.resolve("game-preview.properties");outfits.clear();rememberedEffects.clear();levels.clear();
        Path config=settings;long ticket=++settingsGeneration,revision=choiceRevision;
        worker.execute(()->{var p=new Properties();try{if(Files.isRegularFile(config))try(var stream=Files.newInputStream(config)){p.load(stream);}}catch(IOException ignored){}
            SwingUtilities.invokeLater(()->{if(closed||ticket!=settingsGeneration||revision!=choiceRevision)return;selectedJob=p.getProperty("job","gunner");selectedAction=p.getProperty("action","waiting motion");for(String key:p.stringPropertyNames())if(key.startsWith("outfit.")){String[] bits=key.split("\\.",3);if(bits.length==3)outfits.computeIfAbsent(bits[1],k->new HashMap<>()).put(bits[2],p.getProperty(key));}else if(key.startsWith("effect."))rememberedEffects.put(key.substring(7),p.getProperty(key));else if(key.startsWith("level.")){try{levels.put(key.substring(6),Math.max(1,Math.min(1000,Integer.parseInt(p.getProperty(key)))));}catch(NumberFormatException ignored){}}changing=true;select(job,selectedJob);changing=false;if(source!=null)selectedEffect=rememberedEffects.getOrDefault(source.path(),"");reload();});});
    }
    private void saveSettings(){++choiceRevision;if(settings==null)return;Path config=settings;var p=new Properties();p.setProperty("job",selectedJob);p.setProperty("action",selectedAction);outfits.forEach((j,slots)->slots.forEach((s,path)->p.setProperty("outfit."+j+"."+s,path)));levels.forEach((path,value)->p.setProperty("level."+path,value.toString()));rememberedEffects.forEach((path,value)->p.setProperty("effect."+path,value));worker.execute(()->{try{Path tmp=Files.createTempFile(config.getParent(),"game-preview-",".tmp");try{try(var stream=Files.newOutputStream(tmp)){p.store(stream,"PVF Studio preview choices; does not modify scripts");}Files.move(tmp,config,StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(tmp);}}catch(IOException ignored){}});}
    void setSource(ResourcePreviewPanel.Source value,Set<String> available,boolean legacy){
        setSource(value,available,legacy,false);
    }
    void setSource(ResourcePreviewPanel.Source value,Set<String> available,boolean legacy,boolean chapterTwo){
        setSource(value,available,legacy,chapterTwo,null);
    }
    void setSource(ResourcePreviewPanel.Source value,Set<String> available,boolean legacy,boolean chapterTwo,LayerBookmark bookmark){
        this.chapterTwo=chapterTwo;
        boolean changed=source==null||value==null||!source.path().equals(value.path());source=value;paths=Set.copyOf(available);act1=legacy;
        if(bookmark!=null && value!=null && value.path().equals(bookmark.path())){
            returning=bookmark;pause();autoPlayPending=false;resetSelectedSlot=false;
            selectedJob=bookmark.job();selectedAction=bookmark.action();selectedEffect=bookmark.effect();
            levels.put(value.path(),bookmark.level());
            mirrored=bookmark.mirrored();facing.setText(mirrored?"朝左":"朝右");
            zoom.setSelectedIndex(bookmark.zoomIndex());
            canvas.panX=bookmark.panX();canvas.panY=bookmark.panY();canvas.freeZoom=bookmark.freeZoom();
            highlightLayer=true;layerPicker.prefer(bookmark.layerKey());
            reload();
        }else if(changed){
            returning=null;highlightLayer=false;layerPicker.prefer(null);
            selectedEffect=value==null?"":rememberedEffects.getOrDefault(value.path(),"");
            canvas.panX=canvas.panY=canvas.freeZoom=0;
            resetSelectedSlot=true;
            newPlayback();
        }else reload();
    }
    void resourcesChanged(){reload();}
    private void newPlayback(){
        returning=null;
        pause();selectedFrame=0;clock.seek(0);
        autoPlayPending=source!=null && autoPlay.isSelected();
        reload();
    }
    private void reload() {
        if(closed)return;
        long ticket=++generation;
        if(playing)autoPlayPending=true;
        pause();canvas.clearSelection();renderPending=false;renderAgain=false;model=null;
        updateLayers();
        LayerBookmark bookmark=returning;
        int requestedFrame=selectedFrame;
        long position=clock.milliseconds();
        boolean repeat=loop.isSelected();
        sourceTools.setVisible(false);
        setFrameControls(0,-1);
        play.setEnabled(false);
        if(source==null){canvas.frame=null;canvas.error="选择装备、装扮或技能";canvas.repaint();return;}
        ResourcePreviewPanel.Source snapshot=source;Set<String> files=paths;NpkResources indexed=resources.get();
        String requested=selectedJob,motion=selectedAction,selectedVisual=selectedEffect;int requestedLevel=levels.getOrDefault(snapshot.path(),1);boolean legacy=act1,reset=resetSelectedSlot,mirror=mirrored;
        boolean attacks=attackBoxes.isSelected(),hurts=hurtBoxes.isSelected();
        Map<String,Map<String,String>> wardrobe=new HashMap<>();outfits.forEach((j,slots)->wardrobe.put(j,Map.copyOf(slots)));
        facing.setEnabled(false);
        message.setText("正在组合角色与资源…");canvas.error="正在载入…";canvas.repaint();
        boolean currentChapterTwo=chapterTwo;
        worker.execute(()->{try{
            GameScript.Lookup lookup=p->{if(closed||ticket!=generation)throw new IOException("预览已过期");return p.equals(snapshot.path())?snapshot.text():snapshot.lookup().read(p);};
            String selected=CharacterAppearance.inferJob(snapshot.path(),snapshot.text(),requested,files);var fields=GameScript.fields(snapshot.text());String slot=snapshot.path().endsWith(".equ")?CharacterAppearance.slot(snapshot.text()):"";
            int maximum=Math.max(1,Math.min(1000,GameScript.integer(GameScript.value(fields,"maximum level"),1))),chosen=Math.min(maximum,requestedLevel);
            var clothes=new HashMap<>(wardrobe.getOrDefault(selected,Map.of()));if(reset&&!slot.isEmpty())clothes.remove(slot);
            var options=new GamePreview.Options(selected,motion,clothes,chosen,legacy,selectedVisual,currentChapterTwo);
            GamePreview preview=indexed==null?null:GamePreview.load(snapshot.path(),snapshot.text(),lookup,files,indexed,options);
            var metadata=preview==null?GameItemInfo.read(snapshot.path(),snapshot.text(),lookup,options.level()):preview.info();
            java.awt.image.BufferedImage icon=null;String iconWarning="";
            try{icon=GameTooltipPanel.readIcon(snapshot.text(),indexed);}catch(IOException failure){iconWarning="图标："+failure.getMessage();}
            var animations=new LinkedHashSet<String>();
            if(snapshot.path().endsWith(".chr") && preview!=null) animations.addAll(preview.animationSources());
            if(snapshot.path().endsWith(".skl")){
                if(preview!=null) animations.addAll(preview.animationSources());
                var choices=preview==null?GameEffectRecipes.skillClips(snapshot.path(),snapshot.text(),lookup,files,legacy):preview.effects();
                for(var choice:choices) if(choice.path().endsWith(".ani")) animations.add(choice.path());
                animations.retainAll(files);
            }
            int pinned=preview==null?-1:Math.min(requestedFrame,preview.frameCount()-1);
            long restored=position;
            GamePreview.Rendered initial=null;
            if(preview!=null && preview.frameCount()>0){
                if(bookmark!=null){
                    int frame=Math.clamp(bookmark.frame(),0,preview.frameCount()-1);
                    long start=preview.frameStart(frame);
                    long end=frame+1<preview.frameCount()?preview.frameStart(frame+1):preview.playbackDuration();
                    pinned=bookmark.pinned() || end<=start ? frame : -1;
                    restored=(repeat?bookmark.cycle():0)*preview.playbackDuration()+start+Math.min(bookmark.withinFrame(),Math.max(0,end-start-1));
                }
                if(pinned>=0){
                    restored=preview.frameStart(pinned);
                    initial=preview.renderFrame(pinned,mirror,attacks,hurts);
                }else{
                    if(!repeat)restored=Math.min(restored,preview.playbackDuration());
                    initial=preview.render(!repeat&&restored==preview.playbackDuration()?restored-1:restored,mirror,repeat,attacks,hurts);
                }
            }
            var loaded=new Loaded(metadata,preview,initial,selected,slot,maximum,chosen,icon,iconWarning,List.copyOf(animations),pinned,restored);
            SwingUtilities.invokeLater(()->{if(closed||ticket!=generation)return;accept(loaded,attacks,hurts);});
        }catch(Exception failure){SwingUtilities.invokeLater(()->{if(closed||ticket!=generation)return;canvas.frame=null;canvas.error="预览失败："+failure.getMessage();message.setText("配置无法预览 · 查看代码或重新选择资源");info.showStatus(snapshot.path()+"\n"+canvas.error);facing.setEnabled(true);canvas.repaint();});}});
    }
    private void accept(Loaded loaded,boolean attacks,boolean hurts) {
        returning=null;
        model=loaded.preview();
        boolean skill=source.path().endsWith(".skl");
        boolean playable=model!=null&&model.unavailableReason().isEmpty()&&model.frameCount()>0;
        boolean sameBoxes=attacks==attackBoxes.isSelected() && hurts==hurtBoxes.isSelected();
        canvas.frame=playable&&sameBoxes?loaded.frame():null;
        canvas.error=model==null?"请选择配套的资源目录":model.unavailableReason();
        info.showItem(loaded.info());
        if(info.getParent() instanceof JViewport viewport)viewport.setViewPosition(new Point());
        itemIcon.setIcon(loaded.icon()==null?null:new ImageIcon(loaded.icon()));itemIcon.setVisible(loaded.icon()!=null);itemIcon.setToolTipText(loaded.iconWarning().isEmpty()?"当前配置图标":loaded.iconWarning());
        changing=true;selectedJob=loaded.job();
        if(!CharacterAppearance.JOBS.contains(selectedJob)){
            boolean present=false;
            for(int i=0;i<job.getItemCount();i++)if(job.getItemAt(i).key().equals(selectedJob))present=true;
            if(!present)job.addItem(new Choice(selectedJob,selectedJob));
        }
        select(job,selectedJob);job.setEnabled(!source.path().endsWith(".chr")&&!source.path().contains("/character/"+selectedJob+"/")&&!source.path().startsWith("skill/"+selectedJob+"/"));
        if(resetSelectedSlot){var slots=outfits.get(selectedJob);if(slots!=null)slots.remove(loaded.slot());resetSelectedSlot=false;}
        level.setModel(new SpinnerNumberModel(loaded.level(),1,loaded.maximum(),1));if(source.path().endsWith(".skl"))levels.put(source.path(),loaded.level());level.setVisible(source.path().endsWith(".skl"));levelLabel.setVisible(level.isVisible());
        action.removeAllItems();effect.removeAllItems();effect.addItem(skill?"自动技能动画":"默认效果 / 穿戴外观");wearing.clear();
        if(model!=null){
            if(!playable)action.addItem(new Choice("none","未关联技能动作"));
            model.appearance().actions().forEach((key,value)->{
                String label=model.usingSequence()&&key.equals(model.appearance().action())?"技能预览":CharacterAppearance.actionLabel(key);
                action.addItem(new Choice(key,label.equals(key)&&key.startsWith("etc motion")?"扩展动作 · "+value.substring(value.lastIndexOf('/')+1):label));
            });
            select(action,!playable?"none":model.appearance().action());
            action.setEnabled(playable&&!model.usingSequence());
            if(playable&&!model.usingSequence()&&action.getSelectedItem() instanceof Choice selected)selectedAction=selected.key();
            for(var item:model.effects()){effect.addItem(item);if(item.key().equals(selectedEffect))effect.setSelectedItem(item);}
            if(skill&&model.effects().stream().noneMatch(item->item.key().equals("actor"))){
                var manual=new GameEffectRecipes.Effect("actor","仅角色动作","","","手动查看职业动作");
                effect.addItem(manual);
                if(selectedEffect.equals("actor"))effect.setSelectedItem(manual);
            }
            model.appearance().wearing().forEach((slot,path)->wearing.addElement(new Wear(slot,path.isEmpty()?"（隐藏）":path)));
            canvas.actorView=model.actorBounds();
            details.setText(resourceHtml(model).replace("</body>",loaded.iconWarning().isEmpty()?"</body>":"<p>"+html(loaded.iconWarning())+"</p></body>"));
            message.setText(playable?summary(model.warnings()):model.unavailableReason());
        }else{details.setText("请选择当前 PVF 对应的客户端或 ImagePacks2 目录。");message.setText("属性说明已加载 · 请选择资源目录查看动画");}
        animationSources.setModel(new DefaultComboBoxModel<>(loaded.animations().toArray(String[]::new)));
        boolean character=source.path().endsWith(".chr");
        openSkill.setVisible(character && model!=null && !model.boundSkill().isEmpty());
        if(openSkill.isVisible())openSkill.setToolTipText(model.boundSkill());
        sourceTools.setVisible((skill||character)&&!loaded.animations().isEmpty());
        effect.setVisible(effect.getItemCount()>1);
        changing=false;
        clock.seek(loaded.position());selectedFrame=loaded.selectedFrame();
        if(playable)showFrameTime(loaded.frame(),selectedFrame);else {setFrameControls(0,-1);updateLayers();}
        play.setEnabled(playable);
        facing.setEnabled(playable);
        startPendingPlayback();
        if(playable&&(!sameBoxes||showBoxes()))requestFrame();
        canvas.repaint();
        responsive();
    }
    private void requestFrame() {
        if(model==null||closed||canvas.selectedVolume>=0||!model.unavailableReason().isEmpty())return;
        if(renderPending){renderAgain=true;return;}
        if(model.frameCount()==0)return;
        long duration=model.playbackDuration();
        if(playing&&!loop.isSelected()&&clock.milliseconds()>=duration){
            pause();
            clock.seek(duration);
        }
        GamePreview snapshot=model;
        long ticket=generation,revision=cursorRevision,elapsed=clock.milliseconds();
        boolean mirror=mirrored,repeat=loop.isSelected();
        int pinned=selectedFrame;
        long time=!repeat&&elapsed>=duration?duration-1:elapsed;
        if(!repeat && elapsed>=duration && model.frameStart(model.frameCount()-1)>=duration-1)
            pinned=model.frameCount()-1;
        int renderIndex=pinned;
        boolean attacks=attackBoxes.isSelected(),hurts=hurtBoxes.isSelected();renderPending=true;
        worker.execute(()->{try{var frame=renderIndex>=0?snapshot.renderFrame(renderIndex,mirror,attacks,hurts)
                    :snapshot.render(time,mirror,repeat,attacks,hurts);SwingUtilities.invokeLater(()->{
            if(closed||ticket!=generation)return;
            renderPending=false;boolean again=renderAgain;renderAgain=false;
            // A click pins the frame the user actually saw, even if a later one was being rendered.
            if(canvas.selectedVolume>=0)return;
            if(revision!=cursorRevision || repeat!=loop.isSelected() || attacks!=attackBoxes.isSelected()
                    || hurts!=hurtBoxes.isSelected()){requestFrame();return;}
            canvas.frame=frame;canvas.error="";
            showFrameTime(frame,renderIndex);
            canvas.repaint();
            if(again)requestFrame();
        });}catch(Exception failure){SwingUtilities.invokeLater(()->{if(closed||ticket!=generation)return;renderPending=false;renderAgain=false;if(canvas.selectedVolume>=0)return;pause();message.setText("渲染失败："+failure.getMessage());});}});
    }
    private boolean showBoxes(){return attackBoxes.isSelected() || hurtBoxes.isSelected();}

    private void setFrameControls(int count,int index){
        changing=true;
        timeline.setMaximum(Math.max(1,count));
        timeline.setValue(Math.max(1,index+1));
        changing=false;
        timeline.setEnabled(count>1);
        previous.setEnabled(index>0);
        next.setEnabled(index>=0&&index+1<count);
        time.setText("帧 "+(index+1)+" / "+count);
    }

    private void showFrameTime(GamePreview.Rendered frame,int pinned){
        updateLayers();
        long elapsed=frame.milliseconds();
        if(loop.isSelected())elapsed%=model.playbackDuration();
        setFrameControls(model.frameCount(),pinned>=0?pinned:model.frameAtTime(elapsed));
        time.setToolTipText(frame.milliseconds()+" ms");
        message.setText(summary(frame.warnings()));
    }

    private void stepFrame(int delta){
        if(model!=null && model.frameCount()>0)
            seekFrame(Math.max(0,Math.min(model.frameCount()-1,timeline.getValue()-1+delta)));
    }

    private void seekFrame(int index){
        if(model==null || index<0 || index>=model.frameCount())return;
        autoPlayPending=false;
        pause();canvas.clearSelection();
        layerPicker.setLayers(List.of(),false);
        selectedFrame=index;
        cursorRevision++;
        clock.seek(model.frameStart(index));
        setFrameControls(model.frameCount(),index);
        requestFrame();
    }

    void seekMilliseconds(long time){
        autoPlayPending=false;
        pause();canvas.clearSelection();
        layerPicker.setLayers(List.of(),false);
        selectedFrame=-1;cursorRevision++;
        clock.seek(time);requestFrame();
    }
    private void pauseAtVisibleFrame(){
        boolean wasPlaying=playing;
        pause();
        if(wasPlaying && canvas.frame!=null){
            clock.seek(canvas.frame.milliseconds());
            cursorRevision++; // Discard timer requests issued before the user paused.
        }
    }
    private void pause(){timer.stop();clock.pause();playing=false;play.setText("播放");updateLayers();}
    private void startPendingPlayback(){
        if(model==null||!isShowing())return;
        if(autoPlayPending){
            autoPlayPending=false;
            if(model.usingSequence())zoom.setSelectedIndex(1);
            startPlayback();
        }
    }
    private void startPlayback(){
        if(model==null||!model.unavailableReason().isEmpty()||model.frameCount()==0)return;
        if(selectedFrame==model.frameCount()-1 || clock.milliseconds()>=model.playbackDuration())clock.seek(0);
        canvas.clearSelection();selectedFrame=-1;cursorRevision++;
        clock.play();
        playing=true;updateLayers();
        play.setText("暂停");
        timer.start();
        requestFrame();
    }
    private ResourceDesignPanel<?> resourceEditor;

    void setResourceEditor(ResourceDesignPanel<?> value) {
        if (value == resourceEditor) return;
        boolean layoutChanged = (resourceEditor == null) != (value == null);
        boolean selectEditor = resourceEditor == null || inspector.getSelectedComponent() == resourceEditor;
        if (resourceEditor != null) inspector.remove(resourceEditor);
        resourceEditor = value;
        if (value != null) {
            inspector.addTab(value.designTitle(), value);
            if (selectEditor) inspector.setSelectedComponent(value);
        }
        if (layoutChanged) {
            dividerPlaced = false;
            responsive();
        }
    }

    void deactivate(){
        autoPlayPending=autoPlayPending||playing&&autoPlay.isSelected();
        ++generation;
        pause();canvas.clearSelection();
        renderPending=false;
        renderAgain=false;
    }
    @Override public void close(){if(closed)return;closed=true;++generation;pause();worker.shutdown();}
    private static void select(JComboBox<Choice> box,String key){for(int i=0;i<box.getItemCount();i++)if(box.getItemAt(i).key().equals(key)){box.setSelectedIndex(i);return;}if(box.getItemCount()>0)box.setSelectedIndex(0);}
    private static String jobLabel(String key){return switch(key){case "swordman"->"鬼剑士";case "fighter"->"格斗家";case "mage"->"魔法师";case "priest"->"圣职者";default->"神枪手";};}
    private static String html(String value){return value.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;");}
    private static String summary(List<String> warnings){return warnings.isEmpty()?"角色与动作已组合 · 配置预览":warnings.size()+" 条预览提示 · 在“资源”页查看支持范围";}
    private static String resourceHtml(GamePreview preview){
        var b=new StringBuilder("<html><body><b>组合资源</b>");
        for(var p:preview.appearance().parts()){
            b.append("<p>").append(html(p.slot())).append(" · layer ").append(p.layer()).append("<br>")
                    .append(html(p.animation()).replace("/","/&#8203;")).append("<br>variation ").append(p.variation()).append("</p>");
        }
        b.append("<hr><p>属性显示 PVF 配置值。强化、随机品级和角色加成由游戏计算。</p>");
        String explanation=preview.info().explanation();
        int descriptionStart=preview.info().tooltip().skill()?0:explanation.indexOf("配置触发条件\n");
        if(descriptionStart>=0&&!explanation.isBlank()){
            b.append("<p><b>详细说明</b><br>").append(html(explanation.substring(descriptionStart)).replace("\n","<br>")).append("</p>");
        }
        for(String warning:preview.warnings())b.append("<p>").append(html(warning)).append("</p>");
        return b.append("</body></html>").toString();
    }
    private void chooseOutfit() {
        if(source==null)return;String j=selectedJob;List<String> candidates=paths.stream().filter(p->p.endsWith(".equ")&&(p.startsWith("equipment/character/"+j+"/")||p.startsWith("equipment/character/common/title/"))).sorted().toList();
        var list=new JList<String>();var filter=new JTextField();Runnable apply=()->{String term=filter.getText().toLowerCase(Locale.ROOT);list.setListData(candidates.stream().filter(p->p.contains(term)).toArray(String[]::new));};
        filter.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){apply.run();}public void removeUpdate(DocumentEvent e){apply.run();}public void changedUpdate(DocumentEvent e){apply.run();}});apply.run();
        JPanel content=new JPanel(new BorderLayout(4,4));content.add(filter,BorderLayout.NORTH);content.add(new JScrollPane(list));content.setPreferredSize(new Dimension(620,340));
        if(JOptionPane.showConfirmDialog(this,content,"选择同包穿戴配置（可输入路径筛选）",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION||list.getSelectedValue()==null)return;
        String path=list.getSelectedValue();var snapshot=source;long ticket=generation;
        worker.execute(()->{try{String text=snapshot.lookup().read(path);String slot=text==null?"":CharacterAppearance.slot(text);SwingUtilities.invokeLater(()->{if(closed||ticket!=generation)return;if(slot.isEmpty()){message.setText("配置没有可识别的穿戴部位");return;}outfits.computeIfAbsent(j,k->new HashMap<>()).put(slot,path);reload();saveSettings();});}catch(IOException failure){SwingUtilities.invokeLater(()->{if(!closed&&ticket==generation)message.setText(failure.getMessage());});}});
    }
    /** FlowLayout otherwise reports one-row height even when controls actually wrap. */
    private static final class Wrap extends FlowLayout {
        Wrap(int h,int v){super(FlowLayout.LEFT,h,v);}
        @Override public Dimension minimumLayoutSize(Container target){Dimension d=preferredLayoutSize(target);int width=0;for(Component child:target.getComponents())if(child.isVisible())width=Math.max(width,child.getMinimumSize().width);d.width=width+2*getHgap()+target.getInsets().left+target.getInsets().right;return d;}
        @Override public Dimension preferredLayoutSize(Container target){
            synchronized(target.getTreeLock()){
                int width=target.getParent()!=null&&target.getParent().getWidth()>0?target.getParent().getWidth():target.getWidth();if(width<=0)width=Integer.MAX_VALUE/4;
                Insets in=target.getInsets();int available=Math.max(1,width-in.left-in.right-2*getHgap()),rowWidth=0,rowHeight=0,totalHeight=0,maxWidth=0;
                for(Component child:target.getComponents())if(child.isVisible()){Dimension d=child.getPreferredSize();if(rowWidth>0&&rowWidth+getHgap()+d.width>available){maxWidth=Math.max(maxWidth,rowWidth);totalHeight+=rowHeight+getVgap();rowWidth=0;rowHeight=0;}if(rowWidth>0)rowWidth+=getHgap();rowWidth+=d.width;rowHeight=Math.max(rowHeight,d.height);}
                return new Dimension(Math.max(maxWidth,rowWidth)+in.left+in.right+2*getHgap(),totalHeight+rowHeight+in.top+in.bottom+2*getVgap());
            }
        }
    }
    private final class Canvas extends JPanel {
        private final GamePreviewPainter painter = new GamePreviewPainter();
        private record View(double x,double y,double scale) {}
        GamePreview.Rendered frame;Rectangle2D actorView=new Rectangle2D.Double(-40,-140,80,150);String error="选择装备、装扮或技能";double panX,panY,freeZoom;Point dragging;
        private int selectedVolume=-1;
        private boolean panned;
        Canvas(){
            setName("game-canvas");
            var mouse=new MouseAdapter(){
                @Override public void mousePressed(MouseEvent e){dragging=e.getPoint();panned=false;}
                @Override public void mouseDragged(MouseEvent e){
                    if(dragging==null||!panned&&dragging.distanceSq(e.getPoint())<16)return;
                    panned=true;panX+=e.getX()-dragging.x;panY+=e.getY()-dragging.y;dragging=e.getPoint();repaint();
                }
                @Override public void mouseReleased(MouseEvent e){
                    boolean click=dragging!=null&&!panned&&dragging.distanceSq(e.getPoint())<16&&SwingUtilities.isLeftMouseButton(e);
                    dragging=null;
                    if(click && !pickVolume(e))pickLayer(e);
                }
                @Override public void mouseWheelMoved(MouseWheelEvent e){freeZoom=Math.clamp((freeZoom>0?freeZoom:scale())*Math.pow(1.12,-e.getPreciseWheelRotation()),.1,8);repaint();}
            };
            addMouseListener(mouse);addMouseMotionListener(mouse);addMouseWheelListener(mouse);
        }
        double scale(){if(frame==null)return 1;if(freeZoom>0)return freeZoom;return switch(zoom.getSelectedIndex()){case 0->Math.min(2,Math.max(.25,(getHeight()-48)/Math.max(1,actorView.getHeight())));case 2->1;case 3->2;case 4->4;default->Math.max(.1,Math.min(4,Math.min((getWidth()-36)/Math.max(1,frame.bounds().getWidth()),(getHeight()-48)/Math.max(1,frame.bounds().getHeight()))));};}
        private View view(){
            boolean actor=zoom.getSelectedIndex()==0;
            var bounds=actor?actorView:frame.bounds();
            if(actor&&mirrored)bounds=new Rectangle2D.Double(-bounds.getMaxX(),bounds.getY(),bounds.getWidth(),bounds.getHeight());
            double scale=scale();
            return new View(getWidth()/2.0-bounds.getCenterX()*scale+panX,
                    getHeight()/2.0-bounds.getCenterY()*scale+panY,scale);
        }
        private void clearSelection(){
            if(selectedVolume<0)return;
            selectedVolume=-1;
            repaint();
        }
        private void pickLayer(MouseEvent event){
            if(playing || frame==null || model==null || !error.isEmpty() || !layerPicker.isVisible())return;
            var view=view();
            double x=(event.getX()-view.x())/view.scale(),y=(event.getY()-view.y())/view.scale();
            for(int i=frame.draws().size()-1;i>=0;i--){
                var draw=frame.draws().get(i);
                if(draw.contains(x,y) && paths.contains(draw.layer().path())){
                    highlightLayer=true;layerPicker.select(draw.layer());repaint();return;
                }
            }
            highlightLayer=false;repaint();
        }
        private boolean pickVolume(MouseEvent event){
            if(frame==null||model==null||!error.isEmpty()||!showBoxes())return false;
            var view=view();
            int picked=CombatDebug.pick(visibleVolumes(),view.x(),view.y(),view.scale(),event.getX(),event.getY(),selectedVolume);
            if(picked<0){clearSelection();return false;}
            selectedVolume=picked;
            pause();
            clock.seek(frame.milliseconds());
            showFrameTime(frame,selectedFrame);
            repaint();return true;
        }
        private List<CombatDebug.Volume> visibleVolumes(){
            return CombatDebug.visible(frame.combatVolumes(),attackBoxes.isSelected(),hurtBoxes.isSelected());
        }
        @Override protected void paintComponent(Graphics graphics){super.paintComponent(graphics);var g=(Graphics2D)graphics.create();try{
            if(frame!=null){var view=view();double x=view.x(),y=view.y();
                painter.paint(g,frame,getWidth(),getHeight(),x,y,view.scale(),getBackground());
                var selected=layerPicker.selected();
                if(highlightLayer && !playing && selected!=null && layerPicker.isVisible()){
                    g.setColor(new Color(103,190,245));
                    for(var draw:frame.draws())if(selected.equals(draw.layer())){
                        var bounds=draw.prepared().bounds(draw.mirrored());
                        double left=draw.x()+bounds.getMinX(),right=draw.x()+bounds.getMaxX();
                        if(!Double.isNaN(draw.clipX())){
                            if(draw.mirrored())right=Math.min(right,draw.clipX());else left=Math.max(left,draw.clipX());
                        }
                        if(right>left)g.draw(new Rectangle2D.Double(x+left*view.scale(),y+(draw.y()+bounds.getMinY())*view.scale(),
                                (right-left)*view.scale(),bounds.getHeight()*view.scale()));
                    }
                }
                g.setColor(UIManager.getColor("Label.disabledForeground"));g.drawLine((int)x-7,(int)y,(int)x+7,(int)y);g.drawLine((int)x,(int)y-4,(int)x,(int)y+4);
                if(showBoxes())CombatDebug.paint(g,visibleVolumes(),x,y,view.scale(),boxCoordinates.isSelected(),selectedVolume);
            }else painter.paint(g,null,getWidth(),getHeight(),0,0,1,getBackground());
            if(!error.isEmpty()){g.setColor(getForeground());FontMetrics fm=g.getFontMetrics();String label=error.length()>70?error.substring(0,70)+"…":error;g.drawString(label,Math.max(8,(getWidth()-fm.stringWidth(label))/2),frame==null?getHeight()/2:22);}
        }finally{g.dispose();}}
    }
}
