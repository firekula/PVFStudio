package studio.pvf.preview;

import java.io.IOException;
import java.util.*;

/** One independent local encounter. All mutation and resource loads belong to one worker. */
public final class Battle {
    @FunctionalInterface interface Sample { Picture at(long time)throws IOException; }
    record Clip(long duration,Sample sample){}
    record Cloud(boolean owner,int rangeX,int rangeY,int limit,int interval,int life,List<Clip> phases,Clip bolt){}
    record Effect(long release,long from,long end,double x,double y,double z,boolean targeted,String summon,Cloud cloud,Clip clip){}
    public record Picture(List<ScenePreview.Draw> draws,List<CombatDebug.Layer> layers){}
    public record Pose(Picture picture,double x,double y,boolean left,int team,String label,boolean hit){}
    public record Frame(long time,List<Pose> poses,List<String> log,int attacks,int hits,int summons,int strikes,int switches){}
    private record Motion(ScenePreview body,List<Effect> effects,long duration,CompositionChoice choice){}
    private record Box(double x,double y,double z,double w,double d,double h){
        boolean touches(Box b){
            return x<b.x+b.w && b.x<x+w && y<b.y+b.d && b.y<y+d && z<b.z+b.h && b.z<z+h;
        }
    }
    private record Contact(Unit source,List<Box> boxes,Set<Unit> victims){}
    private final ScenePreview.TextLookup lookup;
    private final ScenePreview.SpriteLookup sprites;
    private final Random random;
    private final Map<String,Model> models=new HashMap<>();
    private final List<Unit> units=new ArrayList<>();
    private final List<Flight> flights=new ArrayList<>();
    private final Deque<String> messages=new ArrayDeque<>();
    private final Set<String> diagnostics=new HashSet<>();
    private long now;
    private int attacks,hits,summons,strikes,switches,summonedAttacks;

    private final class Model {
        final String path,text;
        final List<GameScript.Field> fields;
        final List<CompositionChoice> choices;
        final Map<CompositionChoice,Motion> cache=new HashMap<>();
        final CompositionChoice idle,move,damage;
        final int width,depth,delay,term,sight,speed;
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
            onDamage=num("targeting on damage",0,0)==1;
            onAttack=num("targeting on attack",0,0)==1;
            level=num("level",0,1);
            levelPreference=num("targeting high level",0,0)==1?1:num("targeting low level",0,0)==1?-1:0;
            cooldown=GameScript.values(fields,"cooltime");
            kinds=AttackDecision.ranges(path,text,lookup::read);
            if(!GameScript.values(fields,"equipment").isEmpty()){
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
        double x,y;
        boolean left,summoned;
        Unit target,attacker;
        Motion pose;
        long started,nextAttack,nextTarget,flash;
        int releases;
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
        void enter(CompositionChoice c)throws IOException{
            pose=model.motion(c);started=now;releases=0;victims.clear();
        }
        boolean busy(){return pose.choice!=model.idle && pose.choice!=model.move;}
        void act()throws IOException{
            if(busy()){
                release();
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

    public Battle(String path,String text,ScenePreview.TextLookup lookup,ScenePreview.SpriteLookup sprites,long seed,
                  boolean secondEnemy)throws IOException{
        this(path,text,lookup,sprites,seed,secondEnemy,path);
    }
    public Battle(String path,String text,ScenePreview.TextLookup lookup,ScenePreview.SpriteLookup sprites,long seed,
                  boolean secondEnemy,String opponent)throws IOException{
        this.lookup=lookup;this.sprites=sprites;random=new Random(seed);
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
                boxes.add(new Box(p.x+(p.left?-v.x():v.x())+b.x(),p.y+v.y()+b.y(),b.z(),b.width(),b.depth(),b.height()));
            }
        }
        return boxes;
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
    public int summonedAttacks(){return summonedAttacks;}
    public Frame step()throws IOException{
        var poses=new ArrayList<Pose>();
        var attacksNow=new ArrayList<Contact>();
        var hurt=new LinkedHashMap<Unit,List<Box>>();
        for(var u:units){
            u.act();
            var r=u.pose.body.render(now-u.started,!u.busy());
            var pose=new Pose(new Picture(r.draws(),r.combatLayers()),u.x,u.y,u.left,u.team,u.name,u.flash>now);
            poses.add(pose);hurt.put(u,boxes(pose,false));
            var boxes=boxes(pose,true);
            if(boxes.isEmpty())u.victims.clear();
            else attacksNow.add(new Contact(u,boxes,u.victims));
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
            var pose=new Pose(pic,f.x,f.y-(e.cloud==null?0:e.z),f.left,f.owner.team,"",false);
            poses.add(pose);
            var boxes=boxes(pose,true);
            if(!boxes.isEmpty())attacksNow.add(new Contact(f.owner,boxes,f.victims));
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
            if(!u.busy() && u.model.damage!=null && poses.get(units.indexOf(u)).picture.layers.stream()
                    .noneMatch(l->l.frame().damageType()!=CombatFrame.DamageType.NORMAL)){
                try{u.enter(u.model.damage);}catch(IOException ex){warn(ex.getMessage());}
            }
        }
        poses.sort(Comparator.comparingDouble(Pose::y));
        if(now==8000&&attacks==0)warn("尚未出招，可能依赖专用逻辑或触发条件");
        var result=new Frame(now,List.copyOf(poses),List.copyOf(messages),attacks,hits,summons,strikes,switches);
        now+=16;return result;
    }
}
