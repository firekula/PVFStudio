package studio.pvf.preview;

import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.*;

/** Immutable actor tracks plus bounded worker-confined pixel preparation. Time is absolute. */
public final class GamePreview {
    static final int WORLD_BEHIND_ACTOR = 450, WORLD_IN_FRONT_OF_ACTOR = 3600;
    public record Options(String job,String action,Map<String,String> outfit,int level,boolean act1,String effect,boolean chapterTwo,boolean bodyOnly) {
        public Options(String job,String action,Map<String,String> outfit,int level,boolean act1,String effect,boolean chapterTwo) {
            this(job,action,outfit,level,act1,effect,chapterTwo,false);
        }
        public Options(String job,String action,Map<String,String> outfit,int level,boolean act1,String effect) {
            this(job,action,outfit,level,act1,effect,false);
        }
        public Options {
            var slots=new LinkedHashMap<String,String>();
            outfit.forEach((slot,item)->slots.put(Objects.requireNonNull(slot),Objects.requireNonNull(item)));
            outfit=Collections.unmodifiableMap(slots);
            level=Math.max(1,Math.min(1000,level));
        }
        public static Options defaults(){return new Options("gunner","waiting motion",Map.of(),1,true,"");}
        public Options withEffect(String selected){return new Options(job,action,outfit,level,act1,selected,chapterTwo,bodyOnly);}
    }
    public record Draw(PreviewRenderer.Prepared prepared,double x,double y,boolean mirrored,String label,double opacity,double clipX,
                       boolean armorOutline,AnimationLayer layer) {
        public Draw(PreviewRenderer.Prepared prepared,double x,double y,boolean mirrored,String label,double opacity,double clipX) {
            this(prepared,x,y,mirrored,label,opacity,clipX,false,null);
        }
        public Draw(PreviewRenderer.Prepared prepared,double x,double y,boolean mirrored,String label,double opacity,double clipX,boolean armorOutline) {
            this(prepared,x,y,mirrored,label,opacity,clipX,armorOutline,null);
        }
        public boolean contains(double worldX,double worldY){
            if(layer==null || opacity<=0)return false;
            if(!Double.isNaN(clipX) && (mirrored ? worldX>clipX : worldX<clipX))return false;
            return prepared.contains(worldX-x,worldY-y,mirrored);
        }
        public void paint(Graphics2D graphics,double originX,double originY,double zoom){
            if(armorOutline){
                for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
                    if(dx!=0||dy!=0)prepared.paint(graphics,originX+(x+dx)*zoom,originY+(y+dy)*zoom,zoom,mirrored,opacity);
                }
                return;
            }
            if(Double.isNaN(clipX)){
                prepared.paint(graphics,originX+x*zoom,originY+y*zoom,zoom,mirrored,opacity);
                return;
            }
            var box=prepared.bounds(mirrored);
            double left=x+box.getMinX(),right=x+box.getMaxX();
            if(mirrored)right=Math.min(right,clipX);
            else left=Math.max(left,clipX);
            if(right<=left)return;
            Graphics2D clipped=(Graphics2D)graphics.create();
            try {
                clipped.clip(new Rectangle2D.Double(originX+left*zoom,originY+(y+box.getMinY())*zoom,
                        (right-left)*zoom,box.getHeight()*zoom));
                prepared.paint(clipped,originX+x*zoom,originY+y*zoom,zoom,mirrored,opacity);
            }finally{clipped.dispose();}
        }
    }
    public record Rendered(List<Draw> draws,Rectangle2D bounds,long milliseconds,List<String> warnings,List<CombatDebug.Volume> combatVolumes) {
        public Rendered(List<Draw> draws,Rectangle2D bounds,long milliseconds,List<String> warnings) {
            this(draws,bounds,milliseconds,warnings,List.of());
        }
    }
    private static final class ActorPose {
        final boolean secondary;
        AnimationTimeline body;
        ActorPose(boolean secondary) { this.secondary=secondary; }
    }
    private record CombatSource(ActorPose actor, boolean body, boolean attack, int range, boolean alliedAttack) {
        CombatSource(ActorPose actor,boolean body,boolean attack,int range){
            this(actor,body,attack,range,false);
        }
        static final CombatSource ALLY=new CombatSource(null,false,true,0,true);
        static final CombatSource AUTHORED=new CombatSource(null,false,true,0);
        static final CombatSource DECORATION=new CombatSource(null,false,false,0);
    }
    private record Track(String path,AnimationTimeline timeline,int layer,String label,long start,long end,double x,double y,
                         boolean loop,Act1GunnerCast.Clip castClip,SkillMotion motion,boolean mirror,
                         Act1SkillSequence.VisualStyle visualStyle,CombatSource combat,double combatScale,String key,int firstSourceFrame) {}
    private record TrackStyle(int holdDelay,List<Integer> poseDelays,Act1GunnerCast.Clip castClip,
                              SkillMotion motion,double scale,boolean mirror,int firstFrame,int endFrame,Act1SkillSequence.VisualStyle visualStyle) {}
    private record ParticleAsset(String path,ResourceScript.Animation animation) {}
    private record ParticleAnimation(String path,AnimationTimeline timeline) {}
    private record ParticleTrack(String path,String key,ParticleTimeline timeline,List<ParticleAnimation> animations,
                                 String label,long start,long end,double x,double y,double z,double clipX,boolean reverseFacing,
                                 SkillMotion sourceMotion) {}
    private record ParticleImage(String path,int index) {}
    private record ParticleImageBounds(int trimX,int trimY,Rectangle2D visible) {
        Rectangle2D measure(ResourceScript.Frame pose, ParticleTimeline.Particle particle) {
            var forward=PreviewRenderer.transform(particle.orient(pose,false),trimX,trimY,false)
                    .createTransformedShape(visible).getBounds2D();
            if (pose.rotation()==0) return forward;
            // Flight changes sign when facing left, while authored ANI spin stays local.
            // Include that pose in the common right-facing viewport too.
            var reverse=PreviewRenderer.transform(particle.orient(pose,true),trimX,trimY,true)
                    .createTransformedShape(visible).getBounds2D();
            forward.add(new Rectangle2D.Double(-reverse.getMaxX(),reverse.getY(),reverse.getWidth(),reverse.getHeight()));
            return forward;
        }
    }
    private record PaintedSprite(String path, int index, int rgba, String effect) {}
    private record CachedSprite(ResourceScript.Frame frame, PreviewRenderer.Prepared prepared) {}
    private record OutlineGroup(int drawIndex, List<Draw> outlines) {}
    private final Set<String> particleAnimationSources=new LinkedHashSet<>();
    private final List<Track> tracks=new ArrayList<>();
    private final Map<String,CharacterAppearance.Part> trackedParts=new LinkedHashMap<>();
    private final List<ParticleTrack> particles=new ArrayList<>();
    private List<Act1SkillSequence.AttackArea> attackAreas=List.of();
    private Rectangle2D attackAreaBounds;
    private int particleTrackLimit=48;
    private final List<String> warnings=new ArrayList<>();
    private final LinkedHashMap<PaintedSprite,CachedSprite> pixels=new LinkedHashMap<>(32,.75f,true);
    private final ScenePreview.SpriteLookup sprites;
    private final CharacterAppearance.Model appearance;
    private final GameItemInfo info;
    private final List<GameEffectRecipes.Effect> effects;
    private final boolean act1;
    private final boolean chapterTwo;
    private List<Act1SkillSequence.Pose> sequencePoses=List.of();
    private Rectangle2D bounds;
    private Rectangle2D actorBounds;
    private long cacheBytes,duration;
    private Track frameTrack;
    private long[] frameStarts=new long[0];
    private final Map<Integer,Map<AnimationTimeline,Integer>> zeroDelayFrames=new HashMap<>();
    private boolean wholeSequence;
    private boolean sortByGroundDepth;
    private boolean armorPossible;
    private Act1SuperArmor.Span runtimeArmor;
    private String unavailableReason="";
    private String boundSkill="";
    public String boundSkill(){return boundSkill;}
    private static final long CACHE_LIMIT=32L*1024*1024;
    private GamePreview(ScenePreview.SpriteLookup sprites,CharacterAppearance.Model appearance,GameItemInfo info,
                        List<GameEffectRecipes.Effect> effects,Options options){
        this.sprites=sprites;
        this.appearance=appearance;
        this.info=info;
        this.effects=effects;
        this.act1=options.act1();
        this.chapterTwo=options.chapterTwo();
        warnings.addAll(appearance.warnings());
        warnings.addAll(info.warnings());
    }
    public static GamePreview load(String path,String text,GameScript.Lookup lookup,Set<String> paths,NpkResources resources,Options options) throws IOException {
        return load(path,text,lookup,paths,new ScenePreview.SpriteLookup(){public NpkResources.Info info(String p,int f)throws IOException{return resources.info(p,f);}public NpkResources.Sprite sprite(String p,int f)throws IOException{return resources.sprite(p,f);}},options);
    }
    public static GamePreview load(String path,String text,GameScript.Lookup raw,Set<String> paths,ScenePreview.SpriteLookup sprites,Options requested) throws IOException {
        GameScript.Lookup bounded=GameScript.boundedLookup(raw,4096,32L*1024*1024);
        GameScript.Lookup lookup=p->p.equals(path)?text:bounded.read(p);
        boolean skill=path.endsWith(".skl");
        String job=CharacterAppearance.inferJob(path,text,requested.job(),paths);
        var weaponLookup=GameScript.boundedLookup(raw,512,12L*1024*1024);
        boolean bodyOnly=path.endsWith(".chr")&&requested.bodyOnly();
        var equipped=bodyOnly?Map.<String,String>of():requested.chapterTwo()
                ? ChapterTwoPlayer.outfit(job,lookup,paths,requested.outfit())
                : Act1PreviewWeapon.outfit(path,job,requested.effect(),requested.act1(),paths,weaponLookup,requested.outfit());
        if(requested.chapterTwo() && path.endsWith(".equ")){
            String slot=CharacterAppearance.slot(text);
            if(!slot.isEmpty() && !requested.outfit().containsKey(slot)){
                equipped=new LinkedHashMap<>(equipped);
                equipped.put(slot,path);
            }
        }
        var options=new Options(job,requested.action(),equipped,requested.level(),requested.act1(),requested.effect(),requested.chapterTwo(),bodyOnly);
        String recipeChoice=Act1PreviewWeapon.recipeChoice(path,job,options.effect(),options.act1());
        boolean actorOnly=options.effect().equals("actor");
        boolean chargeSkill=options.act1()&&path.equals(GameEffectRecipes.LASER_CHARGE)
                &&"gunner/laserriflecharge.skl".equals(GameScript.catalog(lookup.read("skill/gunnerskill.lst")).get(41));
        String laserPath=chargeSkill?GameEffectRecipes.LASER_SKILL:path;
        String laserText=chargeSkill?lookup.read(laserPath):text;
        String passive=chargeSkill?text:path.equals(GameEffectRecipes.LASER_SKILL)?lookup.read(GameEffectRecipes.LASER_CHARGE):null;
        int chargeLevel=chargeSkill?options.level():1;
        var normalLaser=GameEffectRecipes.laser(laserPath,laserText,options.act1(),false);
        var shortLaser=GameEffectRecipes.laser(laserPath,laserText,options.act1(),false,passive,chargeLevel);
        var chargedLaser=GameEffectRecipes.laser(laserPath,laserText,options.act1(),true,passive,chargeLevel);
        var laser=switch(options.effect()){
            case "actor" -> null;
            case "laser:normal" -> shortLaser;
            case "laser:charged" -> chargedLaser;
            case "" -> chargeSkill?chargedLaser:normalLaser;
            default -> normalLaser;
        };
        String character=path.endsWith(".chr")?path:CharacterAppearance.characterFile(job,paths);
        var available=CharacterAppearance.motions(Optional.ofNullable(lookup.read(character)).orElse(""),options.chapterTwo());
        var cast=recipeChoice.isEmpty()?Act1GunnerCast.find(path,text,lookup,available,options.level(),options.act1(),sprites):null;
        var sequence=Act1SkillSequence.find(path,text,lookup,available,options.level(),recipeChoice,options.act1(),
                buffJob->Act1BuffCast.standingHeight(CharacterAppearance.load(path,text,lookup,paths,buffJob,"waiting motion",options.outfit()),lookup,sprites),
                options.outfit().get("weapon"),sprites);
        var binding=options.chapterTwo() && !actorOnly && recipeChoice.isEmpty()
                ? ChapterTwoPlayer.binding(character,path,job,options.action(),available,lookup,paths) : null;
        var attached=binding!=null ? binding.cast() : sequence==null&&recipeChoice.isEmpty()?attachedCast(path,lookup,available,options.act1()):null;
        String matched="";
        if(skill&&!actorOnly){
            String stem=path.substring(path.lastIndexOf('/')+1,path.length()-4);
            matched=GameEffectRecipes.motionFor(available,stem);
            if(!matched.isEmpty()&&GameScript.resolve(character,available.get(matched),lookup)==null)matched="";
        }
        String action=options.action();
        if(laser!=null)action=laserAction(available,17,"subweaponfrontrapid1");
        else if(cast!=null)action=cast.action();
        else if(attached!=null)action=attached.action();
        else if(sequence!=null)action=sequence.poses().get(0).action();
        else if(!matched.isEmpty())action=matched;
        var appearance=CharacterAppearance.load(path,text,lookup,paths,job,action,options.outfit(),options.chapterTwo(),bodyOnly);
        var choices=new ArrayList<>(GameEffectRecipes.skillClips(path,text,lookup,paths,options.act1()));
        var grabMiss=Act1SkillSequence.grabMissChoice(path,lookup,options.act1());
        if(grabMiss!=null)choices.add(grabMiss);
        var spearMiss=Act1SkillSequence.dragonSpearMissChoice(path,lookup,options.act1());
        if(spearMiss!=null)choices.add(spearMiss);
        var fighterMiss=Act1FighterGrab.missChoice(path,lookup,options.act1());
        if(fighterMiss!=null)choices.add(fighterMiss);
        var smasherChoice=Act1PriestSupplement.smasherChoice(path,lookup,options.act1());
        if(smasherChoice!=null)choices.add(smasherChoice);
        var fighterAlternate=Act1FighterCast.alternateChoice(path,lookup,options.act1());
        if(fighterAlternate!=null)choices.add(fighterAlternate);
        var wallThrow=Act1FighterCast.wallThrowChoice(path,lookup,options.act1());
        if(wallThrow!=null)choices.add(wallThrow);
        choices.addAll(Act1FighterHits.choices(path,lookup,options.act1()));
        var crazyMount=Act1FighterCast.crazyMountChoice(path,lookup,options.act1());
        if(crazyMount!=null)choices.add(crazyMount);
        choices.addAll(Act1SwordTechniqueCast.choices(path,lookup,options.act1()));
        choices.addAll(Act1SwordSupplement.choices(path,lookup,options.act1()));
        choices.addAll(Act1SwordMeleeSupplement.choices(path,lookup,options.act1()));
        choices.addAll(Act1SwordRemaining.bloodChoices(path,lookup,options.act1()));
        choices.addAll(Act1SwordRemaining.targetChoices(path,lookup,options.act1()));
        choices.addAll(Act1SwordAsuraSupplement.choices(path,text,lookup,options.act1()));
        choices.addAll(Act1PreviewWeapon.choices(path,job,paths,options.act1()));
        choices.addAll(Act1GunnerSupplement.choices(path,lookup,options.act1()));
        choices.addAll(Act1GunnerSupportCast.choices(path,lookup,options.act1()));
        choices.addAll(Act1GunnerMechanicalSupplement.choices(path,lookup,options.act1()));
        choices.addAll(Act1GunnerUtilityCast.choices(path,lookup,options.act1()));
        choices.addAll(Act1GunnerAdvancedFire.choices(path,lookup,options.act1()));
        choices.addAll(Act1PriestRemaining.choices(path,lookup,options.act1()));
        choices.addAll(Act1PriestSupplement.thunderChoices(path,lookup,options.act1()));
        choices.addAll(Act1PriestSummon.choices(path,lookup,options.act1()));
        choices.addAll(Act1PriestCast.choices(path,lookup,options.act1()));
        choices.addAll(Act1PriestAntiairUpper.choices(path,lookup,options.act1()));
        choices.addAll(Act1MageSupplement.choices(path,lookup,options.act1()));
        var shieldHit=Act1BuffCast.shieldHitChoice(path,lookup,options.act1());
        if(shieldHit!=null)choices.add(shieldHit);
        var elementCharge=Act1MageElementCast.chargeChoice(path,lookup,options.act1());
        if(elementCharge!=null)choices.add(elementCharge);
        var frostHit=Act1MageElementCast.frostHitChoice(path,lookup,options.act1());
        if(frostHit!=null)choices.add(frostHit);
        var frostChargedHit=Act1MageElementCast.frostChargedHitChoice(path,lookup,options.act1());
        if(frostChargedHit!=null)choices.add(frostChargedHit);
        var precisionDown=Act1SkillSequence.precisionDownChoice(path,lookup,options.act1());
        if(precisionDown!=null)choices.add(precisionDown);
        if(normalLaser!=null){
            if(choices.stream().noneMatch(e->e.key().equals("actor")))choices.add(new GameEffectRecipes.Effect("actor","仅角色动作（不施放）","",path,"动作检查"));
            choices.add(new GameEffectRecipes.Effect("laser:unlearned","激光炮 · 未习得蓄电","",path,"ACT1 普通施放"));
            if(shortLaser!=null&&shortLaser.hasChargePassive())
                choices.add(new GameEffectRecipes.Effect("laser:normal","激光炮 · 习得蓄电后短按","",path,"ACT1 短按施放"));
            if(chargedLaser!=null)
                choices.add(new GameEffectRecipes.Effect("laser:charged","激光炮 · 满蓄力（被动 Lv."+chargeLevel+"）","",path,"蓄力参数来自同包被动技能"));
        }
        var model=new GamePreview(sprites,appearance,GameItemInfo.read(path,text,lookup,options.level()),List.copyOf(choices),options);
        if(binding!=null)model.boundSkill=binding.path();
        if(options.act1()&&sequence!=null&&path.equals("skill/gunner/mechadrop.skl"))
            model.particleTrackLimit=160; // At most 32 scripted drops, each with five time-limited sources.
        if(options.act1()&&sequence!=null)
            model.runtimeArmor=Act1SuperArmor.runtimeSpan(path,text,lookup,options.level(),sequence);
        if(options.act1()&&Act1PreviewWeapon.forcedType(path,job,options.effect())!=null
                &&equipped.getOrDefault("weapon","").isEmpty())model.warn("当前 PVF 缺少此分支的试用武器");
        boolean showActor=!skill||actorOnly||laser!=null||cast!=null||attached!=null||!matched.isEmpty();
        long transition=cast!=null?cast.changeAt():Long.MAX_VALUE;
        boolean motionOnly=skill&&!matched.isEmpty()&&laser==null&&cast==null&&attached==null&&sequence==null;
        if(sequence!=null)model.addSequenceActors(sequence,path,text,lookup,paths,options,job);
        else if(laser!=null)model.addLaser(path,text,lookup,paths,options,laser,available,chargeLevel,normalLaser.fireAt());
        else if(showActor)model.addActor(appearance,lookup,0,transition,true,motionOnly&&!options.chapterTwo()?300:null,cast==null?-1:cast.firstFrameDelay());
        if(laser==null)model.actorBounds=model.bounds==null?null:(Rectangle2D)model.bounds.clone();
        if(cast!=null)model.addCast(path,text,lookup,paths,options,cast);
        if(sequence!=null){
            for(var visual:sequence.visuals())model.addVisual(visual,lookup);
            for(var emitter:sequence.emitters())model.addParticles(emitter,lookup);
            model.addAttackAreas(sequence.attackAreas());
            model.warn(sequence.note());
        }
        if(attached!=null){
            boolean thrust=binding!=null && binding.skill().job().equals("mage") && binding.skill().id()==4;
            double tipX=thrust?ChapterTwoPlayer.thrustTipX(appearance,lookup):0;
            for(var clip:attached.clips()){
                boolean bodyChild=binding!=null && clip.path().equals(binding.bodyChildPath());
                int layer=bodyChild?wearableLayer(clip.layer()):clip.renderLayer();
                var style=new TrackStyle(0,bodyChild?binding.copiedDelays():List.of(),null,null,
                        binding==null?1:binding.effectScale(),true,0,Integer.MAX_VALUE,Act1SkillSequence.VisualStyle.DEFAULT);
                model.add(clip.path(),lookup,List.of(),layer,clip.label(),
                        clip.start(),clip.end(),thrust?tipX:clip.x(),thrust?-41:clip.y(),false,style);
            }
            model.warn(attached.note());
        }
        if(appearance.parts().stream().noneMatch(p->p.owner().equals(path))&&path.endsWith(".equ"))model.warn(options.outfit().containsKey(CharacterAppearance.slot(text))?"当前部位已隐藏或由搭配替换":"配置未定义独立穿戴外观；当前显示参考角色");
        String selectedEffect=options.effect();
        if(skill&&selectedEffect.isEmpty()&&laser==null&&cast==null&&attached==null&&sequence==null){
            selectedEffect=choices.stream().filter(e->!e.path().isEmpty())
                    .filter(e->!options.chapterTwo()||!motionOnly||!e.key().startsWith("clip:"))
                    .map(GameEffectRecipes.Effect::key).findFirst().orElse("");
        }
        for(var effect:model.effects)if(effect.key().equals(selectedEffect)) {
            if(options.chapterTwo()&&showActor&&effect.path().equals(appearance.bodyAnimation()))continue;
            model.warn(effect.note());
            if(effect.path().endsWith(".ani"))model.add(effect.path(),lookup,List.of(0,0),5000,effect.label(),0,Long.MAX_VALUE,effect.x(),effect.y(),false);
            else if(effect.path().endsWith(".ptl"))model.addParticles(
                    new SkillParticleEmitter(effect.path(),effect.label(),0,0,0,effect.x(),-effect.y()),lookup);
        }
        model.wholeSequence=skill&&!actorOnly&&(!model.tracks.isEmpty()||!model.particles.isEmpty());
        if(motionOnly)model.warn(options.chapterTwo()
                ?"当前播放 CHR 中唯一同名动作，按 ANI 原始帧时长预览；客户端解除等待和触发特效的时机尚未核实"
                :"当前播放 CHR 中唯一同名动作，尚未关联技能特效时序");
        if(skill&&!actorOnly&&model.tracks.isEmpty()&&model.particles.isEmpty()){
            String type=GameScript.flag(GameScript.value(GameScript.fields(text),"type"));
            model.unavailableReason=type.equals("passive")?"此被动技能没有可关联的独立动画":"未找到可播放的技能动画";
            model.warn(model.unavailableReason+"；可在效果下拉框选择“仅角色动作”");
        }
        model.tracks.sort(Comparator.comparingInt(Track::layer));
        model.sortByGroundDepth=model.tracks.stream().anyMatch(GamePreview::usesGroundDepth);
        model.armorPossible=(model.act1||options.chapterTwo())&&(model.runtimeArmor!=null||model.tracks.stream().anyMatch(
                track->track.combat().body()&&track.timeline().hasAuthoredArmor()));
        model.duration=Math.max(1,model.duration);
        model.indexPlaybackFrames();
        if(model.bounds==null)model.bounds=new Rectangle2D.Double(-36,-160,72,176);
        if(model.actorBounds==null)model.actorBounds=(Rectangle2D)model.bounds.clone();
        return model;
    }

    static GameEffectRecipes.AttachedCast attachedCast(String path,GameScript.Lookup lookup,Map<String,String> actions,
                                                       boolean act1) throws IOException {
        var fighter=GameEffectRecipes.fighterCast(path,lookup,actions,act1);
        return fighter!=null?fighter:Act1MeleeCast.find(path,lookup,actions,act1);
    }

    private void addSequenceActors(Act1SkillSequence sequence,String path,String text,GameScript.Lookup lookup,
                                   Set<String> paths,Options options,String job) throws IOException {
        sequencePoses=sequence.poses();
        boolean first=true;
        for(var pose:sequencePoses){
            var actor=first?appearance:CharacterAppearance.load(path,text,lookup,paths,job,pose.action(),options.outfit());
            addActor(actor,lookup,pose.start(),pose.end(),first,pose.holdDelay(),-1,pose.motion(),pose.fitToStage()?pose.end()-pose.start():0,
                    pose.firstFrame(),pose.endFrame(),pose.reverseFacing(),pose.keyframes(),pose.secondary());
            first=false;
        }
    }

    private void addActor(CharacterAppearance.Model actor,GameScript.Lookup lookup,long start,long end,boolean title,Integer holdDelay,int firstFrameDelay){
        addActor(actor,lookup,start,end,title,holdDelay,firstFrameDelay,null,0,0,Integer.MAX_VALUE,false,List.of(),false);
    }

    private void addActor(CharacterAppearance.Model actor,GameScript.Lookup lookup,long start,long end,boolean title,
                          Integer holdDelay,int firstFrameDelay,SkillMotion motion,long fitDuration,int firstFrame,int endFrame,
                          boolean reverseFacing,List<Act1SkillSequence.VisualKeyframe> keyframes,boolean secondary){
        List<Integer> poseDelays=(act1||chapterTwo)?actorDelays(actor.bodyAnimation(),lookup,holdDelay,firstFrameDelay,fitDuration,
                firstFrame,endFrame):List.of();
        // C2 initializes the separate simple-move ANI at 120% (0x494D27..0x494D3B).
        if(chapterTwo && actor.action().equals("simple move motion"))
            poseDelays=poseDelays.stream().map(delay->(int)(delay*100L/120)).toList();
        addActor(actor,lookup,start,end,title,holdDelay,motion,firstFrame,endFrame,reverseFacing,keyframes,secondary,poseDelays);
    }

    private void addActor(CharacterAppearance.Model actor,GameScript.Lookup lookup,long start,long end,boolean title,
                          Integer holdDelay,SkillMotion motion,int firstFrame,int endFrame,boolean reverseFacing,
                          List<Act1SkillSequence.VisualKeyframe> keyframes,boolean secondary,List<Integer> poseDelays){
        var visualStyle=new Act1SkillSequence.VisualStyle(null,0,keyframes,Map.of(),reverseFacing);
        var style=new TrackStyle(holdDelay==null?0:holdDelay,poseDelays,null,motion,1,true,firstFrame,endFrame,visualStyle);
        var pose=new ActorPose(secondary);
        double top=Double.POSITIVE_INFINITY;
        for(var part:actor.parts()){
            if(part.slot().equals("title name"))continue;
            // Keep the actor's signed EQU order between the existing rear and front skill tracks.
            int layer=wearableLayer(part.layer());
            if(secondary)layer=-100+Math.max(-100,Math.min(100,part.layer()/10));
            String label=secondary?"附加角色 · "+part.slot():part.slot();
            int before=tracks.size();
            var partBounds=add(part.animation(),lookup,part.variation(),layer,label,start,end,0,0,false,style,
                    new CombatSource(pose,part.slot().equals("body"),true,0));
            if(tracks.size()>before)trackedParts.put(tracks.get(before).key(),part);
            if(partBounds!=null)top=Math.min(top,partBounds.getMinY());
        }
        if(title){
            var titleStyle=new TrackStyle(0,List.of(),null,null,1,true,0,Integer.MAX_VALUE,
                    Act1SkillSequence.VisualStyle.DEFAULT);
            for(var part:actor.parts()){
                if(!part.slot().equals("title name"))continue;
                int before=tracks.size();
                add(part.animation(),lookup,part.variation(),part.layer(),part.slot(),
                        start,Long.MAX_VALUE,0,Double.isFinite(top)?top:-140,false,titleStyle);
                if(tracks.size()>before)trackedParts.put(tracks.get(before).key(),part);
            }
        }
    }

    // Reserve the bands outside the actor for independently drawn world effects.
    private static int wearableLayer(int nativePriority){
        return 1000+Math.max(-499,Math.min(2399,nativePriority));
    }

    /** Wearable ANIs inherit the body's delays for their shared frame ordinals (ACT1 0x493B70, Chapter Two 0x4B50A0). */
    private List<Integer> actorDelays(String body,GameScript.Lookup lookup,Integer holdDelay,int firstFrameDelay,long fitDuration,int firstFrame,int endFrame){
        if(body==null)return List.of();
        try {
            String text=lookup.read(body);
            if(text==null)return List.of();
            var frames=ResourceScript.animation(text).frames();
            var delays=new ArrayList<Integer>(frames.size());
            for(int i=0;i<frames.size();i++){
                int delay=frames.get(i).delay();
                if(i==firstFrame&&firstFrameDelay>=0)delay=firstFrameDelay;
                else if(holdDelay!=null&&delay>=10000)delay=holdDelay;
                delays.add(delay);
            }
            if(fitDuration>0&&firstFrame<delays.size()){
                var slice=delays.subList(firstFrame,Math.min(endFrame,delays.size()));
                long total=slice.stream().mapToLong(Integer::longValue).sum();
                if(total>0&&total!=fitDuration)retime(slice,total,fitDuration);
            }
            return delays;
        }catch(IOException|IllegalArgumentException failure){
            warn("身体动作时钟："+failure.getMessage());
            return List.of();
        }
    }

    private void addCast(String path,String text,GameScript.Lookup lookup,Set<String> paths,Options options,Act1GunnerCast.Cast cast) throws IOException {
        if(!cast.followAction().isEmpty()){
            var fire=CharacterAppearance.load(path,text,lookup,paths,"gunner",cast.followAction(),options.outfit());
            addActor(fire,lookup,cast.changeAt(),cast.end(),false,null,-1);
        }
        for(var clip:cast.clips())add(clip.path(),lookup,clip.variations(),clip.layer(),clip.label(),
                clip.start(),clip.end(),clip.x(),clip.y(),false,clip.holdDelay(),List.of(),clip);
        for(var visual:cast.visuals())addVisual(visual,lookup);
        if(cast.emitter()!=null)addParticles(cast.emitter(),lookup);
        warn(cast.note());
    }

    private void addVisual(Act1SkillSequence.Visual visual,GameScript.Lookup lookup){
        add(visual.path(),lookup,visual.variations(),visual.layer(),visual.label(),
                visual.start(),visual.end(),visual.x(),visual.y(),false,
                new TrackStyle(0,List.of(),null,visual.motion(),visual.scale(),visual.mirror(),0,Integer.MAX_VALUE,visual.style()),
                visual.alliedAttack()?CombatSource.ALLY:visual.decorative()?CombatSource.DECORATION:CombatSource.AUTHORED);
    }
    private static final String LASER_GUN="character/gunner/effect/animation/subweapon/";
    private static final String LASER_EFFECT=LASER_GUN+"laserrifleeffect/";

    private static String laserAction(Map<String,String> actions,int index,String stockName){
        String slot="etc motion:"+index;
        if(actions.containsKey(slot))return slot;
        String action=GameEffectRecipes.motionFor(actions,stockName);
        return action.isEmpty()?"waiting motion":action;
    }

    private static List<Integer> laserAnimationClock(String path,GameScript.Lookup lookup,int rate) throws IOException {
        if(path==null)return List.of();
        String text=lookup.read(path);
        if(text==null)return List.of();
        return laserClockAtRate(ResourceScript.animation(text).frames().stream().map(ResourceScript.Frame::delay).toList(),rate);
    }

    private static List<Integer> laserClockAtRate(List<Integer> clock,int rate){
        if(rate==1000)return clock;
        // 0x4896C0 stores the speed in percent and 0x82EC70 truncates each frame duration.
        float percent=rate*0.1f;
        return clock.stream().map(delay->(int)(delay*100.0/percent)).toList();
    }

    private static long laserClockDuration(List<Integer> clock){
        return clock.stream().mapToLong(Integer::longValue).sum();
    }

    private void addLaser(String path,String text,GameScript.Lookup lookup,Set<String> paths,Options options,
                          GameEffectRecipes.Laser laser,Map<String,String> actions,int chargeLevel,long drawDuration) throws IOException {
        String firing=laserAction(actions,18,"subweaponfrontrapid2");
        var fire=CharacterAppearance.load(path,text,lookup,paths,"gunner",firing,options.outfit());
        var authoredDrawClock=laserAnimationClock(appearance.bodyAnimation(),lookup,1000);
        long authoredDraw=laserClockDuration(authoredDrawClock);
        long rate=drawDuration>0?1000L*authoredDraw/drawDuration:1000;
        int drawRate=(int)Math.max(1,Math.min(Integer.MAX_VALUE,rate));
        var drawClock=laserClockAtRate(authoredDrawClock,drawRate);
        long drawEnd=drawDuration==0||drawClock.isEmpty()?drawDuration:laserClockDuration(drawClock);
        String flash2=LASER_EFFECT+"laserriflefullcharge2.ani";
        var flashClock=laser.charged()?laserAnimationClock(flash2,lookup,drawRate):List.<Integer>of();
        long flashEnd=laser.chargeThreshold()+laserClockDuration(flashClock);
        // Demonstrate a short tap or release after the native full-charge confirmation flash.
        long fireAt=laser.charged()?Math.max(drawEnd,flashEnd):drawEnd;
        addActor(appearance,lookup,0,fireAt,true,null,null,0,Integer.MAX_VALUE,false,List.of(),false,drawClock);
        addLaserGun(lookup,"subweaponfrontrapid1",0,fireAt,drawClock,null);

        String object=GameEffectRecipes.passiveObject(lookup,22017);
        var motions=object==null?List.<String>of():GameScript.values(GameScript.fields(lookup.read(object)),"etc motion");
        int first=laser.charged()?3:0;
        String beam=motions.size()>first?GameScript.resolve(object,motions.get(first),lookup):null;
        long beamDuration=laserClockDuration(laserAnimationClock(beam,lookup,1000));
        long beamEnd=beamDuration>0?fireAt+beamDuration:Long.MAX_VALUE;
        addActor(fire,lookup,fireAt,beamEnd,false,null,-1);
        var fireClock=actorDelays(fire.bodyAnimation(),lookup,null,-1,0,0,Integer.MAX_VALUE);
        addLaserGun(lookup,"subweaponfrontrapid2",fireAt,beamEnd,fireClock,null);

        // Body children use native priorities 651, 1000 and 2151. Object attachments draw outside the body tree.
        if(laser.hasChargePassive()&&drawClock.size()>3){
            long chargeAt=drawClock.subList(0,3).stream().mapToLong(Integer::longValue).sum();
            long chargingEnd=laser.charged()?flashEnd:fireAt;
            var chargingClock=laserAnimationClock(LASER_EFFECT+"chargingeffect.ani",lookup,drawRate);
            add(LASER_EFFECT+"chargingeffect.ani",lookup,List.of(),2000,"蓄力光效",chargeAt,chargingEnd,0,0,false,0,chargingClock,null);
            if(fireAt>chargingEnd){
                var hold=new TrackStyle(0,List.of(),null,null,1,true,8,9,Act1SkillSequence.VisualStyle.DEFAULT);
                add(LASER_EFFECT+"chargingeffect.ani",lookup,List.of(),2000,"蓄力光效",chargingEnd,fireAt,0,0,false,hold);
                var fullClock=laserAnimationClock(LASER_EFFECT+"chargefulleffect.ani",lookup,drawRate);
                add(LASER_EFFECT+"chargefulleffect.ani",lookup,List.of(),2001,"满蓄力枪光",chargingEnd,fireAt,0,0,false,0,fullClock,null);
            }
        }
        if(laser.charged()){
            String flash1=LASER_EFFECT+"laserriflefullcharge1.ani";
            add(flash2,lookup,List.of(),3501,"满蓄力光效",laser.chargeThreshold(),flashEnd,0,0,false,0,flashClock,null);
            add(flash1,lookup,List.of(),3502,"满蓄力光效",laser.chargeThreshold(),flashEnd,0,0,false,0,laserAnimationClock(flash1,lookup,drawRate),null);
        }else if(laser.hasChargePassive()){
            // State 22 resets FireOnceEffect as well, and attaches only FireOnceSpark.
            add(LASER_EFFECT+"fireoncespark.ani",lookup,List.of(),3501,"普通激光火花",fireAt,beamEnd,0,0,false);
        }
        add(LASER_EFFECT+"firering.ani",lookup,List.of(),3503,"激光炮环",fireAt,beamEnd,0,0,false);

        if(beamDuration>0){
            addLaserRecovery(path,text,lookup,paths,options,actions,laser.recoilSpeed(fireAt),beamEnd);
            if(bounds!=null)actorBounds=(Rectangle2D)bounds.clone();
            add(beam,lookup,List.of(),4000,"激光起始",fireAt,beamEnd,150,-85,false,
                    new CombatSource(null,false,true,laser.range()));
            if(motions.size()>first+2){
                String tile=GameScript.resolve(object,motions.get(first+1),lookup);
                String end=GameScript.resolve(object,motions.get(first+2),lookup);
                if(tile!=null)for(int i=0;i<laser.tileCount();i++)
                    add(tile,lookup,List.of(),4000,"激光光束",fireAt,beamEnd,150+50*i,-85,false,CombatSource.DECORATION);
                if(end!=null)add(end,lookup,List.of(),4000,"激光末端",fireAt,beamEnd,150+laser.endOffset(),-85,false,
                        CombatSource.DECORATION);
                if(tile==null||end==null)warn("激光炮对象 22017 缺少光束部件");
            }else warn("激光炮对象 22017 缺少光束部件");
        }else warn("未找到激光炮对象 22017 的起始动画");
        warn("激光炮按基础配置演示；未模拟角色攻速修正、伤害和命中");
        if(laser.charged())warn("满蓄力按被动技能 Lv."+chargeLevel+" 演示，确认闪光结束时松键");
        else if(laser.hasChargePassive())warn("普通激光炮按习得蓄力被动后的短按分支演示");
    }

    private void addLaserGun(GameScript.Lookup lookup,String stem,long start,long end,List<Integer> clock,SkillMotion motion){
        var style=new TrackStyle(0,clock,null,motion,1,true,0,Integer.MAX_VALUE,Act1SkillSequence.VisualStyle.DEFAULT);
        add(LASER_GUN+stem+"b.ani",lookup,List.of(2,0),1651,"激光炮枪体",start,end,0,0,false,style);
        add(LASER_GUN+stem+"a.ani",lookup,List.of(2,0),3151,"激光炮枪体",start,end,0,0,false,style);
    }

    private void addLaserRecovery(String path,String text,GameScript.Lookup lookup,Set<String> paths,Options options,
                                  Map<String,String> actions,int speed,long start) throws IOException {
        // Object 22017 ends state 22. State 26 plays Once2 with reverse motion and the two FireCharge tracks.
        long travelTime=2L*(speed-5);
        long end=start+travelTime;
        var motion=new SkillMotion(start,travelTime,-speed,500);
        String action=laserAction(actions,16,"subweaponfrontonce2");
        var actor=CharacterAppearance.load(path,text,lookup,paths,"gunner",action,options.outfit());
        addActor(actor,lookup,start,end,false,null,-1,motion,0,0,Integer.MAX_VALUE,false,List.of(),false);
        var clock=actorDelays(actor.bodyAnimation(),lookup,null,-1,0,0,Integer.MAX_VALUE);
        addLaserGun(lookup,"subweaponfrontonce2",start,end,clock,motion);
        var style=new TrackStyle(0,List.of(),null,motion,1,true,0,Integer.MAX_VALUE,Act1SkillSequence.VisualStyle.DEFAULT);
        add(LASER_EFFECT+"firechargeeffect.ani",lookup,List.of(),-1001,"收枪枪光",start,end,0,0,false,style);
        add(LASER_EFFECT+"firechargespark.ani",lookup,List.of(),3501,"收枪火花",start,end,0,0,false,style);
        if(speed>150){
            var reverse=new Act1SkillSequence.VisualStyle(null,0,List.of(),Map.of(),true);
            var dustStyle=new TrackStyle(0,List.of(),null,null,1,true,0,Integer.MAX_VALUE,reverse);
            String dust="character/gunner/effect/animation/turningshoot.ani";
            add(dust,lookup,List.of(),4000,"后坐扬尘",start,-1,130,0,false,dustStyle);
            long dustEnd=start+laserClockDuration(laserAnimationClock(dust,lookup,1000));
            if(dustEnd>end){
                var idle=CharacterAppearance.load(path,text,lookup,paths,"gunner","waiting motion",options.outfit());
                addActor(idle,lookup,end,dustEnd,false,null,-1,motion,0,0,Integer.MAX_VALUE,false,List.of(),false);
            }
        }
    }
    private void add(String path,GameScript.Lookup lookup,List<Integer> variants,int layer,String label,long start,long end,double x,double y,boolean loop) {
        add(path,lookup,variants,layer,label,start,end,x,y,loop,0);
    }

    private void add(String path,GameScript.Lookup lookup,List<Integer> variants,int layer,String label,long start,long end,double x,double y,boolean loop,int holdDelay) {
        add(path,lookup,variants,layer,label,start,end,x,y,loop,holdDelay,List.of(),null);
    }

    private void add(String path,GameScript.Lookup lookup,List<Integer> variants,int layer,String label,long start,long end,double x,double y,boolean loop,int holdDelay,List<Integer> poseDelays,Act1GunnerCast.Clip castClip) {
        add(path,lookup,variants,layer,label,start,end,x,y,loop,new TrackStyle(holdDelay,poseDelays,castClip,null,castClip==null?1:castClip.scale(),true,0,Integer.MAX_VALUE,Act1SkillSequence.VisualStyle.DEFAULT));
    }

    private Rectangle2D add(String path,GameScript.Lookup lookup,List<Integer> variants,int layer,String label,long start,long end,double x,double y,boolean loop,TrackStyle style) {
        return add(path,lookup,variants,layer,label,start,end,x,y,loop,style,CombatSource.AUTHORED);
    }

    private void add(String path,GameScript.Lookup lookup,List<Integer> variants,int layer,String label,long start,long end,
                     double x,double y,boolean loop,CombatSource combat) {
        add(path,lookup,variants,layer,label,start,end,x,y,loop,
                new TrackStyle(0,List.of(),null,null,1,true,0,Integer.MAX_VALUE,Act1SkillSequence.VisualStyle.DEFAULT),combat);
    }

    private Rectangle2D add(String path,GameScript.Lookup lookup,List<Integer> variants,int layer,String label,long start,
                            long end,double x,double y,boolean loop,TrackStyle style,CombatSource combat) {
        try {
            if(end>=0&&end<=start)return null;
            if(tracks.size()>=256)throw new IOException("组合轨道超过 256 个");
            var visualStyle=style.visualStyle();
            var parsed=visualStyle.animation();
            if(parsed==null){
                String text=lookup.read(path);
                if(text==null)throw new IOException("找不到 ANI："+path);
                parsed=ResourceScript.animation(text);
            }
            var frames=new ArrayList<ResourceScript.Frame>();
            int[] parameters=variants.stream().mapToInt(Integer::intValue).toArray();
            for(int index=style.firstFrame();index<Math.min(style.endFrame(),parsed.frames().size());index++){
                var frame=parsed.frames().get(index);
                if(act1&&label.equals("body"))frame=Act1GunnerCast.bodyFrame(path,index,frame);
                if(act1)frame=Act1GunnerAdvancedFire.napalmFrame(path,frame);
                var override=visualStyle.spriteOverride();
                if(override!=null&&frame.image().isEmpty())frame=frame.withImage(override.image()).withIndex(override.index());
                if(!frame.image().isEmpty())frame=frame.withImage(NpkResources.substitute(frame.image(),parameters));
                if(style.scale()!=1)frame=frame.scaled(style.scale());
                if(index<style.poseDelays().size())frame=frame.withDelay(style.poseDelays().get(index));
                else if(style.holdDelay()>0&&frame.delay()>=10000)frame=frame.withDelay(style.holdDelay());
                var frameOverride=visualStyle.frameOverrides().get(index);
                if(frameOverride!=null){
                    frame=frame.translated(frameOverride.dx(),frameOverride.dy()).scaled(frameOverride.scaleX(),frameOverride.scaleY());
                    if(frameOverride.delay()!=null)frame=frame.withDelay(frameOverride.delay());
                }
                frames.add(frame);
            }
            if(visualStyle.animationDuration()>0){
                var delays=new ArrayList<>(frames.stream().map(ResourceScript.Frame::delay).toList());
                long authored=delays.stream().mapToLong(Integer::longValue).sum();
                if(authored>0){
                    retime(delays,authored,visualStyle.animationDuration());
                    for(int i=0;i<frames.size();i++)frames.set(i,frames.get(i).withDelay(delays.get(i)));
                }
            }
            var animation=new ResourceScript.Animation(parsed.loop(),List.copyOf(frames),parsed.warnings());var timeline=new AnimationTimeline(animation);
            if(frames.isEmpty())throw new IOException("空动画 "+path);
            Rectangle2D partBounds=null;
            for(var frame:frames)if(!frame.image().isEmpty()){
                var sprite=sprites.sprite(frame.image(),frame.index());var visible=visibleBounds(sprite.image());if(visible==null)continue;
                var transform=PreviewRenderer.transform(frame,sprite.canvasWidth(),sprite.canvasHeight(),sprite.x(),sprite.y());
                var b=transform.createTransformedShape(visible).getBounds2D();partBounds=partBounds==null?b:partBounds.createUnion(b);
            }
            boolean title=label.equals("title name");
            if(title&&partBounds!=null){x=-partBounds.getCenterX();y-=8+partBounds.getMaxY();warn("称号按角色可见边界上方对齐；锚点尚待同版本游戏对照");}
            var localBounds=partBounds;
            long stop=end<0?start+timeline.duration():end;
            if(partBounds!=null){
                var baseBounds=partBounds;
                for(var key:visualStyle.keyframes()){
                    double scale=key.scale();
                    var scaled=new Rectangle2D.Double(baseBounds.getX()*scale,baseBounds.getY()*scale,
                            baseBounds.getWidth()*scale,baseBounds.getHeight()*scale);
                    partBounds=partBounds.createUnion(scaled);
                }
                var motion=style.motion();
                double startX=motion==null?0:motion.offsetAt(start),endX=motion==null?0:motion.offsetAt(stop);
                double orbitRadius=motion==null?0:motion.orbitRadius();
                double left=partBounds.getMinX(),right=partBounds.getMaxX();
                if(!style.mirror()){
                    double extent=Math.max(Math.abs(left),Math.abs(right));
                    left=-extent;
                    right=extent;
                }else if(visualStyle.reverseFacing()){
                    double oldLeft=left;
                    left=-right;
                    right=-oldLeft;
                }
                left+=x+(orbitRadius>0?-orbitRadius:Math.min(startX,endX));
                right+=x+(orbitRadius>0?orbitRadius:Math.max(startX,endX));
                var castClip=style.castClip();
                if(castClip!=null){
                    if(castClip.movement()!=null)right+=castClip.movement().maxOffset();
                    if(!Double.isNaN(castClip.clipX()))left=Math.max(left,castClip.clipX());
                }
                double rise=motion==null?0:motion.maximumHeight(start,stop);
                if(title){
                    double minOffset=0,maxOffset=0;
                    for(var pose:sequencePoses){
                        if(pose.secondary())continue;
                        var poseMotion=pose.motion();
                        if(poseMotion==null)continue;
                        double from=poseMotion.offsetAt(pose.start()),to=poseMotion.offsetAt(pose.end());
                        minOffset=Math.min(minOffset,Math.min(from,to));
                        maxOffset=Math.max(maxOffset,Math.max(from,to));
                        rise=Math.max(rise,poseMotion.maximumHeight(pose.start(),pose.end()));
                    }
                    left+=minOffset;
                    right+=maxOffset;
                }
                double dip=motion==null?0:motion.orbitDepth();
                if(right>left)extendBounds(new Rectangle2D.Double(left,partBounds.getMinY()+y-rise,right-left,partBounds.getHeight()+rise+dip));
            }
            if(combat.body())combat.actor().body=timeline;
            tracks.add(new Track(path,timeline,layer,label,start,stop,x,y,loop||parsed.loop(),style.castClip(),style.motion(),style.mirror(),
                    visualStyle,combat,style.scale(),path+"@"+tracks.size(),style.firstFrame()));
            duration=Math.max(duration,stop==Long.MAX_VALUE?start+timeline.duration():stop);
            for(String warning:parsed.warnings())warn(path+"："+warning);
            return localBounds;
        }catch(IOException|IllegalArgumentException failure){warn(label+"："+failure.getMessage());}
        return null;
    }
    private static void retime(List<Integer> delays,long authored,long target){
        long elapsed=0,previous=0;
        for(int i=0;i<delays.size();i++){
            elapsed+=delays.get(i);
            long fitted=Math.round(elapsed*(double)target/authored);
            delays.set(i,(int)(fitted-previous));
            previous=fitted;
        }
    }

    private void extendBounds(Rectangle2D box){bounds=bounds==null?box:bounds.createUnion(box);}

    private static Rectangle2D visibleBounds(java.awt.image.BufferedImage image) {
        int left=image.getWidth(),top=image.getHeight(),right=-1,bottom=-1;
        int[] row=new int[image.getWidth()];for(int y=0;y<image.getHeight();y++){image.getRGB(0,y,image.getWidth(),1,row,0,image.getWidth());for(int x=0;x<row.length;x++)if((row[x]>>>24)!=0){left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=y;}}
        return right<left?null:new Rectangle2D.Double(left,top,right-left+1,bottom-top+1);
    }

    private void addParticles(SkillParticleEmitter emitter,GameScript.Lookup lookup) {
        try {
            if(particles.size()>=particleTrackLimit)throw new IOException("技能粒子源超过 "+particleTrackLimit+" 个");
            var script=emitter.script(lookup);
            if(script.objects().size()>32)throw new IOException("技能粒子对象超过 32 个");
            long emitFor=emitter.emitFor()>0?emitter.emitFor():script.createTime()>0?Math.min(5000,script.createTime()):1000;
            long tail=SkillParticleEmitter.tail(script);
            script=script.previewEmission(emitFor,emitter.frequency()).scaleMovement(emitter.movementScale());
            var orientation=ParticleOrientation.of(script);
            var animations=new ArrayList<ParticleAnimation>();
            var visualBounds=new HashMap<ParticleImage,ParticleImageBounds>();
            ParticleAsset override=null;
            if(!emitter.animationOverride().isEmpty()){
                String animationText=lookup.read(emitter.animationOverride());
                if(animationText==null)throw new IOException("找不到 ANI："+emitter.animationOverride());
                override=new ParticleAsset(emitter.animationOverride(),ResourceScript.animation(animationText));
                particleAnimationSources.add(emitter.animationOverride());
            }
            for(var ref:script.objects()){
                try {
                    var asset=override==null?particleAnimation(emitter.path(),ref,script.passive(),lookup):override;
                    var animation=asset.animation();
                    if(emitter.decorative()){
                        var frames=animation.frames().stream().map(ResourceScript.Frame::withoutAttack).toList();
                        animation=new ResourceScript.Animation(animation.loop(),frames,animation.warnings());
                    }
                    if(emitter.scale()!=1){
                        var scaled=animation.frames().stream().map(frame->frame.scaled(emitter.scale())).toList();
                        animation=new ResourceScript.Animation(animation.loop(),scaled,animation.warnings());
                    }
                    if(animation.frames().size()>256)throw new IOException("粒子动画超过 256 帧");
                    for(var frame:animation.frames()){
                        if(frame.image().isEmpty()||frame.a()==0&&!frame.interpolation())continue;
                        var key=new ParticleImage(frame.image(),frame.index());
                        if(visualBounds.containsKey(key))continue;
                        var sprite=sprites.sprite(frame.image(),frame.index());
                        var visible=visibleBounds(sprite.image());
                        if(visible!=null)visualBounds.put(key,new ParticleImageBounds(sprite.x(),sprite.y(),visible));
                    }
                    animations.add(new ParticleAnimation(asset.path(),orientation.timeline(script,animation)));
                }catch(IOException|IllegalArgumentException failure){
                    warn(emitter.label()+"："+failure.getMessage());
                    animations.add(new ParticleAnimation("",new AnimationTimeline(new ResourceScript.Animation(false,List.of(),List.of()))));
                }
            }
            if(visualBounds.isEmpty()&&animations.stream().noneMatch(a->a.timeline().hasAttackBoxes()))
                throw new IOException("PTL 没有可绘制的对象");
            var pos=emitter.overridePosition()?new ParticleScript.Vec(0,0,0):script.position();
            long active=Math.min(emitFor+tail,emitter.maxDuration());
            boolean reverse=emitter.reverseFacing();
            double x=emitter.x()+(reverse?-pos.x():pos.x()),y=emitter.y()+pos.y(),z=emitter.z()+pos.z();
            // A clipped spray is attached at the clipping plane, behind the emission origin.
            double nozzleOffset = (x-emitter.clipX()) * (reverse ? -1 : 1);
            var simulation=new ParticleTimeline(script,emitter.path().hashCode(),0,nozzleOffset);
            particles.add(new ParticleTrack(emitter.path(),emitter.path()+"@"+particles.size(),simulation,List.copyOf(animations),emitter.label(),
                    emitter.start(),emitter.start()+active,x,y,z,emitter.clipX(),reverse,emitter.sourceMotion()));
            duration=Math.max(duration,emitter.start()+active);
            for(int i=0;i<=20;i++){
                long local=active*i/20;
                var sample=simulation.sample(local,x,y,z,reverse);
                for(var particle:sample.particles()){
                    var frame=animations.get(particle.object()).timeline().sample(particle.age(),false);
                    if(!visibleParticle(frame)||particle.alpha()<=0)continue;
                    var image=visualBounds.get(new ParticleImage(frame.image(),frame.index()));
                    if(image==null)continue;
                    var measured=image.measure(frame,particle);
                    var source=emitter.sourceMotion();
                    long birth=emitter.start()+local-particle.age();
                    double particleX=particle.x()+(source==null?0:source.offsetAt(birth));
                    double particleY=particle.y()-particle.z()+(source==null?0:source.offsetYAt(birth));
                    double left=(reverse?-measured.getMaxX():measured.getMinX())+particleX;
                    double right=(reverse?-measured.getMinX():measured.getMaxX())+particleX;
                    if(!Double.isNaN(emitter.clipX()))left=Math.max(left,emitter.clipX());
                    if(right>left)extendBounds(new Rectangle2D.Double(left,measured.getY()+particleY,
                            right-left,measured.getHeight()));
                }
            }
            for(String warning:script.warnings())warn(emitter.path()+"："+warning);
        }catch(IOException|IllegalArgumentException failure){warn(emitter.label()+"："+failure.getMessage());}
    }

    private static boolean visibleParticle(ResourceScript.Frame frame){
        return frame!=null&&!frame.image().isEmpty()&&frame.a()>0&&frame.scaleX()!=0&&frame.scaleY()!=0;
    }

    private ParticleAsset particleAnimation(String owner,ParticleScript.ObjectRef ref,boolean passive,GameScript.Lookup lookup) throws IOException {
        String reference=ref.path();
        if(passive){
            String object=GameEffectRecipes.passiveObject(lookup,ref.index());
            if(object==null)throw new IOException("找不到粒子对象 #"+ref.index());
            owner=object;
            reference=GameScript.value(GameScript.fields(lookup.read(object)),"basic motion");
        }
        if(reference.toLowerCase(Locale.ROOT).endsWith(".img")&&ref.index()>=0)
            return new ParticleAsset("",new ResourceScript.Animation(false,List.of(ResourceScript.Frame.still(reference,ref.index())),List.of()));
        String path=GameScript.resolve(owner,reference,lookup);
        if(path==null||!path.endsWith(".ani"))throw new IOException("找不到粒子动画："+reference);
        var animation=ResourceScript.animation(lookup.read(path));
        particleAnimationSources.add(path);
        return new ParticleAsset(path,act1?Act1GunnerAdvancedFire.particleTint(path,animation):animation);
    }

    private PreviewRenderer.Prepared prepare(ResourceScript.Frame frame) throws IOException {
        int rgba = (frame.r() << 24) | (frame.g() << 16) | (frame.b() << 8) | frame.a();
        var key = new PaintedSprite(frame.image(), frame.index(), rgba, frame.effect());
        return prepare(frame,key,false);
    }

    private PreviewRenderer.Prepared prepareOutline(ResourceScript.Frame frame, int color) throws IOException {
        int alpha=(color>>>24)*frame.a()/255;
        return prepare(frame,new PaintedSprite(frame.image(),frame.index(),(alpha<<24)|(color&0x00ffffff),"armor outline"),true);
    }

    private PreviewRenderer.Prepared prepare(ResourceScript.Frame frame, PaintedSprite key, boolean outline) throws IOException {
        var cached = pixels.get(key);
        if (cached != null) {
            // Several particles can share tinted pixels while each interpolates its own transform.
            return cached.frame().equals(frame) ? cached.prepared() : cached.prepared().positioned(frame);
        }
        var sprite=sprites.sprite(frame.image(),frame.index());
        var prepared=outline?PreviewRenderer.armorOutline(frame,sprite,key.rgba()):PreviewRenderer.prepare(frame,sprite);
        long bytes=(long)prepared.image().getWidth()*prepared.image().getHeight()*4;
        while(!pixels.isEmpty()&&(cacheBytes+bytes>CACHE_LIMIT||pixels.size()>=256)){
            var removed=pixels.remove(pixels.keySet().iterator().next()).prepared();
            cacheBytes-=(long)removed.image().getWidth()*removed.image().getHeight()*4;
        }
        if(bytes<=CACHE_LIMIT){pixels.put(key,new CachedSprite(frame,prepared));cacheBytes+=bytes;}
        return prepared;
    }
    public Rendered render(long milliseconds,boolean mirrored) throws IOException {
        return render(milliseconds,mirrored,false);
    }
    private Act1SkillSequence.Pose primaryPoseAt(long time){
        for(int i=sequencePoses.size()-1;i>=0;i--){
            var pose=sequencePoses.get(i);
            if(!pose.secondary()&&time>=pose.start())return pose;
        }
        return null;
    }
    public Rendered render(long milliseconds,boolean mirrored,boolean repeatSequence) throws IOException {
        return render(milliseconds,mirrored,repeatSequence,false);
    }

    public Rendered render(long milliseconds,boolean mirrored,boolean repeatSequence,boolean debug) throws IOException {
        return render(milliseconds,mirrored,repeatSequence,debug,debug);
    }

    public Rendered render(long milliseconds,boolean mirrored,boolean repeatSequence,boolean attacks,boolean hurts) throws IOException {
        return render(milliseconds,mirrored,repeatSequence,attacks,hurts,Map.of());
    }

    /** Selecting a native ordinal can expose a zero-delay frame which playback skips. */
    public Rendered renderFrame(int index,boolean mirrored,boolean attacks,boolean hurts) throws IOException {
        var pinned=frameTrack==null?zeroDelayFrames.getOrDefault(index,Map.of()):Map.of(frameTrack.timeline(),index);
        return render(frameStart(index),mirrored,false,attacks,hurts,pinned);
    }

    private Rendered render(long milliseconds,boolean mirrored,boolean repeatSequence,boolean attacks,boolean hurts,
                            Map<AnimationTimeline,Integer> pinnedFrames) throws IOException {
        boolean debug=attacks||hurts;
        long time=Math.max(0,milliseconds);var draws=new ArrayList<Draw>();
        var volumes=debug?new ArrayList<CombatDebug.Volume>():null;
        long sequenceTime=repeatSequence&&wholeSequence?time%duration:time;
        if(attacks)for(var area:attackAreas)if(area.activeAt(sequenceTime)&&volumes.size()<256){
            var range=area.rangeAt(sequenceTime);
            volumes.add(new CombatDebug.Volume(CombatDebug.Kind.ATTACK,range.envelope(),
                    mirrored?-area.x():area.x(),area.y(),mirrored,area.label(),range,area.pulseAt(sequenceTime)));
        }
        var outlines=armorPossible?new IdentityHashMap<ActorPose,OutlineGroup>():null;
        var authoredArmor=armorPossible?new IdentityHashMap<ActorPose,Long>():null;
        boolean runtimeActive=runtimeArmor!=null&&runtimeArmor.contains(sequenceTime);
        for(var track:orderedTracks(sequenceTime)) {
            boolean title=track.label().equals("title name");
            long trackTime=title?time:sequenceTime;
            Integer pinned=pinnedFrames.get(track.timeline());
            if(pinned==null && !pinnedFrames.isEmpty() && track.combat().actor()!=null){
                var body=track.combat().actor().body;
                var ordinal=body==null?null:pinnedFrames.get(body);
                if(ordinal!=null && ordinal<track.timeline().frameCount()
                        && track.timeline().frameStart(ordinal)==body.frameStart(ordinal))pinned=ordinal;
            }
            if(trackTime<track.start()||trackTime>=track.end()&&pinned==null)continue;
            long local=trackTime-track.start(),period=track.visualStyle().loopPeriod();
            long frameTime=period>0?local%period:local;
            boolean loopTrack=track.loop()||repeatSequence&&(!wholeSequence||title);
            var frame=pinned==null?track.timeline().sample(frameTime,loopTrack):track.timeline().frame(pinned);
            if(frame==null||frame.image().isEmpty()&&!debug)continue;
            try {
                boolean faceLeft=mirrored&&!title;
                double x=track.x(),clipX=Double.NaN;
                var castClip=track.castClip();
                if(castClip!=null){
                    if(castClip.movement()!=null)x+=castClip.movement().offset(trackTime);
                    clipX=castClip.clipX();
                }
                var actorPose=title?primaryPoseAt(sequenceTime):null;
                var movement=actorPose==null?track.motion():actorPose.motion();
                double motion=movement==null?0:movement.offsetAt(sequenceTime);
                double drawX=(faceLeft?-x:x)+(mirrored?-motion:motion);
                double drawY=track.y()+(movement==null?0:movement.offsetYAt(sequenceTime));
                var style=track.visualStyle().sample(local);
                boolean left=faceLeft!=track.visualStyle().reverseFacing();
                if(debug)collectBoxes(volumes,track,frame,frameTime,loopTrack,drawX,drawY,left,style.scale(),attacks,hurts);
                if(frame.image().isEmpty())continue;
                double opacity=style.opacity();
                if(actorPose!=null&&!actorPose.keyframes().isEmpty()){
                    var actorStyle=new Act1SkillSequence.VisualStyle(null,0,actorPose.keyframes());
                    opacity*=actorStyle.sample(sequenceTime-actorPose.start()).opacity();
                }
                if(opacity<=0||style.scale()<=0)continue;
                var prepared=prepare(frame);
                if(style.scale()!=1)prepared=prepared.positioned(frame.scaled(style.scale()));
                boolean flip=left&&track.mirror();
                var actor=track.combat().actor();
                if(outlines!=null&&actor!=null&&!actor.secondary&&actor.body!=null){
                    long elapsed=authoredArmor.computeIfAbsent(actor,pose->pose.body.authoredArmorElapsed(local,loopTrack));
                    if(runtimeActive||elapsed>=0){
                        double expansion=runtimeActive?runtimeArmor.expansionAt(sequenceTime):0;
                        expansion=Math.max(expansion,Act1SuperArmor.outlineExpansion(elapsed));
                        var outlineFrame=track.combat().body()?frame.expanded(expansion):frame;
                        if(style.scale()!=1)outlineFrame=outlineFrame.scaled(style.scale());
                        var outline=prepareOutline(outlineFrame,Act1SuperArmor.outlineColor(time));
                        var group=outlines.get(actor);
                        if(group==null){
                            group=new OutlineGroup(draws.size(),new ArrayList<>());
                            outlines.put(actor,group);
                        }
                        group.outlines().add(new Draw(outline,drawX,drawY,flip,"霸体轮廓 · "+track.label(),opacity,Double.NaN,true,null));
                    }
                }
                int ordinal=track.firstSourceFrame()+(pinned!=null?pinned:track.timeline().frameAt(frameTime,loopTrack));
                var sourceFrames=track.visualStyle().sourceFrames();
                if(!sourceFrames.isEmpty())ordinal=sourceFrames.get(ordinal);
                AnimationLayer layer=track.path().endsWith(".ani")
                        ?new AnimationLayer(track.key(),layerLabel(track.label()),track.path(),ordinal):null;
                draws.add(new Draw(prepared,drawX,drawY,flip,track.label(),opacity,faceLeft?-clipX:clipX,false,layer));
            }catch(IOException|IllegalArgumentException failure){warn(track.path()+"："+failure.getMessage());}
        }
        for(var track:particles){
            long local=sequenceTime-track.start();
            long length=track.end()-track.start();
            if(local<0)continue;
            long cycle=repeatSequence&&wholeSequence?time/duration:0;
            if(repeatSequence&&!wholeSequence){
                cycle=local/length;
                local%=length;
            }
            if(local>=length)continue;
            long variation=track.timeline().variesByCast()?cycle:0;
            boolean faceLeft=mirrored!=track.reverseFacing();
            var sample=track.timeline().sample(local,mirrored?-track.x():track.x(),track.y(),track.z(),faceLeft,variation);
            if(sample.limited())warn(track.path()+"：活动粒子超出预览上限");
            for(var particle:sample.particles()){
                if(draws.size()>=512){warn("当前帧的粒子绘制超过 512 层");break;}
                if(particle.alpha()<=0&&!attacks)continue;
                var animation=track.animations().get(particle.object());
                var frame=particle.orient(animation.timeline().sample(particle.age(),false),faceLeft);
                boolean spriteVisible=particle.alpha()>0&&visibleParticle(frame);
                if(!spriteVisible&&(!attacks||frame==null||frame.combat().attack().isEmpty()))continue;
                try {
                    var source=track.sourceMotion();
                    long birth=track.start()+local-particle.age();
                    double x=particle.x()+(source==null?0:(mirrored?-1:1)*source.offsetAt(birth));
                    double y=particle.y()-particle.z()+(source==null?0:source.offsetYAt(birth));
                    if(attacks)for(var box:frame.combat().attack())
                        addVolume(volumes,CombatDebug.Kind.ATTACK,box,x,y,faceLeft,track.label());
                    if(!spriteVisible)continue;
                    AnimationLayer layer=animation.path().isEmpty()?null:new AnimationLayer(track.key()+"/"+particle.sequence(),
                            track.label()+" · 粒子 "+(particle.sequence()+1),animation.path(),animation.timeline().frameAt(particle.age(),false));
                    draws.add(new Draw(prepare(frame),x,y,faceLeft,track.label(),particle.alpha(),
                            mirrored?-track.clipX():track.clipX(),false,layer));
                }catch(IOException|IllegalArgumentException failure){warn(track.path()+"："+failure.getMessage());}
            }
        }
        if(outlines!=null&&!outlines.isEmpty()){
            var groups=new ArrayList<>(outlines.values());
            groups.sort(Comparator.comparingInt(OutlineGroup::drawIndex).reversed());
            for(var group:groups)draws.addAll(group.drawIndex(),group.outlines());
        }
        Rectangle2D viewport=attacks&&attackAreaBounds!=null?bounds.createUnion(attackAreaBounds):bounds;
        Rectangle2D view=mirrored?new Rectangle2D.Double(-viewport.getMaxX(),viewport.getY(),viewport.getWidth(),viewport.getHeight()):viewport;
        return new Rendered(List.copyOf(draws),(Rectangle2D)view.clone(),time,warnings(),
                volumes==null?List.of():List.copyOf(volumes));
    }

    /** The desktop resource browser uses the same slot captions for inactive parts as for rendered layers. */
    public static String layerLabel(String label) {
        String extra="附加角色 · ";
        if(label.startsWith(extra))return extra+layerLabel(label.substring(extra.length()));
        return switch(label){
            case "body" -> "身体";
            case "weapon" -> "武器";
            case "title name" -> "称号";
            case "skin avatar" -> "皮肤";
            case "coat avatar" -> "上衣";
            case "pants avatar" -> "下装";
            case "hair avatar" -> "头发";
            case "hat avatar" -> "帽子";
            case "shoes avatar" -> "鞋";
            case "face avatar" -> "脸部";
            case "breast avatar" -> "胸部";
            case "waist avatar" -> "腰部";
            default -> label;
        };
    }
    private void addAttackAreas(List<Act1SkillSequence.AttackArea> areas) {
        attackAreas=List.copyOf(areas);
        for(var area:attackAreas){
            var b=area.range().envelope();
            var projected=new Rectangle2D.Double(area.x()+b.x(),area.y()+b.y()-b.height(),b.width(),b.depth()+b.height());
            attackAreaBounds=attackAreaBounds==null?projected:attackAreaBounds.createUnion(projected);
            duration=Math.max(duration,area.end());
        }
    }

    private static void collectBoxes(List<CombatDebug.Volume> volumes, Track track, ResourceScript.Frame frame,
                                     long local, boolean loop, double x, double y, boolean left, double keyframeScale,
                                     boolean attacks, boolean hurts) {
        var source=track.combat();
        if(source.actor()!=null&&source.actor().secondary)return;
        boolean enemy=source.actor()==null&&!source.alliedAttack()&&track.path().startsWith("monster/");
        double scale=track.combatScale()*keyframeScale;
        if(hurts&&(source.body()||enemy)){
            var kind=enemy?CombatDebug.Kind.ENEMY_HURT:CombatDebug.Kind.PLAYER_HURT;
            for(var box:frame.combat().hurt())addVolume(volumes,kind,box.scaled(scale),x,y,left,track.label());
        }
        if(!attacks||enemy||!source.attack())return;
        var boxes=frame.combat().attack();
        for(int i=0;i<boxes.size();i++){
            var box=boxes.get(i);
            // The laser's object adjusts the first box of each beam frame from index 2 in 0x5A8770.
            if(i==0&&source.range()>0&&track.timeline().frameAt(local,loop)>=2)
                box=new CombatFrame.Box(box.x(),box.y(),box.z(),source.range()-box.x(),box.depth(),box.height());
            box=box.scaled(scale);
            if(track.castClip()!=null)box=track.castClip().clipAttack(box,x,left);
            addVolume(volumes,CombatDebug.Kind.ATTACK,box,x,y,left,track.label());
        }
    }

    private static void addVolume(List<CombatDebug.Volume> volumes, CombatDebug.Kind kind, CombatFrame.Box box,
                                  double x, double y, boolean left, String label) {
        if(volumes.size()<256&&box.width()>0&&box.depth()>0&&box.height()>0)
            volumes.add(new CombatDebug.Volume(kind,box,x,y,left,label));
    }

    private static boolean usesGroundDepth(Track track) {
        return track.motion()!=null&&track.motion().sortsByGroundDepth();
    }

    private List<Track> orderedTracks(long time) {
        if (!sortByGroundDepth) return tracks;
        var depths = new IdentityHashMap<SkillMotion, Double>();
        for (var track : tracks) {
            if (time >= track.start() && time < track.end() && usesGroundDepth(track)) {
                depths.computeIfAbsent(track.motion(), motion -> motion.groundDepthAt(time));
            }
        }
        if (depths.isEmpty()) return tracks;
        var ordered = new ArrayList<>(tracks);
        ordered.sort(Comparator.comparingDouble((Track track) -> {
            var depth = depths.get(track.motion());
            if (depth == null) return track.layer();
            int plane = depth < 0 ? WORLD_BEHIND_ACTOR : WORLD_IN_FRONT_OF_ACTOR;
            return plane + Math.max(-.4, Math.min(.4, depth / 10_000));
        }).thenComparingInt(Track::layer));
        return ordered;
    }
    private void warn(String warning){if(warnings.size()<256&&!warnings.contains(warning))warnings.add(warning);}
    /** Original owner and variations for each actor track, including poses after the initial action. */
    public Map<String,CharacterAppearance.Part> trackedParts(){return Collections.unmodifiableMap(trackedParts);}
    /** ANI files used by the selected branch, including independently timed particle clips. */
    public List<String> animationSources(){
        var paths=new LinkedHashSet<String>();
        for (var track:tracks) if (track.path().endsWith(".ani")) paths.add(track.path());
        paths.addAll(particleAnimationSources);
        return List.copyOf(paths);
    }
    /** Ordinary equipment and character previews follow the body, even when a title loops independently. */
    private void indexPlaybackFrames(){
        if(!wholeSequence){
            frameTrack=tracks.stream().filter(t->t.combat().body()&&!t.combat().actor().secondary).findFirst().orElse(null);
        }
        if(frameTrack==null && tracks.size()==1 && particles.isEmpty() && attackAreas.isEmpty()){
            var track=tracks.get(0);
            if(track.start()==0 && (track.end()==Long.MAX_VALUE || track.end()==track.timeline().duration()))
                frameTrack=track;
        }
        if(frameTrack!=null || tracks.isEmpty()&&particles.isEmpty()&&attackAreas.isEmpty())return;

        // A multi-stage skill has no single ANI. Coalesce simultaneous source-frame and
        // phase boundaries. Clothes follow their actor, and titles keep a separate clock.
        var starts=new TreeSet<Long>();
        var zeroPoses=new TreeMap<Long,List<Map<AnimationTimeline,Integer>>>();
        starts.add(0L);
        for(var track:tracks){
            if(track.label().equals("title name") || track.combat().actor()!=null&&!track.combat().body())continue;
            long end=Math.min(duration,track.end());
            long period=track.visualStyle().loopPeriod();
            if(period==0 && track.loop())period=track.timeline().duration();
            indexFrames(starts,track.timeline(),track.start(),end,period,zeroPoses);
            if(end<duration)starts.add(end);
            for(var key:track.visualStyle().keyframes())
                if(track.start()+key.time()<end)starts.add(track.start()+key.time());
        }
        for(var track:particles){
            long end=Math.min(duration,track.end());
            for(var animation:track.animations())indexFrames(starts,animation.timeline(),track.start(),end,0,null);
            // The PTL continues moving after its sprite stops changing.
            if(end>track.start())starts.add(end-1);
            if(end<duration)starts.add(end);
        }
        for(var area:attackAreas){
            for(long edge:new long[]{area.start(),area.growthEnd(),area.firstPulse(),area.end()})
                if(edge>=0&&edge<duration)starts.add(edge);
        }
        var times=new TreeSet<>(starts);
        times.addAll(zeroPoses.keySet());
        var order=new ArrayList<Long>();
        for(long at:times){
            for(var simultaneous:zeroPoses.getOrDefault(at,List.of())){
                zeroDelayFrames.put(order.size(),simultaneous);
                order.add(at);
            }
            if(starts.contains(at))order.add(at);
        }
        frameStarts=order.stream().mapToLong(Long::longValue).toArray();
    }

    private static void indexFrames(Set<Long> starts,AnimationTimeline animation,long start,long end,long period,
                                    Map<Long,List<Map<AnimationTimeline,Integer>>> zeroPoses){
        if(start>end)return;
        int count=animation.frameCount();
        if(start<end)starts.add(start);
        // One original cycle always remains addressable, including long held poses.
        // For unbounded or extremely long loops keep each authored frame and phase, without
        // materializing millions of identical repetitions between two sparse events.
        long cycles=period<=0 || start==end?1:1+(end-start-1)/period;
        if(cycles>65_536L/Math.max(1,count))cycles=1;
        for(long cycle=0;cycle<cycles;cycle++){
            long origin=start+cycle*period;
            long lastOffset=-1;
            int rank=0;
            for(int i=0;i<count;i++){
                long offset=animation.frameStart(i),at=origin+offset;
                if(at>end || period>0&&offset>period)break;
                if(zeroPoses!=null && animation.frame(i).delay()==0){
                    if(lastOffset!=offset)rank=0;
                    var together=zeroPoses.computeIfAbsent(at,k->new ArrayList<>());
                    if(together.size()<=rank)together.add(new IdentityHashMap<>());
                    together.get(rank++).put(animation,i);
                    lastOffset=offset;
                }else if(at<end && (period<=0 || offset<period))starts.add(at);
            }
        }
    }

    public int frameCount(){return frameTrack==null?frameStarts.length:frameTrack.timeline().frameCount();}
    public long frameStart(int index){return frameTrack==null?frameStarts[index]:frameTrack.timeline().frameStart(index);}
    public long playbackDuration(){return frameTrack==null?duration:Math.max(1,frameTrack.timeline().duration());}
    public int frameAtTime(long milliseconds){
        if(frameCount()==0)return -1;
        if(milliseconds>=playbackDuration())return frameCount()-1;
        long time=Math.max(0,milliseconds);
        if(frameTrack!=null)return frameTrack.timeline().frameAt(time,false);
        int low=0,high=frameStarts.length;
        while(low<high){
            int middle=(low+high)>>>1;
            if(frameStarts[middle]<=time)low=middle+1;else high=middle;
        }
        return Math.max(0,low-1);
    }

    public long duration(){return duration;}
    public boolean usingSequence(){return wholeSequence;}
    public String unavailableReason(){return unavailableReason;}
    public Rectangle2D actorBounds(){return (Rectangle2D)actorBounds.clone();}
    public GameItemInfo info(){return info;}
    public CharacterAppearance.Model appearance(){return appearance;}
    public List<GameEffectRecipes.Effect> effects(){return effects;}
    public List<String> warnings(){return List.copyOf(warnings);}
}
