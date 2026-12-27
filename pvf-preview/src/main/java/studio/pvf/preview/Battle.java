package studio.pvf.preview;

import java.io.IOException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One independent local encounter. All mutation and resource loads belong to one worker. */
public final class Battle {
    @FunctionalInterface interface Sample { Picture at(long time)throws IOException; }
    @FunctionalInterface interface PhaseSource { List<BattlePhase> select(String path,int slot,String motion); }
    record Clip(long duration,Sample sample){}
    record Cloud(boolean owner,int rangeX,int rangeY,int limit,int interval,int life,List<Clip> phases,Clip bolt){}
    record Effect(long release,long from,long end,double x,double y,double z,boolean targeted,String summon,Cloud cloud,Clip clip){}
    public record Picture(List<ScenePreview.Draw> draws,List<CombatDebug.Layer> layers){}
    public record Pose(Picture picture,double x,double y,double z,boolean left,int team,String label,boolean hit,
                       String action,int frame,long elapsed,long duration,double vx,double vz,boolean grounded,String target){}
    public record Frame(long time,List<Pose> poses,List<String> log,int attacks,int hits,int summons,int strikes,int switches){}
    private record Motion(ScenePreview body,List<Effect> effects,long duration,CompositionChoice choice){
        AnimationTimeline timeline(){return body.playbackTimeline();}
    }
    private record Box(double x,double y,double z,double w,double d,double h){
        boolean touches(Box b){
            return x<b.x+b.w && b.x<x+w && y<b.y+b.d && b.y<y+d && z<b.z+b.h && b.z<z+h;
        }
    }
    private record Contact(Unit source,AttackInfo attack,List<Box> boxes,Set<Unit> victims){}
    enum Reaction { NONE, DAMAGE, DOWN }
    record AttackInfo(Reaction reaction,int pushAside,int liftUp,int knuckBack){
        static final AttackInfo DEFAULT=new AttackInfo(Reaction.DAMAGE,0,0,0);
        static AttackInfo parse(String text){
            var fields=GameScript.fields(text);
            String kind=GameScript.flag(GameScript.value(fields,"damage reaction"));
            Reaction reaction=kind.equals("none")?Reaction.NONE:kind.equals("down")?Reaction.DOWN:Reaction.DAMAGE;
            return new AttackInfo(reaction,integer(fields,"push aside"),integer(fields,"lift up"),integer(fields,"knuck back"));
        }
        private static int integer(List<GameScript.Field> fields,String key){
            var values=GameScript.values(fields,key);
            return values.isEmpty()?0:GameScript.integer(values.get(0),0);
        }
    }
    private enum Phase { NONE, RISING, HOVER, FALLING, HURT, DOWN }
    // ACT1 movement controller dword_B0E9E8: vertical acceleration -500 px/s^2.
    private static final double GRAVITY=-500, STEP_SECONDS=0.016;
    private final ScenePreview.TextLookup lookup;
    private final ScenePreview.SpriteLookup sprites;
    private final Random random;
    private final PhaseSource phaseSource;
    private final Map<String,Model> models=new HashMap<>();
    private final Map<String,Motion> externalMotions=new HashMap<>();
    private final List<Unit> units=new ArrayList<>();
    private final List<Flight> flights=new ArrayList<>();
    private final List<FieldObject> fieldObjects=new ArrayList<>();
    private final Deque<String> messages=new ArrayDeque<>();
    private final Set<String> diagnostics=new HashSet<>();
    private long now;
    private int attacks,hits,summons,strikes,switches,summonedAttacks;

    private final class Model {
        final String path,text;
        final List<GameScript.Field> fields;
        final List<CompositionChoice> choices;
        final Map<CompositionChoice,Motion> cache=new HashMap<>();
        final Map<Integer,AttackInfo> attacks=new HashMap<>();
        final CompositionChoice idle,move,damage;
        final int width,depth,delay,term,sight,speed,hitRecovery;
        final boolean onDamage,onAttack;
        final int level,levelPreference;
        final List<String> cooldown,kinds;
        Model(String path,String text)throws IOException{
            this.path=path;this.text=text;
            fields=GameScript.fields(text);
            choices=CompositionChoice.forSource(path,text);
            idle=find("waiting motion",0);
            if(idle==null)throw new IOException("缺少待机动作 · "+path);
            move=find("move motion",0);
            damage=find("damage motion 1",0);
            width=num("width",0,0);depth=num("width",1,0);
            delay=Math.max(1,num("attack delay",0,1500));
            term=num("targeting time term",0,0);
            sight=num("sight",0,0);
            speed=Math.max(0,num("move speed",0,0));
            hitRecovery=num("hit recovery",0,1000);
            onDamage=num("targeting on damage",0,0)==1;
            onAttack=num("targeting on attack",0,0)==1;
            level=num("level",0,1);
            levelPreference=num("targeting high level",0,0)==1?1:num("targeting low level",0,0)==1?-1:0;
            cooldown=GameScript.values(fields,"cooltime");
            kinds=AttackDecision.ranges(path,text,lookup::read);
            // Native 0x4B67A0 expands ranges from every composed attack layer.  Constructed
            // gear can add attack boxes even when the MOB script has no [equipment] section.
            if(kinds.size()%12==0&&!kinds.isEmpty()){
                for(var c:choices)if(c.tag().equals("attack motion")&&c.ordinal()<kinds.size()/12){
                    try{motion(c).body.expandRanges(kinds,c.ordinal());}
                    catch(IOException unavailable){warn(unavailable.getMessage());}
                }
            }
            if(kinds.isEmpty()||kinds.size()%12!=0)warn("没有通用选招表 · "+path);
            else if(AttackDecision.evaluate(kinds,List.of(),()->9999,false).stream().noneMatch(AttackDecision.Candidate::enabled))
                warn("没有启用的通用攻击 · "+path);
        }
        int num(String key,int index,int fallback){
            var values=GameScript.values(fields,key);
            return index<values.size()?GameScript.integer(values.get(index),fallback):fallback;
        }
        CompositionChoice find(String tag,int slot){
            for(var c:choices)if(c.ordinal()==slot && c.tag().equals(tag))return c;
            return null;
        }
        CompositionChoice etc(int ordinal){
            for(var c:choices)if(c.ordinal()==ordinal && c.tag().equals("etc motion"))return c;
            return null;
        }
        List<BattlePhase> phases(CompositionChoice choice){
            if(choice==null)return List.of();
            return phaseSource.select(path,choice.ordinal(),choice.reference());
        }
        AttackInfo attackInfo(CompositionChoice choice){
            if(choice==null||!choice.tag().equals("attack motion"))return AttackInfo.DEFAULT;
            var cached=attacks.get(choice.ordinal());
            if(cached!=null)return cached;
            AttackInfo result=AttackInfo.DEFAULT;
            var refs=GameScript.values(fields,"attack info");
            if(choice.ordinal()<refs.size()&&!refs.get(choice.ordinal()).isBlank()){
                try{
                    String resolved=GameScript.resolve(path,refs.get(choice.ordinal()),lookup::read);
                    String script=resolved==null?null:lookup.read(resolved);
                    if(script==null)warn("找不到攻击信息 · "+path+" → "+refs.get(choice.ordinal()));
                    else result=AttackInfo.parse(script);
                }catch(IOException failure){warn("攻击信息 · "+path+"："+failure.getMessage());}
            }
            attacks.put(choice.ordinal(),result);
            return result;
        }
        Motion motion(CompositionChoice choice)throws IOException{
            var existing=cache.get(choice);
            if(existing!=null)return existing;
            var scene=ScenePreview.actor(path,text,choice,lookup,sprites);
            if(scene.playbackTimeline()==null)throw new IOException("缺少时间轴 "+choice);
            var result=new Motion(scene,scene.detachEffects(),Math.max(1,scene.playbackTimeline().duration()),choice);
            cache.put(choice,result);return result;
        }
    }
    private final class Unit {
        final int team;
        final Model model;
        final String name;
        final Map<Integer,Long> ready=new HashMap<>();
        final Set<Unit> victims=new HashSet<>();
        double x,y,z,vz,pushVx;
        boolean left,summoned,grounded=true;
        Unit target,attacker;
        Motion pose,under,over;
        long started,nextAttack,nextTarget,flash,until,overlayStarted;
        int releases;
        Phase phase=Phase.NONE;
        List<BattlePhase> phases=List.of();
        int hoverHeight=Integer.MAX_VALUE;
        Unit(Model model,int team,double x,double y,String name)throws IOException{
            this.model=model;this.team=team;this.x=x;this.y=y;this.name=name;
            left=team==1;pose=model.motion(model.idle);started=now;
            nextAttack=now+jitter(model.delay);
        }
        int distance(Unit other){
            return (int)Math.hypot((int)other.x-(int)x,((int)other.y-(int)y)*100/29);
        }
        // 4AFAB0 and 4B9F00: integer score, first maximum in scene order.
        int score(Unit other,Unit preferred){
            int range=(int)((model.sight>0?model.sight:640)*1.4);
            int value=(int)Math.max(0,100-100.0*distance(other)/Math.max(1,range));
            if(attacker==other)value+=100;
            if(other==preferred)value+=100;
            if(left?other.x<x:other.x>x)
                value+=(int)Math.max(50,100-50.0*Math.abs((int)other.y-(int)y)/300);
            return value;
        }
        void retarget(){
            if(target!=null && now<nextTarget)return;
            Unit best=null,preferred=null;
            if(model.levelPreference!=0){
                for(Unit u:units)if(u.team!=team && (preferred==null
                        ||(u.model.level-preferred.model.level)*model.levelPreference>0))preferred=u;
            }
            int highest=-1;
            for(Unit u:units)if(u.team!=team && (model.sight<=0||distance(u)<=(int)(model.sight*1.4))){
                int value=score(u,preferred);
                if(value>highest){best=u;highest=value;}
            }
            if(best!=null && best!=target){
                if(target!=null)switches++;
                log(name+" → "+best.name);
            }
            target=best;nextTarget=model.term<0?Long.MAX_VALUE:now+Math.max(16,model.term);
        }
        void nearest(){
            Unit best=null;
            for(Unit u:units)if(u.team!=team&&(best==null||distance(u)<distance(best)))best=u;
            if(best!=null&&best!=target){
                if(target!=null)switches++;
                log(name+" → "+best.name);
            }
            target=best;
            if(target!=null)left=x>target.x;
            nextTarget=now;
        }
        void enter(CompositionChoice c)throws IOException{
            pose=model.motion(c);started=now;releases=0;victims.clear();
            under=null;over=null;phases=model.phases(c);
        }
        boolean busy(){return phase!=Phase.NONE||(pose.choice!=model.idle && pose.choice!=model.move);}
        void act()throws IOException{
            if(updatePhase())return;
            if(busy()){
                release();
                if(triggerLift())return;
                if(now-started<pose.duration)return;
                enter(model.idle);
            }
            if(model.onAttack&&now>=nextAttack)nextTarget=now;
            retarget();
            if(target==null)return;
            left=x>target.x;
            int dx=(int)Math.round(target.x-x),dy=(int)Math.round(target.y-y);
            var enemies=new ArrayList<AttackDecision.Target>();
            for(var u:units)if(u.team!=team && (model.sight<=0||distance(u)<=(int)(model.sight*1.4)))enemies.add(new AttackDecision.Target((int)Math.round(u.x-x),
                    (int)Math.round(u.y-y),u.model.width,u.model.depth));
            var candidates=AttackDecision.evaluate(model.kinds,enemies,
                    ()->now>=nextAttack?random.nextInt(10000):0,left);
            boolean near=false;
            var possible=new ArrayList<Integer>();
            for(var c:candidates){
                if(!c.enabled()||model.find("attack motion",c.slot())==null)continue;
                if(c.slot()==0)near=c.inRange();
                if(c.passed() && now>=ready.getOrDefault(c.slot(),0L))possible.add(c.slot());
            }
            if(now>=nextAttack){
                nextAttack=now+jitter(model.delay);
                if(!possible.isEmpty()){
                    int slot=possible.get(random.nextInt(possible.size()));
                    var choice=model.find("attack motion",slot);
                    try{enter(choice);}catch(IOException ex){warn(ex.getMessage());return;}
                    if(slot<model.cooldown.size())ready.put(slot,now+Math.max(0,GameScript.integer(model.cooldown.get(slot),0)));
                    attacks++;if(summoned)summonedAttacks++;log(name+"  攻击 "+(slot+1));release();return;
                }
            }
            if(!near && model.move!=null && model.speed>0 && !candidates.isEmpty()){
                if(pose.choice!=model.move)enter(model.move);
                // Flat preview ground. Keep a lane offset because ACT1 rejects the inner interval.
                double step=model.speed*0.016/10;
                double gap=Math.max(1,(model.width+target.model.width)/2.0);
                double remaining=Math.abs(dx)-gap;
                x+=(dx==0?(team==0?1:-1):Math.signum(dx))*Math.signum(remaining)*Math.min(step,Math.abs(remaining));
                if(dy==0)y+=team==0?-1:1;
                else if(Math.abs(dy)>1)y+=Math.signum(dy)*Math.min(step,Math.abs(dy)-1);
            }else if(pose.choice==model.move)enter(model.idle);
        }
        private BattlePhase event(BattlePhase.Type type){
            for(var e:phases)if(e.type()==type)return e;
            return null;
        }
        private boolean triggerLift()throws IOException{
            if(phase!=Phase.NONE)return false;
            var lift=event(BattlePhase.Type.LIFT);
            if(lift==null||pose.timeline()==null||pose.timeline().frameCount()==0)return false;
            int frame=Math.max(0,Math.min(lift.frame(),pose.timeline().frameCount()-1));
            if(now-started<pose.timeline().frameStart(frame))return false;
            var hover=event(BattlePhase.Type.HOVER);
            hoverHeight=hover==null?Integer.MAX_VALUE:hover.height();
            grounded=false;z=Math.max(0,z);vz=Math.sqrt(2.0*Math.max(0,lift.height())*-GRAVITY);
            phase=Phase.RISING;log(name+"  起跳 高度 "+lift.height());
            return true;
        }
        private void physics(){
            z+=vz*STEP_SECONDS+0.5*GRAVITY*STEP_SECONDS*STEP_SECONDS;
            vz+=GRAVITY*STEP_SECONDS;
            if(z<=0){z=0;vz=0;grounded=true;}
        }
        private boolean updatePhase()throws IOException{
            switch(phase){
                case RISING -> {
                    physics();
                    if(z>=hoverHeight&&hoverHeight!=Integer.MAX_VALUE){
                        z=hoverHeight;vz=0;grounded=false;phase=Phase.HOVER;
                        var hover=event(BattlePhase.Type.HOVER);
                        until=now+(hover==null?0:hover.duration());
                        log(name+"  悬停 Z "+hoverHeight+" / "+(until-now)+" ms");
                        var rain=event(BattlePhase.Type.RAIN);if(rain!=null)rain(rain);
                    }else if(z<=0&&grounded){finishLanding();}
                    return true;
                }
                case HOVER -> {
                    if(now>=until)beginFall();
                    return true;
                }
                case FALLING -> {
                    physics();
                    var land=event(BattlePhase.Type.LAND);
                    if(z<=(land==null?0:land.landHeight()))finishLanding();
                    return true;
                }
                case HURT -> {
                    x+=pushVx*STEP_SECONDS;
                    if(now>=until){phase=Phase.NONE;pushVx=0;grounded=true;enter(model.idle);log(name+"  受击恢复");}
                    return phase!=Phase.NONE;
                }
                case DOWN -> {
                    x+=pushVx*STEP_SECONDS;
                    if(!grounded)physics();
                    if(now>=until&&grounded){phase=Phase.NONE;pushVx=0;enter(model.idle);log(name+"  起身");}
                    return phase!=Phase.NONE;
                }
                default -> { return false; }
            }
        }
        private void beginFall()throws IOException{
            var fall=event(BattlePhase.Type.FALL);
            if(fall!=null&&!fall.motions().isEmpty()){
                var main=model.etc(fall.motions().get(0));
                if(main!=null){
                    var activePhases=phases;
                    enter(main);phases=activePhases;overlayStarted=now;
                    if(fall.motions().size()>1){var c=model.etc(fall.motions().get(1));if(c!=null)under=model.motion(c);}
                    if(fall.motions().size()>2){var c=model.etc(fall.motions().get(2));if(c!=null)over=model.motion(c);}
                }
            }
            phase=Phase.FALLING;vz=0;grounded=false;nearest();
            log(name+"  下落 目标 "+(target==null?"-":target.name));
        }
        private void finishLanding()throws IOException{
            z=0;vz=0;grounded=true;
            fieldObjects.removeIf(o->o.owner==this&&o.removeWithOwner);
            var land=event(BattlePhase.Type.LAND);
            if(land!=null&&land.objectId()>0)spawnEffect(this,land.objectId(),x,y,0,left);
            phase=Phase.NONE;nextTarget=now;enter(model.idle);log(name+"  落地");
        }
        private void rain(BattlePhase rain)throws IOException{
            String resolved=rain.effect().isEmpty()?null:GameScript.resolve(model.path,rain.effect(),lookup::read);
            String ptl=resolved==null?null:lookup.read(resolved);
            double xSpeed=50,zMin=700,zMax=1700;
            if(ptl==null){if(!rain.effect().isEmpty())warn("找不到下落粒子 · "+rain.effect());}
            else{
                var x=axisNumbers(ptl,"x");if(!x.isEmpty())xSpeed=Math.abs(x.get(0));
                var z=axisNumbers(ptl,"z");if(!z.isEmpty()){zMin=Math.abs(z.get(0));zMax=Math.abs(z.get(1));}
                if(zMin>zMax){double swap=zMin;zMin=zMax;zMax=swap;}
            }
            for(int i=0;i<rain.count();i++){
                double ox=spread(rain.spreadX()),oy=spread(rain.spreadY());
                int oz=rain.spreadZ()>0?random.nextInt(rain.spreadZ()):0;
                double speed=zMin+(zMax>zMin?random.nextDouble()*(zMax-zMin):0);
                spawnPassive(this,rain.objectId(),
                        x+ox,y+oy,oz,(left?-1:1)*xSpeed,0,-speed,true,true,Long.MAX_VALUE);
            }
        }
        void release(){
            while(releases<pose.effects.size()){
                var effect=pose.effects.get(releases);
                if(now-started<effect.release)break;
                releases++;
                if(flights.size()>=128){warn("场上效果已达预览上限");continue;}
                flights.add(new Flight(this,effect,started+effect.release,
                        effect.targeted&&target!=null?target.x:x+(left?-effect.x:effect.x),
                        effect.targeted&&target!=null?target.y:y+effect.y));
            }
        }
    }
    private double spread(int range){
        if(range<=0)return 0;
        return (random.nextBoolean()?1:-1)*random.nextInt(range);
    }
    private static List<Integer> axisNumbers(String text,String axis){
        String lower=text.toLowerCase(Locale.ROOT);
        int start=lower.indexOf("["+axis+" axis]");if(start<0)return List.of();
        int var=lower.indexOf("[move variable 1]",start);if(var<0)return List.of();
        int begin=var+"[move variable 1]".length(),end=begin;
        while(end<text.length()&&text.charAt(end)!='['&&text.charAt(end)!='\r'&&text.charAt(end)!='\n')end++;
        var result=new ArrayList<Integer>();Matcher m=Pattern.compile("-?\\d+").matcher(text.substring(begin,end));
        while(m.find())result.add(Integer.valueOf(m.group()));return List.copyOf(result);
    }
    private final class Flight {
        final Unit owner;
        final Effect effect;
        final long start;
        final double x,y;
        final boolean left;
        final Set<Unit> victims=new HashSet<>();
        long next,shot=-1,destroy=-1;
        Flight(Unit owner,Effect e,long start,double x,double y){
            this.owner=owner;effect=e;this.start=start;this.x=x;this.y=y;left=owner.left;
            if(e.cloud!=null)next=e.cloud.interval;
        }
        void bolt(Cloud c,double px,double py){
            if(flights.size()>=128)return;
            var strike=new Effect(0,0,c.bolt.duration,0,0,0,false,"",null,c.bolt);
            flights.add(new Flight(owner,strike,now,px,py));strikes++;log(owner.name+"  落雷");
        }
        Picture cloud(Cloud c,long age)throws IOException{
            var p=c.phases;
            if(age<p.get(0).duration)return p.get(0).sample.at(age);
            if(shot>=0&&age-shot<p.get(2).duration)return p.get(2).sample.at(age-shot);
            if(age>=c.life){
                if(destroy<0)destroy=age;
                return age-destroy>=p.get(3).duration?null:p.get(3).sample.at(age-destroy);
            }
            if(age>=next){
                next=age+c.interval;
                if(c.owner){
                    // 5CD690 obtains the owner position before the map's placement query.
                    bolt(c,owner.x,owner.y);shot=age;
                }else{
                    int n=0;
                    for(var u:units)if(u.team!=owner.team && n<c.limit && Math.abs(u.x-x)<=c.rangeX && Math.abs(u.y-y)<=c.rangeY){
                        bolt(c,u.x,u.y);n++;
                    }
                    if(n>0)shot=age;
                }
                if(shot==age)return p.get(2).sample.at(0);
            }
            long loopStart=shot<0?p.get(0).duration:shot+p.get(2).duration;
            return p.get(1).sample.at((age-loopStart)%p.get(1).duration);
        }
    }
    /** Native spawned passive object: a falling steel piece or a one-shot ground effect. */
    private final class FieldObject {
        final Unit owner;
        final int id;
        final Motion basic,ground;
        final AttackInfo attack;
        final double y,vx,vy,vz;
        final boolean removeWithOwner;
        final long end;
        final Set<Unit> victims=new HashSet<>();
        Motion current;
        double x,z;
        long started,landedAt=-1;
        boolean falling,grounded,destroyed,landed;
        FieldObject(Unit owner,int id,Motion basic,Motion ground,AttackInfo attack,double x,double y,double z,
                    double vx,double vy,double vz,boolean falling,boolean removeWithOwner,long end){
            this.owner=owner;this.id=id;this.basic=basic;this.ground=ground;this.attack=attack;this.x=x;this.y=y;this.z=z;
            this.vx=vx;this.vy=vy;this.vz=vz;this.falling=falling;this.removeWithOwner=removeWithOwner;this.end=end;
            current=basic;started=now;grounded=!falling;
        }
        void update(){
            if(end!=Long.MAX_VALUE&&now>=end){destroyed=true;return;}
            if(falling){
                x+=vx*STEP_SECONDS;z+=vz*STEP_SECONDS;
                if(z<=0){
                    z=0;falling=false;grounded=true;landed=true;landedAt=now;
                    if(ground!=null){current=ground;started=now;}
                    victims.clear();log(owner.name+"  落铁落地");
                }
            }
        }
    }
    public Battle(String path,String text,ScenePreview.TextLookup lookup,ScenePreview.SpriteLookup sprites,long seed,
                  boolean secondEnemy)throws IOException{
        this(path,text,lookup,sprites,seed,secondEnemy,path,NativePhaseEvents::select);
    }
    public Battle(String path,String text,ScenePreview.TextLookup lookup,ScenePreview.SpriteLookup sprites,long seed,
                  boolean secondEnemy,String opponent)throws IOException{
        this(path,text,lookup,sprites,seed,secondEnemy,opponent,NativePhaseEvents::select);
    }
    Battle(String path,String text,ScenePreview.TextLookup lookup,ScenePreview.SpriteLookup sprites,long seed,
           boolean secondEnemy,String opponent,PhaseSource phaseSource)throws IOException{
        this.lookup=lookup;this.sprites=sprites;this.phaseSource=phaseSource;random=new Random(seed);
        var m=new Model(path,text);models.put(path,m);
        var foe=m;
        if(!opponent.equals(path)){
            String other=lookup.read(opponent);
            if(other==null)throw new IOException("找不到对手 "+opponent);
            foe=new Model(opponent,other);models.put(opponent,foe);
        }
        int gap=180;
        for(var model:List.of(m,foe)){
            if(model.sight>0)gap=Math.min(gap,model.sight);
            if(model.speed==0||model.move==null){
                int reach=0;
                for(int i=4;i<model.kinds.size();i+=12)reach=Math.max(reach,GameScript.integer(model.kinds.get(i),0));
                if(reach>0)gap=Math.min(gap,reach);
            }
        }
        units.add(new Unit(m,0,-gap/2.0,0,"我方"));
        units.add(new Unit(foe,1,gap/2.0,5,"对方"));
        if(secondEnemy)units.add(new Unit(foe,1,gap/2.0+75,-10,"对方 2"));
    }
    private int jitter(int delay){
        int spread=Math.max(1,delay/5);
        return Math.max(16,delay+random.nextInt(spread)-spread/2);
    }
    private void log(String message){
        if(messages.size()==6)messages.removeFirst();
        messages.addLast(String.format(Locale.ROOT,"%5.2f   %s",now/1000.0,message));
    }
    private void warn(String message){if(diagnostics.add(message))log(message);}
    private static List<Box> boxes(Pose p,boolean attacks){
        var boxes=new ArrayList<Box>();
        for(var layer:p.picture.layers){
            for(var v:layer.volumes(attacks,!attacks)){
                var b=v.orientedBox();
                if(p.left)b=b.mirrored();
                boxes.add(new Box(p.x+(p.left?-v.x():v.x())+b.x(),p.y+v.y()+b.y(),p.z()+b.z(),b.width(),b.depth(),b.height()));
            }
        }
        return boxes;
    }
    // ACT1 0x489D80: cap=150 for normal damage; remaining=(2000-recovery); duration=floor(remaining*0.25*coeff).
    // Local sparring uses coeff 1.0 (the native -1 sentinel), so raw [hit recovery] is never a millisecond value.
    static int hitStunMillis(int hitRecovery){
        int remaining=Math.max(0,2000-hitRecovery);
        return Math.min(150,remaining/4);
    }
    private void spawn(Flight f)throws IOException{
        if(units.size()>=12){warn("场上单位已达预览上限");return;}
        var path=f.effect.summon;
        var model=models.get(path);
        if(model==null){
            var text=lookup.read(path);
            if(text==null)throw new IOException("找不到召唤物 "+path);
            model=new Model(path,text);models.put(path,model);
        }
        var child=new Unit(model,f.owner.team,f.x,f.y,"召唤 "+(summons+1));
        child.summoned=true;units.add(child);summons++;log(f.owner.name+"  召唤 "+summons);
    }
    private String passivePath(int id)throws IOException{
        String list=lookup.read("passiveobject/passiveobject.lst");
        if(list==null)throw new IOException("找不到 passiveobject/passiveobject.lst");
        String ref=EntityScript.catalog(list).get(id);
        if(ref==null)throw new IOException("找不到被动对象 #"+id);
        return "passiveobject/"+GameScript.normalize(ref);
    }
    private Motion externalMotion(String path,String text,CompositionChoice choice)throws IOException{
        String key=path+"\0"+choice.tag()+"\0"+choice.ordinal()+"\0"+choice.reference();
        var existing=externalMotions.get(key);if(existing!=null)return existing;
        var scene=ScenePreview.actor(path,text,choice,lookup,sprites);
        if(scene.playbackTimeline()==null)throw new IOException("缺少时间轴 "+choice);
        var result=new Motion(scene,scene.detachEffects(),Math.max(1,scene.playbackTimeline().duration()),choice);
        externalMotions.put(key,result);return result;
    }
    private Motion passiveMotion(String path,String text,String tag,int ordinal)throws IOException{
        for(var c:CompositionChoice.forSource(path,text))if(c.tag().equals(tag)&&c.ordinal()==ordinal)
            return externalMotion(path,text,c);
        throw new IOException("被动对象缺少动作 "+tag+":"+ordinal+" · "+path);
    }
    private AttackInfo passiveAttack(String path,String text){
        try{
            var fields=GameScript.fields(text);
            String ref=GameScript.value(fields,"attack info");
            if(ref.isBlank())return AttackInfo.DEFAULT;
            String resolved=GameScript.resolve(path,ref,lookup::read);
            String script=resolved==null?null:lookup.read(resolved);
            if(script==null){warn("找不到攻击信息 · "+path+" → "+ref);return AttackInfo.DEFAULT;}
            return AttackInfo.parse(script);
        }catch(IOException failure){warn(failure.getMessage());return AttackInfo.DEFAULT;}
    }
    private FieldObject spawnPassive(Unit owner,int id,double x,double y,double z,double vx,double vy,double vz,
                                     boolean falling,boolean removeWithOwner,long end)throws IOException{
        String path=passivePath(id),text=lookup.read(path);
        if(text==null)throw new IOException("找不到被动对象文件 "+path);
        Motion basic=passiveMotion(path,text,"basic motion",0);
        Motion ground=null;
        if(falling){try{ground=passiveMotion(path,text,"etc motion",0);}catch(IOException ignored){}}
        var object=new FieldObject(owner,id,basic,ground,passiveAttack(path,text),x,y,z,vx,vy,vz,falling,removeWithOwner,end);
        fieldObjects.add(object);return object;
    }
    private void spawnEffect(Unit owner,int id,double x,double y,double z,boolean left)throws IOException{
        String path=passivePath(id),text=lookup.read(path);
        if(text==null){warn("找不到被动对象文件 "+path);return;}
        var basic=passiveMotion(path,text,"basic motion",0);
        fieldObjects.add(new FieldObject(owner,id,basic,null,passiveAttack(path,text),x,y,z,0,0,0,false,false,now+basic.duration));
    }
    private Picture picture(Unit u)throws IOException{
        var r=u.pose.body.render(Math.max(0,now-u.started),false);
        if(u.under==null&&u.over==null)return new Picture(r.draws(),r.combatLayers());
        var draws=new ArrayList<ScenePreview.Draw>();var layers=new ArrayList<CombatDebug.Layer>();
        if(u.under!=null){var b=u.under.body.render(Math.max(0,now-u.overlayStarted),false);draws.addAll(b.draws());layers.addAll(b.combatLayers());}
        draws.addAll(r.draws());layers.addAll(r.combatLayers());
        if(u.over!=null){var f=u.over.body.render(Math.max(0,now-u.overlayStarted),false);draws.addAll(f.draws());layers.addAll(f.combatLayers());}
        return new Picture(List.copyOf(draws),List.copyOf(layers));
    }
    private Pose pose(Unit u,Picture picture)throws IOException{
        long elapsed=Math.max(0,now-u.started);
        int frame=-1;long duration=u.pose.duration;
        if(u.pose.timeline()!=null&&u.pose.timeline().frameCount()>0){
            frame=u.pose.timeline().frameAt(elapsed,false);
            duration=u.pose.timeline().duration();
        }
        String target=u.target==null?"":u.target.name;
        String action=u.pose.choice.tag()+" "+u.pose.choice.reference();
        if(u.under!=null)action+=" + "+u.under.choice.reference();
        if(u.over!=null)action+=" + "+u.over.choice.reference();
        return new Pose(picture,u.x,u.y,u.z,u.left,u.team,u.name,u.flash>now,
                action,frame,elapsed,duration,u.pushVx,u.vz,u.grounded,target);
    }
    private void beginHurt(Unit target,Unit source,AttackInfo info)throws IOException{
        CompositionChoice choice=target.model.damage;
        if(choice==null)choice=target.model.find("damage motion 2",0);
        if(choice==null)return;
        int duration=hitStunMillis(target.model.hitRecovery);
        target.phase=Phase.NONE;target.z=0;target.vz=0;target.grounded=true;
        target.enter(choice);
        target.phase=Phase.HURT;target.until=now+duration;
        double dir=Math.signum(target.x-source.x);if(dir==0)dir=source.left?1:-1;
        target.pushVx=dir*info.pushAside()*0.25;
        target.left=target.x>source.x;target.target=source;target.nextTarget=now;
        log(target.name+"  受击 "+duration+" ms");
    }
    private static long nonHoldPrefix(Motion motion){
        var timeline=motion.timeline();
        if(timeline==null||timeline.frameCount()==0)return 0;
        for(int i=0;i<timeline.frameCount();i++)if(timeline.frame(i).delay()>=1000)return timeline.frameStart(i);
        return timeline.duration();
    }
    private void beginDown(Unit target,Unit source,AttackInfo info)throws IOException{
        var choice=target.model.find("down motion",0);
        if(choice==null){beginHurt(target,source,info);return;}
        var motion=target.model.motion(choice);
        long duration=Math.max(300,Math.min(800,nonHoldPrefix(motion)));
        target.phase=Phase.NONE;
        target.enter(choice);target.phase=Phase.DOWN;target.until=now+duration;
        double dir=Math.signum(target.x-source.x);if(dir==0)dir=source.left?1:-1;
        target.pushVx=dir*info.pushAside()*0.5;
        target.z=0;target.vz=Math.max(0,info.liftUp())*2.0;target.grounded=target.vz<=0;
        target.left=target.x>source.x;target.target=source;target.nextTarget=now;
        log(target.name+"  受击倒地 "+(target.vz>0?"浮空 "+Math.round(target.vz)+" px/s":""));
    }
    public int summonedAttacks(){return summonedAttacks;}
    public Frame step()throws IOException{
        var poses=new ArrayList<Pose>();
        var attacksNow=new ArrayList<Contact>();
        var hurt=new LinkedHashMap<Unit,List<Box>>();
        for(var u:units){
            u.act();
            var pose=pose(u,picture(u));
            poses.add(pose);hurt.put(u,boxes(pose,false));
            var boxes=boxes(pose,true);
            if(boxes.isEmpty())u.victims.clear();
            else attacksNow.add(new Contact(u,u.model.attackInfo(u.pose.choice),boxes,u.victims));
        }
        for(var object:fieldObjects){
            object.update();
            if(object.destroyed)continue;
            var r=object.current.body.render(Math.max(0,now-object.started),false);
            long elapsed=Math.max(0,now-object.started);
            int fieldFrame=object.current.timeline()==null?-1:object.current.timeline().frameAt(elapsed,false);
            var pose=new Pose(new Picture(r.draws(),r.combatLayers()),object.x,object.y,object.z,object.owner.left,
                    object.owner.team,"",false,"field:"+object.id+" "+object.current.choice.reference(),
                    fieldFrame,elapsed,object.current.duration,object.vx,object.vz,object.grounded,"");
            poses.add(pose);
            var boxes=boxes(pose,true);
            if(!boxes.isEmpty())attacksNow.add(new Contact(object.owner,object.attack,boxes,object.victims));
        }
        for(int i=0;i<flights.size();){
            var f=flights.get(i);
            var e=f.effect;
            long age=now-f.start;
            if(age<e.from){i++;continue;}
            if(!e.summon.isEmpty()){
                try{spawn(f);}catch(IOException ex){warn(ex.getMessage());}
                flights.remove(i);continue;
            }
            var pic=e.cloud!=null?f.cloud(e.cloud,age):age>=e.end?null:e.clip.sample.at(age);
            if(pic==null){flights.remove(i);continue;}
            var pose=new Pose(pic,f.x,f.y-(e.cloud==null?0:e.z),0,f.left,f.owner.team,"",false,"",-1,age,0,0,0,true,
                    f.owner.target==null?"":f.owner.target.name);
            poses.add(pose);
            var boxes=boxes(pose,true);
            if(!boxes.isEmpty())attacksNow.add(new Contact(f.owner,AttackInfo.DEFAULT,boxes,f.victims));
            else f.victims.clear();
            i++;
        }
        for(var a:attacksNow)for(var entry:hurt.entrySet()){
            var u=entry.getKey();
            if(u.team==a.source.team||a.victims.contains(u))continue;
            if(a.boxes.stream().noneMatch(b->entry.getValue().stream().anyMatch(b::touches)))continue;
            a.victims.add(u);u.attacker=a.source;u.flash=now+160;hits++;
            if(u.model.onDamage)u.nextTarget=now;
            log(a.source.name+"  命中  "+u.name);
            if(a.attack.reaction()==Reaction.NONE)continue;
            if(a.attack.reaction()==Reaction.DOWN)beginDown(u,a.source,a.attack);
            else beginHurt(u,a.source,a.attack);
        }
        fieldObjects.removeIf(o->o.destroyed);
        poses.sort(Comparator.comparingDouble(Pose::y));
        if(now==8000&&attacks==0)warn("尚未出招，可能依赖专用逻辑或触发条件");
        var result=new Frame(now,List.copyOf(poses),List.copyOf(messages),attacks,hits,summons,strikes,switches);
        now+=16;return result;
    }
}
