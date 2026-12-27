package studio.pvf.intellij;

import studio.pvf.preview.NpkResources;
import studio.pvf.preview.CompositionChoice;
import studio.pvf.preview.MonsterAppearance;
import studio.pvf.preview.ActorActionInfo;
import studio.pvf.preview.CombatDebug;
import studio.pvf.preview.PreviewRenderer;
import studio.pvf.preview.ResourceScript;
import studio.pvf.preview.ScenePreview;
import studio.pvf.preview.SceneCamera;
import studio.pvf.preview.AnimationTimeline;
import studio.pvf.preview.AnimationLayer;
import studio.pvf.preview.EntityScript;
import studio.pvf.preview.DungeonPreview;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;

/** One active preview, with its own background queue and stale-result guards. All public calls use EDT. */
final class ResourcePreviewPanel extends JPanel implements AutoCloseable {
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "pvf-resource-preview"); thread.setDaemon(true); return thread;
    });
    private final JButton choose = new JButton("选择资源目录");
    private final JButton refresh = new JButton("刷新预览");
    private final JLabel root = new JLabel("选择客户端或 ImagePacks2 目录");
    private final TaskProgress indexProgress = new TaskProgress("resource-index-progress");
    private final TaskProgress previewProgress = new TaskProgress("resource-load-progress");
    private final JComboBox<Object> references = new JComboBox<>();
    private String requestedTownMap="";
    private final JPanel appearanceTools=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
    private final JComboBox<MonsterAppearance> appearance=new JComboBox<>(new MonsterAppearance[]{MonsterAppearance.FULL});
    private MonsterAppearance requestedAppearance = MonsterAppearance.FULL;
    private final JPanel armorTools=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
    private final JPanel motionTools=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
    private final JComboBox<ScenePreview.ArmorMode> armorMode=new JComboBox<>(ScenePreview.ArmorMode.values());
    private final JPanel actorLinks=new JPanel(new BorderLayout(3,0));
    private final JComboBox<ActorActionInfo.Link> linkedFiles=new JComboBox<>();
    private final JButton openLink=new JButton("打开资源");
    private final JToggleButton stun=new JToggleButton("眩晕样片");
    private Consumer<String> openResource=p->{};
    private Consumer<AnimationLayer> editLayer=layer->{};
    private final LayerFramePicker layers=new LayerFramePicker("resource",layer->editLayer.accept(layer));
    private final JPanel layerSlot=new JPanel(new CardLayout());
    private LayerBookmark pendingBookmark;
    private boolean restoringPose, highlightLayer;
    record LayerBookmark(String path,CompositionChoice motion,MonsterAppearance appearance,ScenePreview.ArmorMode armor,
                         int percent,String variants,int frame,boolean pinned,long time,long frameStart,long duration,long loopStart,
                         long triggeredAt,long hitAt,boolean stun,String layerKey,double panX,double panY,double freeZoom) {
        LayerBookmark withAppearance(MonsterAppearance replacement) {
            return new LayerBookmark(path, motion, replacement, armor, percent, variants, frame, pinned, time,
                    frameStart, duration, loopStart, triggeredAt, hitAt, stun, layerKey, panX, panY, freeZoom);
        }
    }
    private final JSpinner motionPercent=new JSpinner(new SpinnerNumberModel(100,1,400,1));
    private long triggeredAt,hitAt=-1;
    private final JButton armorHit=new JButton("模拟受击");
    private final JTextField variants = new JTextField("0,0", 5);
    private final JButton play = new JButton("播放");
    private final JButton previous = new JButton("◀");
    private final JButton next = new JButton("▶");
    private final JCheckBox autoPlay = new JCheckBox("自动播放");
    private final JCheckBox loop = new JCheckBox("循环播放",true);
    private final JCheckBox sceneLoop = new JCheckBox("强制各轨道循环");
    private final JComboBox<String> speed = new JComboBox<>(new String[]{"0.25×", "0.5×", "1×", "2×", "4×"});
    private final JComboBox<String> zoom = new JComboBox<>(new String[]{"自适应", "25%", "50%", "100%", "200%", "400%"});
    private final JCheckBox collision = new JCheckBox("碰撞区域");
    private final JCheckBox attackBoxes = new JCheckBox("攻击框");
    private final JCheckBox hurtBoxes = new JCheckBox("受击框");
    private final JCheckBox clientViewport = new JCheckBox("客户端视口");
    private final JCheckBox entityMarkers = new JCheckBox("对象标记");
    private final JCheckBox conditionalEntities = new JCheckBox("条件怪物");
    private final JToggleButton options = new JToggleButton("预览设置");
    private final JToggleButton showDetails = new JToggleButton("显示详情");
    private final JLabel legend = new JLabel("红：禁行 · 橙：仅浮空");
    private final JSlider timeline = new JSlider(0, 0, 0);
    private final JLabel frameLabel = new JLabel("尚未选择配置");
    private final JTextArea details = new JTextArea(5, 24);
    private final Canvas canvas = new Canvas();
    private final JPanel roomActions=new JPanel(new BorderLayout(4,0));
    private final JPanel actions=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
    private final JPanel cameraControls=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
    private final JPanel combat=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
    private final JPanel controls=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
    private final JPanel playbackOptions=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
    private final JPanel header=new JPanel(),footer=new JPanel();
    private ResourceWorkspace workspace;
    private final JButton autoBattle=new JButton("自动战斗");
    private final JButton aiDecision=new JButton("AI 判定");
    private final JPanel stageTools=new JPanel(new BorderLayout(4,0));
    private final JPanel stageButtons=new JPanel(new FlowLayout(FlowLayout.RIGHT,0,0));
    private final JPanel stageSettings=new JPanel();
    private final JPanel transport=new JPanel(new BorderLayout(5,0));
    private final JPanel skip=new JPanel(new FlowLayout(FlowLayout.LEFT,1,0));
    private final JPanel rate=new JPanel(new FlowLayout(FlowLayout.RIGHT,3,0));
    private final JButton expand=new JButton("放大",EditorStyle.symbol("expand"));
    private final JCheckBox alphaGrid=new JCheckBox("透明底");
    private final JLabel stageTitle=new JLabel("画面预览",EditorStyle.symbol("film"),SwingConstants.LEFT);
    private final JPanel settingsPanel=new JPanel();
    private final JPanel overlays=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
    private final JLabel previewTitle=new JLabel("资源预览");
    private final DungeonPanel dungeonPanel = new DungeonPanel(this::loadDungeonRoom);
    private final javax.swing.Timer playback = new javax.swing.Timer(100, e -> advance());
    private Future<?> job;
    private NpkResources resources;
    private Path indexedSettings;
    private record MinimapResult(studio.pvf.preview.DungeonMinimap atlas,String reason) {}
    private final Map<String,MinimapResult> minimaps=new LinkedHashMap<>();
    private Future<?> minimapJob;
    private long minimapGeneration;
    private boolean resourcesLoading;
    private Source source;
    private int editorFrame;
    private DungeonEditorPanel.Preview editorDungeon;
    private DungeonEditorPanel editorDungeonPanel;
    private Consumer<DungeonPanel.Selection> editorResolved;
    private MapEditorPanel editorMap;
    private Future<?> thumbnailJob;
    private Runnable resourcesChanged=() -> {};
    private ResourceScript.Animation animation;
    private String animationPath;
    private ScenePreview scene;
    private DungeonPanel.Selection dungeonSelection;
    /** Navigation can share parsed metadata, never the displayed MAP or a running scene. */
    record RoomRevision(long workspaceChange,java.util.Map<String,Long> documents) {
        RoomRevision { documents=java.util.Map.copyOf(documents); }
    }
    private RoomRevision roomRevision;
    private AnimationTimeline.Clock sceneClock = new AnimationTimeline.Clock();
    private long timelineStart;
    private int burstMillis;
    private long generation;
    private long directoryGeneration;
    private boolean changing, playing, closed, userPaused;
    private int currentFrame, detailWarnings, selectedSceneFrame=-1;
    private Path settings;
    private Path archiveParent;

    ResourcePreviewPanel() {
        super(new BorderLayout(0, 6)); setMinimumSize(new Dimension(300, 150));
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        autoBattle.setVisible(false);autoBattle.setName("monster-auto-battle");
        EditorStyle.button(autoBattle,EditorStyle.Tone.ACCENT);
        autoBattle.addActionListener(e->{
            if(source==null)return;
            if(resources==null){choose.doClick();return;}
            boolean resume=playing;pause();
            try{new BattleDialog(this,source,resources).setVisible(true);}
            finally{if(resume)startPlayback();}
        });
        aiDecision.setVisible(false);
        aiDecision.setName("monster-ai-decision");
        EditorStyle.button(aiDecision,EditorStyle.Tone.QUIET);
        aiDecision.addActionListener(e->showAttackDecision());
        stageTitle.setFont(stageTitle.getFont().deriveFont(Font.BOLD,14f));stageTitle.setForeground(EditorStyle.jade());
        stageTools.add(stageTitle);stageTools.add(stageButtons,BorderLayout.EAST);stageTools.setVisible(false);
        stageTools.setMaximumSize(new Dimension(Integer.MAX_VALUE,34));
        header.add(stageTools);
        stageSettings.setLayout(new BoxLayout(stageSettings,BoxLayout.Y_AXIS));
        actions.add(previewTitle); actions.add(choose); actions.add(refresh);
        roomActions.add(actions);header.add(roomActions);
        header.add(indexProgress);
        references.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        references.setToolTipText("选择当前配置中的图标、图片或 ANI 引用");
        header.add(Box.createVerticalStrut(6)); header.add(references);
        appearance.setName("monster-appearance");
        appearance.setToolTipText("选择此怪物在第二章客户端中的外观状态。");
        appearance.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                    boolean selected, boolean focus) {
                var label = value == MonsterAppearance.FULL && appearance.getItemCount() > 1
                        && appearance.getItemAt(1) == MonsterAppearance.RUNE_BLUE ? "黑色符文（初始）" : value;
                return super.getListCellRendererComponent(list, label, index, selected, focus);
            }
        });
        appearanceTools.add(new JLabel("外观状态"));appearanceTools.add(appearance);appearanceTools.setVisible(false);
        stageSettings.add(appearanceTools);
        appearance.addActionListener(e->{
            if (changing || source == null) return;
            requestedAppearance = (MonsterAppearance) appearance.getSelectedItem();
            var pose = layerBookmark();
            pendingBookmark = pose == null ? null : pose.withAppearance(requestedAppearance);
            // Re-indexing can be between clearing and repopulating the motion list. Its
            // completion will load the selected state; cancelling that job loses the list.
            if (references.getSelectedItem() instanceof CompositionChoice) loadSelection();
        });
        armorMode.setName("monster-armor-mode");
        armorTools.add(new JLabel("霸体"));armorTools.add(armorMode);armorTools.setVisible(false);stageSettings.add(armorTools);
        armorMode.addActionListener(e->{if(!changing && scene!=null){hitAt=-1;triggeredAt=sceneClock.milliseconds();renderScene();}});
        armorHit.setName("actor-armor-hit");armorHit.setEnabled(false);
        armorHit.setToolTipText("在当前位置播放霸体受击闪光、抖动和粒子；再次点击可重新开始。");
        armorHit.addActionListener(e->{if(scene==null)return;hitAt=sceneClock.milliseconds();
            selectedSceneFrame=-1;playing=true;sceneClock.play();play.setText("暂停");updateLayers();renderScene();});
        armorTools.add(armorHit);
        linkedFiles.setName("actor-source-files");openLink.setName("actor-open-file");stun.setName("actor-stun-sample");
        actorLinks.add(linkedFiles);actorLinks.add(openLink,BorderLayout.EAST);actorLinks.setVisible(false);stageSettings.add(actorLinks);
        var tip=new JLabel("暂停后可选择图层，编辑对应的动画帧");
        tip.setForeground(EditorStyle.muted());
        layerSlot.setOpaque(false);
        layerSlot.add(layers,"pick");layerSlot.add(tip,"playing");header.add(layerSlot);
        layers.onSelectionChanged(()->{
            highlightLayer=true;
            canvas.highlightedLayer=layers.selected();
            canvas.repaint();
        });
        motionTools.add(new JLabel("动作速度 %"));motionTools.add(motionPercent);
        motionTools.setVisible(false);stageSettings.add(motionTools);header.add(stageSettings);
        motionPercent.setName("actor-motion-percent");
        motionPercent.setToolTipText("身体与装备的 ANI 速度。100% 使用原始时长，霸体颜色和收拢使用场景时间。");
        motionPercent.addChangeListener(e->{
            if(changing || scene==null)return;
            if(selectedSceneFrame>=0)seekSceneFrame(selectedSceneFrame);else renderScene();
        });
        armorTools.add(stun);stun.setVisible(false);
        stun.setToolTipText("播放该次攻击成功触发眩晕后的两层目标效果");
        openLink.addActionListener(e->{var link=(ActorActionInfo.Link)linkedFiles.getSelectedItem();if(link!=null)openResource.accept(link.path());});
        stun.addActionListener(e->{if(stun.isSelected() && scene!=null){
            var actor=scene;submit("载入目标眩晕效果",()->{var sample=actor.stunSample();return new SceneLoaded(sample,sample.render(0,false),"眩晕样片 · 命中触发","");},
                sample->{acceptLoadedScene(sample,sample.sourcePath());stun.setVisible(true);});
        }else loadSelection();});
        JPanel parameters = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        variants.setToolTipText("替换 IMG 路径中的 %02d 等占位符；按顺序输入逗号分隔的整数，回车应用，例如 0,0");
        parameters.add(new JLabel("外观参数")); parameters.add(variants);
        parameters.add(new JLabel("缩放")); parameters.add(zoom);
        settingsPanel.setLayout(new BoxLayout(settingsPanel, BoxLayout.Y_AXIS));
        root.setAlignmentX(LEFT_ALIGNMENT); settingsPanel.add(root); settingsPanel.add(parameters);
        entityMarkers.setToolTipText("显示所有实体的脚下原点及编号；没有可用待机动画的对象始终显示位置标记。");
        conditionalEntities.setToolTipText("同时预览 monster condition 中的候选怪物；不判断游戏中的出现条件，每条配置仅放置一个。");
        clientViewport.setToolTipText("MAP 的原生 640×480 视口；拖动相机受客户端边界限制。缩放只改变显示大小。边框内为实际画面。");
        overlays.add(collision); overlays.add(entityMarkers); overlays.add(conditionalEntities); settingsPanel.add(overlays);
        cameraControls.add(clientViewport); cameraControls.add(options); header.add(cameraControls);
        sceneLoop.setName("resource-track-loop");sceneLoop.setToolTipText("默认各轨道遵循原始 ANI 的 LOOP");
        sceneLoop.setVisible(false);settingsPanel.add(sceneLoop);
        settingsPanel.setVisible(false); header.add(settingsPanel);
        header.add(dungeonPanel);
        options.setName("preview-options"); options.setToolTipText("展开外观、缩放、叠加显示和副本布局选项");
        options.addActionListener(e -> {
            settingsPanel.setVisible(options.isSelected()); dungeonPanel.setOptionsVisible(options.isSelected());roomControls();
            options.setText(options.isSelected() ? "收起设置" : "预览设置"); revalidate();
        });
        clientViewport.addItemListener(e -> { canvas.clientViewport = clientViewport.isSelected(); canvas.resetView(); canvas.repaint(); });
        legend.setVisible(false); settingsPanel.add(legend);
        add(header, BorderLayout.NORTH); add(canvas);
        footer.setLayout(new BoxLayout(footer, BoxLayout.Y_AXIS));
        footer.add(previewProgress);
        attackBoxes.setName("resource-attack-boxes"); hurtBoxes.setName("resource-hurt-boxes");
        attackBoxes.setToolTipText("显示当前帧的攻击判定范围（红色）");
        hurtBoxes.setToolTipText("显示当前帧的受击范围（怪物为黄色，其余为蓝色）");
        combat.add(attackBoxes); combat.add(hurtBoxes); footer.add(combat);
        attackBoxes.addActionListener(e -> { canvas.attackBoxes = attackBoxes.isSelected(); canvas.repaint(); });
        hurtBoxes.addActionListener(e -> { canvas.hurtBoxes = hurtBoxes.isSelected(); canvas.repaint(); });
        controls.add(previous); controls.add(play); controls.add(next); controls.add(speed);
        previous.setPreferredSize(new Dimension(32, 28)); next.setPreferredSize(new Dimension(32, 28));
        autoPlay.setName("resource-autoplay"); loop.setName("resource-loop");
        play.setName("resource-play"); previous.setName("resource-previous"); next.setName("resource-next");
        timeline.setName("resource-timeline"); frameLabel.setName("resource-frame-label");
        autoPlay.setToolTipText("打开资源或切换动作时自动播放");
        playbackOptions.add(autoPlay);playbackOptions.add(loop);
        speed.setSelectedIndex(2); footer.add(controls); footer.add(playbackOptions); footer.add(timeline);
        JPanel summary = new JPanel(new BorderLayout(4, 0)); summary.add(frameLabel); summary.add(showDetails, BorderLayout.EAST); footer.add(summary);
        expand.setName("resource-expand");expand.setToolTipText("切换大画面与编辑视图");
        expand.addActionListener(e->{
            if(workspace!=null){workspace.togglePreview();updateExpansion();}
        });
        alphaGrid.setName("resource-alpha");alphaGrid.setOpaque(false);
        alphaGrid.addActionListener(e->{canvas.inspectAlpha=alphaGrid.isSelected();canvas.repaint();});
        transport.add(skip,BorderLayout.WEST);transport.add(rate,BorderLayout.EAST);
        transport.setVisible(false);footer.add(transport,4);
        details.setEditable(false); details.setLineWrap(true); details.setWrapStyleWord(true);
        details.setOpaque(false); details.setFont(UIManager.getFont("Label.font"));
        details.setText("打开 DGN 查看副本布局并切换房间；MAP/TIL 预览完整场景，ANI/PTL 播放动画或粒子。\n拖动平移、滚轮缩放；碰撞层可查看地块及对象碰撞范围。");
        JScrollPane detailScroll = new JScrollPane(details); detailScroll.setVisible(false); footer.add(detailScroll); add(footer, BorderLayout.SOUTH);
        showDetails.setName("preview-details"); showDetails.setToolTipText("展开资源路径、房间连接与解析诊断");
        showDetails.addActionListener(e -> {
            detailScroll.setVisible(showDetails.isSelected()); updateDetailsLabel(); revalidate();
        });
        choose.addActionListener(e -> chooseDirectory());
        refresh.addActionListener(e -> reloadSource());
        references.addActionListener(e -> { if(!changing){pendingBookmark=null;userPaused=false;loadSelection();} });
        variants.addActionListener(e -> loadSelection());
        collision.addActionListener(e -> {
            canvas.overlay = collision.isSelected(); legend.setVisible(scene != null);
            legend.setEnabled(collision.isSelected()); canvas.repaint();
        });
        autoPlay.addItemListener(e -> {userPaused=false;if(autoPlay.isSelected())startAutomatically();else pauseAtVisibleFrame();});
        loop.addItemListener(e -> {
            if(scene==null || scene.playbackTimeline()==null)return;
            if(!loop.isSelected() && playing){
                long duration=scene.playbackTimeline().duration();
                long now=sceneClock.milliseconds(),pose=scene.motionTime(now,(int)motionPercent.getValue());
                if(duration>0 && pose>=duration){
                    long inCycle=sceneTime(scene.playbackTimeline().positionAt(pose,true));
                    triggeredAt=Math.max(0,triggeredAt-(now-inCycle));
                    hitAt=hitAt<0?-1:Math.max(-1,hitAt-(now-inCycle));
                    sceneClock.seek(inCycle);
                }
            }
            renderScene();
        });
        sceneLoop.addItemListener(e->{if(scene!=null && scene.playbackTimeline()==null)renderScene();});
        addHierarchyListener(e -> {
            if((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED)==0)return;
            if(isShowing())startAutomatically();else pause();
        });
        entityMarkers.addActionListener(e -> { canvas.markers = entityMarkers.isSelected(); canvas.repaint(); });
        conditionalEntities.addActionListener(e -> { if (scene != null) renderScene(); });
        play.addActionListener(e -> {userPaused=playing;if(playing)pauseAtVisibleFrame();else startPlayback();});
        EditorStyle.button(play,EditorStyle.Tone.ACCENT);EditorStyle.button(choose,EditorStyle.Tone.QUIET);
        EditorStyle.button(options,EditorStyle.Tone.QUIET);play.setIcon(EditorStyle.symbol("play"));
        previous.addActionListener(e -> step(-1));
        next.addActionListener(e -> step(1));
        timeline.addChangeListener(e -> {
            if(changing)return;
            if(nativeReplay())seekMilliseconds(timeline.getValue());
            else if(scene!=null && scene.playbackTimeline()==null)seekMilliseconds(timelineStart+timeline.getValue());
            else selectFrame(timeline.getValue()-1);
        });
        speed.addActionListener(e -> { sceneClock.speed(speedFactor()); if (playing) scheduleNext(); });
        zoom.addActionListener(e -> { canvas.zoom = zoom.getSelectedIndex(); canvas.freeZoom = 0;
            if (!canvas.usingClient()) { canvas.panX = 0; canvas.panY = 0; } canvas.repaint(); });
        stageButtons.setOpaque(false);stageTools.setOpaque(false);transport.setOpaque(false);
        skip.setOpaque(false);rate.setOpaque(false);
        frameLabel.setForeground(EditorStyle.muted());frameLabel.setMinimumSize(new Dimension(40,19));
        frameLabel.setPreferredSize(new Dimension(142,23));
        frameLabel.addPropertyChangeListener("text",e->frameLabel.setToolTipText(frameLabel.getText()));
        for(var b:new AbstractButton[]{previous,next,openLink,armorHit,refresh,expand})EditorStyle.button(b,EditorStyle.Tone.NORMAL);
        EditorStyle.button(showDetails,EditorStyle.Tone.QUIET);EditorStyle.button(stun,EditorStyle.Tone.QUIET);
        for(var b:new AbstractButton[]{previous,next,expand,choose,options,refresh,showDetails}){
            b.setBorder(BorderFactory.createEmptyBorder(5,7,5,7));
        }
        for(var check:List.of(autoPlay,loop,sceneLoop,attackBoxes,hurtBoxes,alphaGrid,clientViewport,collision,entityMarkers,conditionalEntities)){
            check.setForeground(EditorStyle.muted());check.setOpaque(false);
        }
        EditorStyle.slider(timeline);
        EditorStyle.surfacePanels(header);EditorStyle.surfacePanels(footer);
        layers.setBackground(EditorStyle.surface());
        references.setName("resource-references");
        references.setRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> list,Object value,int i,boolean selected,boolean focus){
                super.getListCellRendererComponent(list,workspace==null?value:referenceLabel(value),i,selected,focus);
                putClientProperty("html.disable",true);
                setToolTipText(value==null?null:value.toString());
                return this;
            }
        });
        canvas.setName("resource-canvas");
        playback.setRepeats(false); updateControls();
    }

    private static String referenceLabel(Object value){
        if(value==null)return "";
        if(value instanceof SceneOption tile && tile.path().endsWith(".til"))
            return "地块   ·   "+tile.path().substring(tile.path().lastIndexOf('/')+1);
        if(value instanceof SceneOption scene && studio.pvf.preview.ParticleScript.isResourcePath(scene.path()))
            return "完整效果   ·   "+scene.path().substring(scene.path().lastIndexOf('/')+1);
        String path,tag;
        if(value instanceof ResourceScript.Reference ref){path=ref.path();tag=ref.tag();}
        else if(value instanceof CompositionChoice motion){
            if(motion.tag().equals("area"))return motion.label();
            tag=motion.tag();path=motion.reference();
        }else return value.toString();
        String name=switch(tag){
            case "field animation" -> "场景动作";
            case "waiting motion","basic motion","basic action" -> "待机";
            case "walk motion","move motion","move action" -> "移动";
            case "attack motion","attack action" -> "攻击";
            case "damage motion","damage action" -> "受击";
            case "die motion","die action" -> "死亡";
            case "small face" -> "小头像";
            case "big face" -> "大头像";
            case "popup face" -> "弹窗头像";
            case "icon" -> "图标";
            default -> tag;
        };
        if(value instanceof CompositionChoice motion && motion.ordinal()>0)name+=" "+(motion.ordinal()+1);
        if(value instanceof ResourceScript.Reference ref&&ref.animation())name="单独动画";
        String image=path.replace('\\','/');
        image=image.substring(image.lastIndexOf('/')+1);
        return name+"   ·   "+image+(value instanceof ResourceScript.Reference ref && ref.index()>=0 && !ref.animation()&&!ref.particle()?"   #"+ref.index():"");
    }
    void bindWorkspace(ResourceWorkspace nextWorkspace){
        if(workspace==nextWorkspace)return;
        boolean before=workspace!=null;
        workspace=nextWorkspace;
        boolean media=workspace!=null;
        if(before!=media){
            if(media){
                stageButtons.add(autoBattle);stageButtons.add(aiDecision);stageButtons.add(choose);stageButtons.add(options);stageButtons.add(expand);
                skip.add(previous);transport.add(play);rate.add(next);rate.add(loop);rate.add(speed);
                combat.add(alphaGrid);
                settingsPanel.add(stageSettings,0);settingsPanel.add(playbackOptions);
                playbackOptions.add(refresh);
            }else{
                actions.add(choose,1);actions.add(refresh);cameraControls.add(options);
                controls.add(previous);controls.add(play);controls.add(next);controls.add(speed);
                combat.remove(alphaGrid);
                playbackOptions.add(loop);
                footer.add(playbackOptions,3);header.add(stageSettings,5);
            }
            stageTools.setVisible(media);roomActions.setVisible(!media);controls.setVisible(!media);
            transport.setVisible(media);cameraControls.setVisible(!media);
            loop.setText(media?"循环":"循环播放");
            play.setPreferredSize(media?new Dimension(90,32):null);
            references.setPreferredSize(media?new Dimension(140,30):null);
            speed.setPreferredSize(media?new Dimension(71,30):null);
            layers.setBorder(media?BorderFactory.createEmptyBorder(5,0,0,0):null);
            canvas.setToolTipText(media?"拖动平移，滚轮缩放，双击复位":"拖动平移，滚轮缩放");
        }
        updateExpansion();
        revalidate();
    }
    private void updateExpansion(){
        boolean full=workspace!=null&&workspace.fullPreview();
        expand.setText(full?"返回":"放大");expand.setIcon(EditorStyle.symbol(full?"back":"expand"));
    }
    void inspectReference(String owner,String reference,int imageIndex){
        if(source==null || !source.path().equals(owner))return;
        for(int i=0;i<references.getItemCount();i++){
            Object entry=references.getItemAt(i);
            if(imageIndex<0 && entry instanceof CompositionChoice c && c.reference().equalsIgnoreCase(reference)
                    ||entry instanceof ResourceScript.Reference r&&r.path().replace('\\','/').equalsIgnoreCase(reference.replace('\\','/'))
                    &&(imageIndex<0?r.animation():r.index()==imageIndex)){
                references.setSelectedIndex(i);return;
            }
        }
    }
    private void notifyAnimation(){
        if(workspace!=null&&workspace.editor() instanceof AnimationDesignPanel editor && animation!=null)
            editor.onPlayback(currentFrame,playing);
    }

    void bindPlayback(PreviewPlaybackPreferences prefs){prefs.bind(autoPlay,loop);}
    private void startAutomatically(){
        if(autoPlay.isSelected() && !userPaused && isShowing() && !playing && play.isEnabled())startPlayback();
    }
    private void startPlayback(){
        if(!play.isEnabled())return;
        playing=true;play.setText("暂停");updateLayers();
        if(scene!=null){
            var frames=scene.playbackTimeline();
            if((nativeReplay() && sceneClock.milliseconds()>=attackDuration()) ||
                    (!nativeReplay() && frames!=null && timeline.getValue()==frames.frameCount()
                    && sceneClock.milliseconds()>=scene.lastProjectileTime((int)motionPercent.getValue())) ||
                    (burstMillis>0 && timeline.getValue()>=burstMillis-1)){
                sceneClock.seek(0);hitAt=-1;triggeredAt=0;
            }
            selectedSceneFrame=-1;sceneClock.play();renderScene();
        }else if(animation!=null){
            if(currentFrame==animation.frames().size()-1)showFrame(0);else scheduleNext();
        }
    }

    private void step(int direction){
        if(nativeReplay())seekMilliseconds(Math.clamp(sceneClock.milliseconds()+direction*16L,0,attackDuration()));
        else if(scene!=null && scene.playbackTimeline()==null){
            seekMilliseconds(Math.max(0,sceneClock.milliseconds()+direction*16L));
        }else selectFrame(Math.clamp(timeline.getValue()-1+direction,0,Math.max(0,timeline.getMaximum()-1)));
    }
    private void selectFrame(int index){
        userPaused=true;pause();
        if(scene!=null && scene.playbackTimeline()!=null)seekSceneFrame(index);
        else if(animation!=null)showFrame(index);
    }
    private void seekSceneFrame(int index){
        var frames=scene.playbackTimeline();
        if(index<0 || index>=frames.frameCount())return;
        selectedSceneFrame=index;
        sceneClock.seek(sceneTime(frames.frameStart(index)));
        changing=true;timeline.setValue(index+1);changing=false;
        renderScene();
    }
    private boolean nativeReplay(){return scene!=null && scene.nativeEventCount()>0;}
    private int attackDuration(){
        return Math.clamp(Math.max(sceneTime(scene.playbackTimeline().duration()),
                scene.lastProjectileTime((int)motionPercent.getValue())),1,Integer.MAX_VALUE);
    }
    private long sceneTime(long poseTime){
        return scene.actionInfo()==null?poseTime:Math.round(poseTime*100.0/(int)motionPercent.getValue());
    }
    void seekEmitter(String path,long time){
        if(scene!=null && scene.sourceEmitter()!=null && path.equals(animationPath))seekMilliseconds(time);
    }
    void seekMilliseconds(long time){
        if(scene==null)return;
        if(burstMillis>0)time=Math.min(time,burstMillis-1);
        userPaused=true;pause();selectedSceneFrame=-1;sceneClock.seek(time);renderScene();
    }

    void mount(Path directory, Path parent) {
        indexProgress.clear();
        settings = directory.resolve("preview.properties"); archiveParent = parent;
        choose.setEnabled(true);
        root.setText(resources == null ? "选择客户端、ImagePacks2 或 Sprite 目录" : resourceSummary(resources));
        long version = ++directoryGeneration; Path config = settings;
        worker.execute(() -> {
            Path saved = null;
            try {
                Properties properties = new Properties();
                if (Files.isRegularFile(config)) {
                    try (var stream = Files.newInputStream(config)) { properties.load(stream); }
                    String value = properties.getProperty("npk.directory");
                    if (value != null) saved = Path.of(value);
                } else if (parent != null && Files.isDirectory(parent.resolve("ImagePacks2"))) saved = parent.resolve("ImagePacks2");
                else if (parent != null && Files.isDirectory(parent.resolve("Sprite"))) saved = parent.resolve("Sprite");
            } catch (IOException | RuntimeException ignored) { /* A stale preference must not prevent editing. */ }
            Path selected = saved;
            SwingUtilities.invokeLater(() -> { if (!closed && version == directoryGeneration && selected != null) scan(selected); });
        });
    }

    private static String resourceSummary(NpkResources resources) {
        return resources.packCount() + " 个 NPK / " + resources.imageCount() + " 个 IMG"
                + (resources.looseImageCount() == 0 ? "" : "（" + resources.looseImageCount() + " 个独立文件）");
    }

    private void chooseDirectory() {
        JFileChooser chooser = new JFileChooser(); chooser.setDialogTitle("选择客户端、ImagePacks2 或 Sprite 目录（只读）");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        Path initial = resources == null ? archiveParent : resources.directory();
        if (initial != null && Files.isDirectory(initial)) chooser.setCurrentDirectory(initial.toFile());
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            ++directoryGeneration; scan(chooser.getSelectedFile().toPath());
        }
    }
    NpkResources resources() { return Objects.equals(indexedSettings,settings)?resources:null; }
    void chooseResources() { chooseDirectory(); }

    // Also used by the product smoke check, with the same indexing/rendering path as the picker.
    void scan(Path directory) {
        long version = ++directoryGeneration; Path config = settings;
        resourcesLoading=true;++minimapGeneration;minimaps.clear();
        if(editorDungeonPanel!=null)editorDungeonPanel.setMinimap(editorDungeonPanel.minimapImage(),null,"正在索引资源…");
        if(dungeonPanel.isVisible())dungeonPanel.setMinimap(dungeonPanel.minimapImage(),null,"正在索引资源…");
        TaskProgress.Ticket progress = indexProgress.start("resources.discover");
        root.setText("正在索引 NPK / IMG…"); root.setToolTipText(directory.toString()); choose.setEnabled(false);
        worker.execute(() -> {
            try {
                NpkResources indexed = NpkResources.scan(directory, progress::update); String preferenceWarning = "";
                if (config != null) {
                    try {
                        Properties properties = new Properties(); properties.setProperty("npk.directory", indexed.directory().toString());
                        try (var stream = Files.newOutputStream(config)) { properties.store(stream, "PVF Studio resource preview"); }
                    } catch (IOException failure) { preferenceWarning = "；目录设置保存失败"; }
                }
                String suffix = preferenceWarning;
                SwingUtilities.invokeLater(() -> {
                    indexProgress.finish(progress);
                    if (closed || version != directoryGeneration) return;
                    resources = indexed; indexedSettings=config; resourcesLoading=false; choose.setEnabled(true);
                    resourcesChanged.run();
                    root.setText(resourceSummary(indexed)
                            + (indexed.warnings().isEmpty() ? "" : " / " + indexed.warnings().size() + " 条索引提示") + suffix);
                    root.setToolTipText("<html>" + html(indexed.directory().toString()) + "<br>"
                            + html(String.join("\n", indexed.warnings().stream().limit(12).toList())).replace("\n", "<br>") + "</html>");
                    reloadSource();
                });
            } catch (Exception failure) {
                SwingUtilities.invokeLater(() -> {
                    indexProgress.finish(progress);
                    if (closed || version != directoryGeneration) return;
                    resourcesLoading=false;choose.setEnabled(true); root.setText(resources == null ? "NPK 索引失败" : "索引失败，仍使用之前的 NPK 目录");
                    root.setToolTipText(message(failure)); fail(failure);
                });
            }
        });
    }

    void onEditLayer(Consumer<AnimationLayer> listener){editLayer=listener;}

    LayerBookmark layerBookmark(){
        if(pendingBookmark!=null)return pendingBookmark;
        if(playing || source==null || scene==null || !scene.isActionPreview() || canvas.scene==null
                || !(references.getSelectedItem() instanceof CompositionChoice motion))return null;
        var frames=scene.playbackTimeline();
        int frame=scene.playbackFrame(canvas.scene);
        if(frames==null || frame<0)return null;
        var layer=layers.selected();
        return new LayerBookmark(source.path(),motion,requestedAppearance,
                (ScenePreview.ArmorMode)armorMode.getSelectedItem(),(int)motionPercent.getValue(),variants.getText(),
                frame,selectedSceneFrame==frame,canvas.scene.milliseconds(),sceneTime(frames.frameStart(frame)),
                sceneTime(frames.duration()),sceneTime(frames.loopStart()),triggeredAt,hitAt,stun.isSelected(),layer==null?null:layer.key(),
                canvas.panX,canvas.panY,canvas.freeZoom);
    }

    private void showAttackDecision(){
        if(source==null)return;
        var snapshot=source;
        aiDecision.setEnabled(false);
        new SwingWorker<java.util.List<String>,Void>(){
            @Override protected java.util.List<String> doInBackground(){
                return studio.pvf.preview.AttackDecision.ranges(snapshot.path(),snapshot.text(),snapshot.lookup()::read);
            }
            @Override protected void done(){
                aiDecision.setEnabled(true);
                if(source!=snapshot||!aiDecision.isShowing())return;
                try{displayAttackDecision(snapshot,get());}
                catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
                catch(java.util.concurrent.ExecutionException failed){frameLabel.setText("无法读取攻击范围 · "+failed.getCause().getMessage());}
            }
        }.execute();
    }
    private void displayAttackDecision(Source snapshot,java.util.List<String> ranges){
        var fields=new JPanel(new FlowLayout(FlowLayout.LEFT));
        var inputs=new JSpinner[4];
        int[] initial={240,1,0,0};
        String[] labels={"相对 X","相对 Y","目标宽","目标纵深"};
        var body=new JPanel(new BorderLayout(6,8));
        var choices=new DefaultListModel<String>();
        var list=new JList<>(choices);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(8);
        var slots=new java.util.ArrayList<Integer>();
        Runnable run=()->{
            choices.clear();slots.clear();
            var candidates=studio.pvf.preview.AttackDecision.evaluateRanges(ranges,
                    (int)inputs[0].getValue(),(int)inputs[1].getValue(),(int)inputs[2].getValue(),(int)inputs[3].getValue(),
                    ()->java.util.concurrent.ThreadLocalRandom.current().nextInt(10000));
            for(var c:candidates){
                int index=-1;
                for(int i=0;i<references.getItemCount();i++){
                    if(references.getItemAt(i) instanceof CompositionChoice m && m.tag().equals("attack motion")&&m.ordinal()==c.slot()){
                        index=i;break;
                    }
                }
                String name=index<0?"攻击 "+(c.slot()+1)+" · 无动作":references.getItemAt(index).toString();
                String status=!c.enabled()?"关闭":(c.passed()?"通过":"未通过")+" · "+(c.inRange()?"范围内":"范围外")
                        +" · "+(c.fallback()?"后备判定 ":"目标判定 ")+c.chance()+"% · 掷值 "+c.roll();
                choices.addElement("  "+status+"     "+name);
                slots.add(c.passed()?index:-1);
                if(c.passed()&&index>=0&&list.isSelectionEmpty())list.setSelectedIndex(slots.size()-1);
            }
            if(choices.isEmpty())choices.addElement("  缺少完整的 [attack kind] 配置");
        };
        for(int i=0;i<4;i++){
            fields.add(new JLabel(labels[i]));
            inputs[i]=new JSpinner(new SpinnerNumberModel(initial[i],i<2?-9999:0,9999,1));
            fields.add(inputs[i]);inputs[i].addChangeListener(e->run.run());
        }
        var retry=new JButton("重新判定");retry.addActionListener(e->run.run());fields.add(retry);
        body.add(fields,BorderLayout.NORTH);body.add(new JScrollPane(list));
        body.add(new JLabel("<html>朝右，单个有效敌人。每次调整都会重新掷值（0–9999）。<br>选择通过的候选动作播放。判定坐标只用于筛选，离线回放目标固定在前方 240。</html>"),BorderLayout.SOUTH);
        run.run();
        if(JOptionPane.showOptionDialog(this,body,"AI 攻击候选 · 单次判定",JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE,null,new String[]{"播放所选攻击","关闭"},"播放所选攻击")!=0||snapshot!=source)return;
        int row=list.getSelectedIndex();
        if(row<0||row>=slots.size()||slots.get(row)<0)return;
        references.setSelectedIndex(slots.get(row));
        userPaused=false;
    }

    void setSource(Source value){setSource(value,null);}
    void setSource(Source value,LayerBookmark bookmark) {
        aiDecision.setVisible(value!=null&&!value.chapterTwo()&&value.path().endsWith(".mob"));
        autoBattle.setVisible(aiDecision.isVisible());
        if(editorMap!=null)editorMap.detach();
        if(editorDungeonPanel!=null){editorDungeonPanel.captureView(canvas);editorDungeonPanel.roomEditor().detach("正在切换编辑器…");}
        editorDungeon=null; editorDungeonPanel=null; editorResolved=null; editorMap=null;roomRevision=null;canvas.interaction=null; references.setVisible(true);
        boolean sameSource=source!=null && value!=null && source.path().equals(value.path()) && source.chapterTwo()==value.chapterTwo();
        LayerBookmark restore=bookmark!=null?bookmark:sameSource?layerBookmark():null;
        pendingBookmark=restore!=null && value!=null && value.path().equals(restore.path())?restore:null;
        restoringPose=false;
        if (!sameSource) {
            requestedAppearance = MonsterAppearance.FULL;
            layers.prefer(null);highlightLayer=false;
            userPaused=false;editorFrame=0;requestedTownMap="";
            changing=true;appearance.setSelectedItem(MonsterAppearance.FULL);changing=false;
            changing=true;armorMode.setSelectedItem(ScenePreview.ArmorMode.AUTO);motionPercent.setValue(100);changing=false;
        }
        if(pendingBookmark!=null){
            userPaused=true;
            changing=true;
            if (bookmark != null) requestedAppearance = bookmark.appearance();
            appearance.setSelectedItem(requestedAppearance);
            armorMode.setSelectedItem(pendingBookmark.armor());
            motionPercent.setValue(pendingBookmark.percent());
            variants.setText(pendingBookmark.variants());
            changing=false;
        }
        if(!sameSource){appearanceTools.setVisible(false);}
        boolean monster=value!=null && value.path().endsWith(".mob");
        armorTools.setVisible(monster);motionTools.setVisible(monster);
        source = value;
        String key=value==null?"":value.path();
        boolean isAni=isAnimationEditor(key);
        canvas.studioStage=workspace!=null;
        stageTitle.setText(isAni?"动画预览":key.endsWith(".npc")?"场景形象":key.endsWith(".mob")||key.endsWith(".obj")?"动作预览":
                studio.pvf.preview.ParticleScript.isResourcePath(key)?"粒子预览":key.endsWith(".twn")?"城镇预览":key.endsWith(".til")?"地块预览":"画面预览");
        if(workspace!=null&&isAni)references.setVisible(false);
        actorLinks.setVisible(false);stun.setVisible(false); invalidatePreview();
        dungeonPanel.setVisible(false); dungeonSelection = null;
        Object selected = references.getSelectedItem(); String selectedName = selected == null ? "" : selected.toString();
        changing = true; references.removeAllItems(); changing = false;
        if (source == null) { frameLabel.setText("尚未选择配置"); details.setText("打开 .ani 或包含图片、动画引用的配置后预览。"); return; }
        Source snapshot = source;
        if (isAnimationEditor(snapshot.path())) {
            changing = true; references.addItem("当前动画 · " + snapshot.path()); changing = false;
            loadSelection();
        } else submit("解析资源引用", () -> {
            var options=new ArrayList<Object>(CompositionChoice.forSource(snapshot.path(),snapshot.text()));
            options.addAll(ResourceScript.references(snapshot.text()));
            return options;
        }, found -> {
            changing = true;
            if (snapshot.path().toLowerCase(Locale.ROOT).endsWith(".dgn")) references.addItem(new DungeonOption(snapshot.path()));
            if (isScene(snapshot.path())) references.addItem(new SceneOption(snapshot.path()));
            for (Object reference : found) references.addItem(reference);
            for (int i = 0; i < references.getItemCount(); i++)
                if (sameSource && references.getItemAt(i).toString().equals(selectedName)) references.setSelectedIndex(i);
            if(pendingBookmark!=null){
                references.setSelectedItem(pendingBookmark.motion());
                if(!pendingBookmark.motion().equals(references.getSelectedItem()))pendingBookmark=null;
            }
            if(!requestedTownMap.isEmpty()) selectTownOption(requestedTownMap);
            changing = false;
            if (references.getItemCount() == 0) { frameLabel.setText("没有可预览的资源引用"); details.setText("支持 DGN 副本、MAP/TIL 场景、带帧号的 .img 引用，以及 .ani 动画引用。"); }
            else loadSelection();
        });
    }

    void selectTownArea(String owner,String reference) {
        if(source==null || !source.path().equals(owner))return;
        String path=reference.replace('\\','/').toLowerCase(Locale.ROOT);
        requestedTownMap=path.startsWith("map/")?path:"map/"+path;
        selectTownOption(requestedTownMap);
    }
    private void selectTownOption(String map){
        for(int i=0;i<references.getItemCount();i++){
            if(references.getItemAt(i) instanceof CompositionChoice c && c.tag().equals("area") && c.reference().equals(map)){
                if(i!=references.getSelectedIndex())references.setSelectedIndex(i);
                break;
            }
        }
    }

    private void reloadSource() {
        if(editorDungeon!=null)setDungeonEditorSource(source,editorDungeon,editorResolved,editorDungeonPanel);
        else if(editorMap!=null)setMapEditorSource(source,editorMap); else setSource(source);
    }

    void setMapEditorSource(Source value,MapEditorPanel panel) {
        setSource(value); editorMap=panel; panel.attach(canvas); references.setVisible(false); roomControls();
    }

    void setDungeonEditorSource(Source value, DungeonEditorPanel.Preview selected, Consumer<DungeonPanel.Selection> resolved,DungeonEditorPanel panel) {
        setDungeonEditorSource(value,selected,resolved,panel,null);
    }
    void setDungeonEditorSource(Source value,DungeonEditorPanel.Preview selected,Consumer<DungeonPanel.Selection> resolved,
                                DungeonEditorPanel panel,RoomRevision revision){
        var known=revision!=null&&revision.equals(roomRevision)&&panel==editorDungeonPanel&&dungeonSelection!=null
                &&source!=null&&value!=null&&value.path().equals(source.path())&&value.text().equals(source.text())
                ?dungeonSelection.dungeon():null;
        roomRevision=revision;
        if(editorMap!=null)editorMap.detach();
        editorMap=null; canvas.interaction=null;
        pendingBookmark=null;restoringPose=false;
        if(editorDungeonPanel!=null){editorDungeonPanel.captureView(canvas);editorDungeonPanel.roomEditor().suspend("正在读取房间…");}
        editorDungeonPanel=panel;
        appearanceTools.setVisible(false);armorTools.setVisible(false);actorLinks.setVisible(false);motionTools.setVisible(false);
        editorDungeon=selected; editorResolved=resolved; references.setVisible(false);
        source=value; invalidatePreview(); dungeonPanel.setVisible(false); dungeonSelection=null;
        if(value==null||selected==null)return;
        loadMinimap(panel);
        var indexed=resources;boolean conditional=conditionalEntities.isSelected();int[] values;
        try{values=variantValues();}catch(IOException invalid){fail(invalid);return;}
        canvas.error="正在读取房间…";frameLabel.setText(canvas.error);
        submit("载入所选副本房间",() -> {
            var dungeon=known!=null?known:DungeonPreview.load(value.path(),value.text(),value.lookup()::read);
            if(selected.maze()>=dungeon.definition().mazes().size())throw new IOException("所选布局已不存在");
            var room=DungeonEditorPreview.resolve(dungeon,selected);
            if(room==null||room.map()==null)return new EditorRoom(room,null,null,"");
            String path=room.map().path(),raw=value.lookup().read(path);
            if(raw==null||!room.map().info().equals(studio.pvf.preview.DungeonScript.map(raw)))
                throw new IOException("地图内容已变化，请重新加载房间");
            var target=RoomMapEdit.Target.resolve(value.text(),selected.maze(),room,raw,value.lookup()::read);
            if(indexed==null)return new EditorRoom(room,target,null,"选择资源目录可显示场景贴图");
            try{
                var gates=dungeon.gates(room.layout(),room.room(),room.map(),room.cleared(),room.bossCondition());
                String text=target.document().source().text();
                var data=ScenePreview.loadRoom(path,text,value.lookup()::read,indexed,gates,value.chapterTwo(),values);
                var rendered=data.render(0,false,conditional);
                if(rendered.draws().isEmpty())return new EditorRoom(room,target,null,"没有可绘制的图层，请检查资源目录和地图引用");
                return new EditorRoom(room,target,new SceneLoaded(data,rendered,path,text),"");
            }catch(IOException failure){return new EditorRoom(room,target,null,message(failure));}
        }, result -> {
            if(!panel.matches(value.text(),selected))return;
            var room=result.room();
            if(room==null){
                canvas.error="此位置还没有房间，请在地图绑定中创建或连接";
                frameLabel.setText(canvas.error);details.setText(canvas.error);panel.roomEditor().detach(canvas.error);canvas.repaint();return;
            }
            resolved.accept(room);
            if(room.map()==null){panel.roomEditor().detach("未找到可用地图，请检查「地图绑定」");loadDungeonRoom(room);return;}
            dungeonSelection=room;
            if(result.scene()!=null)acceptLoadedScene(result.scene(),room.map().path());
            else{
                canvas.sceneSourcePath=result.target().path();canvas.sceneSourceText=result.target().document().source().text();
                canvas.error="";frameLabel.setText("坐标示意图 · "+result.notice());
                details.setText(result.notice()+"\n"+room.description()+"\n"+String.join("\n",result.target().document().diagnostics()));
                details.setCaretPosition(0);detailWarnings=indexed==null?0:1;updateDetailsLabel();
            }
            panel.attachRoom(canvas,room,result.target());
            canvas.repaint();
        });
    }
    private record EditorRoom(DungeonPanel.Selection room,RoomMapEdit.Target target,SceneLoaded scene,String notice){}

    private void loadSelection() {
        if(editorDungeon!=null) { reloadSource(); return; }
        invalidatePreview();
        if(editorMap!=null)editorMap.attach(canvas);
        dungeonPanel.setVisible(false); dungeonSelection = null;
        if (source == null) return;
        Source snapshot = source; Object selected = editorMap==null?references.getSelectedItem():new SceneOption(snapshot.path());
        actorLinks.setVisible(false);stun.setVisible(false);stun.setSelected(false);triggeredAt=0;hitAt=-1;armorHit.setEnabled(false);
        if (selected == null) return;
        canvas.stillImage=workspace!=null && selected instanceof ResourceScript.Reference ref && !ref.animation() && !ref.particle();
        if(workspace!=null && snapshot.path().endsWith(".npc"))stageTitle.setText(canvas.stillImage?"头像预览":"场景形象");
        roomControls();
        if (selected instanceof DungeonOption) {
            frameLabel.setText("读取副本布局与房间候选…"); canvas.error = "加载副本…"; canvas.repaint();
            submit("载入副本布局与房间候选", () -> DungeonPreview.load(snapshot.path(), snapshot.text(), snapshot.lookup()::read), loaded -> {
                String image=studio.pvf.preview.DungeonMinimap.image(snapshot.text());dungeonPanel.install(loaded,image);
                loadMinimap(image,result -> dungeonPanel.setMinimap(image,result.atlas(),result.reason()),() -> source==snapshot&&editorDungeonPanel==null&&dungeonPanel.isVisible());
                if (dungeonPanel.selection() == null) fail(new IOException("布局没有可预览的房间；请检查 greed 与起点配置"));
            });
            return;
        }
        if(!(selected instanceof CompositionChoice) || !snapshot.chapterTwo())appearanceTools.setVisible(false);
        if (resources == null) { frameLabel.setText("请先选择资源目录（NPK 或 Sprite/IMG）"); canvas.error="选择配套的贴图目录后可预览";canvas.repaint();return; }
        if (selected instanceof SceneOption || selected instanceof CompositionChoice || selected instanceof ResourceScript.Reference r && r.particle()) {
            frameLabel.setText("读取场景地块与动画…"); canvas.error = "加载场景…"; canvas.repaint();
            int[] values;
            try { values = variantValues(); } catch (IOException failure) { fail(failure); return; }
            NpkResources indexed = resources;
            boolean conditional = conditionalEntities.isSelected();
            var selectedAppearance = requestedAppearance;
            boolean emitterPage=workspace!=null && workspace.editor() instanceof ParticleDesignPanel && selected instanceof SceneOption;
            var armor=(ScenePreview.ArmorMode)armorMode.getSelectedItem();
            submit("载入地图、地块与场景资源", () -> {
                String path = snapshot.path(), text = snapshot.text();
                if (selected instanceof ResourceScript.Reference ref) {
                    text = null;
                    for (String candidate : ResourceScript.animationCandidates(snapshot.path(), ref.path())) {
                        text = snapshot.lookup().read(candidate); if (text != null) { path = candidate; break; }
                    }
                    if (text == null) throw new IOException("找不到粒子配置 " + ref.path());
                }
                ScenePreview loaded;
                if(selected instanceof CompositionChoice c && c.tag().equals("area")){
                    path=c.reference();text=snapshot.lookup().read(path);
                    if(text==null)throw new IOException("区域地图未找到："+path);
                    loaded=ScenePreview.load(path,text,snapshot.lookup()::read,indexed,snapshot.chapterTwo(),values);
                }else if(selected instanceof CompositionChoice c){
                    loaded=ScenePreview.actor(path,text,c,selectedAppearance,snapshot.chapterTwo(),snapshot.lookup()::read,indexed,values);
                }else loaded=ScenePreview.load(path, text, snapshot.lookup()::read, indexed,snapshot.chapterTwo(), values);
                int burst=emitterPage && loaded.sourceEmitter()!=null?ParticleDesignPanel.burstWindow(loaded.sourceEmitter()):0;
                var rendered=loaded.render(burst/3,false,conditional,armor,0,100,-1,loaded.playbackTimeline()==null?-1:0);
                return new SceneLoaded(loaded,rendered,path,text,burst);
            }, loaded -> {
                var states = loaded.scene().appearanceChoices();
                changing = true;
                appearance.setModel(new DefaultComboBoxModel<>(states.toArray(MonsterAppearance[]::new)));
                requestedAppearance = states.contains(selectedAppearance) ? selectedAppearance : MonsterAppearance.FULL;
                appearance.setSelectedItem(requestedAppearance);
                changing = false;
                acceptLoadedScene(loaded, loaded.sourcePath());
                appearanceTools.setVisible(loaded.scene().hasPartStages());
                var actionInfo=loaded.scene().actionInfo();
                if(actionInfo!=null){
                    linkedFiles.removeAllItems();for(var link:actionInfo.links())linkedFiles.addItem(link);
                    actorLinks.setVisible(linkedFiles.getItemCount()>0);stun.setVisible(actionInfo.hasStun());
                    if(pendingBookmark!=null && pendingBookmark.stun() && actionInfo.hasStun())stun.doClick(0);
                }
            });
            return;
        }
        submit("载入动画配置", () -> {
            if (selected instanceof ResourceScript.Reference ref) {
                if (!ref.animation()) return new Loaded(snapshot.path(), new ResourceScript.Animation(false,
                        List.of(ResourceScript.Frame.still(ref.path(), ref.index())), List.of()));
                for (String path : ResourceScript.animationCandidates(snapshot.path(), ref.path())) {
                    String text = snapshot.lookup().read(path);
                    if (text != null) return new Loaded(path, ResourceScript.animation(text));
                }
                throw new IOException("找不到 ANI：" + ref.path() + "；尝试 "
                        + String.join("、", ResourceScript.animationCandidates(snapshot.path(), ref.path())));
            }
            return new Loaded(snapshot.path(), ResourceScript.animation(snapshot.text()));
        }, loaded -> {
            animationPath = loaded.path(); animation = loaded.animation();
            if(workspace!=null)canvas.world=loaded.boxes();
            if (animation.frames().isEmpty()) {
                frameLabel.setText("空动画 · FRAME MAX 0"); details.setText(animationPath + "\n此配置没有动画帧。");
                updateControls(); return;
            }
            int initial = isAnimationEditor(snapshot.path()) ? Math.min(editorFrame, animation.frames().size()-1) : 0;
            setTimeline(1,animation.frames().size(),initial+1);
            updateControls(); showFrame(initial);startAutomatically();
        });
    }

    void selectEditorFrame(String path, int index) {
        if (source == null || !source.path().equals(path) || index < 0) return;
        editorFrame = index;
        userPaused=true;pause();
        if (animation != null && index < animation.frames().size()) {
            showFrame(index);
        }
    }

    private static boolean isAnimationEditor(String path) {
        String name = path.toLowerCase(Locale.ROOT);
        return name.endsWith(".ani") || name.endsWith(".ani_new") || studio.pvf.workspace.BinaryAniCodec.isVariant(name);
    }

    private void showFrame(int index) {
        if (animation == null || index < 0 || index >= animation.frames().size()) return;
        playback.stop(); currentFrame=index;
        if(!playing){canvas.prepared=null;canvas.error="读取帧…";canvas.repaint();}
        if(source!=null&&isAnimationEditor(source.path()))editorFrame=index;
        notifyAnimation();
        changing = true; timeline.setValue(index+1); changing = false;
        ResourceScript.Frame frame = animation.frames().get(index); NpkResources indexed = resources;
        var kind = animationPath.toLowerCase(Locale.ROOT).startsWith("monster/")
                ? CombatDebug.Kind.ENEMY_HURT : CombatDebug.Kind.PLAYER_HURT;
        canvas.frameBoxes = new CombatDebug.Layer(frame.combat(),kind,animationPath,0,0,false,1);
        frameLabel.setText(canvas.stillImage?"读取图片…":"帧 " + (index + 1) + " / " + animation.frames().size() + " · " + frame.delay() + " ms");
        int[] values;
        try {
            values = variantValues();
            if(workspace!=null && workspace.editor() instanceof AnimationDesignPanel editor)editor.setVariants(values);
        } catch (IOException failure) { fail(failure); return; }
        submit("解码图片帧", () -> frame.image().isEmpty() ? null : PreviewRenderer.prepare(frame,
                indexed.sprite(NpkResources.substitute(frame.image(), values), frame.index())), prepared -> {
            canvas.prepared = prepared; canvas.blankFrame=prepared==null; canvas.error = "";
            if(prepared!=null && canvas.stillImage){
                var image=prepared.source();
                canvas.world=prepared.bounds(false);
                frameLabel.setText("图号 #"+image.requestedFrame()+"    ·    "+image.image().getWidth()+" × "+image.image().getHeight()+" px");
            }else if (prepared != null && canvas.world == null) {
                // Fix the view for the animation's full native canvas, so trim changes do not cause jitter.
                var source = prepared.source();
                java.awt.geom.AffineTransform full = new java.awt.geom.AffineTransform(prepared.transform());
                full.translate(-source.x(), -source.y());
                canvas.world = full.createTransformedShape(new Rectangle2D.Double(0, 0,
                        Math.max(source.canvasWidth(), source.image().getWidth()),
                        Math.max(source.canvasHeight(), source.image().getHeight()))).getBounds2D();
                canvas.world = canvas.world.createUnion(new Rectangle2D.Double(-16, -16, 32, 32));
            }
            String description = animationPath + "\n";
            if (prepared == null) description += "空白帧";
            else description += prepared.source().pack().getFileName() + "\n" + prepared.source().img()
                    + " #" + prepared.source().requestedFrame()
                    + (prepared.source().requestedFrame() == prepared.source().resolvedFrame() ? "" : " → 链接帧 #" + prepared.source().resolvedFrame());
            description += "\n位置 " + frame.x() + ", " + frame.y() + " · 缩放 " + frame.scaleX() + ", " + frame.scaleY()
                    + " · 旋转 " + frame.rotation() + " rad";
            if (!animation.warnings().isEmpty()) description += "\n" + String.join("\n", animation.warnings().stream().limit(4).toList());
            detailWarnings = animation.warnings().size(); updateDetailsLabel();
            details.setText(description); details.setCaretPosition(0); canvas.repaint(); scheduleNext();
        });
    }

    private void advance() {
        if (scene != null) {
            if (!playing || !isShowing()) { pause(); return; }
            renderScene(); return;
        }
        if (!playing || animation == null || !isShowing()) { pause(); return; }
        int index = currentFrame + 1;
        if (index == animation.frames().size()) { if (loop.isSelected()) index = 0; else { userPaused=true;pause(); return; } }
        showFrame(index);
    }
    private void scheduleNext() {
        if (scene != null) { if (playing) { long spent=scene.sourceEmitter()==null?0:(System.nanoTime()-renderStarted)/1_000_000;
            playback.setInitialDelay((int)Math.max(1,16-spent)); playback.restart(); } return; }
        if (!playing || animation == null || canvas.prepared == null && !animation.frames().get(currentFrame).image().isEmpty()) return;
        double factor = speedFactor();
        playback.setInitialDelay(Math.max(1, (int) (animation.frames().get(currentFrame).delay() / factor))); playback.restart();
    }
    private void pauseAtVisibleFrame() {
        boolean wasPlaying=playing;
        pause();
        if(wasPlaying)notifyAnimation();
        if(wasPlaying && scene!=null && canvas.scene!=null){
            sceneClock.seek(canvas.scene.milliseconds());
            renderScene(); // Supersede an in-flight tick with the frame visible at the click.
        }
    }
    private void pause() { playback.stop(); sceneClock.pause(); playing = false; play.setText("播放"); }
    private void invalidatePreview() {
        previewProgress.clear();
        detailWarnings = 0; updateDetailsLabel();
        pause(); generation++; if (job != null) job.cancel(false);
        animation = null; scene = null; canvas.scene = null; canvas.camera = null;canvas.sceneSourcePath=null;canvas.sceneSourceText=null;
        selectedSceneFrame=-1;burstMillis=0;setTimeline(0,0,0);legend.setVisible(false);
        frameLabel.setToolTipText(null);
        canvas.blankFrame=false; canvas.stillImage=false; canvas.prepared = null; canvas.frameBoxes = null; canvas.world = null; canvas.resetView(); canvas.error = ""; canvas.repaint(); updateControls();
    }
    private void setTimeline(int min,int max,int value){
        changing=true;
        try{timeline.getModel().setRangeProperties(value,0,min,max,false);}
        finally{changing=false;}
    }

    private void updateLayers(){
        boolean selectable=!playing && scene!=null && scene.isActionPreview() && canvas.scene!=null;
        var draws=selectable?canvas.scene.draws().stream().filter(d->d.opacity()>0)
                .map(ScenePreview.Draw::layer).filter(Objects::nonNull).toList():List.<AnimationLayer>of();
        layers.setLayers(draws,selectable);
        boolean showTip=playing && workspace!=null && scene!=null && scene.isActionPreview() && canvas.scene!=null
                && canvas.scene.draws().stream().anyMatch(d->d.layer()!=null && d.opacity()>0);
        layerSlot.setVisible(showTip || !draws.isEmpty());
        if(layerSlot.isVisible())((CardLayout)layerSlot.getLayout()).show(layerSlot,showTip?"playing":"pick");
        canvas.pickLayer=draws.isEmpty()?null:layers::select;
        canvas.highlightedLayer=selectable && highlightLayer?layers.selected():null;
    }
    private void updateControls() {
        updateLayers();
        boolean loaded = scene != null || animation != null && !animation.frames().isEmpty();
        boolean sceneTime=scene!=null && !scene.isActionPreview();
        boolean seekable=nativeReplay() || sceneTime || loaded && timeline.getMaximum()>timeline.getMinimum();
        previous.setEnabled(seekable);next.setEnabled(seekable);
        play.setEnabled(sceneTime || seekable);timeline.setEnabled(seekable);speed.setEnabled(loaded);
        attackBoxes.setEnabled(loaded); hurtBoxes.setEnabled(loaded);
        collision.setEnabled(scene != null); clientViewport.setEnabled(canvas.scene != null && canvas.scene.cameraLimits() != null);
        boolean town = canvas.scene != null && canvas.scene.town();
        legend.setText(town ? "青框：城镇可移动区域（所有区域的并集）" : "红：禁行 · 橙：仅浮空");
        collision.setToolTipText(town ? "显示城镇 [virtual movable area] 可移动范围的青色边框。"
                : "叠加 TIL 的 16×12 通行格和被动对象碰撞范围。红色不可通行，橙色仅浮空可通行。");
        legend.setVisible(scene != null); legend.setEnabled(collision.isSelected());
        entityMarkers.setEnabled(scene != null);
        conditionalEntities.setEnabled(scene != null && canvas.scene != null && canvas.scene.conditionalCount() > 0);
        previous.setToolTipText(sceneTime ? "场景时间后退 16 ms" : "上一帧");
        next.setToolTipText(sceneTime ? "场景时间前进 16 ms" : "下一帧");
        boolean independent=sceneTime && burstMillis==0;
        sceneLoop.setVisible(independent);
        loop.setEnabled(!independent);
        loop.setToolTipText(independent?"多轨场景按各自 ANI 计时，可在预览设置中调整。":
                burstMillis>0?"粒子寿命结束后重新发射":"播放到最后一帧后回到第一帧");
        if(nativeReplay()){
            timeline.setToolTipText("拖动查看完整攻击、投射物和召唤过程");
            previous.setToolTipText("后退 16 ms");next.setToolTipText("前进 16 ms");
        }else if(!sceneTime)timeline.setToolTipText("拖动定位到原始动画帧");
        roomControls();
    }
    private void roomControls(){
        var dock=editorDungeonPanel!=null?editorDungeonPanel.media():editorMap!=null?editorMap.media():null;
        boolean room=dock!=null;
        boolean media=!room&&workspace!=null;
        setBackground(EditorStyle.surface());
        if(media){
            boolean map=canvas.scene!=null && canvas.scene.cameraLimits()!=null;
            if(map)cameraControls.setVisible(true);else cameraControls.setVisible(false);
            if(map&&clientViewport.getParent()!=cameraControls)cameraControls.add(clientViewport);
            overlays.setVisible(map);
            if(!map)legend.setVisible(false);
            updateExpansion();
        }else overlays.setVisible(true);
        canvas.roomMode=room;
        boolean expanded=!room||options.isSelected();
        if(room&&choose.getParent()!=dock){
            dock.add(play);dock.add(choose);dock.add(options);
            dock.revalidate();
        }else if(!room&&!media&&choose.getParent()!=actions){
            actions.add(choose,1);controls.add(play,1);cameraControls.add(options);
        }
        choose.setText(media?(resources==null?"选择贴图目录":"贴图目录…"):room&&resources!=null?"资源…":"选择资源目录");
        choose.setToolTipText("选择当前资源包匹配的客户端或图片资源目录");
        play.setVisible(!room||scene!=null);
        header.setVisible(expanded||resourcesLoading);
        footer.setVisible(expanded);
        previewTitle.setVisible(!room);
        if(room)layerSlot.setVisible(false);
        boolean still=media && canvas.stillImage;
        transport.setVisible(media && !still);
        timeline.setVisible(!still);
        attackBoxes.setVisible(!still);hurtBoxes.setVisible(!still);
        String appearance=room?"room":media?"media":"basic";
        if(!appearance.equals(getClientProperty("layoutMode"))){
            putClientProperty("layoutMode",appearance);
            setBorder(room?BorderFactory.createEmptyBorder(2,4,2,4):media?BorderFactory.createEmptyBorder(9,11,8,13):BorderFactory.createEmptyBorder(6,6,6,6));
        }
        revalidate();
    }

    private long renderStarted;
    private void renderScene() {
        renderStarted=System.nanoTime();
        if (scene == null) return;
        playback.stop(); ScenePreview snapshot=scene;
        long time=sceneClock.milliseconds();
        var frames=scene.playbackTimeline();
        boolean force=frames==null?burstMillis==0 && sceneLoop.isSelected():loop.isSelected();
        boolean extended=nativeReplay();
        if(extended && force && playing && time>=attackDuration()){
            time%=attackDuration();
            sceneClock.seek(time);selectedSceneFrame=-1;
        }
        if(playing && burstMillis>0 && time>=burstMillis){
            if(loop.isSelected())time%=burstMillis;
            else{time=burstMillis-1;userPaused=true;pause();}
            sceneClock.seek(time);
        }
        if(playing && frames!=null){
            long end=sceneTime(frames.duration());
            if((!force || end==0) && time>=end){
                selectedSceneFrame=frames.frameCount()-1;
                long stopAt=hitAt<0?end:Math.max(end,hitAt+ScenePreview.armorHitDuration());
                stopAt=Math.max(stopAt,scene.lastProjectileTime((int)motionPercent.getValue()));
                if(time>=stopAt){userPaused=true;pause();sceneClock.seek(stopAt);time=stopAt;}
            }
        }
        boolean conditional = conditionalEntities.isSelected();
        var armor=(ScenePreview.ArmorMode)armorMode.getSelectedItem();
        long trigger=triggeredAt,hit=hitAt;
        int percent=(int)motionPercent.getValue();
        long renderTime=time;int selected=selectedSceneFrame;
        boolean magnified=snapshot.sourceEmitter()!=null && canvas.magnified();
        submit(() -> snapshot.render(renderTime,force && !extended,conditional,armor,trigger,percent,hit,selected,magnified),this::acceptScene);
    }
    private void loadDungeonRoom(DungeonPanel.Selection selection) {
        boolean keepView = dungeonSelection != null && dungeonSelection.room().position().equals(selection.room().position())
                && dungeonSelection.map() != null && selection.map() != null && dungeonSelection.map().path().equals(selection.map().path());
        if(!keepView)userPaused=false;
        Point cameraPosition = canvas.camera == null ? null : canvas.camera.position();
        double panX = canvas.panX, panY = canvas.panY, freeZoom = canvas.freeZoom;
        invalidatePreview(); dungeonSelection = selection;
        if (source == null) return;
        if (selection.map() == null) {
            detailWarnings = selection.layout().warnings().size() + 1; updateDetailsLabel();
            frameLabel.setText("副本布局已加载 · 此房间未关联 MAP");
            canvas.error = "此房间未关联 MAP"; details.setText(selection.description()
                    + "此房间没有符合配置的 MAP 候选。请检查 DGN 的 MAP 指定及 MAP 的 [dungeon] 关联。");
            details.setCaretPosition(0); canvas.repaint(); return;
        }
        if (resources == null) { frameLabel.setText("副本布局已加载 · 请选择资源目录显示房间画面");
            canvas.error = "请选择资源目录"; details.setText(selection.description()); canvas.repaint(); return; }
        Source snapshot = source; var indexed = resources; boolean conditional = conditionalEntities.isSelected(); int[] values;
        try { values = variantValues(); } catch (IOException failure) { fail(failure); return; }
        frameLabel.setText("读取副本房间 " + selection.room().position() + "…"); canvas.error = "加载房间…"; canvas.repaint();
        submit("载入副本房间", () -> {
            String path = selection.map().path(), text = snapshot.lookup().read(path);
            if (text == null) throw new IOException("找不到房间 MAP " + path);
            var gates = selection.dungeon().gates(selection.layout(), selection.room(), selection.map(), selection.cleared(), selection.bossCondition());
            var loaded = ScenePreview.loadRoom(path, text, snapshot.lookup()::read, indexed, gates,snapshot.chapterTwo(), values);
            return new SceneLoaded(loaded, loaded.render(0, false, conditional),path,text);
        }, loaded -> {
            acceptLoadedScene(loaded, selection.map().path());
            if (keepView) {
                if (cameraPosition != null && canvas.camera != null) canvas.camera.set(cameraPosition.x, cameraPosition.y);
                canvas.panX = panX; canvas.panY = panY; canvas.freeZoom = freeZoom; canvas.repaint();
            }
        });
    }
    private void acceptLoadedScene(SceneLoaded loaded, String path) {
        canvas.sceneSourcePath=loaded.sourcePath();canvas.sceneSourceText=loaded.sourceText();
        scene = loaded.scene(); animationPath = path;
        sceneClock = new AnimationTimeline.Clock(); sceneClock.speed(speedFactor());
        var frames=scene.playbackTimeline();
        timelineStart=0;
        burstMillis=loaded.burst();
        if(burstMillis>0){
            sceneClock.seek(loaded.rendered().milliseconds());
            setTimeline(0,burstMillis-1,(int)loaded.rendered().milliseconds());
        }else if(frames==null)setTimeline(0,scene.isActionPreview()?0:60_000,0);
        else{selectedSceneFrame=0;setTimeline(1,frames.frameCount(),1);}
        canvas.clientViewport = clientViewport.isSelected();
        boolean actor=source!=null && (source.path().endsWith(".mob")||source.path().endsWith(".npc")||source.path().endsWith(".obj"));
        canvas.world=actor?loaded.rendered().bounds():loaded.rendered().overviewBounds();
        if(burstMillis>0)canvas.world=ParticleDesignPanel.burstBounds(loaded.rendered());
        canvas.resetView();
        if(pendingBookmark!=null && frames!=null){
            if(pendingBookmark.stun() && scene.actionInfo()!=null && scene.actionInfo().hasStun())return;
            restorePose(pendingBookmark,frames);
            return;
        }
        pendingBookmark=null;
        acceptScene(loaded.rendered());updateControls();
        if(editorMap!=null) { editorMap.restoreView(canvas); canvas.repaint(); }
        if(editorDungeonPanel!=null){editorDungeonPanel.restoreView(canvas);canvas.repaint();}
        startAutomatically();
    }
    private void restorePose(LayerBookmark bookmark,AnimationTimeline frames){
        int index=Math.clamp(bookmark.frame(),0,frames.frameCount()-1);
        long start=sceneTime(frames.frameStart(index)),duration=sceneTime(frames.duration());
        long time=bookmark.time();
        long loopStart=sceneTime(frames.loopStart());
        if(start!=bookmark.frameStart() || duration!=bookmark.duration() || loopStart!=bookmark.loopStart() || index!=bookmark.frame()){
            long oldPeriod=bookmark.duration()-bookmark.loopStart();
            long cycles=loop.isSelected() && oldPeriod>0 && time>=bookmark.duration()
                    ? (time-bookmark.loopStart())/oldPeriod : 0;
            long withinFrame=time-cycles*oldPeriod-bookmark.frameStart();
            long end=index+1<frames.frameCount()?sceneTime(frames.frameStart(index+1)):duration;
            time=cycles*(duration-loopStart)+start+Math.clamp(withinFrame,0L,Math.max(0,end-start-1));
        }
        selectedSceneFrame=bookmark.pinned() || frames.frameAt(scene.motionTime(time,bookmark.percent()),loop.isSelected())!=index?index:-1;
        triggeredAt=bookmark.triggeredAt()+time-bookmark.time();
        hitAt=bookmark.hitAt()<0?-1:Math.max(0,bookmark.hitAt()+time-bookmark.time());
        sceneClock.seek(time);
        userPaused=true;
        layers.prefer(bookmark.layerKey());highlightLayer=bookmark.layerKey()!=null;
        canvas.panX=bookmark.panX();canvas.panY=bookmark.panY();canvas.freeZoom=bookmark.freeZoom();
        restoringPose=true;
        renderScene();
    }
    private void acceptScene(ScenePreview.Rendered rendered) {
        if(restoringPose){pendingBookmark=null;restoringPose=false;}
        canvas.blankFrame=scene.isActionPreview() && rendered.draws().isEmpty() && scene.playbackTimeline()!=null;
        canvas.scene = rendered; canvas.overlay = collision.isSelected(); canvas.markers = entityMarkers.isSelected(); canvas.error = "";
        updateControls();
        if (rendered.cameraLimits() != null && (canvas.camera == null || !canvas.camera.limits().equals(rendered.cameraLimits())))
            canvas.camera = new SceneCamera(rendered.cameraLimits());
        long time=rendered.milliseconds();
        var frames=scene.playbackTimeline();
        if(frames!=null){
            int index=scene.playbackFrame(rendered);
            if(nativeReplay())setTimeline(0,attackDuration(),Math.clamp(time,0,attackDuration()));
            else{changing=true;timeline.setValue(index+1);changing=false;}
            String info=scene.actorFrameDetails(index);
            frameLabel.setToolTipText(info.isBlank()?null:info);
            if(workspace!=null && index>=0 && index<frames.frameCount()){
                long end=index+1<frames.frameCount()?frames.frameStart(index+1):frames.duration();
                info=sceneTime(end-frames.frameStart(index))+" ms";
            }
            frameLabel.setText("帧 "+(index+1)+" / "+frames.frameCount()+(info.isEmpty()?"":" · "+info)
                    +(scene.nativeEventCount()>0?" · "+time+" ms · 客户端事件 "+scene.nativeEventCount()+" · 离线分支":rendered.warnings().stream().anyMatch(w->w.contains("仅预览动作"))?" · 仅动作，缺少触发数据":""));
        }else if(scene.isActionPreview()){
            frameLabel.setText("没有可播放的动作帧");
        }else{
            timelineStart=time/60_000*60_000;
            changing=true;timeline.setValue((int)(time-timelineStart));changing=false;
            timeline.setToolTipText(burstMillis>0?"拖动查看粒子发射后的时间":"当前时间窗口 "+timelineStart/1000+"–"+(timelineStart/1000+60)+" 秒");
            if(scene.sourceEmitter()!=null && workspace!=null && workspace.editor() instanceof ParticleDesignPanel panel
                    && source!=null && source.path().equals(animationPath)){
                panel.onPlayback(time,rendered.sourceParticles());
                frameLabel.setText(time+(burstMillis>0?" / "+burstMillis:"")+" ms   ·   "+rendered.particleCount()+" 颗活动粒子");
            }else frameLabel.setText(String.format(Locale.ROOT,"场景 %.3f s · %d 个轨道 · 独立计时",time/1000.0,rendered.trackCount()));
        }
        armorHit.setEnabled(scene!=null && scene.canPreviewArmorHit(time,loop.isSelected(),
                (ScenePreview.ArmorMode)armorMode.getSelectedItem(),triggeredAt,(int)motionPercent.getValue()));
        detailWarnings = rendered.warnings().size() + (dungeonSelection == null ? 0 : dungeonSelection.layout().warnings().size()); updateDetailsLabel();
        details.setText((dungeonSelection == null ? "" : source.path() + "\n" + dungeonSelection.description())
                + animationPath + "\n"+(scene==null||scene.actionInfo()==null?"":scene.actionInfo().details())
                + rendered.tileCount() + " 个地块 · " + rendered.draws().size()
                + " 个可绘制图层\n"
                + (rendered.town() ? "通行范围：城镇可移动区域 " + rendered.movable().size() + " 处（青框，并集）\n"
                        : "通行范围：" + rendered.collisions().size() + " 个通行网格 · 对象碰撞 " + rendered.objectCollisions().size() + " 处\n")
                + "粒子：" + rendered.emitterCount() + " 个生成器 · " + rendered.particleCount() + " 个活动粒子\n"
                + "实体：NPC " + countEntities(rendered, EntityScript.Kind.NPC) + " · 怪物 " + countEntities(rendered, EntityScript.Kind.MONSTER)
                + " · 被动对象 " + countEntities(rendered, EntityScript.Kind.PASSIVE)
                + (rendered.conditionalCount() == 0 ? "" : " · 条件候选 " + rendered.conditionalCount()) + "\n"
                + "各 ANI 按 DELAY/LOOP 独立播放，结束的非循环动画停在末帧。拖动可观察视差。\n"
                + (rendered.warnings().isEmpty() ? "" : rendered.warnings().size() + " 条提示：\n"
                + String.join("\n", rendered.warnings().stream().limit(5).toList())));
        details.setCaretPosition(0); canvas.repaint(); scheduleNext();
    }
    private static long countEntities(ScenePreview.Rendered rendered, EntityScript.Kind kind) {
        return rendered.entities().stream().filter(entity -> entity.info().spawn().kind() == kind).count();
    }
    private int[] variantValues() throws IOException {
        try {
            String raw = variants.getText().trim();
            return raw.isEmpty() ? new int[0] : Arrays.stream(raw.split(",", -1)).map(String::trim).mapToInt(Integer::parseInt).toArray();
        } catch (NumberFormatException failure) { throw new IOException("外观参数请填写逗号分隔的整数，例如 0,0"); }
    }
    private double speedFactor() { return new double[]{.25, .5, 1, 2, 4}[speed.getSelectedIndex()]; }
    private static boolean isScene(String path) {
        String lower = path.toLowerCase(Locale.ROOT); return lower.endsWith(".map") || lower.endsWith(".til") || lower.endsWith(".ui") || lower.endsWith(".ui.bk") || studio.pvf.preview.ParticleScript.isResourcePath(lower);
    }
    void captureEditorView(){if(editorDungeonPanel!=null)editorDungeonPanel.captureView(canvas);if(editorMap!=null)editorMap.captureView(canvas);}
    void onViewChanged(Runnable listener){canvas.viewChanged=listener;}
    void onOpenResource(Consumer<String> listener){openResource=listener;}
    void onResourcesChanged(Runnable listener) { resourcesChanged=listener; }
    private void loadMinimap(DungeonEditorPanel panel){
        String path=panel.minimapImage();loadMinimap(path,result -> panel.setMinimap(path,result.atlas(),result.reason()),() -> editorDungeonPanel==panel);
    }
    private void loadMinimap(String path,Consumer<MinimapResult> accept,BooleanSupplier active){
        long request=++minimapGeneration,directory=directoryGeneration;
        if(minimapJob!=null)minimapJob.cancel(false);
        if(resources==null||resourcesLoading||path.isBlank()){accept.accept(new MinimapResult(null,path.isBlank()?"副本未指定小地图图像":resourcesLoading?"正在索引资源…":"未选择 NPK / IMG 目录"));return;}
        String key=NpkResources.normalize(path);var cached=minimaps.get(key);if(cached!=null){accept.accept(cached);return;}
        NpkResources indexed=resources;accept.accept(new MinimapResult(null,"正在读取原生小地图…"));
        minimapJob=worker.submit(() -> {
            MinimapResult result;try{result=new MinimapResult(studio.pvf.preview.DungeonMinimap.load(path,indexed),"");}catch(Exception failure){result=new MinimapResult(null,message(failure));}
            var loaded=result;SwingUtilities.invokeLater(() -> {
                if(closed||directory!=directoryGeneration)return;
                minimaps.put(key,loaded);if(minimaps.size()>24)minimaps.remove(minimaps.keySet().iterator().next());
                if(request==minimapGeneration&&active.getAsBoolean())accept.accept(loaded);
            });
        });
    }
    void thumbnail(Source snapshot,SceneResourceBrowser.Asset asset,Consumer<SceneResourceBrowser.Thumbnail> result) {
        NpkResources indexed=resources; long directory=directoryGeneration;
        if(snapshot==null) { result.accept(new SceneResourceBrowser.Thumbnail(null,"未载入文档\n"+asset)); return; }
        if(thumbnailJob!=null)thumbnailJob.cancel(false);
        thumbnailJob=worker.submit(() -> {
            SceneResourceBrowser.Thumbnail loaded;String description=asset.toString();Boolean extendedTile=null;
            try {
                String raw=snapshot.lookup().read(asset.path()); if(raw==null)throw new IOException("找不到 "+asset.path());
                description+="\n"+SceneAssetMetadata.describe(asset.category(),raw);if(asset.category()==SceneResourceBrowser.Category.TILE)extendedTile=studio.pvf.preview.SceneScript.tile(raw).extended();if(indexed==null)throw new IOException("选择资源目录后显示原生缩略图");
                java.awt.image.BufferedImage image=new java.awt.image.BufferedImage(128,96,java.awt.image.BufferedImage.TYPE_INT_ARGB);
                Graphics2D g=image.createGraphics();
                try {
                    if(asset.category()==SceneResourceBrowser.Category.ANIMATION) {
                        var ani=ResourceScript.animation(raw); if(ani.frames().isEmpty())throw new IOException("ANI 没有帧");
                        var frame=ani.frames().getFirst(); if(frame.image().isEmpty())throw new IOException("首帧没有 IMAGE");
                        var prepared=PreviewRenderer.prepare(frame,indexed.sprite(NpkResources.substitute(frame.image(),new int[]{0,0}),frame.index()));
                        var bounds=prepared.bounds(); double scale=Math.min(4,Math.min(120/Math.max(1,bounds.getWidth()),88/Math.max(1,bounds.getHeight())));
                        prepared.paint(g,64-bounds.getCenterX()*scale,48-bounds.getCenterY()*scale,scale);
                    } else {
                        String scenePath=asset.path(),text=raw;
                        if(asset.category()!=SceneResourceBrowser.Category.TILE) {
                            var kind=asset.category()==SceneResourceBrowser.Category.NPC?EntityScript.Kind.NPC:asset.category()==SceneResourceBrowser.Category.MONSTER?EntityScript.Kind.MONSTER:EntityScript.Kind.PASSIVE;
                            scenePath="map/__thumbnail__.map";
                            text="[tile] `__thumbnail__.til` [/tile]";
                            text=studio.pvf.sceneedit.MapDocument.parse(scenePath,text).addEntity(kind,asset.id(),112,120,0).applyTo(text);
                            if(kind==EntityScript.Kind.PASSIVE) {
                                var factory=EntityScript.particleFactory(raw,asset.id());
                                if(factory!=null)description+="\n已识别粒子工厂 → "+factory.path();
                            }
                        }
                        var scene=ScenePreview.load(scenePath,text,p -> p.equals("map/__thumbnail__.til")?"[pass type] "+"0 ".repeat(420):snapshot.lookup().read(p),indexed,snapshot.chapterTwo(),0,0).render(200,false,true);
                        Rectangle2D bounds=null;
                        for(var draw:scene.draws()) { var part=draw.prepared().bounds(draw.mirrored()); var positioned=new Rectangle2D.Double(draw.x()+part.getX(),draw.y()+part.getY(),part.getWidth(),part.getHeight()); bounds=bounds==null?positioned:bounds.createUnion(positioned); }
                        if(bounds==null)throw new IOException("逻辑对象或当前帧没有图像；仍可放置并编辑原生参数");
                        double scale=Math.min(4,Math.min(120/Math.max(1,bounds.getWidth()),88/Math.max(1,bounds.getHeight())));
                        scene.paint(g,new Rectangle(0,0,128,96),64-bounds.getCenterX()*scale,48-bounds.getCenterY()*scale,scale,0,0,false);
                    }
                } finally { g.dispose(); }
                loaded=new SceneResourceBrowser.Thumbnail(image,description,extendedTile);
            } catch(Exception failure) { loaded=new SceneResourceBrowser.Thumbnail(null,description+"\n"+message(failure),extendedTile); }
            var value=loaded; SwingUtilities.invokeLater(() -> { if(!closed&&directory==directoryGeneration)result.accept(value); });
        });
    }
    private <T> void submit(Work<T> work, Consumer<T> success) {
        submit("更新预览画面", work, success);
    }
    private <T> void submit(String label, Work<T> work, Consumer<T> success) {
        long version = ++generation; if (job != null) job.cancel(false);
        TaskProgress.Ticket progress = previewProgress.start(label, 250);
        job = worker.submit(() -> {
            try {
                T value = work.run();
                SwingUtilities.invokeLater(() -> { previewProgress.finish(progress); if (!closed && generation == version) success.accept(value); });
            } catch (Exception failure) {
                SwingUtilities.invokeLater(() -> { previewProgress.finish(progress); if (!closed && generation == version) fail(failure); });
            }
        });
    }
    private void fail(Exception failure) {
        if(editorDungeonPanel!=null)editorDungeonPanel.roomEditor().detach("房间读取失败 · "+message(failure));
        pause(); pendingBookmark=null;restoringPose=false;
        canvas.prepared = null; canvas.scene = null; canvas.error = "预览不可用"; updateLayers();canvas.repaint();
        frameLabel.setText("预览不可用");
        detailWarnings = 1; updateDetailsLabel();
        details.setText(message(failure)); details.setCaretPosition(0);
    }
    private void updateDetailsLabel() {
        showDetails.setText((showDetails.isSelected() ? "收起详情" : "显示详情") + (detailWarnings == 0 ? "" : " (" + detailWarnings + ")"));
    }
    private static String message(Exception failure) { return failure.getMessage() == null ? failure.toString() : failure.getMessage(); }
    private static String html(String value) { return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
    @Override public void close() {
        if(editorMap!=null)editorMap.detach();
        if(editorDungeonPanel!=null)editorDungeonPanel.roomEditor().detach("预览已关闭");
        if(thumbnailJob!=null)thumbnailJob.cancel(false);
        indexProgress.clear(); previewProgress.clear();
        closed = true; ++generation; ++directoryGeneration; pause();
        // Do not interrupt a PVF read: interrupting FileChannel I/O would close the mounted archive's handle.
        if (job != null) job.cancel(false); worker.shutdown();
    }

    boolean hasPreparedFrame() { return canvas.prepared != null; }
    String previewDetails() { return details.getText(); }
    int frameCount() { return animation == null ? 0 : animation.frames().size(); }
    ScenePreview.Rendered renderedScene() { return canvas.roomLoading()?null:canvas.scene; }
    @FunctionalInterface interface TextLookup { String read(String path) throws IOException; }
    record Source(String path,String text,TextLookup lookup,boolean chapterTwo) {
        Source(String path,String text,TextLookup lookup){this(path,text,lookup,false);}
    }
    private record Loaded(String path,ResourceScript.Animation animation,Rectangle2D boxes) {
        Loaded(String path,ResourceScript.Animation animation){
            this(path,animation,CombatDebug.collisionOnlyBounds(animation,0,0,false));
        }
    }
    private record SceneLoaded(ScenePreview scene,ScenePreview.Rendered rendered,String sourcePath,String sourceText,int burst) {
        SceneLoaded(ScenePreview scene,ScenePreview.Rendered rendered,String sourcePath,String sourceText){
            this(scene,rendered,sourcePath,sourceText,0);
        }
    }
    private record SceneOption(String path) { @Override public String toString() { return (path.endsWith(".ui")||path.endsWith(".ui.bk")?"控件组合预览 · ":"完整场景 · ") + path; } }
    private record DungeonOption(String path) { @Override public String toString() { return "副本布局 · " + path; } }
    @FunctionalInterface private interface Work<T> { T run() throws Exception; }

    static final class Canvas extends SceneCanvas {}
}
