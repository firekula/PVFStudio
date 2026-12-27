package studio.pvf.preview;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import java.util.List;

/** A resolved scene holds configurations, while each tick loads only the currently visible animation frames. */
public final class ScenePreview {
    public static final Color BLOCKED = new Color(245, 70, 78, 95), FLOAT_ONLY = new Color(255, 170, 35, 110);
    private static final long CACHE_LIMIT = 32L * 1024 * 1024, FRAME_LIMIT = 96L * 1024 * 1024;
    private final List<Track> tracks = new ArrayList<>();
    private final List<Collision> collisions = new ArrayList<>();
    private final List<EntityInfo> entities = new ArrayList<>();
    private final Map<Integer,Track> bodies = new HashMap<>();
    private MonsterAppearance appearance = MonsterAppearance.FULL;
    private List<MonsterAppearance> appearanceChoices = List.of(MonsterAppearance.FULL);
    public List<MonsterAppearance> appearanceChoices(){return appearanceChoices;}
    public boolean hasPartStages(){return appearanceChoices.size() > 1;}
    private final List<LaunchedObject> projectiles = new ArrayList<>();
    private record LaunchedObject(Emitter emitter,long release,long cycle,long from,long until){
        LaunchedObject(Emitter emitter,long release,long cycle){this(emitter,release,cycle,0,Long.MAX_VALUE);}
    }
    private final SpriteInkBounds ink=new SpriteInkBounds();
    private final Map<String,NpkResources.Sprite> interfaceLabels=new HashMap<>();
    private final Map<Integer,MonsterArmor.State> armorStates = new HashMap<>();
    private boolean attackMotion,recoveringMotion;
    private final Map<Track,Integer> actionStartFrames=new IdentityHashMap<>();
    private final Map<Track,ChapterTwoMonsterEffects.Layer> nativeEffects=new IdentityHashMap<>();
    private final Set<Track> synchronizedEquipment=Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Track> armorParts=Collections.newSetFromMap(new IdentityHashMap<>());
    private AnimationTimeline hitFlash;
    private EmitterVisual hitParticles;
    private boolean hitLoaded;
    private ActorActionInfo actionInfo;
    private Track playbackTrack;
    private final Map<Track,ChapterTwoMonsterPhases> phasedBodies = new IdentityHashMap<>();
    private final Map<Track,String> layerLabels=new IdentityHashMap<>();
    private boolean actionPreview;
    private boolean chapterTwo;
    private final List<Emitter> emitters = new ArrayList<>();
    private final List<ObjectCollision> objectCollisions = new ArrayList<>();
    private final Map<String, Double> scrolls = new HashMap<>();
    private final Map<EntityScript.Kind, Map<Integer, String>> catalogs = new EnumMap<>(EntityScript.Kind.class);
    private final Map<EntityScript.Kind, String> catalogErrors = new EnumMap<>(EntityScript.Kind.class);
    private final Map<String, EntityScript.Definition> definitions = new HashMap<>();
    private final Map<String, ActionScript.Motion> actions = new HashMap<>();
    private final LinkedHashSet<String> warnings = new LinkedHashSet<>();
    private final Map<String, Resolved> scripts = new HashMap<>();
    private final LinkedHashMap<ResourceScript.Frame, PreviewRenderer.Prepared> cache = new LinkedHashMap<>(32, .75f, true);
    private final Map<ResourceScript.Frame, String> failedImages = new HashMap<>();
    private final TextLookup lookup;
    private final SpriteLookup sprites;
    private final int[] variants;
    private final boolean expandBounds;
    private final List<Rectangle2D.Double> movable;
    private Rectangle2D bounds;
    private SceneCamera.Limits cameraLimits;
    private boolean town;
    private long cacheBytes;
    private int tileCount;
    private int particleDefinitions;
    private ParticleScript sourceEmitter;

    private ScenePreview(TextLookup lookup, SpriteLookup sprites, int[] variants, Rectangle2D bounds,
                         List<Rectangle2D.Double> movable, boolean expandBounds) {
        this.lookup = lookup; this.sprites = sprites; this.variants = variants.clone(); this.bounds = bounds; this.movable = movable;
        this.expandBounds = expandBounds;
    }

    public static ScenePreview load(String path, String text, TextLookup lookup, SpriteLookup sprites, int... variants) throws IOException {
        return load(path,text,lookup,sprites,false,variants);
    }

    public static ScenePreview load(String path,String text,TextLookup lookup,SpriteLookup sprites,boolean chapterTwo,int... variants) throws IOException {
        if(path.endsWith(".ui") || path.endsWith(".ui.bk")) return interfaceLayout(path,text,lookup,sprites,variants);
        if (ParticleScript.isResourcePath(path)) {
            ParticleScript script = ParticleScript.parse(text); var p = script.position();
            double width = Math.max(800, Math.min(4096, script.area().x() + 400));
            double height = Math.max(600, Math.min(4096, script.area().y() * .29 + script.area().z() + 400));
            ScenePreview scene = new ScenePreview(lookup, sprites, variants,
                    new Rectangle2D.Double(p.x() - width / 2, SceneCoordinates.screenY(p.y(), p.z()) - height / 2, width, height), List.of(), false);
            scene.chapterTwo=chapterTwo;
            scene.scripts.put(path + "\0" + path, new Resolved(path, text));
            EmitterVisual visual = scene.loadEmitter(new Resolved(path, text), 0, false, new HashSet<>());
            scene.sourceEmitter=visual.script();
            scene.emitters.add(new Emitter(visual, p.x(), p.y(), p.z(), false, -1, path.hashCode()));
            return scene;
        }
        boolean tile = path.toLowerCase(Locale.ROOT).endsWith(".til");
        SceneScript.MapLayout map = tile ? null : SceneScript.map(text);
        ScenePreview scene = new ScenePreview(lookup, sprites, variants,
                new Rectangle2D.Double(0, 0, tile ? 224 : map.tiles().size() * 224.0,
                        tile ? SceneScript.tile(text).height() : 480),
                tile ? List.of() : map.movable().stream().map(area -> new Rectangle2D.Double(area.x,
                        SceneCoordinates.screenY(area.y, 0), area.width, area.height)).toList(), tile);
        scene.chapterTwo=chapterTwo;
        if (tile) {
            var parsed = SceneScript.tile(text);
            scene.addTile(path, parsed, 0, 0, parsed.extended() ? 0 : SceneCoordinates.ORIGIN_Y);
        }
        else {
            scene.town = map.town();
            scene.cameraLimits = SceneCamera.Limits.forMap(map.tiles().size(), map.extended().size());
            scene.scrolls.put("distantback", map.farScroll()); scene.scrolls.put("middleback", map.middleScroll()); scene.scrolls.put("close", map.nearScroll());
            double baseHeight = 480;
            for (int i = 0; i < map.tiles().size(); i++) {
                var parsed = scene.loadTile(path, map.tiles().get(i), i * 224.0, 0, SceneCoordinates.ORIGIN_Y);
                if (i == 0 && parsed != null) baseHeight = parsed.worldHeight() + SceneCoordinates.ORIGIN_Y;
            }
            int extendedRows = map.extended().size() / map.tiles().size();
            if (map.extended().size() % map.tiles().size() != 0) scene.warn("扩展地块末行不完整，按客户端规则只显示完整行");
            for (int i = 0; i < extendedRows * map.tiles().size(); i++) {
                double y = baseHeight + (i / map.tiles().size()) * SceneCoordinates.EXTENDED_HEIGHT;
                scene.loadTile(path, map.extended().get(i), (i % map.tiles().size()) * 224.0, y, y);
            }
            scene.bounds = new Rectangle2D.Double(0, 0, map.tiles().size() * 224.0,
                    baseHeight + extendedRows * SceneCoordinates.EXTENDED_HEIGHT);
            for (SceneScript.Placement placement : map.animations()) {
                try {
                    Resolved resolved = scene.resolve(path, placement.path());
                    ResourceScript.Animation animation = ResourceScript.animation(resolved.text());
                    double scroll = switch (placement.layer()) {
                        case "distantback" -> map.farScroll();
                        case "middleback" -> map.middleScroll();
                        case "close" -> map.nearScroll();
                        default -> 1;
                    };
                    scene.addTrack(resolved.path(), animation, placement.x(), placement.repeat() ? 0 : SceneCoordinates.screenY(placement.y(), placement.z()),
                            SceneScript.stage(placement), placement.y(), scroll, placement.repeat(), false, -1, 0, placement.source());
                } catch (IOException failure) { scene.warn(placement.path() + "：" + failure.getMessage()); }
            }
            EntityScript.Layout layout = EntityScript.placements(text);
            layout.warnings().forEach(scene::warn);
            for (EntityScript.Spawn spawn : layout.spawns()) scene.addEntity(spawn);
        }
        scene.sortTracks();
        return scene;
    }

    private static ScenePreview interfaceLayout(String path,String text,TextLookup lookup,SpriteLookup sprites,int[] variants) {
        ScenePreview scene=new ScenePreview(lookup,sprites,variants,new Rectangle2D.Double(0,0,1,1),List.of(),true);
        InterfaceComposition.add(path,text,new InterfaceComposition.Surface(){
            public void image(String owner,String image,int index,int x,int y){
                var animation=new ResourceScript.Animation(false,List.of(ResourceScript.Frame.still(image,index)),List.of());
                scene.addTrack(image,animation,x,y,0,0,1,false,false,-1,0);
            }
            public void animation(String owner,String reference,int x,int y)throws IOException{
                var resolved=scene.resolve(owner,reference);
                scene.addTrack(resolved.path(),ResourceScript.animation(resolved.text()),x,y,0,0,1,false,false,-1,0);
            }
            public void label(String name,String inline,int x,int y,List<String> params)throws IOException{
                int id=EntityScript.integer(params,0);String text=inline.isEmpty()?sprites.interfaceText(id):inline;
                if(text==null)throw new IOException("客户端文字表缺少 #"+id);
                var pixels=InterfaceLabel.image(text,params);
                String key="ui-label:"+id+":"+scene.interfaceLabels.size();
                scene.interfaceLabels.put(key,new NpkResources.Sprite(pixels,0,0,pixels.getWidth(),pixels.getHeight(),
                        java.nio.file.Path.of("dnf.str"),name+" · "+text,id,id));
                scene.bounds=scene.bounds.createUnion(new Rectangle2D.Double(x,y,pixels.getWidth(),pixels.getHeight()));
                image(path,key,0,x,y);
            }
            public int width(String image,int index)throws IOException{return sprites.info(image,index).canvasWidth();}
            public int height(String image,int index)throws IOException{return sprites.info(image,index).canvasHeight();}
            public void warning(String reason){scene.warn(reason);}
        });
        return scene;
    }

    public static ScenePreview actor(String path,String text,CompositionChoice motion,TextLookup lookup,SpriteLookup sprites,int... variants) throws IOException {
        return actor(path,text,motion,MonsterAppearance.FULL,false,lookup,sprites,variants);
    }

    public static ScenePreview actor(String path,String text,CompositionChoice motion,MonsterAppearance appearance,boolean chapterTwo,
                                     TextLookup lookup,SpriteLookup sprites,int... variants) throws IOException {
        var kind=CompositionChoice.actorKind(path);
        if(kind==null)throw new IOException("该文件没有角色动作");
        ScenePreview scene=new ScenePreview(lookup,sprites,variants,new Rectangle2D.Double(-1,-1,2,2),List.of(),true);
        scene.actionPreview=true;
        scene.chapterTwo=chapterTwo;
        scene.attackMotion=motion.tag().equals("attack motion")||motion.tag().equals("attack action");
        scene.recoveringMotion=motion.tag().startsWith("damage motion")||motion.tag().equals("down motion")||motion.tag().equals("overturn motion");
        var registrations=new ArrayList<Integer>();
        try {
            String list=lookup.read(kind.list());
            if(list!=null)for(var entry:EntityScript.catalog(list).entrySet()){
                if(ResourceScript.animationCandidates(kind.list(),entry.getValue()).contains(path))registrations.add(entry.getKey());
            }
        }catch(IOException unreadable){scene.warn(kind.list()+"："+unreadable.getMessage());}
        int id=registrations.stream().mapToInt(Integer::intValue).min().orElse(-1);
        if (chapterTwo && kind==EntityScript.Kind.MONSTER && registrations.size()>1) {
            id=-1;
            scene.warn("此怪物文件注册了多个编号 "+registrations+"，独立预览显示资源声明的本体与装备。打开引用地图可按出生编号查看对应的构造部件。");
        }
        if (kind == EntityScript.Kind.MONSTER)
            scene.appearanceChoices = MonsterAppearance.forMonster(chapterTwo, id==-1 ? List.of() : registrations);
        if (appearance != null && scene.appearanceChoices.contains(appearance)) scene.appearance = appearance;
        scene.addEntity(new EntityScript.Spawn(kind,id,0,-SceneCoordinates.ORIGIN_Y,0,false,false,false,0),new Resolved(path,text),motion);
        scene.sortTracks();
        var body=scene.bodies.get(0);
        scene.playbackTrack=body!=null?body:scene.tracks.stream().findFirst().orElse(null);
        // Lotus's healthy idle body is an empty, single-frame timing stub. Its visible
        // tentacles are independently looping native attachments with four editable poses.
        if (body != null && body.timeline().frameCount() == 1 && body.timeline().frame(0).image().isEmpty()) {
            scene.playbackTrack=scene.tracks.stream().filter(t -> scene.nativeEffects.containsKey(t)
                            && scene.nativeEffects.get(t).lifetime()==ChapterTwoMonsterEffects.Lifetime.SPAWN)
                    .filter(t -> t.timeline().frameCount() > 1 && t.animation().frames().stream().anyMatch(f -> !f.image().isEmpty()))
                    .max(Comparator.comparingInt(t -> t.timeline().frameCount())).orElse(body);
        }
        try{
            scene.actionInfo=ActorActionInfo.read(path,text,motion,scene.entities.get(0).animations(),
                    body==null?"":body.path(),lookup);
            if(body!=null && motion.tag().equals("attack motion")){
                if(!chapterTwo && kind==EntityScript.Kind.MONSTER && registrations.size()==1)
                    scene.loadNativeAttack(id,path,motion,body,GameScript.values(GameScript.fields(text),"int data"));
                scene.loadAttackProjectiles(path,text,motion.ordinal(),body);
            }
        }catch(IOException failure){scene.warn("动作资料："+failure.getMessage());}
        scene.fitActor(kind);
        return scene;
    }

    private int nativeEvents;
    private final Map<LaunchedObject,NativeAttackEvents.Event> origins=new java.util.IdentityHashMap<>();
    private final Map<NativeAttackEvents.Event,String> periodic=new HashMap<>();

    public int nativeEventCount(){return nativeEvents;}

    private void loadNativeAttack(int id,String owner,CompositionChoice motion,Track body,List<String> parameters) {
        for(var source:NativeAttackEvents.select(id,owner,motion.ordinal(),motion.reference())){
            try{
                var event=source.bind(parameters);
                if(event.frame()>=body.timeline().frameCount())throw new IOException("触发帧超出动作");
                long release=body.timeline().frameStart(event.frame());
                var spawn=entities.get(0).spawn();
                double x=spawn.x()+event.x(),y=spawn.y()+event.y(),z=spawn.z()+event.z();
                long cycle=body.timeline().duration();
                var links=new ArrayList<ActorActionInfo.Link>();
                String title;
                if(event.type().equals("ani")){
                    var parts=new ArrayList<IdlePart>();
                    addIdlePart(parts,"",event.resource(),0);
                    var visual=phaseVisual(ParticleScript.parse("").thrownObject(0),parts);
                    schedule(visual,x,y,z,event,release,cycle,0,visualDuration(visual),links);
                    title="施放特效";
                }else{
                    boolean mob=event.type().equals("mob");
                    var definition=eventDefinition(event,mob,links);
                    var ptl=event.resource().isEmpty()?new Resolved(owner,""):resolve(owner,event.resource());
                    if(!event.resource().isEmpty())links.add(new ActorActionInfo.Link("客户端弹道",ptl.path()));
                    var visual=mob?summon(definition):loadEmitter(ptl,0,false,new HashSet<>(),event.id());
                    title=(mob?"召唤 #":"生成对象 #")+event.id();
                    var script=GameScript.fields(definition.text());
                    var primary=visual.visuals().get(0);
                    if(primary.bodyIndex()<0)throw new IOException("对象没有可用的基础动作");
                    var timeline=primary.timelines().get(primary.bodyIndex());
                    long stop=Long.MAX_VALUE;
                    var extra=GameScript.values(script,"etc motion");
                    for(var child:NativeAttackEvents.select(event.id(),definition.path(),-1,GameScript.value(script,"basic motion"))){
                        if(child.frame()>timeline.frameCount())continue;
                        long at=child.frame()==timeline.frameCount()?timeline.duration():timeline.frameStart(child.frame());
                        switch(child.type()){
                            case "lift" -> {
                                z+=GameScript.integer(GameScript.value(script,"floating height"),child.z());
                                if(child.callback().equals("0x5cd690")||child.callback().equals("0x5cc6f0"))
                                    periodic.put(event,child.callback());
                            }
                            case "end" -> stop=Math.min(stop,at);
                            case "swap","add" -> {
                                if(child.id()>=extra.size()){warn("缺少对象动作槽 "+child.id());continue;}
                                var parts=new ArrayList<IdlePart>();
                                String ref=extra.get(child.id()).replace('\\','/');
                                addIdlePart(parts,definition.path(),ref.startsWith("/")?ref.substring(1):ref,0);
                                schedule(phaseVisual(visual.script(),parts),x,y,z,event,release,cycle,at,Long.MAX_VALUE,links);
                                if(child.type().equals("swap"))stop=Math.min(stop,at);
                            }
                            case "mob" -> {
                                var actor=eventDefinition(child,true,links);
                                var spawnEvent=new NativeAttackEvents.Event(child.frame(),child.type(),child.id(),child.x(),child.y(),
                                        child.z(),child.face(),child.resource(),child.site(),child.parameter(),event.targeted(),child.callback());
                                schedule(summon(actor),x+child.x(),y+child.y(),z+child.z(),spawnEvent,release,cycle,at,Long.MAX_VALUE,links);
                                title+=" → 对象第 "+child.frame()+" 帧（+"+at+" ms）召唤 #"+child.id();
                            }
                        }
                    }
                    schedule(visual,x,y,z,event,release,cycle,0,stop,links);
                }
                nativeEvents++;
                actionInfo=actionInfo.withProjectile(links,"客户端回调 "+event.site()+" · 动作帧索引 "+event.frame()
                        +" · "+release+" ms · "+title+" · 相对位置 ("+(int)(x-spawn.x())+", "+(int)(y-spawn.y())+", "+(int)(z-spawn.z())+")\n");
            }catch(IOException failure){warn("客户端事件 "+source.site()+"："+failure.getMessage());}
        }
        if(nativeEvents>0)actionInfo=actionInfo.withProjectile(List.of(),
                "离线攻击分支 · 静止朝右，目标在前方 240。仅回放已核对事件，不模拟自主决策、命中和网络响应。\n");
    }

    private Resolved eventDefinition(NativeAttackEvents.Event event,boolean mob,List<ActorActionInfo.Link> links)throws IOException{
        var kind=mob?EntityScript.Kind.MONSTER:EntityScript.Kind.PASSIVE;
        var result=definitionFor(new EntityScript.Spawn(kind,event.id(),0,0,0,false,false,false,0));
        links.add(new ActorActionInfo.Link((mob?"召唤怪物 #":"客户端对象 #")+event.id(),result.path()));
        return result;
    }

    private EmitterVisual summon(Resolved definition)throws IOException{
        var actor=EntityScript.definition(definition.text(),EntityScript.Kind.MONSTER);
        var parts=new ArrayList<IdlePart>();
        if(!actor.idle().isEmpty())addIdlePart(parts,definition.path(),actor.idle(),0);
        else if(!actor.action().isEmpty())addActionParts(parts,definition.path(),actor.action());
        return phaseVisual(ParticleScript.parse("").thrownObject(0),parts);
    }

    private EmitterVisual phaseVisual(ParticleScript script,List<IdlePart> parts)throws IOException{
        if(parts.isEmpty())throw new IOException("没有可播放的事件动画");
        var timelines=parts.stream().map(p->new AnimationTimeline(p.animation())).toList();
        return new EmitterVisual(parts.get(0).path(),script,0,List.of(new ParticleVisual(
                List.copyOf(parts),timelines,0,0,1,null)));
    }

    private static long visualDuration(EmitterVisual visual){
        return visual.visuals().stream().flatMap(v->v.timelines().stream()).mapToLong(AnimationTimeline::duration).max().orElse(0);
    }

    private void schedule(EmitterVisual visual,double x,double y,double z,NativeAttackEvents.Event event,long release,
                          long cycle,long from,long until,List<ActorActionInfo.Link> links){
        for(var v:visual.visuals())for(var part:v.parts())links.add(new ActorActionInfo.Link("事件动画",part.path()));
        var emitter=new Emitter(visual,x,y,z,event.face()==0,0,event.site().hashCode());
        var shot=new LaunchedObject(emitter,release,cycle,from,until);
        projectiles.add(shot);
        origins.put(shot,event);
    }

    // A battle owns a private actor instance. Transfer its events once, so released
    // objects keep their own transforms and clocks even after a change of pose.
    void expandRanges(List<String> data,int slot){
        for(var track:tracks)if(track.entity()==0)
            for(var frame:track.animation().frames())for(var box:frame.combat().attack())
                AttackDecision.expand(data,slot,box);
    }

    List<Battle.Effect> detachEffects()throws IOException{
        var effects=new ArrayList<Battle.Effect>();
        for(var shot:projectiles){
            var e=shot.emitter();
            var origin=origins.get(shot);
            boolean targeted=origin!=null && origin.targeted();
            String summon="";
            Battle.Cloud cloud=null;
            if(origin!=null && origin.type().equals("mob")){
                summon=eventDefinition(origin,true,new ArrayList<>()).path();
            }else if(origin!=null && periodic.containsKey(origin)){
                if(shot.from()!=0)continue;
                var definition=eventDefinition(origin,false,new ArrayList<>());
                var fields=GameScript.fields(definition.text());
                var data=GameScript.values(fields,"int data").stream().mapToInt(t->GameScript.integer(t,-1)).toArray();
                var refs=GameScript.values(fields,"etc motion");
                if(data.length<7||data[4]<=0||data[6]<=0||refs.size()<8)throw new IOException("周期对象参数不完整");
                var phases=new ArrayList<Battle.Clip>();
                for(int i=0;i<8;i+=2){
                    var parts=new ArrayList<IdlePart>();
                    for(int j=i;j<i+2;j++)addIdlePart(parts,definition.path(),refs.get(j).replaceFirst("^/",""),0);
                    phases.add(battleClip(phaseVisual(ParticleScript.parse("").thrownObject(0),parts),0,false,e.seed(),0));
                }
                var bolt=loadEmitter(new Resolved(definition.path(),""),0,false,new HashSet<>(),data[0]);
                var boltClip=battleClip(bolt,0,false,e.seed(),0);
                var boltDef=definitionFor(new EntityScript.Spawn(EntityScript.Kind.PASSIVE,data[0],0,0,0,false,false,false,0));
                String basic=GameScript.value(GameScript.fields(boltDef.text()),"basic motion");
                for(var event:NativeAttackEvents.select(data[0],boltDef.path(),-1,basic)){
                    var sprite=bolt.visuals().get(0);
                    if(!event.type().equals("end")||sprite.bodyIndex()<0)continue;
                    var frames=sprite.timelines().get(sprite.bodyIndex());
                    if(event.frame()<frames.frameCount())
                        boltClip=new Battle.Clip(frames.frameStart(event.frame()),boltClip.sample());
                }
                cloud=new Battle.Cloud(periodic.get(origin).equals("0x5cd690"),data[1],data[2],data[3],data[4],data[6],phases,boltClip);
            }
            var clip=battleClip(e.visual(),e.z(),e.mirrored(),e.seed(),shot.from());
            long end=Math.min(shot.until(),clip.duration());
            effects.add(new Battle.Effect(shot.release(),shot.from(),end,e.x(),e.y()+SceneCoordinates.ORIGIN_Y,e.z(),targeted,summon,cloud,clip));
        }
        effects.sort(Comparator.comparingLong(Battle.Effect::release));
        projectiles.clear();origins.clear();periodic.clear();
        return List.copyOf(effects);
    }

    private Battle.Clip battleClip(EmitterVisual visual,double height,boolean mirror,long seed,long from){
        long duration=visual.script().life();
        if(duration<=0)duration=from+Math.max(1,visualDuration(visual));
        return new Battle.Clip(duration,time->{
            var state=new ParticleRender(new ArrayList<>(),new HashMap<>(),new HashSet<>(),0,new ArrayList<>());
            state.battle=true;
            drawEmitter(visual,time,0,0,height,mirror,0,seed,1,false,state,"battle",from);
            return new Battle.Picture(state.draws,state.combatLayers);
        });
    }

    private void loadAttackProjectiles(String path,String text,int ordinal,Track body) throws IOException {
        var shots=EntityScript.projectiles(text,ordinal);
        if(shots.isEmpty() && nativeEvents==0)warn("仅预览动作，未找到可验证的客户端事件或脚本发射记录。");
        for(var shot:shots){
            try {
                var frames=body.animation().frames();
                // ACT1 4B6230 tests current ANI index > throw frame, not >=.
                int first=shot.firstFrame(chapterTwo);
                if(first>=frames.size())throw new IOException("释放帧超出身体 ANI：" + shot.frame());
                long release=0;
                for(int i=0;i<first;i++)release+=Math.max(0,frames.get(i).delay());
                boolean placed=shot.trajectory().isEmpty();
                if(chapterTwo&&(placed||shot.global()))throw new IOException("该章节的对象初始化方式未核实");
                var trajectory=placed?new Resolved(path,""):resolve(shot.global()?"":path,shot.trajectory());
                if(shot.repeats()>1)warn("重复攻击取决于客户端状态切换，仅展示本次释放");
                if(placed)warn("无 PTL，展示被动对象初始位置和基础动作，未执行对象专属逻辑");
                var visual=loadEmitter(trajectory,0,false,new HashSet<>(),shot.object());
                var spawn=entities.get(0).spawn();
                var emitter=new Emitter(visual,spawn.x()+shot.x(),spawn.y()+shot.y(),spawn.z()+shot.z(),shot.reverse(),0,path.hashCode());
                projectiles.add(new LaunchedObject(emitter,release,body.timeline().duration()));
                var links=new ArrayList<ActorActionInfo.Link>();
                if(!placed)links.add(new ActorActionInfo.Link("弹道 PTL",trajectory.path()));
                var obj=definitionFor(new EntityScript.Spawn(EntityScript.Kind.PASSIVE,shot.object(),0,0,0,false,false,false,0));
                links.add(new ActorActionInfo.Link((placed?"放置物 #":"投射物 #")+shot.object(),obj.path()));
                for(var segment:visual.visuals())for(var part:segment.parts())
                    links.add(new ActorActionInfo.Link("投射物 ANI",part.path()));
                actionInfo=actionInfo.withProjectile(links,"释放帧索引 "+first+" · "+release+" ms · "+(placed?"放置物 #":"投射物 #")+shot.object()+"\n");
            } catch(IOException failure) {warn("投射物 #"+shot.object()+"："+failure.getMessage());}
        }
    }

    /** Standalone PTL only. Embedded particle effects do not determine their host scene's clock. */
    public ParticleScript sourceEmitter(){return sourceEmitter;}

    /** Only the body animation is speed-scaled. A released PTL owns its own clock. */
    public long lastProjectileTime(int percent){
        long end=0;
        for(var shot:projectiles){
            var script=shot.emitter().visual().script();
            long life=script.life();
            if(life==0)life=shot.from()+visualDuration(shot.emitter().visual());
            life=Math.min(life,shot.until());
            long start=Math.round(shot.release()*100.0/Math.max(1,percent));
            if(life>0)end=Math.max(end,life>Long.MAX_VALUE-start?Long.MAX_VALUE:start+life);
        }
        return end;
    }
    public ActorActionInfo actionInfo(){return actionInfo;}
    /** An actor pose has a master ANI. A room or particle scene has independent tracks. */
    public boolean isActionPreview(){return actionPreview;}
    public AnimationTimeline playbackTimeline(){return playbackTrack==null?null:playbackTrack.timeline();}
    public int playbackFrame(Rendered rendered){
        if(playbackTrack==null)return -1;
        return rendered.activeFrames().getOrDefault(!phasedBodies.containsKey(playbackTrack)
                ? playbackTrack.order()+":"+playbackTrack.path() : "动作阶段时间轴",-1);
    }
    public String actorFrameDetails(long ms,boolean loop){
        if(playbackTrack==null || actionInfo==null)return "";
        int frame=playbackTrack.timeline().frameAt(ms,loop);
        return frame<0?"":"身体帧 "+frame+" · "+actorFrameDetails(frame);
    }
    public String actorFrameDetails(int index){
        if(playbackTrack==null || actionInfo==null || index<0)return "";
        var f=playbackTrack.timeline().frame(index);
        return f.combat().damageType()
                +" · 攻击框 "+f.combat().attack().size()+" · 受击框 "+f.combat().hurt().size()
                +(actionInfo.shadow()<0?"":" · SHADOW "+actionInfo.shadow());
    }
    public ScenePreview stunSample()throws IOException{
        if(actionInfo==null || !actionInfo.hasStun())throw new IOException("动作没有眩晕结果");
        ScenePreview sample=new ScenePreview(lookup,sprites,variants,new Rectangle2D.Double(-1,-1,2,2),List.of(),true);
        sample.actionPreview=true;
        for(String path:List.of(ActorActionInfo.STUN_BACK,ActorActionInfo.STUN_FRONT)){
            String ani=lookup.read(path);
            if(ani==null)throw new IOException("找不到眩晕动画 "+path);
            sample.addTrack(path,ResourceScript.animation(ani),0,0,0,0,1,false,false,-1,0);
        }
        sample.playbackTrack=sample.tracks.stream().filter(track->track.timeline().frameCount()>0).findFirst().orElse(null);
        sample.fitActor(EntityScript.Kind.PASSIVE);
        return sample;
    }

    private void fitActor(EntityScript.Kind kind){
        Rectangle2D extent=null;
        int sampled=0;
        for(var track:tracks){
            for(var frame:track.animation().frames()){
                if(frame.image().isEmpty())continue;
                // Bound metadata/pixel work for unusually long actions with thousands of frames.
                if(++sampled>2048)break;
                try{
                    var rect=ink.of(prepare(frame),track.mirrored());
                    if(rect.isEmpty())continue;
                    var world=new Rectangle2D.Double(track.x()+rect.getX(),track.y()+rect.getY(),rect.getWidth(),rect.getHeight());
                    extent=extent==null?world:extent.createUnion(world);
                }catch(IOException e){warn(track.path()+"："+e.getMessage());}
            }
        }
        if(extent==null){
            for(var track:tracks){
                var boxes=CombatDebug.collisionOnlyBounds(track.animation(),track.x(),track.y(),track.mirrored());
                if(boxes!=null)extent=extent==null?boxes:extent.createUnion(boxes);
            }
        }
        if(extent==null)return;
        double envelope=kind==EntityScript.Kind.MONSTER?1.5:1;
        double left=Math.min(-8,extent.getMinX())*envelope-2,top=Math.min(-8,extent.getMinY())*envelope-2;
        double right=Math.max(8,extent.getMaxX())*envelope+2,bottom=Math.max(8,extent.getMaxY())*envelope+2;
        bounds=new Rectangle2D.Double(left,top,right-left,bottom-top);
        // Keep the detached projectile in the same fixed camera as its caster.
        for(var shot:projectiles){
            var e=shot.emitter();
            long span=e.visual().script().life();
            if(span<=0)span=Math.max(1,Math.max(shot.cycle(),visualDuration(e.visual())));
            span=Math.min(span+shot.from(),shot.until());
            if(span<=shot.from())continue;
            for(int step=0;step<=8;step++){
                long age=shot.from()+(long)((span-shot.from()-1)*(step/8.0));
                var state=new ParticleRender(new ArrayList<>(),new HashMap<>(),new HashSet<>(),0,new ArrayList<>());
                try{
                    drawEmitter(e.visual(),age,e.x(),e.y(),e.z(),e.mirrored(),e.entity(),e.seed(),1,false,state,"",shot.from());
                    for(var draw:state.draws){
                        var rect=ink.of(draw.prepared(),draw.mirrored());
                        if(!rect.isEmpty())bounds=bounds.createUnion(new Rectangle2D.Double(draw.x()+rect.getX()-2,
                                draw.y()+rect.getY()-2,rect.getWidth()+4,rect.getHeight()+4));
                    }
                }catch(IOException failure){warn(e.visual().path()+"："+failure.getMessage());}
            }
        }
    }

    /** DGN creates the four native path gates after loading the MAP (0x467190). */
    public static ScenePreview loadRoom(String path, String text, TextLookup lookup, SpriteLookup sprites,
                                        List<DungeonPreview.Gate> gates, int... variants) throws IOException {
        return loadRoom(path,text,lookup,sprites,gates,false,variants);
    }

    public static ScenePreview loadRoom(String path,String text,TextLookup lookup,SpriteLookup sprites,
                                       List<DungeonPreview.Gate> gates,boolean chapterTwo,int... variants) throws IOException {
        ScenePreview scene = load(path,text,lookup,sprites,chapterTwo,variants);
        for (var gate : gates) scene.addGate(gate);
        scene.sortTracks();
        return scene;
    }

    private void sortTracks() {
        tracks.sort(Comparator.comparingInt(Track::stage).thenComparingDouble(t -> SceneScript.sortDepth(t.stage(), t.depth())).thenComparingInt(Track::order));
    }

    private void addGate(DungeonPreview.Gate gate) {
        int index = entities.size(); String path = "", problem = ""; List<String> animations = new ArrayList<>();
        var source=new SceneSource("pathgate pos",0,gate.direction().ordinal());
        var spawn = new EntityScript.Spawn(EntityScript.Kind.PASSIVE, gate.objectId(), gate.position().x(), gate.position().y(), 0, false, false, false, 0,source);
        try {
            var catalog = catalogs.get(EntityScript.Kind.PASSIVE);
            if (catalog == null) {
                String list = lookup.read(EntityScript.Kind.PASSIVE.list());
                if (list == null) throw new IOException("找不到 passiveobject/passiveobject.lst");
                catalog = EntityScript.catalog(list); catalogs.put(EntityScript.Kind.PASSIVE, catalog);
            }
            String reference = catalog.get(gate.objectId());
            if (reference == null) throw new IOException("passiveobject.lst 没有门对象 " + gate.objectId());
            Resolved object = resolve(EntityScript.Kind.PASSIVE.list(), reference); path = object.path();
            var definition = DungeonScript.gateObject(object.text());
            int stage = SceneScript.stage(new SceneScript.Placement("", definition.layer(), false, false, 0, 0, 0));
            double scroll = scrolls.getOrDefault(definition.layer(), 1.0);
            for (var part : definition.parts()) {
                if (part.path().toLowerCase(Locale.ROOT).endsWith(".til")) {
                    Resolved tile = resolve(path, part.path()); mergeGatePasses(gate, part, tile.path(), SceneScript.tile(tile.text())); continue;
                }
                if (part.state() == 1 && gate.open() || part.state() == 2 && !gate.open()) continue;
                try {
                    List<IdlePart> parts = new ArrayList<>();
                    addIdlePart(parts, path, part.path(), 0, part.variation() < 0 ? new int[0] : new int[]{0, part.variation()});
                    for (var animation : parts) {
                        animations.add(animation.path());
                        addTrack(animation.path(), animation.animation(), spawn.x(), SceneCoordinates.screenY(spawn.y(), 0),
                                stage, spawn.y(), scroll, false, false, index, 0,source);
                    }
                } catch (IOException failure) { warn(path + " " + part.path() + "：" + failure.getMessage()); problem = "部分门动画未加载"; }
            }
        } catch (IOException failure) { problem = failure.getMessage(); warn("门对象 #" + gate.objectId() + "：" + problem); }
        entities.add(new EntityInfo(spawn, path, List.copyOf(animations), problem));
    }

    /** 0x57C480: max-merge gate TIL, extending edge columns to the left/right map boundary. */
    private void mergeGatePasses(DungeonPreview.Gate gate, DungeonScript.GatePart anchor, String path, SceneScript.Tile tile) {
        int left = gate.position().x() / 16 - anchor.state(), top = gate.position().y() / 12 - anchor.variation();
        for (int i = 0; i < collisions.size(); i++) {
            Collision base = collisions.get(i); var original = base.tile(); List<Integer> passes = new ArrayList<>(original.passes()); boolean changed = false;
            for (int row = 0; row < original.rows(); row++) for (int col = 0; col < SceneScript.COLUMNS; col++) {
                int gx = (int) (base.x() / 16) + col, gy = (int) ((base.y() - SceneCoordinates.ORIGIN_Y) / 12) + row;
                int sourceX = gx - left, sourceY = gy - top;
                if (gate.direction() == DungeonScript.Direction.LEFT && sourceX < 0) sourceX = 0;
                if (gate.direction() == DungeonScript.Direction.RIGHT && sourceX > 13) sourceX = 13;
                if (sourceX < 0 || sourceX > 13 || sourceY < 0 || sourceY >= tile.rows()) continue;
                int offset = row * SceneScript.COLUMNS + col, pass = Math.max(passes.get(offset), tile.pass(sourceX, sourceY));
                if (pass != passes.get(offset)) { passes.set(offset, pass); changed = true; }
            }
            if (changed) collisions.set(i, new Collision(base.path() + " + " + path, base.x(), base.y(),
                    new SceneScript.Tile(original.images(), List.copyOf(passes), original.extended(), original.warnings(), original.imageOffset())));
        }
    }

    private SceneScript.Tile loadTile(String source, String reference, double x, double y, double collisionY) {
        try {
            Resolved resolved = resolve(source, reference); var tile = SceneScript.tile(resolved.text());
            addTile(resolved.path(), tile, x, y, collisionY); return tile;
        } catch (IOException failure) { warn(reference + "：" + failure.getMessage()); return null; }
    }
    private void addTile(String path, SceneScript.Tile tile, double x, double y, double collisionY) {
        tileCount++; tile.warnings().forEach(warning -> warn(path + "：" + warning));
        if (!tile.passes().isEmpty()) collisions.add(new Collision(path, x, collisionY, tile));
        for (ResourceScript.Frame image : tile.images()) addTrack(path,
                new ResourceScript.Animation(false, List.of(image), List.of()), x, y + tile.imageY(), SceneScript.FLOOR_STAGE, 0, 1, false);
    }
    private void addTrack(String path, ResourceScript.Animation animation, double x, double y, int stage,
                          double depth, double scroll, boolean repeat) {
        addTrack(path, animation, x, y, stage, depth, scroll, repeat, false, -1);
    }
    private void addTrack(String path, ResourceScript.Animation animation, double x, double y, int stage,
                          double depth, double scroll, boolean repeat, boolean mirrored, int entity) {
        addTrack(path, animation, x, y, stage, depth, scroll, repeat, mirrored, entity, 0);
    }
    private void addTrack(String path, ResourceScript.Animation animation, double x, double y, int stage,
                          double depth, double scroll, boolean repeat, boolean mirrored, int entity, double repeatPeriod) {
        addTrack(path,animation,x,y,stage,depth,scroll,repeat,mirrored,entity,repeatPeriod,null);
    }
    private void addTrack(String path, ResourceScript.Animation animation, double x, double y, int stage,
                          double depth, double scroll, boolean repeat, boolean mirrored, int entity, double repeatPeriod, SceneSource source) {
        addTrack(path,animation,x,y,stage,depth,scroll,repeat,mirrored,entity,repeatPeriod,source,0);
    }
    private void addTrack(String path, ResourceScript.Animation animation, double x, double y, int stage,
                          double depth, double scroll, boolean repeat, boolean mirrored, int entity, double repeatPeriod, SceneSource source,int loopStartFrame) {
        if (tracks.size() >= 8192) { warn("场景超过 8192 个图层，后续图层未加载"); return; }
        animation.warnings().forEach(warning -> warn(path + "：" + warning));
        tracks.add(new Track(path, animation, new AnimationTimeline(animation,loopStartFrame), x, y, stage, depth, scroll, repeat, tracks.size(), mirrored, entity, repeatPeriod, source));
        // MAP extent comes from its tile rows: decorative/backdrop ANI may intentionally extend far outside it.
        if (!repeat && expandBounds) for (ResourceScript.Frame frame : animation.frames()) {
            if (frame.image().isEmpty() || interfaceLabels.containsKey(frame.image())) continue;
            // Union every frame's visible native rectangle once. Large empty IMG margins must not expand a map.
            try {
                NpkResources.Info info = sprites.info(NpkResources.substitute(frame.image(), variants), frame.index());
                AffineTransform transform = PreviewRenderer.transform(frame, info.canvasWidth(), info.canvasHeight(), info.x(), info.y());
                transform.preConcatenate(AffineTransform.getTranslateInstance(x, y));
                bounds = bounds.createUnion(transform.createTransformedShape(new Rectangle2D.Double(0, 0,
                        Math.max(1, info.width()), Math.max(1, info.height()))).getBounds2D());
            } catch (IOException failure) { warn(path + "：" + failure.getMessage()); }
        }
    }

    private Resolved definitionFor(EntityScript.Spawn spawn) throws IOException {
        var kind=spawn.kind();
        if(catalogErrors.containsKey(kind))throw new IOException(catalogErrors.get(kind));
        Map<Integer,String> catalog=catalogs.get(kind);
        if(catalog==null){
            try{
                String list=lookup.read(kind.list());
                if(list==null)throw new IOException("找不到索引列表 "+kind.list());
                catalog=EntityScript.catalog(list);
                catalogs.put(kind,catalog);
            }catch(IOException failure){catalogErrors.put(kind,failure.getMessage());throw failure;}
        }
        String reference=catalog.get(spawn.id());
        if(reference==null)throw new IOException(kind.list()+" 没有编号 "+spawn.id());
        return resolve(kind.list(),reference);
    }
    private void addEntity(EntityScript.Spawn spawn) {addEntity(spawn,null,null);}
    private void addEntity(EntityScript.Spawn spawn,Resolved selected,CompositionChoice motion) {
        int index = entities.size(); String definitionPath = "", problem = "";
        List<IdlePart> parts = new ArrayList<>();
        ChapterTwoMonsterPhases bodyPhases=null;
        try {
            var kind = spawn.kind();
            Resolved resolved=selected==null?definitionFor(spawn):selected;
            if(kind==EntityScript.Kind.MONSTER)armorStates.put(index,MonsterArmor.State.read(resolved.text()));
            definitionPath=resolved.path();
            EntityScript.Definition definition = definitions.get(definitionPath);
            if (definition == null) { definition = EntityScript.definition(resolved.text(), kind); definitions.put(definitionPath, definition); }
            boolean particle = false;
            if (kind == EntityScript.Kind.PASSIVE) {
                if (definition.pass() < 0) warn(spawn.label() + " " + definitionPath + "：[pass type] 无法识别，保留图像并省略碰撞范围");
                if (definition.pass() > 0 && definition.width() > 0 && definition.depth() > 0)
                    objectCollisions.add(new ObjectCollision(index, definitionPath, spawn, definition.width(), definition.depth(), definition.pass()));
                EntityScript.Factory factory = EntityScript.particleFactory(resolved.text(), spawn.id());
                if (factory != null) {
                    Resolved ptl = resolve(definitionPath, factory.path());
                    EmitterVisual visual = loadEmitter(ptl, factory.initialTime(), factory.fillMap(), new HashSet<>());
                    emitters.add(new Emitter(visual, factory.fillMap() ? bounds.getWidth() / 2 : spawn.x(), spawn.y(), spawn.z(),
                            spawn.mirrored(), index, 31L * definitionPath.hashCode() + index));
                    particle = true;
                }
            }
            if(motion!=null){
                if(motion.reference().toLowerCase(Locale.ROOT).endsWith(".act")) addActionParts(parts,definitionPath,motion.reference());
                else addIdlePart(parts,definitionPath,motion.reference(),0);
            } else if (!definition.idle().isEmpty()) addIdlePart(parts, definitionPath, definition.idle(), 0);
            else if (!definition.action().isEmpty()) addActionParts(parts, definitionPath, definition.action());
            else if (!particle) problem = "没有 [" + kind.motion() + "] 或 [" + kind.action() + "] 待机动画（可能为逻辑对象）";
            var outfit=kind==EntityScript.Kind.MONSTER ? NativeEquipmentRecipes.forMonster(spawn.id(),chapterTwo,resolved.text()) : NativeEquipmentRecipes.EMPTY;
            if (chapterTwo && kind==EntityScript.Kind.MONSTER && !parts.isEmpty()) {
                try {
                    var nativeMotion=motion==null ? new CompositionChoice("waiting motion",0,definition.idle(),"") : motion;
                    var plan=ChapterTwoMonsterPhases.plan(spawn.id(),nativeMotion,resolved.text());
                    if (plan!=null) {
                        String owner=definitionPath;
                        bodyPhases=new ChapterTwoMonsterPhases(plan,reference -> {
                            var part=loadIdlePart(owner,reference,0,variants);
                            if (part==null) throw new IOException("阶段动画为空：" + reference);
                            return new ChapterTwoMonsterPhases.Source(part.path(),scaled(part.animation(),outfit.bodyScale()));
                        });
                        parts.set(0,new IdlePart(bodyPhases.paths().get(0),bodyPhases.animation(),parts.get(0).layer()));
                    }
                } catch (IOException failure) {
                    warn(spawn.label() + " 动作阶段：" + failure.getMessage());
                }
            }
            IdlePart body=parts.isEmpty()?null:parts.get(0);
            Map<String, Gear> worn = new LinkedHashMap<>();
            List<NativeEquipmentRecipes.Equipment> equipmentList = new ArrayList<>();
            definition.equipment().forEach(path -> equipmentList.add(new NativeEquipmentRecipes.Equipment(path, List.of(), outfit.declaredGearScale())));
            equipmentList.addAll(outfit.equipment());
            for (String replacement : appearance.equipment())
                equipmentList.add(new NativeEquipmentRecipes.Equipment(replacement, List.of()));
            for (var equipment : equipmentList) {
                try {
                    Resolved gear = resolveEquipment(definitionPath, equipment.path());
                    EntityScript.Part part = motion==null?EntityScript.equipment(gear.text()):EntityScript.equipment(gear.text(),motion.tag().equals("ready action")?"attack motion":motion.tag(),motion.ordinal());
                    // The native equip operation replaces the previous item in the same slot (e.g. bronze over steel).
                    worn.put(part.slot().isEmpty() ? gear.path() : part.slot(), new Gear(gear.path(), part,
                            equipment.variation().isEmpty() ? part.variation() : equipment.variation(),equipment.animationScale()));
                } catch (IOException failure) { warn(spawn.label() + " 装备 " + equipment.path() + "：" + failure.getMessage()); problem = "部分装备未加载"; }
            }
            if (hasPartStages() && (body == null || !MonsterAppearance.hasRequiredParts(spawn.id(), worn.keySet()))) {
                appearanceChoices = List.of(MonsterAppearance.FULL);
                appearance = MonsterAppearance.FULL;
            }
            if (hasPartStages()) worn.keySet().removeIf(appearance::removed);
            Set<Integer> hidden = new HashSet<>(); worn.values().forEach(gear -> hidden.addAll(gear.part().hidden()));
            parts.removeIf(part -> hidden.contains(part.layer()));
            var equippedParts=new IdentityHashMap<IdlePart,Gear>();
            for (Gear gear : worn.values()) {
                try {
                    for (var gearMotion : gear.part().motions()) if (!gearMotion.path().isEmpty() && !hidden.contains(gearMotion.layer())) {
                        int before=parts.size();
                        addIdlePart(parts, gear.path(), gearMotion.path(), gearMotion.layer(), gear.variation().stream().mapToInt(Integer::intValue).toArray());
                        if(parts.size()>before)
                            equippedParts.put(parts.get(before),gear);
                    }
                } catch (IOException failure) { warn(spawn.label() + " 装备待机 " + gear.path() + "：" + failure.getMessage()); problem = "部分装备未加载"; }
            }
            var attached=Collections.newSetFromMap(new IdentityHashMap<IdlePart,Boolean>());
            attached.addAll(parts);
            var nativeParts=new IdentityHashMap<IdlePart,ChapterTwoMonsterEffects.Layer>();
            if (chapterTwo && kind == EntityScript.Kind.MONSTER) {
                for (var effect : ChapterTwoMonsterEffects.forAction(spawn.id(), motion, resolved.text())) {
                    try {
                        var part = loadIdlePart(definitionPath, effect.path(), effect.layer(), variants);
                        if (part != null) {
                            double y=effect.y();
                            if (ChapterTwoMonsterEffects.castsAtActorTop(spawn.id()))
                                y+=idleImageTop(definitionPath,definition.idle());
                            var placed = new IdlePart(part.path(), part.animation(), effect.layer(),
                                    effect.x(), y, 0, effect.lifetime()==ChapterTwoMonsterEffects.Lifetime.SPAWN ? -1 : 0);
                            parts.add(placed);
                            nativeParts.put(placed, effect);
                        }
                    } catch (IOException failure) {
                        warn(spawn.label() + " 动作特效 " + effect.path() + "：" + failure.getMessage());
                        problem = "部分动作特效未加载";
                    }
                }
            }
            if(motion!=null && motion.tag().equals("ready action")){
                for(var effect:EntityScript.preparationEffects(resolved.text()).getOrDefault(motion.ordinal(),List.of())) {
                    try{addIdlePart(parts,definitionPath,effect.path(),effect.layer());}
                    catch(IOException failure){warn("准备动作附效 "+effect.path()+"："+failure.getMessage());}
                }
            }
            for (int i = 0; i < definition.effects().size(); i += 2) {
                try { addIdlePart(parts, definitionPath, definition.effects().get(i), EntityScript.integer(definition.effects(), i + 1)); }
                catch (IOException failure) { warn(spawn.label() + " 附加动画：" + failure.getMessage()); problem = "部分附加动画未加载"; }
            }
            parts.sort(Comparator.comparingInt(IdlePart::layer));
            int stage = SceneScript.stage(new SceneScript.Placement("", definition.layer(), false, false, 0, 0, 0));
            int cycle=kind==EntityScript.Kind.PASSIVE?EntityScript.sceneryCycle(resolved.text()):0;
            int period = kind == EntityScript.Kind.PASSIVE ? EntityScript.sceneryPeriod(resolved.text(), spawn.id()) : 0;
            double scroll = scrolls.getOrDefault(definition.layer(), 1.0);
            // Native creates translated animation copies at int data[0] intervals. Tile at paint time
            // to also cover an overview wider than the native camera, retaining the ANI phase and anchor.
            for (IdlePart part : parts) {
                int previous=tracks.size();
                ResourceScript.Animation posed=part.animation();
                Gear gear=equippedParts.get(part);
                if (part==body && bodyPhases==null) posed=scaled(posed,outfit.bodyScale());
                else if (gear!=null) posed=scaled(posed,gear.animationScale());
                if(chapterTwo && kind==EntityScript.Kind.MONSTER && body!=null && gear!=null)
                    posed=withEquipmentDelays(posed,body.animation());
                if(appearance.verticalShift()!=0) posed=new ResourceScript.Animation(posed.loop(),
                        posed.frames().stream().map(f->f.translated(0,appearance.verticalShift())).toList(),posed.warnings());
                int loopStartFrame=part==body && bodyPhases!=null ? bodyPhases.loopStartFrame() : 0;
                if (!actionPreview && part==body && bodyPhases!=null && bodyPhases.repeatsLastStage())
                    posed=new ResourceScript.Animation(true,posed.frames(),posed.warnings());
                if(cycle>0&&!posed.frames().isEmpty()){
                    double y=SceneCoordinates.screenY(spawn.y(),spawn.z())+posed.frames().get(0).y();
                    double shift=y>=cycle?-cycle*Math.floor(y/cycle):0;
                    if(shift!=0)posed=new ResourceScript.Animation(posed.loop(),posed.frames().stream().map(f->f.translated(0,(int)shift)).toList(),posed.warnings());
                }
                addTrack(part.path(), posed, spawn.x() + (spawn.mirrored() ? -part.x() : part.x()),
                    SceneCoordinates.screenY(spawn.y() + part.y(), spawn.z() + part.z()), stage, spawn.y(), scroll, false, spawn.mirrored(), index, period, spawn.source(),loopStartFrame);
                if(tracks.size()>previous){
                    var added=tracks.get(tracks.size()-1);
                    if(part==body){
                        bodies.put(index,added);
                        if(bodyPhases!=null)phasedBodies.put(added,bodyPhases);
                    }
                    if(chapterTwo && part.startFrame()>=0)actionStartFrames.put(added,part.startFrame());
                    if(nativeParts.containsKey(part))nativeEffects.put(added,nativeParts.get(part));
                    if(chapterTwo && kind==EntityScript.Kind.MONSTER && gear!=null)synchronizedEquipment.add(added);
                    if(actionPreview)layerLabels.put(added,part==body?"身体":gear==null?"特效":gear.label());
                    if(kind==EntityScript.Kind.MONSTER && attached.contains(part))armorParts.add(added);
                }
            }
            if (parts.isEmpty() && !particle && problem.isEmpty()) problem = "待机动画为空";
        } catch (IOException failure) { problem = failure.getMessage(); }
        if (!problem.isEmpty()) warn(spawn.label() + "：" + problem);
        var animationPaths = new ArrayList<>(parts.stream().map(IdlePart::path).toList());
        if (bodyPhases != null) for (String path : bodyPhases.paths())
            if (!animationPaths.contains(path)) animationPaths.add(path);
        entities.add(new EntityInfo(spawn, definitionPath, List.copyOf(animationPaths), problem));
    }
    // +E4 (0x406D90) is the actor's cached height. 0x4A6EB8..0x4A6ECE samples the
    // first waiting frame's top edge, including the NPK crop and ANI image position/scale.
    private int idleImageTop(String owner,String reference) throws IOException {
        var idle=loadIdlePart(owner,reference,0,variants);
        if (idle==null) return 0;
        var frame=idle.animation().frames().get(0);
        if (frame.image().isBlank()) return 0;
        var img=sprites.info(NpkResources.substitute(frame.image(),variants),frame.index());
        return (int)((frame.y()+img.y())*frame.scaleY());
    }

    private static ResourceScript.Animation scaled(ResourceScript.Animation animation,double scale) {
        if (scale==1) return animation;
        return new ResourceScript.Animation(animation.loop(),
                animation.frames().stream().map(frame -> frame.scaledWithBoxes(scale)).toList(),animation.warnings());
    }

    // Chapter Two 0x49FB08 -> 0x4B50A0: equip copies only the shared prefix of frame delays.
    private static ResourceScript.Animation withEquipmentDelays(ResourceScript.Animation child,ResourceScript.Animation body) {
        var frames=new ArrayList<>(child.frames());
        for(int i=0;i<Math.min(frames.size(),body.frames().size());i++)
            frames.set(i,frames.get(i).withDelay(body.frames().get(i).delay()));
        return new ResourceScript.Animation(child.loop(),List.copyOf(frames),child.warnings());
    }

    private void addIdlePart(List<IdlePart> parts, String source, String reference, int layer) throws IOException {
        addIdlePart(parts, source, reference, layer, variants);
    }
    private void addActionParts(List<IdlePart> parts, String source, String reference) throws IOException {
        Resolved action = resolve(source, reference);
        ActionScript.Motion motion = actions.get(action.path());
        if (motion == null) { motion = ActionScript.motion(action.text()); actions.put(action.path(), motion); }
        motion.warnings().forEach(warning -> warn(action.path() + "：" + warning));
        try { addIdlePart(parts, action.path(), motion.base(), 0); }
        catch (IOException failure) { warn(action.path() + " BASE ANI：" + failure.getMessage()); }
        for (var sub : motion.parts()) {
            if (!chapterTwo && sub.startFrame() != 0) { warn(action.path() + " " + sub.path() + "：暂未模拟非零起始帧 " + sub.startFrame()); continue; }
            try {
                List<IdlePart> loaded = new ArrayList<>(); addIdlePart(loaded, action.path(), sub.path(), sub.layer());
                for (var part : loaded) parts.add(new IdlePart(part.path(), part.animation(), part.layer(), sub.x(), sub.y(), sub.z(),sub.startFrame()));
            } catch (IOException failure) { warn(action.path() + " " + sub.path() + "：" + failure.getMessage()); }
        }
    }
    private void addIdlePart(List<IdlePart> parts, String source, String reference, int layer, int[] variation) throws IOException {
        var part = loadIdlePart(source, reference, layer, variation);
        if (part != null) parts.add(part);
    }
    private IdlePart loadIdlePart(String source, String reference, int layer, int[] variation) throws IOException {
        if (reference.isEmpty()) return null;
        Resolved idle = resolve(source, reference); ResourceScript.Animation animation = ResourceScript.animation(idle.text());
        List<ResourceScript.Frame> frames = new ArrayList<>();
        for (var frame : animation.frames()) frames.add(frame.withImage(NpkResources.substitute(frame.image(), variation)));
        animation = new ResourceScript.Animation(animation.loop(), List.copyOf(frames), animation.warnings());
        return animation.frames().isEmpty() ? null : new IdlePart(idle.path(), animation, layer);
    }
    private Resolved resolveEquipment(String source, String reference) throws IOException {
        String path = reference.replace('\\', '/').toLowerCase(Locale.ROOT);
        String root = path.startsWith("equipment/") ? path : "equipment/" + path;
        String text = lookup.read(root);
        return text == null ? resolve(source, reference) : new Resolved(root, text);
    }

    private EmitterVisual loadEmitter(Resolved ptl, long initial, boolean fillMap, Set<String> ancestors) throws IOException {
        return loadEmitter(ptl,initial,fillMap,ancestors,-1);
    }

    private EmitterVisual loadEmitter(Resolved ptl, long initial, boolean fillMap, Set<String> ancestors, int thrownId) throws IOException {
        if (ancestors.size() >= 4 || !ancestors.add(ptl.path())) throw new IOException("粒子生成器循环引用或嵌套超过 4 层：" + ptl.path());
        if (++particleDefinitions > 512) throw new IOException("粒子生成器配置超过 512 个");
        var definitionScript = ParticleScript.parse(ptl.text());
        if (thrownId >= 0) definitionScript = definitionScript.thrownObject(thrownId);
        var script = fillMap ? definitionScript.fillWidth(bounds.getWidth()) : definitionScript;
        script.warnings().forEach(message -> warn(ptl.path() + "：" + message));
        var orientation = ParticleOrientation.of(script);
        List<ParticleVisual> visuals = new ArrayList<>();
        for (var object : script.objects()) {
            List<IdlePart> parts = new ArrayList<>(); String layer = script.layer(); EmitterVisual child = null;
            try {
                if (!script.passive()) {
                    if (object.index() == -1) addIdlePart(parts, ptl.path(), object.path(), 0);
                    else if (object.index() >= 0 && object.path().toLowerCase(Locale.ROOT).endsWith(".img"))
                        parts.add(new IdlePart(object.path(), new ResourceScript.Animation(true,
                                List.of(ResourceScript.Frame.still(object.path(), object.index())), List.of()), 0));
                    else throw new IOException("IMG 帧号或 ANI 标记无效");
                } else {
                    var kind = EntityScript.Kind.PASSIVE;
                    Map<Integer, String> catalog = catalogs.get(kind);
                    if (catalog == null) {
                        String list = lookup.read(kind.list());
                        if (list == null) throw new IOException("找不到 " + kind.list());
                        catalog = EntityScript.catalog(list); catalogs.put(kind, catalog);
                    }
                    String reference = catalog.get(object.index());
                    if (reference == null) throw new IOException("找不到被动对象 #" + object.index());
                    Resolved definition = resolve(kind.list(), reference);
                    var parsed = EntityScript.definition(definition.text(), kind); layer = parsed.layer();
                    if (!parsed.idle().isEmpty()) addIdlePart(parts, definition.path(), parsed.idle(), 0);
                    else if (!parsed.action().isEmpty()) addActionParts(parts, definition.path(), parsed.action());
                    for (int i = 0; i < parsed.effects().size(); i += 2)
                        addIdlePart(parts, definition.path(), parsed.effects().get(i), EntityScript.integer(parsed.effects(), i + 1));
                    var factory = EntityScript.particleFactory(definition.text(), object.index());
                    if (factory != null) child = loadEmitter(resolve(definition.path(), factory.path()), factory.initialTime(), false, new HashSet<>(ancestors));
                    if (parts.isEmpty() && child == null) throw new IOException("被动粒子没有初始视觉定义 #" + object.index());
                }
            } catch (IOException failure) { warn(ptl.path() + " 粒子对象 " + object.path() + " #" + object.index() + "：" + failure.getMessage()); }
            IdlePart actionBody=parts.isEmpty()?null:parts.get(0);
            parts.sort(Comparator.comparingInt(IdlePart::layer));
            for (var part : parts) part.animation().warnings().forEach(message -> warn(part.path() + "：" + message));
            visuals.add(new ParticleVisual(List.copyOf(parts), parts.stream().map(part -> orientation.timeline(script, part.animation())).toList(),parts.indexOf(actionBody),
                    SceneScript.stage(new SceneScript.Placement("", layer, false, false, 0, 0, 0)), scrolls.getOrDefault(layer, 1.0), child));
        }
        if (script.objects().isEmpty()) warn(ptl.path() + "：没有粒子对象");
        return new EmitterVisual(ptl.path(), script, initial, List.copyOf(visuals));
    }

    private Resolved resolve(String source, String reference) throws IOException {
        String key = source + "\0" + reference;
        Resolved cached = scripts.get(key); if (cached != null) return cached;
        for (String candidate : ResourceScript.animationCandidates(source, reference)) {
            String text = lookup.read(candidate);
            if (text != null) { Resolved resolved = new Resolved(candidate, text); scripts.put(key, resolved); return resolved; }
        }
        throw new IOException("找不到配置，已尝试 " + String.join("、", ResourceScript.animationCandidates(source, reference)));
    }

    /** Called only by the preview worker. Absolute elapsed time independently samples every ANI. */
    public Rendered render(long milliseconds, boolean forceLoop) throws IOException {
        return render(milliseconds, forceLoop, false);
    }
    public enum ArmorMode {
        AUTO("资源配置"), FORCE("模拟触发"), OFF("关闭效果");
        private final String label;
        ArmorMode(String label){this.label=label;}
        @Override public String toString(){return label;}
    }
    public Rendered render(long milliseconds, boolean forceLoop, boolean includeConditional) throws IOException {
        return render(milliseconds,forceLoop,includeConditional,ArmorMode.AUTO);
    }
    public Rendered render(long milliseconds, boolean forceLoop, boolean includeConditional,ArmorMode mode) throws IOException {
        return render(milliseconds,forceLoop,includeConditional,mode,0);
    }
    public Rendered render(long milliseconds,boolean forceLoop,boolean includeConditional,ArmorMode mode,long triggeredAt)throws IOException{
        return render(milliseconds,forceLoop,includeConditional,mode,triggeredAt,100);
    }

    public long motionTime(long sceneTime,int percent){
        if(actionInfo==null || percent==100)return Math.max(0,sceneTime);
        return Math.max(0,Math.round(sceneTime*(Math.max(1,percent)/100.0)));
    }

    public Rendered render(long milliseconds,boolean forceLoop,boolean includeConditional,ArmorMode mode,long triggeredAt,
                           int motionPercent)throws IOException{
        return render(milliseconds,forceLoop,includeConditional,mode,triggeredAt,motionPercent,-1);
    }

    private boolean eligible(int id,long time,boolean loop,ArmorMode mode,long trigger,int percent){
        return eligible(id,time,loop,mode,trigger,motionTime(time,percent),-1);
    }

    private boolean eligible(int id,long time,boolean loop,ArmorMode mode,long trigger,long local,int selected){
        if(time<0||mode==ArmorMode.OFF||recoveringMotion)return false;
        Track body=bodies.get(id);var state=armorStates.get(id);
        if(body==null||state==null)return false;
        if(mode==ArmorMode.FORCE)return time>=trigger;
        var frame=useSelectedFrame(body,selected,local)?body.timeline().frame(selected):body.timeline().sample(local,loop);
        return frame!=null && (frame.combat().damageType()==CombatFrame.DamageType.SUPERARMOR || state.permanent()
                || attackMotion && state.onAttack() && (loop||local<body.timeline().duration()));
    }

    public static int armorHitDuration(){return MonsterArmor.HIT_DURATION;}
    public boolean canPreviewArmorHit(long time,boolean loop,ArmorMode mode,long trigger,int percent){
        return actionInfo!=null && eligible(0,time,loop,mode,trigger,percent);
    }

    public Rendered render(long milliseconds,boolean forceLoop,boolean includeConditional,ArmorMode mode,long triggeredAt,
                           int motionPercent,long hitAt)throws IOException{
        return render(milliseconds,forceLoop,includeConditional,mode,triggeredAt,motionPercent,hitAt,-1);
    }

    /** A scrubbed frame may have DELAY 0, sharing its timestamp with the next pose. */
    public Rendered render(long milliseconds,boolean forceLoop,boolean includeConditional,ArmorMode mode,long triggeredAt,
                           int motionPercent,long hitAt,int selectedFrame)throws IOException{
        return render(milliseconds,forceLoop,includeConditional,mode,triggeredAt,motionPercent,hitAt,selectedFrame,false);
    }

    public Rendered render(long milliseconds,boolean forceLoop,boolean includeConditional,ArmorMode mode,long triggeredAt,
                           int motionPercent,long hitAt,int selectedFrame,boolean magnified)throws IOException{
        long poseTime=motionTime(milliseconds,motionPercent);
        if (selectedFrame>=0 && playbackTrack!=null) {
            var timeline=playbackTrack.timeline();
            long start=timeline.frameStart(selectedFrame);
            long repeated=timeline.loopStart()>0 && start>=timeline.loopStart()
                    ? poseTime-timeline.positionAt(poseTime,forceLoop) : 0;
            poseTime=start+repeated;
        }
        long hitAge=hitAt<0||milliseconds<hitAt||milliseconds-hitAt>=MonsterArmor.HIT_DURATION
                ||!canPreviewArmorHit(hitAt,forceLoop,mode,triggeredAt,motionPercent)?-1:milliseconds-hitAt;
        var styles=new HashMap<Integer,MonsterArmor.Style>();
        for(var entry:armorStates.entrySet()){
            int id=entry.getKey();Track body=bodies.get(id);
            if(body==null || mode==ArmorMode.OFF || recoveringMotion || mode==ArmorMode.FORCE && milliseconds<triggeredAt)continue;
            long elapsed=body.timeline().authoredArmorElapsed(poseTime,forceLoop);
            if(useSelectedFrame(body,selectedFrame,poseTime) && selectedFrame!=body.timeline().frameAt(poseTime,forceLoop)){
                elapsed=body.timeline().frame(selectedFrame).combat().damageType()==CombatFrame.DamageType.SUPERARMOR?0:-1;
            }
            if(elapsed>=0 && actionInfo!=null && motionPercent!=100)elapsed=Math.round(elapsed*100d/motionPercent);
            if(elapsed>=0 || eligible(id,milliseconds,forceLoop,mode,triggeredAt,poseTime,selectedFrame))
                styles.put(id,MonsterArmor.Style.at(milliseconds,elapsed,id==0?hitAge:-1));
        }
        var contourLayers=new LinkedHashMap<Track,Draw>();
        var firstOrder=new HashMap<Integer,Integer>();
        List<Draw> draws = new ArrayList<>(); Map<String, Integer> active = new LinkedHashMap<>();
        List<CombatDebug.Layer> combatLayers = new ArrayList<>();
        Map<Integer, Rectangle2D> entityBounds = new HashMap<>(); Map<Integer, String> entityErrors = new HashMap<>();
        Set<BufferedImage> images = Collections.newSetFromMap(new IdentityHashMap<>()); long imageBytes = 0;
        for (Track track : tracks) {
            NpkResources.checkInterrupted();
            if (track.entity() >= 0 && entities.get(track.entity()).spawn().conditional() && !includeConditional) continue;
            long localTime=poseTime;
            var effect=nativeEffects.get(track);
            boolean trackLoop=forceLoop && effect==null;
            Integer startFrame=actionStartFrames.get(track);
            if(startFrame!=null){
                Track body=bodies.get(track.entity());
                if(body==null)continue;
                int pinnedBodyFrame=body==playbackTrack?selectedFrame:-1;
                localTime=subAnimationTime(body.timeline(),body.animation().loop(),startFrame,poseTime,pinnedBodyFrame,forceLoop);
                if(localTime<0)continue;
                if (effect != null && effect.lifetime().stage >= 0) {
                    int phaseFrame = pinnedBodyFrame >= 0 ? pinnedBodyFrame : body.timeline().frameAt(poseTime,forceLoop);
                    int stage = effect.lifetime().stage;
                    var phases=phasedBodies.get(body);
                    if (phases==null || phases.pose(phaseFrame).stage()!=stage) continue;
                    if (phases.repeatsLastStage()) {
                        localTime=poseTime;
                        if (!forceLoop && actionPreview && pinnedBodyFrame<0 && poseTime>=body.timeline().duration())
                            localTime=body.timeline().frameStart(body.timeline().frameCount()-1);
                    }
                    localTime-=phases.stageStart(stage);
                }
                int endFrame=effect==null ? -1 : effect.endBodyFrameExclusive();
                if(endFrame>=0 && endFrame<body.timeline().frameCount()
                        && (pinnedBodyFrame>=0 ? pinnedBodyFrame>=endFrame
                            : localTime>=body.timeline().frameStart(endFrame)-body.timeline().frameStart(startFrame)))continue;
                // 0x4894EC registers the native remove-on-end flag. 0x489915..0x489950
                // checks each child ANI's finished flag and detaches it before drawing.
                if(effect!=null && effect.lifetime()==ChapterTwoMonsterEffects.Lifetime.REMOVE_ON_END
                        && !track.animation().loop() && localTime>=track.timeline().duration())continue;
                trackLoop=false;
            }
            boolean pinned=useSelectedFrame(track,selectedFrame,poseTime);
            int index = pinned?selectedFrame:track.timeline().frameAt(localTime,trackLoop);
            if (index < 0) continue;
            var bodyPhases=phasedBodies.get(track);
            boolean phasedBody=bodyPhases!=null;
            ResourceScript.Frame frame = sampleTrack(track,index,localTime,trackLoop,pinned);

            String sourcePath = phasedBody ? bodyPhases.pose(index).path() : track.path();
            int sourceIndex = phasedBody ? bodyPhases.pose(index).sourceFrame() : index;
            if (phasedBody && track==playbackTrack) active.put("动作阶段时间轴",index);
            active.put(track.order() + ":" + sourcePath,sourceIndex);
            addCombatLayer(combatLayers, frame, track.entity(), sourcePath, track.x(), track.y(), track.mirrored(), track.scroll(),track.source());
            try {
                if(frame.image().isEmpty())continue;
                var draw=trackDraw(track,frame,sourcePath,sourceIndex);
                var prepared=draw.prepared();
                if (images.add(prepared.image())) imageBytes += bytes(prepared);
                if (imageBytes > FRAME_LIMIT) { warn("当前场景像素超过 96 MiB，部分图层未显示"); continue; }
                draws.add(draw);
                if(styles.containsKey(track.entity()) && armorParts.contains(track)){
                    contourLayers.put(track,draw);firstOrder.merge(track.entity(),track.order(),Math::min);
                }
                if (track.entity() >= 0) {
                    Rectangle2D b = prepared.bounds(track.mirrored());
                    Rectangle2D world = new Rectangle2D.Double(track.x() + b.getX(),
                            track.y() + b.getY(), b.getWidth(), b.getHeight());
                    entityBounds.merge(track.entity(), world, Rectangle2D::createUnion);
                }
            } catch (IOException failure) {
                warn(track.path() + "：" + failure.getMessage());
                if (track.entity() >= 0) entityErrors.put(track.entity(), failure.getMessage());
            }
        }
        // Reuse the exact visible layers and pose; 0x49A65A replays the current ANI tree before the body pass.
        var contours=new ArrayList<Draw>();
        record Mask(NpkResources.Sprite sprite,int color,boolean hit){}
        var masks=new HashMap<Mask,PreviewRenderer.Prepared>();
        for(var item:contourLayers.entrySet()){
            NpkResources.checkInterrupted();
            var track=item.getKey();var layer=item.getValue();var style=styles.get(track.entity());
            boolean pinned=useSelectedFrame(track,selectedFrame,poseTime);
            int index=pinned ? selectedFrame : track.timeline().frameAt(poseTime,forceLoop);
            var frame=sampleTrack(track,index,poseTime,forceLoop,pinned);
            var sprite=layer.prepared().source();
            var key=new Mask(sprite,style.color(),style.hit());
            boolean body=track==bodies.get(track.entity());
            var mask=masks.get(key);
            if(mask==null){
                long size=(long)sprite.image().getWidth()*sprite.image().getHeight()*4;
                if(size>FRAME_LIMIT-imageBytes){warn("当前场景像素超过 96 MiB，部分霸体轮廓未显示");continue;}
                mask=style.mask(sprite,frame,body);masks.put(key,mask);imageBytes+=size;
            }else mask=mask.positioned(body?frame.expanded(style.bodyExpansion()):frame);
            style.add(contours,mask,layer,firstOrder.get(track.entity()),frame,body);
        }
        draws.addAll(0,contours);
        ParticleRender particles = new ParticleRender(draws, entityBounds, images, imageBytes, combatLayers);
        if(hitAge>=0)drawArmorHit(hitAge,motionTime(hitAt,motionPercent),forceLoop,particles,active);
        for (int shotIndex=0;shotIndex<projectiles.size();shotIndex++) {
            var shot=projectiles.get(shotIndex);
            long sinceRelease=poseTime-shot.release();
            if(sinceRelease<0)continue;
            var emitter=shot.emitter();
            long cycle=forceLoop?shot.cycle():0;
            long last=cycle>0?sinceRelease/cycle:0;
            for(long cast=last;cast>=Math.max(0,last-31);cast--){
                long scheduled=shot.release()+cast*cycle;
                long age=Math.max(0,milliseconds-Math.round(scheduled*100.0/Math.max(1,motionPercent)));
                long life=emitter.visual().script().life();
                if(cast!=last && (life<=0 || age>=life))break;
                if(age<shot.from()||age>=shot.until())continue;
                drawEmitter(emitter.visual(),age,emitter.x(),emitter.y(),emitter.z(),emitter.mirrored(),emitter.entity(),emitter.seed()+cast,1,false,particles,"shot:"+shotIndex+":"+cast,shot.from());
            }
        }
        for (int emitterIndex=0;emitterIndex<emitters.size();emitterIndex++) {
            Emitter emitter=emitters.get(emitterIndex);
            if (emitter.entity() >= 0 && entities.get(emitter.entity()).spawn().conditional() && !includeConditional) continue;
            drawEmitter(emitter.visual(), milliseconds, emitter.x(), emitter.y(), emitter.z(), emitter.mirrored(), emitter.entity(),
                    emitter.seed(), 1, forceLoop, particles,"emitter:"+emitterIndex);
        }
        draws.sort(Comparator.comparingInt(Draw::stage).thenComparingDouble(d -> SceneScript.sortDepth(d.stage(), d.depth())).thenComparingInt(Draw::order));
        List<EntityView> views = new ArrayList<>();
        for (int i = 0; i < entities.size(); i++) {
            EntityInfo info = entities.get(i); var spawn = info.spawn();
            if (spawn.conditional() && !includeConditional) continue;
            String problem = entityErrors.getOrDefault(i, info.problem());
            Rectangle2D area = entityBounds.getOrDefault(i, new Rectangle2D.Double(spawn.x() - 8, SceneCoordinates.screenY(spawn.y(), spawn.z()) - 8, 16, 16));
            views.add(new EntityView(info, area, problem));
        }
        return new Rendered(List.copyOf(draws), List.copyOf(collisions), movable, bounds, milliseconds,
                Map.copyOf(active), List.copyOf(warnings), tileCount, tracks.size(), List.copyOf(views),
                (int) entities.stream().filter(entity -> entity.spawn().conditional()).count(), List.copyOf(objectCollisions), emitters.size()+(hitAge>=0 && hitParticles!=null?1:0), particles.count, cameraLimits, town, List.copyOf(combatLayers),particles.sourceParticles,
                magnified && sourceEmitter!=null && !particles.sourceParticles.isEmpty()?ParticleLight.prepare(draws):null);
    }

    // ACT frame change 0x981EEB and seek 0x98185C: child time is relative to the triggering body frame.
    private static long subAnimationTime(AnimationTimeline body,boolean authoredLoop,int startFrame,long time,int selectedFrame,boolean replay){
        if(startFrame>=body.frameCount() || selectedFrame>=0 && selectedFrame<startFrame)return -1;
        // The action's started flag survives the body's native ANI loop (0x981EE3). An explicit
        // replay of a completed, nonlooping action starts a new instance, including its children.
        if(selectedFrame<0 && replay && !authoredLoop && body.duration()>0)time%=body.duration();
        return time-body.frameStart(startFrame);
    }

    private boolean useSelectedFrame(Track track,int selected,long time){
        if(selected<0 || playbackTrack==null)return false;
        var pinnedParts=chapterTwo?synchronizedEquipment:armorParts;
        return track==playbackTrack || pinnedParts.contains(track) && selected<track.timeline().frameCount()
                && track.timeline().frameStart(selected)==time;
    }

    private void addCombatLayer(List<CombatDebug.Layer> layers, ResourceScript.Frame frame, int entity, String path,
                                double x, double y, boolean mirrored, double scroll, SceneSource source) {
        if (frame.combat().attack().isEmpty() && frame.combat().hurt().isEmpty()) return;
        var kind = entity >= 0 && entities.get(entity).spawn().kind() == EntityScript.Kind.MONSTER
                ? CombatDebug.Kind.ENEMY_HURT : CombatDebug.Kind.PLAYER_HURT;
        layers.add(new CombatDebug.Layer(frame.combat(),kind,path,x,y,mirrored,scroll,source));
    }

    private ResourceScript.Frame sampleTrack(Track track,int index,long time,boolean loop,boolean pinned) {
        if (pinned) return track.timeline().frame(index);
        var bodyPhases=phasedBodies.get(track);
        if (bodyPhases==null) return track.timeline().sample(time,loop);
        long local=Math.min(track.timeline().positionAt(time,loop),track.timeline().duration()-1);
        if (bodyPhases.repeatsLastStage() && !loop && !track.animation().loop() && time>=track.timeline().duration())
            local=track.timeline().frameStart(index);
        return bodyPhases.sample(index,Math.max(0,local-track.timeline().frameStart(index)));
    }

    private Draw trackDraw(Track track,ResourceScript.Frame frame,String sourcePath,int index)throws IOException {
        var layer=actionPreview?new AnimationLayer("track:"+track.order()+":"+sourcePath,layerLabels.getOrDefault(track,"特效"),sourcePath,index):null;
        return new Draw(prepare(frame),track.x(),track.y(),track.scroll(),track.repeat() || track.repeatPeriod()>0,
                frame.scaleX(),frame.scaleY(),track.mirrored(),1,track.stage(),track.depth(),track.order(),track.repeatPeriod(),track.source(),layer);
    }

    private void drawArmorHit(long age,long impactPoseTime,boolean loop,ParticleRender state,Map<String,Integer> active)throws IOException{
        if(!hitLoaded){
            try{var flash=resolve("",MonsterArmor.HIT_ANI);hitFlash=new AnimationTimeline(ResourceScript.animation(flash.text()));}
            catch(IOException failure){NpkResources.checkInterrupted();warn("霸体受击闪光："+failure.getMessage());}
            try{hitParticles=loadEmitter(resolve("",MonsterArmor.HIT_PTL),0,false,new HashSet<>());}
            catch(IOException failure){NpkResources.checkInterrupted();warn("霸体受击粒子："+failure.getMessage());}
            hitLoaded=true;
        }
        var body=bodies.get(0);var spawn=entities.get(0).spawn();
        if(hitFlash!=null && age<hitFlash.duration()){
            var frame=hitFlash.sample(age,false);
            if(frame!=null && !frame.image().isEmpty()){
                try{
                    var p=prepare(frame);if(state.images.add(p.image()))state.bytes+=bytes(p);
                    if(state.bytes<=FRAME_LIMIT){
                        state.draws.add(new Draw(p,body.x(),body.y(),body.scroll(),false,frame.scaleX(),frame.scaleY(),
                                body.mirrored(),1,body.stage(),body.depth(),state.order++,0,null,
                                new AnimationLayer("armor-hit","受击特效",MonsterArmor.HIT_ANI,hitFlash.frameAt(age,false))));
                        active.put("受击："+MonsterArmor.HIT_ANI,hitFlash.frameAt(age,false));
                    }else warn("当前场景像素超过 96 MiB，受击闪光未显示");
                }catch(IOException failure){warn("霸体受击闪光："+failure.getMessage());}
            }
        }
        if(hitParticles!=null){
            var pose=body.timeline().sample(impactPoseTime,loop);
            double height=pose.combat().hurt().stream().mapToDouble(b->b.z()+b.height()).max().orElse(0);
            drawEmitter(hitParticles,age,spawn.x(),spawn.y(),spawn.z()+height/2,spawn.mirrored(),0,1,1,false,state,"armor-hit-particles");
        }
    }

    private final class ParticleRender {
        final List<CombatDebug.Layer> combatLayers;
        final List<Draw> draws; final Map<Integer, Rectangle2D> entityBounds; final Set<BufferedImage> images;
        List<ParticleTimeline.Particle> sourceParticles=List.of();
        boolean battle;
        long bytes; int count, order = tracks.size();
        ParticleRender(List<Draw> draws, Map<Integer, Rectangle2D> entityBounds, Set<BufferedImage> images, long bytes, List<CombatDebug.Layer> combatLayers) {
            this.combatLayers = combatLayers;
            this.draws = draws; this.entityBounds = entityBounds; this.images = images; this.bytes = bytes;
        }
    }
    private void drawEmitter(EmitterVisual emitter, long time, double x, double y, double z, boolean mirrored, int entity,
                             long seed, double opacity, boolean forceLoop, ParticleRender state,String instance) throws IOException {
        drawEmitter(emitter,time,x,y,z,mirrored,entity,seed,opacity,forceLoop,state,instance,0);
    }
    private void drawEmitter(EmitterVisual emitter,long time,double x,double y,double z,boolean mirrored,int entity,
                             long seed,double opacity,boolean forceLoop,ParticleRender state,String instance,long animationStart)throws IOException{
        if (state.count >= 8192) { warn("场景超过 8192 个活动粒子，后续未显示"); return; }
        var sampled = new ParticleTimeline(emitter.script(), seed, emitter.initial()).sample(time, x, y, z, mirrored);
        if(emitter.script()==sourceEmitter)state.sourceParticles=sampled.particles();
        if (sampled.limited()) warn(emitter.path() + "：同时存活的粒子超过 1024 个，显示最近 1024 个");
        for (var particle : sampled.particles()) {
            NpkResources.checkInterrupted();
            if (state.count >= 8192) { warn("场景超过 8192 个活动粒子，后续未显示"); break; }
            state.count++;
            var visual = emitter.visuals().get(particle.object());
            String particleKey=actionPreview?instance+"/"+particle.sequence()+":"+particle.object():"";
            double screenY = SceneCoordinates.screenY(particle.y(), particle.z()), alpha = opacity * particle.alpha();
            for (int i = 0; i < visual.parts().size(); i++) {
                var part=visual.parts().get(i);
                long localTime=Math.max(0,particle.age()-animationStart);
                boolean trackLoop=forceLoop;
                if(chapterTwo && part.startFrame()>=0){
                    int body=visual.bodyIndex();
                    if(body<0)continue;
                    localTime=subAnimationTime(visual.timelines().get(body),visual.parts().get(body).animation().loop(),
                            part.startFrame(),localTime,-1,forceLoop);
                    if(localTime<0)continue;
                    trackLoop=false;
                }
                var timeline=visual.timelines().get(i);
                int index=timeline.frameAt(localTime,trackLoop);
                if(index<0)continue;
                var pose=timeline.sample(localTime,trackLoop);
                var frame=particle.orient(pose,mirrored);
                // An expanding beam follows the line from its emitter. Oscillation displaces
                // its centre but the derivative of that oscillation is not its heading.
                if(!emitter.script().passive() && ParticleOrientation.expandingStrip(part.animation())
                        && ParticleOrientation.of(emitter.script())==ParticleOrientation.TRAIL) {
                    double dx=(particle.x()-x)*(mirrored?-1:1),dy=screenY-SceneCoordinates.screenY(y,z);
                    double angle=dx==0&&dy==0?Math.PI:ParticleOrientation.TRAIL.angle(dx,dy);
                    frame=pose.withRotation(pose.rotation()+(mirrored?-angle:angle));
                }
                double partX = particle.x() + (mirrored ? -part.x() : part.x()), partY = screenY + part.y() - part.z();
                if(state.battle)partY-=SceneCoordinates.ORIGIN_Y;
                if(state.battle && !frame.combat().attack().isEmpty()){
                    double elevation=particle.z()+part.z();
                    var boxes=frame.combat().attack().stream().map(b->new CombatFrame.Box(b.x(),b.y(),
                            b.z()+elevation,b.width(),b.depth(),b.height())).toList();
                    state.combatLayers.add(new CombatDebug.Layer(new CombatFrame(frame.combat().damageType(),List.of(),boxes),
                            CombatDebug.Kind.ENEMY_HURT,part.path(),partX,particle.y()+part.y(),mirrored,visual.scroll()));
                }else addCombatLayer(state.combatLayers,frame,entity,part.path(),partX,partY,mirrored,visual.scroll(),
                        entity>=0?entities.get(entity).spawn().source():null);
                if (frame.image().isEmpty() || alpha <= 0) continue;
                try {
                    var prepared = prepare(frame);
                    if (state.images.add(prepared.image())) state.bytes += bytes(prepared);
                    if (state.bytes > FRAME_LIMIT) { warn("当前场景像素超过 96 MiB，部分粒子未显示"); continue; }
                    state.draws.add(new Draw(prepared, partX, partY, visual.scroll(), false, frame.scaleX(), frame.scaleY(),
                            mirrored, alpha, visual.stage(), particle.y(), state.order++, 0, entity>=0?entities.get(entity).spawn().source():null,
                            actionPreview && !part.path().toLowerCase(Locale.ROOT).endsWith(".img")?new AnimationLayer(particleKey+"/"+i,"粒子特效 "+(particle.sequence()+1),part.path(),index):null));
                    if (entity >= 0) {
                        var b = prepared.bounds(mirrored);
                        state.entityBounds.merge(entity, new Rectangle2D.Double(partX + b.getX(), partY + b.getY(), b.getWidth(), b.getHeight()), Rectangle2D::createUnion);
                    }
                } catch (IOException failure) { warn(emitter.path() + " / " + part.path() + "：" + failure.getMessage()); }
            }
            if (visual.child() != null) drawEmitter(visual.child(), particle.age(), particle.x(), particle.y(), particle.z(), mirrored, entity,
                    seed * 31 + particle.sequence(), alpha, forceLoop, state,particleKey);
        }
    }
    private PreviewRenderer.Prepared prepare(ResourceScript.Frame frame) throws IOException {
        var pixelKey = new ResourceScript.Frame(frame.image(), frame.index(), 0, 0, 1, 1, 0,
                frame.r(), frame.g(), frame.b(), frame.a(), 0, 0, frame.effect());
        return preparePixels(pixelKey).positioned(frame);
    }
    private PreviewRenderer.Prepared preparePixels(ResourceScript.Frame frame) throws IOException {
        if (failedImages.containsKey(frame)) throw new IOException(failedImages.get(frame));
        PreviewRenderer.Prepared prepared = cache.get(frame); if (prepared != null) return prepared;
        try {
            var pixels=interfaceLabels.get(frame.image());
            if(pixels==null)pixels=sprites.sprite(NpkResources.substitute(frame.image(),variants),frame.index());
            prepared=PreviewRenderer.prepare(frame,pixels);
        }
        catch (IOException failure) { failedImages.put(frame, failure.getMessage()); throw failure; }
        long bytes = bytes(prepared);
        while (!cache.isEmpty() && (cacheBytes + bytes > CACHE_LIMIT || cache.size() >= 128)) {
            cacheBytes -= bytes(cache.remove(cache.keySet().iterator().next()));
        }
        if (bytes <= CACHE_LIMIT) { cache.put(frame, prepared); cacheBytes += bytes; }
        return prepared;
    }
    private static long bytes(PreviewRenderer.Prepared prepared) { return (long) prepared.image().getWidth() * prepared.image().getHeight() * 4; }
    private void warn(String message) { if (warnings.size() < 256) warnings.add(message); }

    public record Rendered(List<Draw> draws, List<Collision> collisions, List<Rectangle2D.Double> movable,
                           Rectangle2D bounds, long milliseconds, Map<String, Integer> activeFrames,
                           List<String> warnings, int tileCount, int trackCount, List<EntityView> entities, int conditionalCount,
                           List<ObjectCollision> objectCollisions, int emitterCount, int particleCount, SceneCamera.Limits cameraLimits, boolean town,
                           List<CombatDebug.Layer> combatLayers,List<ParticleTimeline.Particle> sourceParticles,ParticleLight light) {
        public Rendered(List<Draw> draws, List<Collision> collisions, List<Rectangle2D.Double> movable,
                           Rectangle2D bounds, long milliseconds, Map<String, Integer> activeFrames,
                           List<String> warnings, int tileCount, int trackCount, List<EntityView> entities, int conditionalCount,
                           List<ObjectCollision> objectCollisions, int emitterCount, int particleCount, SceneCamera.Limits cameraLimits, boolean town,
                           List<CombatDebug.Layer> combatLayers,List<ParticleTimeline.Particle> sourceParticles) {
            this(draws,collisions,movable,bounds,milliseconds,activeFrames,warnings,tileCount,trackCount,entities,
                    conditionalCount,objectCollisions,emitterCount,particleCount,cameraLimits,town,combatLayers,sourceParticles,null);
        }
        public Rendered {
            sourceParticles=List.copyOf(sourceParticles);
        }
        public Rendered(List<Draw> draws,List<Collision> collisions,List<Rectangle2D.Double> movable,Rectangle2D bounds,
                        long milliseconds,Map<String,Integer> activeFrames,List<String> warnings,int tileCount,int trackCount,
                        List<EntityView> entities,int conditionalCount,List<ObjectCollision> objectCollisions,int emitterCount,
                        int particleCount,SceneCamera.Limits cameraLimits,boolean town,List<CombatDebug.Layer> combatLayers) {
            this(draws,collisions,movable,bounds,milliseconds,activeFrames,warnings,tileCount,trackCount,entities,
                    conditionalCount,objectCollisions,emitterCount,particleCount,cameraLimits,town,combatLayers,List.of());
        }
        public Rendered(List<Draw> draws,List<Collision> collisions,List<Rectangle2D.Double> movable,Rectangle2D bounds,
                        long milliseconds,Map<String,Integer> activeFrames,List<String> warnings,int tileCount,int trackCount,
                        List<EntityView> entities,int conditionalCount,List<ObjectCollision> objectCollisions,int emitterCount,
                        int particleCount,SceneCamera.Limits cameraLimits,boolean town) {
            this(draws,collisions,movable,bounds,milliseconds,activeFrames,warnings,tileCount,trackCount,entities,
                    conditionalCount,objectCollisions,emitterCount,particleCount,cameraLimits,town,List.of());
        }
        /** Overview includes visible decoration outside the floor; client camera limits remain tile based. */
        public Rectangle2D overviewBounds() {
            Rectangle2D result = (Rectangle2D) bounds.clone();
            double cameraX = cameraLimits == null ? 0 : cameraLimits.maxX() / 2.0;
            for (Draw draw : draws) {
                Rectangle2D b = draw.prepared().bounds(draw.mirrored());
                if(draw.repeatPeriod()>0&&(draw.y()+b.getMinY()>bounds.getMaxY()||draw.y()+b.getMaxY()<bounds.getMinY()))continue;
                double x = draw.x() + b.getX() - cameraX * (draw.scroll() - 1);
                var extent=new Rectangle2D.Double(draw.repeat() ? bounds.getX() : x,
                        draw.y() + b.getY(), draw.repeat() ? bounds.getWidth() : b.getWidth(), b.getHeight());
                // Scripted spawns can wait far above the playfield (e.g. Z=10000).
                // Keep them in the scene, but fit only the playfield and nearby scenery.
                if(cameraLimits!=null&&!extent.intersects(bounds.getX()-320,bounds.getY()-240,
                        bounds.getWidth()+640,bounds.getHeight()+480))continue;
                result = result.createUnion(extent);
            }
            return result;
        }
        /** Native viewport: only screen clipping, including scenery extending outside the tile images. */
        public void paintClient(Graphics2D graphics, Rectangle viewport, double zoom, Point requestedCamera, boolean overlay, boolean markers) {
            if (cameraLimits == null) throw new IllegalStateException("Client viewport requires a MAP");
            Point camera = cameraLimits.clamp(requestedCamera.x, requestedCamera.y);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.clip(viewport); g.setColor(Color.BLACK); g.fill(viewport);
                for (Draw draw : draws) {
                    double x = viewport.x - SceneCamera.layerOffset(camera.x, draw.scroll()) * zoom,
                            y = viewport.y - camera.y * zoom;
                    if (draw.repeat()) paintRepeated(g, viewport, draw, x, y, zoom);
                    else draw.prepared().paint(g, x + draw.x() * zoom, y + draw.y() * zoom, zoom, draw.mirrored(), draw.opacity());
                }
                double ox = viewport.x - camera.x * zoom, oy = viewport.y - camera.y * zoom;
                if (overlay) paintCollisions(g, viewport, ox, oy, zoom);
                paintEntities(g, viewport, ox, oy, zoom, markers);
            } finally { g.dispose(); }
        }
        public void paint(Graphics2D graphics, Rectangle viewport, double ox, double oy, double zoom,
                          double panX, double panY, boolean overlay) {
            paint(graphics, viewport, ox, oy, zoom, panX, panY, overlay, false);
        }
        public void paint(Graphics2D graphics, Rectangle viewport, double ox, double oy, double zoom,
                          double panX, double panY, boolean overlay, boolean markers) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                Rectangle2D area = new Rectangle2D.Double(ox + panX + bounds.getX() * zoom,
                        oy + panY + bounds.getY() * zoom, bounds.getWidth() * zoom, bounds.getHeight() * zoom);
                g.clip(viewport); Rectangle visible = viewport.intersection(area.getBounds());
                // A fitted overview still has a camera: use the centered native 640x480 viewport.
                // Centering and drag must both participate in parallax (0x4C4F20 / 0x4C4F60).
                double cameraX = cameraLimits == null ? 0 : cameraLimits.maxX() / 2.0;
                boolean batched=light!=null && light.paint(g,ox+panX,oy+panY,zoom);
                if(!batched) for (Draw draw : draws) {
                    double x = ox + panX * draw.scroll() - cameraX * (draw.scroll() - 1) * zoom,
                            y = oy + panY;
                    if (!draw.repeat()) draw.prepared().paint(g, x + draw.x() * zoom, y + draw.y() * zoom, zoom, draw.mirrored(), draw.opacity());
                    else {
                        Graphics2D repeated = (Graphics2D) g.create();
                        try {
                            repeated.clip(new Rectangle2D.Double(area.getX(), viewport.y, area.getWidth(), viewport.height));
                            paintRepeated(repeated, visible, draw, x, y, zoom);
                        } finally { repeated.dispose(); }
                    }
                }
                if (overlay) paintCollisions(g, visible, ox + panX, oy + panY, zoom);
                paintEntities(g, viewport, ox + panX, oy + panY, zoom, markers);
            } finally { g.dispose(); }
        }
        private void paintEntities(Graphics2D g, Rectangle viewport, double ox, double oy, double zoom, boolean markers) {
            for (EntityView view : entities) {
                if (!markers && view.problem().isEmpty()) continue;
                var spawn = view.info().spawn(); int x = (int) Math.round(ox + spawn.x() * zoom);
                int y = (int) Math.round(oy + SceneCoordinates.screenY(spawn.y(), spawn.z()) * zoom);
                g.setColor(view.problem().isEmpty() ? new Color(90, 230, 240) : new Color(255, 185, 65));
                g.drawLine(x - 4, y, x + 4, y); g.drawLine(x, y - 4, x, y + 4);
                g.drawString(spawn.label(), x + 6, y < viewport.y + 15 ? y + 14 : y - 5);
            }
        }
        public String entityAt(double x, double y) {
            for (int i = entities.size() - 1; i >= 0; i--) {
                EntityView view = entities.get(i); if (!view.bounds().contains(x, y)) continue;
                var spawn = view.info().spawn();
                return spawn.label() + " · " + (spawn.mirrored() ? "左向" : "右向") + " · "
                        + spawn.x() + "," + spawn.y() + "," + spawn.z() + " · " + view.info().definition()
                        + (spawn.conditional() ? " · 条件放置（仅预览）" : "") + (view.problem().isEmpty() ? "" : " · " + view.problem());
            }
            return "";
        }
        public void paintCollisions(Graphics2D graphics, Rectangle viewport, double ox, double oy, double zoom) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.translate(ox, oy); g.scale(zoom, zoom);
                g.setColor(new Color(70, 225, 240)); g.setStroke(new BasicStroke((float) (1.5 / zoom)));
                for (Rectangle2D rectangle : movable) g.draw(rectangle);
                // CNRDVirtualCharacter uses the virtual-area union, not TIL or object pass data (0x479EF0).
                if (town) return;
                g.setStroke(new BasicStroke());
                Rectangle2D visible = new Rectangle2D.Double((viewport.x - ox) / zoom, (viewport.y - oy) / zoom,
                        viewport.width / zoom, viewport.height / zoom);
                for (Collision collision : collisions) {
                    for (int row = 0; row < collision.tile().rows(); row++) for (int col = 0; col < SceneScript.COLUMNS; col++) {
                        int type = collision.tile().pass(col, row); if (type == 0) continue;
                        Rectangle2D cell = new Rectangle2D.Double(collision.x() + col * SceneCoordinates.CELL_WIDTH,
                                collision.y() + row * SceneCoordinates.CELL_HEIGHT, SceneCoordinates.CELL_WIDTH, SceneCoordinates.CELL_HEIGHT);
                        if (!visible.intersects(cell)) continue;
                        g.setColor(type == 1 ? FLOAT_ONLY : BLOCKED); g.fill(cell);
                        if (zoom >= .7) { g.setColor(type == 1 ? new Color(255, 185, 60, 170) : new Color(255, 100, 100, 130)); g.draw(cell); }
                    }
                }
                g.setStroke(new BasicStroke((float) (1.5 / zoom)));
                Set<EntityScript.Spawn> visibleSpawns = new HashSet<>(); entities.forEach(view -> visibleSpawns.add(view.info().spawn()));
                for (var object : objectCollisions) {
                    if (!visibleSpawns.contains(object.spawn())) continue;
                    var footprint = object.bounds(); g.setColor(object.pass() == 1 ? FLOAT_ONLY : BLOCKED); g.fill(footprint);
                    g.setColor(object.pass() == 1 ? new Color(255, 185, 60) : new Color(255, 90, 100)); g.draw(footprint);
                    g.drawString("#" + object.spawn().id(), (float) footprint.x, (float) footprint.y - 2);
                }
            } finally { g.dispose(); }
        }
        public String collisionAt(double x, double y) {
            if (town) {
                if (movable.isEmpty()) return "城镇未配置 [virtual movable area] 可移动区域";
                return movable.stream().anyMatch(area -> area.contains(x, y))
                        ? "城镇可移动区域 · [virtual movable area]（青框，范围为所有区域的并集）" : "城镇可移动区域外 · [virtual movable area]";
            }
            String object = objectCollisions.stream().filter(c -> c.bounds().contains(x, y)
                    && entities.stream().anyMatch(view -> view.info().spawn() == c.spawn())).map(c -> c.spawn().label() + " · " + c.path()
                    + " · 碰撞范围 " + c.width() + "×" + c.depth() + " · " + (c.pass() == 1 ? "仅浮空可通行" : "不可通行")).findFirst().orElse("");
            if (!object.isEmpty()) return object;
            for (Collision collision : collisions) {
                int column = (int) Math.floor((x - collision.x()) / SceneCoordinates.CELL_WIDTH),
                        row = (int) Math.floor((y - collision.y()) / SceneCoordinates.CELL_HEIGHT);
                if (column >= 0 && column < 14 && row >= 0 && row < collision.tile().rows()) {
                    int type = collision.tile().pass(column, row);
                    return collision.path() + " · 格 " + column + "," + row + " · " + type + "："
                            + new String[]{"可通行", "仅浮空单位可通行", "不可通行"}[type];
                }
            }
            return "此处没有已配置的 TIL 通行格";
        }
    }
    private static void paintRepeated(Graphics2D g, Rectangle viewport, Draw draw, double ox, double oy, double zoom) {
        var prepared = draw.prepared(); var bounds = prepared.bounds(draw.mirrored());
        double width = draw.repeatWidth();
        if (width <= 0 || bounds.getWidth() == 0 || bounds.getHeight() == 0) return;
        ox += draw.x() * zoom; oy += draw.y() * zoom;
        double left = (viewport.x - ox) / zoom, right = left + viewport.width / zoom;
        long startX = (long) Math.floor((left - bounds.getMaxX()) / width) + 1;
        long endX = (long) Math.ceil((right - bounds.getMinX()) / width) - 1;
        int count = 0;
        for (long x = startX; x <= endX; x++) {
            if (++count > 8192) return;
            prepared.paint(g, ox + x * width * zoom, oy, zoom, draw.mirrored(), draw.opacity());
        }
    }
    public record Collision(String path, double x, double y, SceneScript.Tile tile) {}
    public record ObjectCollision(int entity, String path, EntityScript.Spawn spawn, double width, double depth, int pass) {
        public Rectangle2D.Double bounds() { return new Rectangle2D.Double(spawn.x() - width / 2, SceneCoordinates.screenY(spawn.y(), 0) - depth / 2, width, depth); }
    }
    public record Draw(PreviewRenderer.Prepared prepared, double x, double y, double scroll,
                       boolean repeat, double scaleX, double scaleY, boolean mirrored, double opacity, int stage, double depth, int order, double repeatPeriod, SceneSource source, AnimationLayer layer) {
        private double repeatWidth(){
            return repeatPeriod>0?repeatPeriod:prepared.source().canvasWidth()*Math.abs(scaleX);
        }
        /** Coordinates are relative to the draw origin, in native scene pixels. */
        public boolean contains(double localX,double localY){
            if(!repeat)return prepared.contains(localX,localY,mirrored);
            double width=repeatWidth();
            if(width<=0)return false;
            var b=prepared.bounds(mirrored);
            long first=(long)Math.floor((localX-b.getMaxX())/width)+1;
            long last=(long)Math.floor((localX-b.getMinX())/width);
            for(long copy=first;copy<=last && copy-first<8192;copy++)
                if(prepared.contains(localX-copy*width,localY,mirrored))return true;
            return false;
        }
        public Draw(PreviewRenderer.Prepared prepared,double x,double y,double scroll,boolean repeat,double scaleX,double scaleY,
                    boolean mirrored,double opacity,int stage,double depth,int order,double repeatPeriod,SceneSource source) {
            this(prepared,x,y,scroll,repeat,scaleX,scaleY,mirrored,opacity,stage,depth,order,repeatPeriod,source,null);
        }
        public Draw(PreviewRenderer.Prepared prepared,double x,double y,double scroll,boolean repeat,double scaleX,double scaleY,
                    boolean mirrored,double opacity,int stage,double depth,int order,double repeatPeriod) {
            this(prepared,x,y,scroll,repeat,scaleX,scaleY,mirrored,opacity,stage,depth,order,repeatPeriod,null);
        }
        public Draw(PreviewRenderer.Prepared prepared, double x, double y, double scroll, boolean repeat, double scaleX, double scaleY,
                    boolean mirrored, double opacity, int stage, double depth, int order) {
            this(prepared, x, y, scroll, repeat, scaleX, scaleY, mirrored, opacity, stage, depth, order, 0);
        }
        public Draw(PreviewRenderer.Prepared prepared, double x, double y, double scroll, boolean repeat, double scaleX, double scaleY, boolean mirrored) {
            this(prepared, x, y, scroll, repeat, scaleX, scaleY, mirrored, 1, 0, 0, 0);
        }
    }
    public record EntityInfo(EntityScript.Spawn spawn, String definition, List<String> animations, String problem) {}
    public record EntityView(EntityInfo info, Rectangle2D bounds, String problem) {}
    private record Track(String path, ResourceScript.Animation animation, AnimationTimeline timeline, double x, double y,
                         int stage, double depth, double scroll, boolean repeat, int order, boolean mirrored, int entity, double repeatPeriod, SceneSource source) {}
    private record IdlePart(String path, ResourceScript.Animation animation, int layer, double x, double y, double z,int startFrame) {
        IdlePart(String path, ResourceScript.Animation animation, int layer) { this(path, animation, layer, 0, 0, 0,-1); }
    }
    private record Gear(String path, EntityScript.Part part, List<Integer> variation,double animationScale) {
        String label(){return part.slot().isBlank()?"装备":"装备 · "+part.slot();}
    }
    private record ParticleVisual(List<IdlePart> parts, List<AnimationTimeline> timelines, int bodyIndex,int stage, double scroll, EmitterVisual child) {}
    private record EmitterVisual(String path, ParticleScript script, long initial, List<ParticleVisual> visuals) {}
    private record Emitter(EmitterVisual visual, double x, double y, double z, boolean mirrored, int entity, long seed) {}
    private record Resolved(String path, String text) {}
    @FunctionalInterface public interface TextLookup { String read(String path) throws IOException; }
    public interface SpriteLookup {
        default String interfaceText(int id)throws IOException{return null;}
        NpkResources.Sprite sprite(String path, int index) throws IOException;
        NpkResources.Info info(String path, int index) throws IOException;
    }
}
