package studio.pvf.preview;

import studio.pvf.core.PvfArchive;
import studio.pvf.core.PvfFormat;
import studio.pvf.workspace.TextCodec;
import studio.pvf.workspace.PvfTextEncoding;

import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Compare the actual desktop compositor with separately decoded source ANI clocks. No archive writes. */
public final class ChapterTwoMonsterPoseAudit {
    private static final String REGISTRY = "monster/monster.lst";
    private final PvfArchive pvf;
    private final NpkResources images;
    private final Path output;
    private final Set<String> paths = new TreeSet<>();
    private final Map<String, String> texts = new HashMap<>(), registryText = new HashMap<>();
    private final Map<String, List<Integer>> registryIds = new HashMap<>();
    private final Map<String, ResourceScript.Animation> animations = new HashMap<>();
    private PrintWriter resources, motions, frames, warnings, differences, cycles, geometry, constructorLayers;
    private int constructorErrors;
    private final Set<Integer> checkedGolemIds=new HashSet<>();
    private int clockErrors, cycleErrors, geometryErrors, sampledFrames;

    private ChapterTwoMonsterPoseAudit(PvfArchive pvf, NpkResources images, Path output) throws IOException {
        this.pvf = pvf;
        this.images = images;
        this.output = output;
        Files.createDirectories(output);
        for (var entry : pvf.entries()) paths.add(entry.path());
    }

    public static void main(String[] args) throws Exception {
        boolean requireClean=args.length==4 && args[3].equals("--require-clean");
        if (args.length != 3 && !requireClean) throw new IllegalArgumentException("Arguments: Script.pvf ImagePacks2 output-directory [--require-clean]");
        try (var pvf = PvfArchive.open(Path.of(args[0]))) {
            var audit = new ChapterTwoMonsterPoseAudit(pvf, NpkResources.scan(Path.of(args[1])), Path.of(args[2]));
            audit.run();
            audit.captureComparisons();
            if(requireClean && (audit.sampledFrames==0 || audit.clockErrors!=0 || audit.cycleErrors!=0 || audit.geometryErrors!=0 || audit.constructorErrors!=0 || !audit.checkedGolemIds.containsAll(GOLEM_EQUIPMENT.keySet())))
                throw new AssertionError("frames="+audit.sampledFrames+", clock="+audit.clockErrors+", cycles="+audit.cycleErrors+", geometry="+audit.geometryErrors+", constructor="+audit.constructorErrors+", checked golem IDs="+audit.checkedGolemIds);
        }
    }

    private String read(String path) throws IOException {
        if (!paths.contains(path)) return null;
        if (!texts.containsKey(path)) {
            byte[] bytes = pvf.readBytes(path);
            var charset = PvfTextEncoding.forEntry(PvfFormat.UUID, path, bytes, Charset.forName("Big5"), true);
            texts.put(path, TextCodec.decode(bytes, charset));
        }
        return texts.get(path);
    }

    private ResourceScript.Animation animation(String path) throws IOException {
        if (!animations.containsKey(path)) animations.put(path, ResourceScript.animation(read(path)));
        return animations.get(path);
    }

    private String resolve(String source, String reference) {
        return ResourceScript.animationCandidates(source, reference).stream().filter(paths::contains).findFirst().orElse(null);
    }

    private PrintWriter writer(String name, String header) throws IOException {
        var result = new PrintWriter(Files.newBufferedWriter(output.resolve(name + ".tsv")));
        result.println(header);
        return result;
    }

    private void run() throws Exception {
        try (var index = writer("registry", "id\tpath\texists")) {
            for (var entry : new TreeMap<>(EntityScript.catalog(read(REGISTRY))).entrySet()) {
                String path = resolve(REGISTRY, entry.getValue());
                index.printf("%d\t%s\t%b%n", entry.getKey(), path == null ? entry.getValue() : path, path != null);
                if (path == null) continue;
                registryIds.computeIfAbsent(path, k -> new ArrayList<>()).add(entry.getKey());
                registryText.merge(path, entry.getKey() + " `" + entry.getValue() + "`\n", String::concat);
            }
        }
        try (var r = writer("resources", "mob\tregistryIds\tactions\tnativeEquips\tdeclaredEquips\treadyFx\tprojectile\tstates\tcompositeCandidate");
             var m = writer("motions", "mob\taction\tordinal\tani\tappearance\ttracks\tframes\tcheckedSamples\twrongSamples\twrongLayers\twarnings");
             var f = writer("frames", "mob\taction\tordinal\tappearance\tframe\tms\ttracks\tdraws\tactualTrackOrdinals\tdifference");
             var w = writer("warnings", "mob\taction\tordinal\tappearance\tmessage");
             var d = writer("disagreements", "mob\taction\tordinal\tappearance\tsample\tms\tlayer\tsource\tactualOrdinal\texpectedOrdinal");
             var c = writer("act-cycles", "mob\taction\tordinal\tappearance\tbodyDuration\tbodyLoop\tuserReplay\tms\tsource\tactualOrdinal\texpectedOrdinal");
             var layers = writer("constructor-layers", "mob\taction\tordinal\tappearance\tid\texpectedANI\tactualANI\tresult");
             var g = writer("geometry", "mob\taction\tordinal\tappearance\tframe\tms\tverifiedLayers\tgeometryErrors")) {
            resources = r; motions = m; frames = f; warnings = w; differences = d; cycles = c; geometry = g; constructorLayers=layers;
            for (String path : paths) if (path.endsWith(".mob")) auditResource(path);
            for (var stream : List.of(r, m, f, w, d, c, g, layers)) if (stream.checkError()) throw new IOException("Failed writing " + output);
        }
    }

    private void captureComparisons() throws Exception {
        capture("monster/new_golem/platany.mob", "move motion", 0, 300, -1, "golem");
        capture("monster/tau/tauarmy.mob", "attack motion", 0, 1030, -1, "tau");
        capture("monster/dollmaster/claymaster.mob", "attack motion", 1, 150, -1, "doll");
        capture("monster/new_golem/greatgoleml.mob", "waiting motion", 0, 0, -1, "arm");
        capture("monster/newmonsters/gbl/webcannon/webcannon.mob", "attack action", 0, 200, -1, "cannon");
        capture("monster/newmonsters/gbl/gblcolossus/gblcolossus.mob", "attack action", 3, 0, 0, "colossus");
        capture("monster/newmonsters/dragon/scasa/scasa.mob", "attack action", 6, 200, 1, "scasa");
    }

    private void capture(String path, String action, int ordinal, long ms, int selected, String outputName) throws Exception {
        if (!paths.contains(path)) return;
        String text = read(path);
        var choice = CompositionChoice.forSource(path, text).stream().filter(c -> c.tag().equals(action) && c.ordinal() == ordinal).findFirst();
        if (choice.isEmpty()) return;
        var scene = ScenePreview.actor(path, text, choice.get(), MonsterAppearance.FULL, true, this::read, images);
        var pose = scene.render(ms, false, false, ScenePreview.ArmorMode.AUTO, 0, 100, -1, selected);
        var image = new BufferedImage(600, 420, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        try {
            for (int x = 0; x < 600; x += 16) for (int y = 0; y < 420; y += 16) {
                g.setColor((x + y) / 16 % 2 == 0 ? new Color(47,49,54) : new Color(42,44,48));
                g.fillRect(x, y, 16, 16);
            }
            g.setColor(new Color(120,125,132));
            g.drawLine(294,333,306,333);
            g.drawLine(300,328,300,338);
            for (var draw : pose.draws()) draw.prepared().paint(g, 300 + draw.x(), 333 + draw.y(), 1, draw.mirrored(), draw.opacity());
        } finally { g.dispose(); }
        ImageIO.write(image, "png", output.resolve(outputName + ".png").toFile());
        try (var report = new PrintWriter(Files.newBufferedWriter(output.resolve(outputName + "-sources.txt")))) {
            report.printf("%s %s %d %dms%n", path, action, ordinal, ms);
            for (var draw : pose.draws()) {
                var layer = draw.layer();
                report.printf("%s %s IMG %d%n", layer == null ? "derived" : layer.label() + " " + layer.path() + " #" + (layer.frameIndex() + 1),
                        draw.prepared().source().img(), draw.prepared().source().requestedFrame());
            }
            for (String warning : pose.warnings()) report.println(warning);
        }
    }

    private void auditResource(String path) {
        try {
            String text = read(path);
            var ids = registryIds.getOrDefault(path, List.of());
            var choices = CompositionChoice.forSource(path, text);
            var definition = EntityScript.definition(text, EntityScript.Kind.MONSTER);
            var nativeGear = ids.isEmpty() ? List.of() : NativeEquipmentRecipes.forMonster(Collections.min(ids),true).equipment();
            var readyFx = EntityScript.preparationEffects(text);
            boolean projectiles = false;
            for (var choice : choices) if (choice.tag().equals("attack motion") && !EntityScript.projectiles(text, choice.ordinal()).isEmpty()) projectiles = true;
            boolean stages = MonsterAppearance.supportsDispatch(true, ids);
            boolean candidate = !nativeGear.isEmpty() || !definition.equipment().isEmpty() || !readyFx.isEmpty() || projectiles
                    || choices.stream().anyMatch(c -> c.reference().toLowerCase(Locale.ROOT).endsWith(".act"));
            resources.printf("%s\t%s\t%d\t%d\t%d\t%d\t%b\t%b\t%b%n", path, ids, choices.size(), nativeGear.size(),
                    definition.equipment().size(), readyFx.size(), projectiles, stages, candidate);
            for (var choice : choices) for (var stage : stages ? MonsterAppearance.values() : new MonsterAppearance[]{MonsterAppearance.FULL}) {
                try { auditMotion(path, text, choice, stage); }
                catch (Exception failure) { warn(key(path, choice, stage), failure.toString()); }
            }
        } catch (Exception failure) { warn(path + "\tCATALOG\t-1\t-", failure.toString()); }
    }

    private static String key(String path, CompositionChoice choice, MonsterAppearance stage) {
        return path + "\t" + choice.tag() + "\t" + choice.ordinal() + "\t" + stage;
    }

    private void warn(String who, String message) {
        warnings.println(who + "\t" + message.replace('\t',' ').replace('\n',' ').replace('\r',' '));
    }

    // Package-private implementation detail intentionally inspected only by this compatibility probe.
    // Paths and active frame indices are public render results; track order disambiguates reused ANI paths.
    private static Object field(Object receiver, String name) throws ReflectiveOperationException {
        Field field = receiver.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(receiver);
    }

    private static int[] delays(ResourceScript.Animation source) {
        return source.frames().stream().mapToInt(frame -> Math.max(0, frame.delay())).toArray();
    }

    private record SourceClock(String key, String path, String role, int[] times, boolean loop, int trigger, long offset) {
        int expected(long time, int selected) {
            if (trigger > 0 && selected >= 0 && selected < trigger || time < offset) return -1;
            if (!role.equals("fx") && selected >= 0 && selected < times.length) return selected;
            time -= offset;
            long duration = 0;
            for (int delay : times) duration += delay;
            if (duration > 0 && loop) time %= duration;
            for (int i = 0; i < times.length; i++) {
                time -= times[i];
                if (time < 0) return i;
            }
            return times.length - 1;
        }
    }

    private void boundaries(Set<Long> times, int[] delays, long start, long duration) {
        for (int delay : delays) {
            if (start >= duration) break;
            times.add(start);
            if (delay > 1 && start + delay - 1 < duration) times.add(start + delay - 1);
            start += delay;
        }
    }

    // Oracle for the original Chapter Two golem family, independent of the editor's constructor recipes.
    // 0x710BEB dispatches 3001 to 0x7034C0. The body is precomposed, with only PL_Light from 0x74D3F0.
    // 35 dispatches to 0x703420, whose four GD components are installed at 0x74D270.
    private static final String GOLEM_GEAR = "equipment/monster/golem/";
    private static final Map<Integer, List<String>> GOLEM_EQUIPMENT = Map.ofEntries(
            Map.entry(31, fourGolemParts("sg")), Map.entry(32, fourGolemParts("st")),
            Map.entry(35, fourGolemParts("gd")), Map.entry(33, List.of("light/cl_light.equ")),
            Map.entry(34, List.of("light/br_light.equ")), Map.entry(75,List.of("light/big_light.equ")),
            Map.entry(76,List.of("greatarm/greatarm.equ","light/great_light.equ")), Map.entry(77,List.of()),
            Map.entry(78,List.of("greatarm/greatarm.equ","light/great_light.equ")), Map.entry(50008,List.of()),
            Map.entry(3001, List.of("light/pl_light.equ"))
    );

    private static List<String> fourGolemParts(String directory) {
        return List.of("sthead", "stleftarm", "strightarm", "stleg").stream()
                .map(component -> directory + "/" + component + ".equ").toList();
    }

    private void checkConstructorLayers(String path, CompositionChoice choice, String who, ScenePreview scene) throws Exception {
        List<Integer> ids=registryIds.getOrDefault(path,List.of());
        // The legacy unregistered Platany file has no constructor and no script equipment.
        boolean unregistered=path.equals("monster/golem/platany.mob") && ids.isEmpty();
        int id=ids.size()==1?ids.get(0):-1;
        List<String> parts=unregistered?List.of():GOLEM_EQUIPMENT.get(id);
        if(parts==null)return;

        var expected=new ArrayList<String>();
        expected.add(Objects.requireNonNull(resolve(path,choice.reference()),choice.reference()));
        for(String relative : parts){
            String gear=GOLEM_GEAR+relative;
            for(var field:GameScript.fields(Objects.requireNonNull(read(gear),gear))){
                if(!field.tag().equals(choice.tag()) || field.values().size()<=choice.ordinal())continue;
                String ani=field.values().get(choice.ordinal());
                if(!ani.isEmpty())expected.add(Objects.requireNonNull(resolve(gear,ani),gear+" "+ani));
            }
        }
        var actual=new ArrayList<String>();
        for(Object track:(List<?>)field(scene,"tracks"))actual.add((String)field(track,"path"));
        Collections.sort(expected);
        Collections.sort(actual);
        checkedGolemIds.add(id);
        boolean matches=actual.equals(expected);
        if(!matches)constructorErrors++;
        constructorLayers.printf("%s\t%d\t%s\t%s\t%s%n",who,id,expected,actual,matches?"ok":"wrong");
    }

    private void auditMotion(String path, String text, CompositionChoice choice, MonsterAppearance stage) throws Exception {
        var scene = ScenePreview.actor(path, text, choice, stage, true,
                candidate -> candidate.equals(REGISTRY) ? registryText.getOrDefault(path, "") : read(candidate), images);
        String who = key(path, choice, stage);
        try { checkConstructorLayers(path,choice,who,scene); }
        catch(Exception failure){
            constructorErrors++;
            throw failure;
        }
        var timeline = scene.playbackTimeline();
        if (timeline == null) { warn(who, "NO MASTER " + choice.reference()); return; }

        var body = field(scene, "playbackTrack");
        var labels = (Map<?, ?>) field(scene, "layerLabels");
        int[] bodyDelays = delays(animation((String) field(body, "path")));
        var triggers = new LinkedHashMap<String, Integer>();
        if (choice.reference().toLowerCase(Locale.ROOT).endsWith(".act")) {
            String act = resolve(path, choice.reference());
            if (act != null) for (var part : ActionScript.motion(read(act)).parts()) {
                if (resolve(act, part.path()) != null) triggers.put(resolve(act, part.path()), part.startFrame());
            }
        }
        var points = new TreeSet<Long>();
        var clocks = new ArrayList<SourceClock>();
        for (var track : (List<?>) field(scene, "tracks")) {
            String ani = (String) field(track, "path");
            String role = track == body ? "body" : String.valueOf(labels.get(track)).startsWith("装备") ? "gear" : "fx";
            int trigger = role.equals("fx") ? triggers.getOrDefault(ani, -1) : -1;
            triggers.remove(ani);
            var source = animation(ani);
            int[] original = delays(source), expected = original.clone();
            if (role.equals("gear")) System.arraycopy(bodyDelays, 0, expected, 0, Math.min(expected.length, bodyDelays.length));
            addClock(clocks, points, field(track, "order") + ":" + ani, ani, role, expected, source.loop(), trigger, timeline);
            boundaries(points, original, 0, timeline.duration());
        }
        // Account for omitted delayed child tracks even when the old compositor never creates them.
        for (var missing : triggers.entrySet()) {
            ResourceScript.Animation source;
            try { source=animation(missing.getKey()); }
            catch(IOException emptyOrInvalid){warn(who,missing.getKey()+"："+emptyOrInvalid.getMessage());continue;}
            addClock(clocks, points, "absent:" + missing.getKey(), missing.getKey(), "fx", delays(source),
                    source.loop(), missing.getValue(), timeline);
        }

        int samples = 0, wrongSamples = 0, wrongLayers = 0;
        var messages = new TreeSet<String>();
        for (int ordinal = 0; ordinal < timeline.frameCount(); ordinal++) {
            long ms = timeline.frameStart(ordinal);
            var pose = scene.render(ms, false, false, ScenePreview.ArmorMode.OFF, 0, 100, -1, ordinal);
            messages.addAll(pose.warnings());
            int bad = compare(who, clocks, pose, ms, ordinal);
            if (bad > 0) wrongSamples++;
            samples++; wrongLayers += bad;
            checkGeometry(path,who,clocks,pose,ms,ordinal,stage);
            frames.printf("%s\t%d\t%d\t%d\t%d\t%s\t%d%n", who, ordinal + 1, ms, clocks.size(), pose.draws().size(),
                    clocks.stream().map(c -> pose.activeFrames().getOrDefault(c.key(), -1) + 1).toList(), bad);
        }
        for (long ms : points) {
            var pose = scene.render(ms, false, false, ScenePreview.ArmorMode.OFF, 0, 100, -1);
            messages.addAll(pose.warnings());
            int bad = compare(who, clocks, pose, ms, -1);
            if (bad > 0) wrongSamples++;
            samples++; wrongLayers += bad;
        }
        var children=clocks.stream().filter(clock->clock.trigger()>=0).toList();
        if(!children.isEmpty() && timeline.duration()>0) {
            boolean nativeLoop=animation((String)field(body,"path")).loop();
            var cycleTimes=new TreeSet<>(List.of(timeline.duration()-1,timeline.duration(),timeline.duration()+1,2*timeline.duration()));
            if(path.endsWith("/webcannon.mob"))cycleTimes.addAll(List.of(540L,600L));
            for(long clockTime:cycleTimes)for(boolean replay:List.of(false,true)){
                var pose=scene.render(clockTime,replay,false,ScenePreview.ArmorMode.OFF);
                long local=replay && !nativeLoop ? clockTime%timeline.duration() : clockTime;
                for(var child:children){
                    int expected=child.expected(local,-1);
                    int actual=pose.activeFrames().getOrDefault(child.key(),-1);
                    if(actual!=expected)cycleErrors++;
                    cycles.printf("%s\t%d\t%b\t%b\t%d\t%s\t%d\t%d%n",who,timeline.duration(),nativeLoop,replay,clockTime,child.path(),actual+1,expected+1);
                }
            }
        }
        for (String message : messages) warn(who, message);
        motions.printf("%s\t%s\t%d\t%s\t%s\t%d\t%d\t%d\t%d\t%d\t%d%n", path, choice.tag(), choice.ordinal(), choice.reference(),
                stage, clocks.size(), timeline.frameCount(), samples, wrongSamples, wrongLayers, messages.size());
    }

    private void checkGeometry(String path,String who,List<SourceClock> clocks,ScenePreview.Rendered pose,long time,int selected,MonsterAppearance stage) throws IOException {
        int checked=0, errors=0;
        boolean platany=registryIds.getOrDefault(path,List.of()).equals(List.of(3001));
        for(var draw:pose.draws()){
            if(draw.layer()==null)continue;
            var source=clocks.stream().filter(c->draw.layer().key().equals("track:"+c.key())).findFirst().orElse(null);
            if(source==null)continue;
            int index=source.expected(time,selected);
            if(index<0 || index!=draw.layer().frameIndex())continue;
            var original=animation(source.path());
            var frame=original.frames().get(index);
            double fraction=0;
            if(source.role().equals("fx") && frame.interpolation() && source.times()[index]>0 &&
                    (index+1<source.times().length || source.loop())){
                long local=time-source.offset();
                long duration=Arrays.stream(source.times()).asLongStream().sum();
                if(source.loop() && duration>0)local%=duration;
                for(int i=0;i<index;i++)local-=source.times()[i];
                fraction=Math.max(0,Math.min(1,local/(double)source.times()[index]));
            }
            var next=original.frames().get((index+1)%original.frames().size());
            var prepared=draw.prepared();
            double x=frame.x()+fraction*(next.x()-frame.x())+prepared.source().x();
            double y=frame.y()+fraction*(next.y()-frame.y())+prepared.source().y()+stage.verticalShift();
            double sx=frame.scaleX()+fraction*(next.scaleX()-frame.scaleX());
            double sy=frame.scaleY()+fraction*(next.scaleY()-frame.scaleY());
            if(platanyLayer(platany,source)){
                // 0x97CB44/67 multiplies IMAGE RATE and leaves the two IMAGE POS fields as authored.
                sx*=1.5;
                sy*=1.5;
            }
            double angle=frame.rotation()+fraction*(next.rotation()-frame.rotation());
            boolean wrong=prepared.source().requestedFrame()!=frame.index();
            if(platany)wrong|=!NpkResources.normalize(frame.image()).equals(NpkResources.normalize(prepared.source().img()));
            for(boolean mirror:List.of(false,true)){
                var matrix=mirror?prepared.mirroredTransform():prepared.transform();
                double a=Math.cos(angle)*sx*(mirror?-1:1), b=Math.sin(angle)*sx*(mirror?-1:1);
                double c=-Math.sin(angle)*sy,d=Math.cos(angle)*sy;
                wrong|=Math.abs(matrix.getScaleX()-a)>1e-7 || Math.abs(matrix.getShearY()-b)>1e-7
                        || Math.abs(matrix.getShearX()-c)>1e-7 || Math.abs(matrix.getScaleY()-d)>1e-7
                        || Math.abs(matrix.getTranslateX()-(a*x+c*y))>1e-7 || Math.abs(matrix.getTranslateY()-(b*x+d*y))>1e-7;
            }
            checked++;
            if(wrong)errors++;
        }
        if(platany){
            for (var clock:clocks){
                if(!platanyLayer(true,clock))continue;
                int index=clock.expected(time,selected);
                if(index<0)continue;
                var authored=animation(clock.path()).frames().get(index).combat();
                var expected=new CombatFrame(authored.damageType(),scaledBoxes(authored.hurt()),scaledBoxes(authored.attack()));
                var observed=pose.combatLayers().stream().filter(layer->layer.path().equals(clock.path())).map(CombatDebug.Layer::frame).toList();
                var required=expected.hurt().isEmpty() && expected.attack().isEmpty()?List.of():List.of(expected);
                if(!observed.equals(required))errors++;
            }
        }
        sampledFrames++;
        geometryErrors+=errors;
        geometry.printf("%s\t%d\t%d\t%d\t%d%n",who,selected+1,time,checked,errors);
    }

    private static boolean platanyLayer(boolean platany,SourceClock clock){
        return platany && (clock.role().equals("body") || clock.path().startsWith(GOLEM_GEAR+"light/pl_lightanimation/"));
    }

    private static List<CombatFrame.Box> scaledBoxes(List<CombatFrame.Box> boxes){
        return boxes.stream().map(b->new CombatFrame.Box(1.5*b.x(),1.5*b.y(),1.5*b.z(),
                1.5*b.width(),1.5*b.depth(),1.5*b.height())).toList();
    }

    private void addClock(List<SourceClock> clocks, Set<Long> points, String key, String ani, String role,
                          int[] times, boolean loop, int trigger, AnimationTimeline body) {
        long offset = trigger < 0 ? 0 : trigger < body.frameCount() ? body.frameStart(trigger) : Long.MAX_VALUE;
        clocks.add(new SourceClock(key, ani, role, times, loop, trigger, offset));
        boundaries(points, times, offset, body.duration());
    }

    private int compare(String who, List<SourceClock> clocks, ScenePreview.Rendered pose, long time, int selected) {
        int errors = 0;
        for (var clock : clocks) {
            int expected = clock.expected(time, selected), actual = pose.activeFrames().getOrDefault(clock.key(), -1);
            if (expected != actual) {
                differences.printf("%s\t%s\t%d\t%s\t%s\t%d\t%d%n", who, selected < 0 ? "play" : "frame " + (selected + 1),
                        time, clock.role(), clock.path(), actual + 1, expected + 1);
                errors++;
            }
        }
        clockErrors+=errors;
        return errors;
    }
}
