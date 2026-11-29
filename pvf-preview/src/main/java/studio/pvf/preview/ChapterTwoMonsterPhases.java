package studio.pvf.preview;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** A finite native action can replace its body ANI. Each slider stop still names an original source frame. */
final class ChapterTwoMonsterPhases {
    record Stage(String reference, int durationMs) {}
    record Plan(List<Stage> stages,boolean repeatLastStage) {
        Plan(List<Stage> stages) { this(stages,false); }
        Plan { stages=List.copyOf(stages); }
    }
    record Source(String path, ResourceScript.Animation animation) {}
    @FunctionalInterface interface Loader { Source read(String reference) throws IOException; }
    record Pose(int stage, String path, AnimationTimeline timeline, int sourceFrame) {}

    private final List<Pose> poses = new ArrayList<>();
    private final List<String> paths = new ArrayList<>();
    private final List<Long> starts = new ArrayList<>();
    private final ResourceScript.Animation animation;
    private final boolean repeatLastStage;
    boolean repeatsLastStage() { return repeatLastStage; }
    private int lastStageStartFrame;
    int loopStartFrame() { return repeatLastStage ? lastStageStartFrame : 0; }

    static Plan plan(int id, CompositionChoice motion, String mobText) throws IOException {
        if (id==251 && motion!=null && motion.tag().equals("attack motion") && motion.ordinal()==5) {
            // CNStarFishKing changes body at 0x7755D3 and requests the next state at 0x775639.
            String roll = etcMotion(mobText,5);
            return new Plan(List.of(new Stage(motion.reference(),2000),new Stage(roll,10000)));
        }
        if ((id==60001 || id==60040) && motion!=null && motion.tag().equals("waiting motion"))
            // 0x71CE8A..0x71CEF9 changes the creation ANI into the steady illusion on completion.
            return new Plan(List.of(new Stage(motion.reference(),-1),new Stage(etcMotion(mobText,1),-1)),true);
        if (ChapterTwoNugolAttack.matches(id,motion)) return ChapterTwoNugolAttack.plan(mobText);
        return null;
    }

    static String etcMotion(String mobText,int slot) throws IOException {
        for (var section : ResourceScript.sections(mobText))
            if (section.tag().equals("etc motion") && section.values().size()>slot && !section.values().get(slot).isBlank())
                return section.values().get(slot);
        throw new IOException("缺少 [etc motion] 动画槽 " + slot);
    }

    ChapterTwoMonsterPhases(Plan plan, Loader loader) throws IOException {
        repeatLastStage=plan.repeatLastStage();
        var frames = new ArrayList<ResourceScript.Frame>();
        long elapsed = 0;
        for (Stage stage : plan.stages()) {
            Source source = loader.read(stage.reference());
            var timeline = new AnimationTimeline(source.animation());
            if (timeline.frameCount()==0) throw new IOException("动画没有帧：" + source.path());
            starts.add(elapsed);
            lastStageStartFrame=poses.size();
            int index = paths.size();
            paths.add(source.path());
            if (stage.durationMs() == -1) {
                for (int i=0;i<timeline.frameCount();i++) {
                    var frame=timeline.frame(i);
                    add(frames,index,source,timeline,i,frame.delay());
                }
                elapsed+=timeline.duration();
            } else {
                appendTimed(frames,index,source,timeline,stage.durationMs());
                elapsed+=stage.durationMs();
            }
        }
        if (poses.isEmpty() || elapsed<=0) throw new IOException("动作没有可播放的阶段");
        animation = new ResourceScript.Animation(false,List.copyOf(frames),List.of());
    }

    private void appendTimed(List<ResourceScript.Frame> frames,int stage,Source source,AnimationTimeline timeline,
                             int remaining) throws IOException {
        while (remaining>0) {
            for (int i=0;i<timeline.frameCount() && remaining>0;i++) {
                var frame=timeline.frame(i);
                boolean last=i==timeline.frameCount()-1;
                int delay=last && (!source.animation().loop() || timeline.duration()==0)
                        ? remaining : Math.min(Math.max(0,frame.delay()),remaining);
                add(frames,stage,source,timeline,i,delay);
                remaining-=delay;
            }
        }
    }

    private void add(List<ResourceScript.Frame> frames,int stage,Source source,AnimationTimeline timeline,
                     int index,int delay) throws IOException {
        if (poses.size()>=100000) throw new IOException("动作时间轴超过十万帧：" + source.path());
        frames.add(timeline.frame(index).withDelay(delay));
        poses.add(new Pose(stage,source.path(),timeline,index));
    }

    ResourceScript.Animation animation() { return animation; }
    List<String> paths() { return List.copyOf(paths); }
    Pose pose(int frame) { return poses.get(frame); }
    long stageStart(int stage) { return starts.get(stage); }
    ResourceScript.Frame sample(int index,long elapsedInFrame) {
        var pose=pose(index);
        long sourceTime=pose.timeline().frameStart(pose.sourceFrame())+elapsedInFrame;
        return pose.timeline().sample(sourceTime,false);
    }
}
