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
    private final Set<String> checkedStates=new HashSet<>();
    private final Set<String> checkedNativeEffects = new HashSet<>();
    private final Set<Integer> checkedNativeParts = new HashSet<>();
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
        boolean requireClean=Arrays.asList(args).contains("--require-clean");
        if(args.length<3 || args.length>5)throw new IllegalArgumentException("Arguments: Script.pvf ImagePacks2 output-directory [--require-clean] [--equipment-oracle=FILE]");
        try (var pvf = PvfArchive.open(Path.of(args[0]))) {
            var audit = new ChapterTwoMonsterPoseAudit(pvf, NpkResources.scan(Path.of(args[1])), Path.of(args[2]));
            for(String option:Arrays.copyOfRange(args,3,args.length)){
                if(option.startsWith("--equipment-oracle="))audit.readOracle(Path.of(option.substring("--equipment-oracle=".length())));
                else if(!option.equals("--require-clean"))throw new IllegalArgumentException(option);
            }
            audit.run();
            audit.checkIllusionMap();
            audit.checkZeroFrameLoopTargets();
            if(!audit.equipmentOracle.isEmpty())audit.verifyRegistryCoverage();
            audit.captureComparisons();
            if(requireClean)audit.requireClean();
        }
    }

    private void requireClean() {
        var missing=new TreeSet<String>();
        for(int id:NATIVE_EFFECT_IDS)for(var rule:effectsForId(id))
            if(!checkedNativeEffects.contains(rule.key(id)))missing.add(rule.key(id));
        var states=Set.of("1086/RUNE_BLUE","1086/RUNE_GOLD","50072/HEART_WOUNDED","1006/GUARDIAN_UNCLOAKED");
        boolean missingCoverage=lotusStates.size()!=LOTUS_ATTACKS.size()+2 || !checkedStates.containsAll(states)
                || !checkedNativeParts.containsAll(NATIVE_PART_IDS) || !checkedGolemIds.containsAll(GOLEM_EQUIPMENT.keySet());
        String summary="frames="+sampledFrames+", clock="+clockErrors+", cycles="+cycleErrors+", geometry="+geometryErrors
                +", constructor="+constructorErrors+", independently checked default IDs="+checkedOracle.size()
                +", Lotus states="+lotusStates.size()+", missing native FX="+missing;
        if(!checkedPhasedActors.containsAll(Set.of(251,1084,60001,60040)) || sampledFrames==0 || clockErrors!=0 || cycleErrors!=0 || geometryErrors!=0 || constructorErrors!=0
                || missingCoverage || !missing.isEmpty())throw new AssertionError(summary);
        System.out.println(summary);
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
            var available=MonsterAppearance.forMonster(true,ids);
            boolean stages=available.size()>1;
            boolean candidate = !nativeGear.isEmpty() || !definition.equipment().isEmpty() || !readyFx.isEmpty() || projectiles
                    || choices.stream().anyMatch(c -> c.reference().toLowerCase(Locale.ROOT).endsWith(".act"));
            resources.printf("%s\t%s\t%d\t%d\t%d\t%d\t%b\t%b\t%b%n", path, ids, choices.size(), nativeGear.size(),
                    definition.equipment().size(), readyFx.size(), projectiles, stages, candidate);
            for (var choice : choices) for (var stage : available) {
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

    private record SourceClock(String key, String path, String role, int[] times, boolean loop, int trigger, long offset, int endFrame, long endMillis) {
        int expected(long time, int selected) {
            if(endFrame==-2 && time>=endMillis)return -1;
            if(endFrame>=0 && (selected>=0 ? selected>=endFrame : time>=endMillis))return -1;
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


    // Independent oracle from the selected x86 constructors and their first-update callbacks.
    // Each entry lists the actual EQU resources. Tag, slot, motion and IMG selection come from the PVF.
    private static List<String> items(String directory, String... names) {
        return Arrays.stream(names).map(name -> "equipment/monster/" + directory + "/" + name + ".equ").toList();
    }

    private static List<String> nativeParts(int id) {
        return switch (id) {
            case 11 -> items("tau", "weapon01", "horn01");  // 78193D, absent int data[0]
            case 16 -> items("tau", "weapon01", "horn01", "hair01");
            case 12,908 -> items("tau", "hair-beast", "horn-beast"); // 782AF0
            case 13,50002 -> items("tau", "wrap02", "horn02");
            case 14 -> items("tau", "wrap01", "armlet01", "tattoo01", "hair02", "horn01", "weapon01");
            case 17 -> items("tau", "metacowaxe", "metacowlight");
            case 60,64,40004 -> items("goblin/skycastle/bombkagel", "face", "hair", "pants", "wrist", "belt"); // 792FD0
            case 61,65 -> items("goblin/skycastle/surikenkagel", "face", "hair", "pants", "wrist", "belt"); // 793190
            case 5,907 -> items("goblin", "hcc1", "gcc1", "weapon03", "acc1"); // 78F500
            case 42001 -> items("goblin", "hcc1", "gcc1", "morningstar", "acc1"); // 78F3C0 -> 78F980
            case 43002 -> items("goblin", "hcc1", "gcc1", "morningstar", "acc1", "galokarmor", "acc4"); // 78F700
            case 50070 -> items("goblin", "krazyivan_coat1", "krazyivan_coat2", "krazyivan_bomb", "krazyivan_bomb2", "weapon01");
            case 5006,60101 -> items("goblin", "krazyivan_coat1", "krazyivan_coat2", "krazyivan_bomb", "weapon01");
            case 1006 -> List.of(); // Default cloak is MOB-declared
            case 50072 -> items("lugaru", "heart_50up"); // 79C820 / 79C870 at <50% HP
            case 1086 -> items("crimebuffalo", "buffaloartifacterruneblack"); // 727BF0 -> 728080 (selector 0)
            default -> null;
        };
    }

    private static final Set<Integer> NATIVE_PART_IDS = Set.of(5,11,12,13,14,16,17,60,61,64,65,907,908,1086,
            5006,40004,42001,43002,50002,50070,60101);

    private static List<String> substitutedImages(ResourceScript.Animation animation,int[] variations) throws IOException {
        var result=new ArrayList<String>();
        for(var frame:animation.frames())
            result.add(NpkResources.normalize(variations==null?frame.image():NpkResources.substitute(frame.image(),variations)));
        return result;
    }


    private record ExpectedRecipe(String status,List<String> paths){}
    private final Map<Integer,ExpectedRecipe> equipmentOracle=new TreeMap<>();
    private final Set<Integer> checkedOracle=new TreeSet<>();

    private void readOracle(Path file) throws IOException {
        var lines=Files.readAllLines(file);
        if(lines.isEmpty() || !lines.get(0).startsWith("id\tstatus\tpaths"))throw new IOException("Missing oracle header in "+file);
        for(String line:lines.subList(1,lines.size())){
            String[] columns=line.split("\t",-1);
            if(columns.length<3)throw new IOException("Incomplete oracle row "+line);
            int id=Integer.parseInt(columns[0]);
            if(!Set.of("verified","uncertain","factory-unhandled").contains(columns[1]))throw new IOException("Unknown oracle status "+line);
            var parts=columns[2].isBlank()?List.<String>of():List.of(columns[2].split(";"));
            if(equipmentOracle.put(id,new ExpectedRecipe(columns[1],parts))!=null)throw new IOException("Duplicate oracle ID "+id);
        }
    }

    private void verifyRegistryCoverage() throws IOException {
        var ids=new TreeSet<Integer>();
        registryIds.values().forEach(ids::addAll);
        if(!ids.equals(equipmentOracle.keySet()))throw new IOException("The equipment oracle and this PVF registry have different IDs");
        try(var report=writer("equipment-coverage","id\tstatus\tchecked\tconstructorEquipment")){
            for(var e:equipmentOracle.entrySet()){
                boolean checked=checkedOracle.contains(e.getKey());
                if(e.getValue().status().equals("verified") && !checked)constructorErrors++;
                report.printf("%d\t%s\t%b\t%s%n",e.getKey(),e.getValue().status(),checked,e.getValue().paths());
            }
        }
    }

    private void checkEquipment(int id, String path, CompositionChoice choice, String who, ScenePreview scene, MonsterAppearance stage) throws Exception {
        var supplied=equipmentOracle.get(id);
        boolean external=supplied!=null && supplied.status().equals("verified");
        var parts=external?supplied.paths():nativeParts(id);
        if(parts==null)return;
        var labels=(Map<?,?>)field(scene,"layerLabels");
        List<String> expected=new ArrayList<>(), actual=new ArrayList<>();
        var expectedImages=new HashMap<String,List<String>>();
        var worn=new LinkedHashMap<String,String>();
        var variationBySlot=new HashMap<String,int[]>();
        var entries=new ArrayList<String>();
        for(var section:GameScript.fields(read(path)))if(section.tag().equals("equipment") && !section.values().isEmpty())
            entries.addAll(section.values().subList(1,section.values().size()));
        entries.addAll(parts);
        if(id==1086 && (stage.name().equals("RUNE_BLUE") || stage.name().equals("RUNE_GOLD"))){
            String color=stage.name().equals("RUNE_BLUE")?"blue":"gold";
            entries.add("equipment/monster/crimebuffalo/buffaloartifacterrune"+color+".equ");
        }
        if(id==50072 && stage.name().equals("HEART_WOUNDED")){
            entries.add("equipment/monster/lugaru/heart_50down.equ");
            entries.add("equipment/monster/lugaru/heart_glow_eyes.equ");
        }
        for(String entry:entries){
            String[] raw=entry.split("@",2);
            String item=GameScript.normalize(raw[0]);
            if(!item.startsWith("equipment/"))item="equipment/"+item;
            if(!paths.contains(item)){warn(who,"MOB/EQU 引用未收录："+item);continue;}
            var fields=GameScript.fields(read(item));
            String slot=GameScript.flag(GameScript.value(fields,"equipment type"));
            int[] variation={0,0};
            if(raw.length==2)variation=Arrays.stream(raw[1].split(",")).mapToInt(Integer::parseInt).toArray();
            else if(!external && item.contains("/krazyivan_")){
                variation[0]=item.endsWith("_coat2.equ")?1:item.endsWith("_bomb.equ")?2:item.endsWith("_bomb2.equ")?3:0;
                variation[1]=id==50070?1:0; // 78D9EE and 78DB1C
            } else {
                var selected=GameScript.values(fields,"variation");
                for(int i=0;i<Math.min(selected.size(),2);i++)variation[i]=Integer.parseInt(selected.get(i));
            }
            String key=slot.isEmpty()?item:slot;
            worn.put(key,item);
            variationBySlot.put(key,variation);
        }
        if(Set.of(700,701,702,704,705,50063,60108).contains(id) && worn.keySet().containsAll(Set.of("hat avatar","hair avatar","wrist","shoes")))
            worn.keySet().removeIf(stage::removed);
        if(id==1006 && stage.name().equals("GUARDIAN_UNCLOAKED"))worn.remove("breast avatar"); // 722E15, equipment slot 6
        var hidden=new HashSet<Integer>();
        for(String item:worn.values())for(String layer:GameScript.values(GameScript.fields(read(item)),"hide layer"))
            hidden.add(Integer.parseInt(layer));
        String tag=choice.tag().equals("ready action")?"attack motion":choice.tag();
        for(var entry:worn.entrySet()){
            String item=entry.getValue(), keySlot=entry.getKey();
            String slot=keySlot.equals(item)?"":keySlot;
            var fields=GameScript.fields(read(item));
            int[] variation=variationBySlot.get(keySlot);
            int layer=0;
            for(var f:fields){
                if(f.tag().equals("layer"))layer=Integer.parseInt(f.first());
                if(hidden.contains(layer) || !f.tag().equals(tag) || f.values().size()<=choice.ordinal())continue;
                String ref=f.values().get(choice.ordinal());
                if(ref.isEmpty())continue;
                String source=resolve(item,ref);
                if(source==null){
                    warn(who, "EQU 引用的 ANI 未收录："+item+" "+ref);
                    continue;
                }
                String key=slot+" | "+source;
                expected.add(key);
                expectedImages.put(key,substitutedImages(animation(source),variation));
            }
        }
        boolean imagesMatch=true;
        for(Object track:(List<?>)field(scene,"tracks")){
            String label=String.valueOf(labels.get(track));
            if(!label.startsWith("装备"))continue;
            String key=label.replaceFirst("^装备(?: · )?","")+" | "+field(track,"path");
            actual.add(key);
            if(expectedImages.containsKey(key))
                imagesMatch &= expectedImages.get(key).equals(substitutedImages((ResourceScript.Animation)field(track,"animation"),null));
        }
        Collections.sort(actual);
        Collections.sort(expected);
        boolean match=expected.equals(actual) && imagesMatch;
        if(!match)constructorErrors++;
        if(match && (!expected.isEmpty() || id==1006 && stage.name().equals("GUARDIAN_UNCLOAKED")))checkedStates.add(id+"/"+stage.name());
        if(external)checkedOracle.add(id);
        if(NATIVE_PART_IDS.contains(id))checkedNativeParts.add(id);
        constructorLayers.printf("%s\t%d\t%s\t%s\t%s%n",who,id,expected,actual,
                match?"ok":imagesMatch?"wrong equipment":"wrong IMG");
    }


    private record BoundMotion(int etc,int attackOrdinal,int priority,int x,int y,int endFrame,String reference) {
        BoundMotion(int etc,int attackOrdinal,int priority,int x,int y,int endFrame){this(etc,attackOrdinal,priority,x,y,endFrame,null);}
        BoundMotion(String reference,int attackOrdinal,int priority,int x,int y){this(-1,attackOrdinal,priority,x,y,-1,reference);}
        BoundMotion(int etc,int attackOrdinal,int priority) { this(etc,attackOrdinal,priority,0,0,-1); }
        boolean applies(CompositionChoice motion){
            if(attackOrdinal==-3)return motion.tag().equals("waiting motion");
            if(attackOrdinal==-4)return motion.tag().equals("damage motion 1");
            return attackOrdinal==-1 ? !motion.tag().equals("etc motion") : motion.tag().equals("attack motion") && motion.ordinal()==attackOrdinal;}
        String key(int id){return id+"/"+attackOrdinal+"/"+(reference==null?etc:reference);}
    }
    private static final Set<Integer> NATIVE_EFFECT_IDS=Set.of(17,31,32,34,60,61,64,65,84,411,421,1050,1051,
            1073,1074,1075,1076,1092,3000,40004,50008,50077,50509,55006,603,55017,60009,60115,604,60020,1032,1052,1011,60116,1089,50,60110,71,50007,55023,270,41005,42004,271,272,273,40,1093,60024,750,751,752,55021,900,1034,401,402,404,3017,50034,53,711,50068,904,60002,60013,60014,60004,60018);

    private static List<BoundMotion> cannon(int x,int y,int gate,int... attacks){
        var result=new ArrayList<BoundMotion>();
        for(int attack:attacks){
            result.add(new BoundMotion(0,attack,100,0,0,gate));
            result.add(new BoundMotion(1,attack,200,x,y,gate));
        }
        return result;
    }

    private static List<BoundMotion> effectsForId(int id){
        return switch(id){
            case 53 -> List.of(new BoundMotion(0,1,100),new BoundMotion(0,2,100)); // 74820F / 74821F
            case 711 -> List.of(new BoundMotion(1,3,1)); // 7527EF, v+E4 idle image anchor
            case 50068 -> List.of(new BoundMotion(5,2,1));
            case 904 -> List.of(new BoundMotion(3,0,1),new BoundMotion(4,0,2),new BoundMotion(5,1,2),new BoundMotion(7,5,1,30,-85,-1));
            case 60002,60013,60014 -> List.of(new BoundMotion(0,0,1000)); // 717BCE..717C1E, robot type 0..2
            case 60004 -> List.of(new BoundMotion(1,-3,-1,0,-60,-1),new BoundMotion(2,0,-1,0,-60,-1),new BoundMotion(3,-4,-1,0,-60,-1));
            case 60018 -> List.of(new BoundMotion(9,-3,-1),new BoundMotion(14,0,-1),new BoundMotion(14,1,-1));
            case 17 -> List.of(new BoundMotion(1,2,100)); // 786FC3
            case 31 -> List.of(new BoundMotion(0,1,1000,-40,-140,3)); // 74A4A1
            case 32 -> List.of(new BoundMotion(0,1,1000,85,-55,3));  // 74A579
            case 34 -> List.of(new BoundMotion(0,1,1000,-40,-140,-1));
            case 50008 -> List.of(new BoundMotion(0,1,1000,-40,-140,3),new BoundMotion(0,3,1000,-40,-140,-1));
            case 50077,50509 -> List.of(new BoundMotion(6,4,1,0,-65,-1),new BoundMotion(7,4,1,0,-65,-1),new BoundMotion(8,5,1)); // 73E9A0
            case 84 -> List.of(new BoundMotion(1,0,20),new BoundMotion(2,0,30)); // 75C615 and 75C63C
            case 60,61,64,65,40004 -> List.of(new BoundMotion(0,0,100,0,0,3)); // 79184B, 791AF5
            case 603,55017,60009,60115 -> List.of(new BoundMotion(3,1,100)); // 7705C7
            case 604,60020 -> List.of(new BoundMotion(0,1,1)); // 76D061
            case 1032 -> List.of(new BoundMotion(0,1,100,0,0,3)); // 7AEB10
            case 1052 -> List.of(new BoundMotion(1,3,1),new BoundMotion(2,3,2)); // 7B11DC, 7B1203
            case 1011,60116,1089 -> List.of(new BoundMotion(0,-1,-100)); // 72A043 and 727613
            case 402 -> List.of(new BoundMotion(4,2,100,0,0,3),new BoundMotion(5,3,100,0,0,9)); // 72E374 / 72D328
            case 401,404,3017 -> List.of(new BoundMotion(3,0,100,0,0,3),new BoundMotion(4,1,100,0,0,9));
            case 50034 -> List.of(new BoundMotion(3,0,100),new BoundMotion(4,1,100));
            case 750,751,752,55021 -> List.of(new BoundMotion(5,0,1),new BoundMotion(1,1,1),
                    new BoundMotion(1,2,1),new BoundMotion(1,3,1));
            case 900 -> List.of(new BoundMotion(0,6,100,0,0,2));
            case 1034 -> List.of(new BoundMotion(0,-3,1050)); // full HP, waiting motion
            case 40 -> List.of(new BoundMotion(6,2,100),new BoundMotion(7,2,100));
            case 1093 -> List.of(new BoundMotion(1,0,100)); // 7B4F02
            case 60024 -> List.of(new BoundMotion("Animation/Slash/Slash1-1.ani",0,1,0,0),
                    new BoundMotion("Animation/Slash/Slash1-2.ani",0,2,-8,-72),
                    new BoundMotion("Animation/Slash/slash2-1.ani",1,1,0,0),
                    new BoundMotion("Animation/Slash/slash2-2.ani",1,2,-5,-58),
                    new BoundMotion("Animation/Slash/slash2-3.ani",1,3,0,0),
                    new BoundMotion("Animation/Slash/slash3-1.ani",2,1,0,0),
                    new BoundMotion("Animation/Slash/slash3-2.ani",2,2,-9,-62));
            case 50,60110 -> List.of(new BoundMotion(8,1,100));
            case 71,50007,55023 -> List.of(new BoundMotion(4,1,100),new BoundMotion(5,1,100),new BoundMotion(3,3,200)); // 74473C
            case 270,41005,42004 -> cannon(33,-62,-1,0,1);
            case 271 -> cannon(76,-41,-1,0);
            case 272 -> cannon(0,0,-1,0,2);
            case 273 -> cannon(0,0,2,3,4); // 775F37
            case 411 -> List.of(new BoundMotion(5,3,1)); // 73E50A
            case 421,1092 -> List.of(new BoundMotion(1,0,1000)); // 736570
            case 1073,1074,1075,1076,55006 -> List.of(new BoundMotion(0,0,100)); // 7B5BB1
            case 3000 -> List.of(new BoundMotion(4,2,100),new BoundMotion(5,2,100),new BoundMotion(3,2,100)); // 74E3EB..74E439
            case 1050 -> List.of(new BoundMotion(0,2,100),new BoundMotion(1,4,100),new BoundMotion(2,4,-1),new BoundMotion(3,4,200)); // 7B1630
            case 1051 -> List.of(new BoundMotion(2,2,100),new BoundMotion(1,3,100),new BoundMotion(3,4,100)); // 7B18B8
            default -> List.of();
        };
    }

    // Back-to-front ETC indices read from the 765680 lair constructor and 763460/7641D0 state paths.
    // -1 denotes the actor body; each row contains the final composition after detach/replace.
    private static final List<List<Integer>> LOTUS_ATTACKS=List.of(
            List.of(32,24,0,1,2,3,4,11,-1,12,13), List.of(28,20,0,1,2,3,4,11,-1,12,13),
            List.of(10,0,1,2,3,4,33,25,-1,12,13), List.of(10,0,1,2,3,4,29,21,-1,12,13),
            List.of(10,0,1,2,3,4,11,-1,34,26,13), List.of(10,0,1,2,3,4,11,-1,30,22,13),
            List.of(10,0,1,2,3,4,11,-1,12,35,27), List.of(10,0,1,2,3,4,11,-1,12,31,23),
            List.of(0,1,2,3,4,-1), List.of(32,0,1,2,3,4,33,-1,34,35),
            List.of(10,0,1,2,18,3,4,11,-1,12,13), List.of(10,0,1,2,19,3,4,11,-1,12,13),
            List.of(0,1,2,3,4,-1), List.of(0,1,2,3,4,-1), List.of(0,1,2,3,4,-1), List.of(0,1,2,3,4,-1),
            List.of(0,1,2,17,3,4,-1,16));
    private final Set<Integer> lotusStates=new HashSet<>();

    private List<BoundMotion> lotus(CompositionChoice choice){
        List<Integer> selected;
        if(choice.tag().equals("etc motion"))selected=List.of(-1);
        else if(choice.tag().equals("down motion")){selected=List.of(5,6,7,8,9,-1,15);lotusStates.add(-2);}
        else if(choice.tag().equals("attack motion")){selected=LOTUS_ATTACKS.get(choice.ordinal());lotusStates.add(choice.ordinal());}
        else{selected=List.of(10,0,1,2,3,4,11,-1,12,13);lotusStates.add(-1);}
        var result=new ArrayList<BoundMotion>();
        int anchor=selected.indexOf(-1);
        for(int i=0;i<selected.size();i++)if(selected.get(i)>=0)result.add(new BoundMotion(selected.get(i),-1,i-anchor));
        return result;
    }

    private record OrderedLayer(int rank,String name){}
    private void checkThrownSprite(ScenePreview scene,String who,int id,String ani,BoundMotion rule)throws IOException{
        var body=scene.playbackTimeline();
        if(body==null)return;
        var source=animation(ani);
        int[] times=delays(source);
        long duration=Arrays.stream(times).asLongStream().sum();
        long release=rule.endFrame()>=0 && rule.endFrame()<body.frameCount()?body.frameStart(rule.endFrame()):Long.MAX_VALUE;
        var boundaries=new TreeSet<Long>(List.of(0L,599L,600L,601L));
        long instant=0;
        for(int delay:times){instant+=delay;if(instant>0){boundaries.add(instant-1);boundaries.add(instant);}}
        if(release<Long.MAX_VALUE){if(release>0)boundaries.add(release-1);boundaries.add(release);}
        for(long t:boundaries){
            if(t>=body.duration())continue;
            long local=source.loop() && duration>0?t%duration:t;
            int frame=0;
            while(frame+1<times.length && local>=times[frame])local-=times[frame++];
            boolean active=t<release;
            boolean visible=active && !source.frames().get(frame).image().isEmpty();
            var pose=scene.render(t,false,false,ScenePreview.ArmorMode.OFF);
            boolean observedActive=pose.activeFrames().entrySet().stream().anyMatch(e->e.getKey().endsWith(":"+ani) && e.getValue()>=0);
            boolean observedVisible=pose.draws().stream().anyMatch(d->d.layer()!=null && d.layer().path().equals(ani));
            boolean ok=active==observedActive && visible==observedVisible;
            if(!ok)constructorErrors++;
            constructorLayers.printf("%s\t%d\t%s at %dms active=%b visible=%b\tactive=%b visible=%b\t%s%n",
                    who,id,ani,t,active,visible,observedActive,observedVisible,ok?"ok":"wrong throw");
        }
    }

    private Map<String,Integer> checkBoundMotions(int id,String path,String text,CompositionChoice choice,String who,ScenePreview scene) throws Exception {
        var endFrames=new HashMap<String,Integer>();
        var rules=id==3002?lotus(choice):effectsForId(id);
        // Three registrations share the native handler, but have empty/MOB-absent effect slots.
        boolean emptySlots=Set.of(70,72,50005,60015,60016,60017).contains(id) && choice.tag().equals("attack motion");
        if(id!=3002 && !emptySlots && rules.isEmpty())return endFrames;
        var etc=GameScript.values(GameScript.fields(text),"etc motion");
        var watched=new HashSet<String>();
        if(id==3002)for(String ref:etc){var ani=resolve(path,ref);if(ani!=null)watched.add(ani); }
        var expected=new ArrayList<OrderedLayer>();
        var body=((Map<?,?>)field(scene,"bodies")).get(0);
        if(body!=null)expected.add(new OrderedLayer(0,"body"));
        for(var rule:rules){
            String reference=rule.reference()==null?etc.get(rule.etc()):rule.reference();
            String ani=resolve(path,reference);
            if(ani==null){
                if(rule.applies(choice)){
                    boolean bodyMissing=resolve(path,choice.reference())==null && body==null;
                    boolean reported=bodyMissing || ((Set<?>)field(scene,"warnings")).stream().anyMatch(w -> w.toString().contains("动作特效 "+reference));
                    constructorLayers.printf("%s\t%d\t%s\t%s\t%s%n",who,id,reference,bodyMissing?"身体和附件 ANI 均缺档":"缺少附件 ANI",reported?"missing source":"missing warning");
                    if(reported)checkedNativeEffects.add(rule.key(id));
                    else constructorErrors++;
                }
                continue;
            }
            watched.add(ani);
            if(!rule.applies(choice))continue;
            int y=rule.y();
            if(id==711 || id==50068){
                String idle=resolve(path,GameScript.values(GameScript.fields(text),"waiting motion").get(0));
                var frame=animation(Objects.requireNonNull(idle)).frames().get(0);
                // 48CCC3 -> 978EFD / 978F47, then NEG at 7527D9 (Hammer King).
                y=(int)((frame.y()+images.sprite(frame.image(),frame.index()).y())*frame.scaleY());
            }
            expected.add(new OrderedLayer(rule.priority(),ani+" @"+rule.x()+","+y));
            if(id==60024 || id==1051)endFrames.put(ani,-2); // remove-on-end flag; time derives from the ANI
            else if(rule.endFrame()>=0)endFrames.put(ani,rule.endFrame());
            checkedNativeEffects.add(rule.key(id));
            if(Set.of(401,402,404,3017,50034).contains(id))checkThrownSprite(scene,who,id,ani,rule);
        }
        var labels=(Map<?,?>)field(scene,"layerLabels");
        var actual=new ArrayList<OrderedLayer>();
        for(var track:(List<?>)field(scene,"tracks")){
            String source=(String)field(track,"path");
            int order=(int)field(track,"order");
            if(track==body)actual.add(new OrderedLayer(order,"body"));
            else if("特效".equals(labels.get(track)) && (emptySlots || watched.contains(source))){
                int x=((Number)field(track,"x")).intValue(), y=((Number)field(track,"y")).intValue();
                actual.add(new OrderedLayer(order,source+" @"+x+","+y));
            }
        }
        var wanted=expected.stream().sorted(Comparator.comparingInt(OrderedLayer::rank)).map(OrderedLayer::name).toList();
        var observed=actual.stream().sorted(Comparator.comparingInt(OrderedLayer::rank)).map(OrderedLayer::name).toList();
        boolean ok=wanted.equals(observed);
        if(!ok)constructorErrors++;
        constructorLayers.printf("%s\t%d\t%s\t%s\t%s%n",who,id,wanted,observed,ok?"ok":"wrong FX");
        return endFrames;
    }

    private static double sourceScale(int id, SourceClock clock) {
        if(clock.role().equals("fx"))return 1;
        if(id==3001)return platanyLayer(true,clock)?1.5:1;
        return switch(id) {
            case 11,14 -> 0.8;
            case 16 -> 0.4; // 78193D, real MOB int data[0]=40
            case 12,908,17 -> 1.55; // 782AF0, 787FED (MOB int data[13]=155)
            case 13,50002 -> 0.95;
            case 53,251 -> clock.role().equals("body")?1.5:1; // Selion constructor / StarFishKing 774824 -> 772992
            case 1083 -> clock.role().equals("body")?0.8:1; // 732254, int data[0]
            case 1085 -> clock.role().equals("body")?1.5:1; // 734B91, int data[4]
            case 1030 -> 1.3; // 7AA826/84D
            case 42001 -> 1.1;
            case 43002 -> 1.2;
            default -> 1;
        };
    }

    private void checkConstructorLayers(String path, CompositionChoice choice, String who, ScenePreview scene, MonsterAppearance stage) throws Exception {
        List<Integer> ids=registryIds.getOrDefault(path,List.of());
        // The legacy unregistered Platany file has no constructor and no script equipment.
        boolean unregistered=path.equals("monster/golem/platany.mob") && ids.isEmpty();
        int id=ids.size()==1?ids.get(0):-1;
        checkEquipment(id,path,choice,who,scene,stage);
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
        var labels=(Map<?,?>)field(scene,"layerLabels");
        for(Object track:(List<?>)field(scene,"tracks"))
            if(!"特效".equals(labels.get(track)))actual.add((String)field(track,"path"));
        Collections.sort(expected);
        Collections.sort(actual);
        checkedGolemIds.add(id);
        boolean matches=actual.equals(expected);
        if(!matches)constructorErrors++;
        constructorLayers.printf("%s\t%d\t%s\t%s\t%s%n",who,id,expected,actual,matches?"ok":"wrong");
    }

    private record NativeFrame(String ani,int ordinal,long start,int delay){}
    private final Set<Integer> checkedPhasedActors=new HashSet<>();
    private record EffectPhase(int start,int end,String ani){}
    private record PhaseAction(String report,int end,List<EffectPhase> effects,double scale,List<NativeFrame> frames){}

    private void appendNativeFrames(List<NativeFrame> result,String ani,int phaseStart,int phaseEnd) throws IOException {
        var source=animation(ani);
        if(source.frames().stream().mapToInt(ResourceScript.Frame::delay).sum()<=0)
            throw new IOException("无可用的阶段 ANI "+ani);
        for(int time=phaseStart;time<phaseEnd;){
            for(int i=0;i<source.frames().size();i++){
                if(time>=phaseEnd)return;
                int duration=Math.min(source.frames().get(i).delay(),phaseEnd-time);
                result.add(new NativeFrame(ani,i,time,duration));
                time+=duration;
            }
        }
    }

    private PhaseAction phaseAction(int id,String path,String text,CompositionChoice choice)throws IOException {
        var etc=GameScript.values(GameScript.fields(text),"etc motion");
        var sequence=new ArrayList<NativeFrame>();
        if(id==251){
            // 775591 and 775639 switch the body after 2000ms and request exit 10000ms later.
            appendNativeFrames(sequence,Objects.requireNonNull(resolve(path,choice.reference())),0,2000);
            appendNativeFrames(sequence,Objects.requireNonNull(resolve(path,etc.get(5))),2000,12000);
            return new PhaseAction("starfish-phases",12000,List.of(new EffectPhase(0,2000,Objects.requireNonNull(resolve(path,etc.get(4))))),1.5,sequence);
        }
        if(id==60001 || id==60040){
            // 71CEA4/71CEE8 replace the creation pair with the two looping, stable animations.
            String creation=Objects.requireNonNull(resolve(path,choice.reference()));
            String stable=Objects.requireNonNull(resolve(path,etc.get(1)));
            int split=Arrays.stream(delays(animation(creation))).sum();
            int end=split+Arrays.stream(delays(animation(stable))).sum();
            appendNativeFrames(sequence,creation,0,split);
            appendNativeFrames(sequence,stable,split,end);
            return new PhaseAction("illusion-"+id+"-phases",end,List.of(
                    new EffectPhase(0,split,Objects.requireNonNull(resolve(path,etc.get(0)))),
                    new EffectPhase(split,end,Objects.requireNonNull(resolve(path,etc.get(2))))),1,sequence);
        }
        // 7331C9 -> state 19; 732408 at SpineOut end -> state 20; 732675 -> state 21.
        String out=Objects.requireNonNull(resolve(path,etc.get(5))), spin=Objects.requireNonNull(resolve(path,etc.get(6))),
                close=Objects.requireNonNull(resolve(path,etc.get(7)));
        int start=Arrays.stream(delays(animation(out))).sum(), spinMs=Integer.parseInt(GameScript.values(GameScript.fields(text),"int data").get(0));
        int stop=start+spinMs,end=stop+Arrays.stream(delays(animation(close))).sum();
        appendNativeFrames(sequence,out,0,start);
        appendNativeFrames(sequence,spin,start,stop);
        appendNativeFrames(sequence,close,stop,end);
        return new PhaseAction("nugol-phases",end,List.of(new EffectPhase(start,stop,Objects.requireNonNull(resolve(path,etc.get(12))))),1,sequence);
    }

    private record PhaseSample(List<String> actual,int clockErrors,int geometryErrors){}
    private PhaseSample phaseSample(ScenePreview scene,ScenePreview.Rendered pose,List<NativeFrame> sequence,int global,
                                  long phaseTime,long effectTime,boolean pin,PhaseAction action,boolean verifyInterpolation)throws IOException {
        var expected=sequence.get(global);
        var currentEffect=action.effects().stream().filter(e->phaseTime>=e.start() && phaseTime<e.end()).findFirst();
        boolean hasEffect=currentEffect.isPresent();
        var draws=pose.draws();
        var actual=new ArrayList<String>();
        for(var draw:draws)actual.add(draw.layer()==null?"?":draw.layer().path()+" #"+draw.layer().frameIndex());
        int clock=scene.playbackFrame(pose)==global && draws.size()==(hasEffect?2:1)?0:1;
        int geom=0;
        for(int i=0;i<(hasEffect?2:1);i++){
            String path=i==0?expected.ani():currentEffect.orElseThrow().ani();
            var src=animation(path);
            long elapsed;
            int ordinal;
            if(i==0){ordinal=expected.ordinal(); elapsed=phaseTime-expected.start();}
            else{
                elapsed=effectTime-currentEffect.orElseThrow().start();
                int[] delays=delays(src);
                long length=Arrays.stream(delays).asLongStream().sum();
                if(src.loop() && length>0)elapsed%=length;
                ordinal=0;
                while(ordinal+1<delays.length && elapsed>=delays[ordinal])elapsed-=delays[ordinal++];
            }
            if(i>=draws.size())continue;
            var draw=draws.get(i);
            var layer=draw.layer();
            if(layer==null || !layer.path().equals(path) || layer.frameIndex()!=ordinal){
                clock++;
                continue;
            }
            var frame=src.frames().get(ordinal);
            double scale=i==0?action.scale():1; // 774824 self-entry resizes the body; 77532F attaches an independent effect
            int period=frame.delay();
            double angle=frame.rotation();
            if((!pin || i==1) && frame.interpolation() && period>0 && (src.loop() || ordinal+1<src.frames().size())){
                double fraction=Math.max(0,Math.min(1,elapsed/(double)period));
                angle+=fraction*(src.frames().get((ordinal+1)%src.frames().size()).rotation()-angle);
            }
            var prepared=draw.prepared();
            boolean wrong=prepared.source().requestedFrame()!=frame.index() || draw.x()!=0 || draw.y()!=0
                    || !NpkResources.normalize(frame.image()).equals(NpkResources.normalize(prepared.source().img()));
            if(verifyInterpolation){
                double a=Math.cos(angle)*frame.scaleX()*scale,b=Math.sin(angle)*frame.scaleX()*scale;
                double c=-Math.sin(angle)*frame.scaleY()*scale,d=Math.cos(angle)*frame.scaleY()*scale;
                double x=frame.x()+prepared.source().x(),y=frame.y()+prepared.source().y();
                var matrix=prepared.transform();
                wrong|=Math.abs(matrix.getScaleX()-a)>1e-7 || Math.abs(matrix.getShearY()-b)>1e-7
                        || Math.abs(matrix.getShearX()-c)>1e-7 || Math.abs(matrix.getScaleY()-d)>1e-7
                        || Math.abs(matrix.getTranslateX()-(a*x+c*y))>1e-7 || Math.abs(matrix.getTranslateY()-(b*x+d*y))>1e-7;
            }
            if(i==0){
                var combat=frame.combat();
                var boxes=new CombatFrame(combat.damageType(),scaledBoxes(combat.hurt(),scale),scaledBoxes(combat.attack(),scale));
                var observed=pose.combatLayers().stream().filter(l -> l.path().equals(path)).map(CombatDebug.Layer::frame).toList();
                wrong|=!observed.equals(combat.hurt().isEmpty() && combat.attack().isEmpty()?List.of():List.of(boxes));
            }
            if(wrong)geom++;
        }
        return new PhaseSample(actual,clock,geom);
    }

    private void phasedMotion(int id,String path,String text,CompositionChoice choice,MonsterAppearance stage,String who,ScenePreview scene) throws IOException {
        var plan=phaseAction(id,path,text,choice);
        var sequence=plan.frames();
        var timeline=scene.playbackTimeline();
        try(var report=writer(plan.report(),"sample\tloop\tms\tglobalOrdinal\tbodyANI\tsourceOrdinal\tobserved\tclockErrors\tgeometryErrors")){
            if(timeline==null || timeline.duration()!=plan.end() || timeline.frameCount()!=sequence.size()){
                constructorErrors++;
                report.println("timeline mismatch; expected "+plan.end()+"ms / "+sequence.size()+", actual "+
                        (timeline==null?"none":timeline.duration()+"ms / "+timeline.frameCount()));
                return;
            }
            int samples=0,wrongSamples=0,wrongLayers=0;
            var points=new TreeSet<Long>(List.of(0L,1L,139L,140L,149L,150L,1950L,1999L,2000L,2001L,2139L,2140L,
                    11939L,11940L,11999L,12000L,12001L,13999L,14000L,23999L,24000L));
            for(var effect:plan.effects())for(long edge:List.of((long)effect.start(),(long)effect.end(),(long)plan.end(),(long)plan.end()+effect.start())){
                if(edge>0)points.add(edge-1);
                points.add(edge);
                points.add(edge+1);
            }
            for(int i=0;i<sequence.size();i++){
                var s=sequence.get(i);
                boolean boundary=timeline.frameStart(i)==s.start() && timeline.frame(i).delay()==s.delay();
                if(!boundary)clockErrors++;
                var pose=scene.render(s.start(),false,false,ScenePreview.ArmorMode.OFF,0,100,-1,i);
                var result=phaseSample(scene,pose,sequence,i,s.start(),s.start(),true,plan,true);
                int errors=result.clockErrors()+(boundary?0:1);
                clockErrors+=result.clockErrors();
                geometryErrors+=result.geometryErrors();
                if(errors>0)wrongSamples++;
                wrongLayers+=errors;
                samples++;sampledFrames++;
                report.printf("pin\tfalse\t%d\t%d\t%s\t%d\t%s\t%d\t%d%n",s.start(),i,s.ani(),s.ordinal(),result.actual(),errors,result.geometryErrors());
                frames.printf("%s\t%d\t%d\t%d\t%d\t%s\t%d%n",who,i+1,s.start(),result.actual().size(),pose.draws().size(),result.actual(),errors);
                geometry.printf("%s\t%d\t%d\t%d\t%d%n",who,i+1,s.start(),pose.draws().size(),result.geometryErrors());
                points.add(s.start());
                if(s.delay()>0)points.add(s.start()+s.delay()-1);
            }
            for(long time:points)for(boolean loop:List.of(false,true)){
                boolean stableLoop=(id==60001 || id==60040) && loop && time>=plan.effects().get(1).start();
                int stableStart=stableLoop?plan.effects().get(1).start():0;
                long local=loop?stableStart+(time-stableStart)%(plan.end()-stableStart):Math.min(time,plan.end()-1);
                long effectTime=stableLoop?time:local;
                if((id==60001 || id==60040) && !loop && time>=plan.end())
                    effectTime=sequence.get(sequence.size()-1).start();
                int global=0;
                while(global+1<sequence.size() && sequence.get(global+1).start()<=local)global++;
                var pose=scene.render(time,loop,false,ScenePreview.ArmorMode.OFF,0,100,-1);
                var s=sequence.get(global);
                var result=phaseSample(scene,pose,sequence,global,local,effectTime,false,plan,time<plan.end()||loop);
                clockErrors+=result.clockErrors(); geometryErrors+=result.geometryErrors();
                if(result.clockErrors()>0)wrongSamples++;
                wrongLayers+=result.clockErrors();samples++;
                report.printf("play\t%b\t%d\t%d\t%s\t%d\t%s\t%d\t%d%n",loop,time,global,s.ani(),s.ordinal(),result.actual(),result.clockErrors(),result.geometryErrors());
            }
            motions.printf("%s\t%s\t%d\t%s\t%s\t%d\t%d\t%d\t%d\t%d\t%d%n",path,choice.tag(),choice.ordinal(),choice.reference(),stage,
                    (int)sequence.stream().map(NativeFrame::ani).distinct().count()+plan.effects().size(),sequence.size(),samples,wrongSamples,wrongLayers,0);
            checkedPhasedActors.add(id);
        }
    }

    private static double[] transforms(ResourceScript.Frame frame){
        return new double[]{frame.x(),frame.y(),frame.scaleX(),frame.scaleY(),frame.rotation(),frame.r(),frame.g(),frame.b(),frame.a()};
    }

    private void checkZeroFrameLoopTargets() throws IOException {
        // Retail sample, first positive-duration pose differs from the raw first pose. Check the entire archive.
        var firstDelay=java.util.regex.Pattern.compile("(?i)\\[DELAY\\][ \\t]*([0-9]+)");
        var frameHeader=java.util.regex.Pattern.compile("(?i)\\[FRAME\\s*[0-9]+\\]");
        var interpolate=java.util.regex.Pattern.compile("(?i)\\[INTERPOLATION\\][ \\t]*1\\b");
        int cases=0;
        try(var report=writer("zero-frame-loop-targets","ani\tforceLoop\tms\tlastOrdinal\texpectedTargetOrdinal\texpectedTransform\tactualTransform\tresult")){
            for(String path:paths){
                if(!path.endsWith(".ani"))continue;
                var script=new String(pvf.readBytes(path),java.nio.charset.StandardCharsets.ISO_8859_1);
                var delay=firstDelay.matcher(script);
                if(!delay.find() || !delay.group(1).equals("0"))continue;
                var headers=frameHeader.matcher(script);
                int lastHeader=-1;
                while(headers.find())lastHeader=headers.end();
                if(lastHeader<0 || !interpolate.matcher(script.substring(lastHeader)).find())continue;
                ResourceScript.Animation ani;
                try {ani=ResourceScript.animation(script);}
                catch(IOException invalid){throw new IOException("实物 ANI 无法校验 "+path,invalid);}
                if(ani.frames().size()<2)continue;
                var first=ani.frames().get(0);
                var last=ani.frames().get(ani.frames().size()-1);
                if(first.delay()!=0 || !last.interpolation() || last.delay()<2)continue;
                var visible=ani.frames().stream().filter(f->f.delay()>0).findFirst();
                if(visible.isEmpty() || Arrays.equals(transforms(first),transforms(visible.get())))continue;
                cases++;
                var actualTimeline=new AnimationTimeline(ani);
                long length=Arrays.stream(delays(ani)).asLongStream().sum();
                long start=length-last.delay();
                for(boolean force:List.of(false,true))for(long time:List.of(start+last.delay()/2,length-1)){
                    var actual=transforms(actualTimeline.sample(time,force));
                    var expected=transforms(last);
                    var toward=transforms(first);
                    double fraction=(ani.loop() || force)?(time-start)/(double)last.delay():0;
                    for(int i=0;i<expected.length;i++){
                        expected[i]+=fraction*(toward[i]-expected[i]);
                        if(i>=5)expected[i]=(int)expected[i];
                    }
                    boolean ok=true;
                    for(int i=0;i<actual.length;i++)if(Math.abs(actual[i]-expected[i])>1e-7)ok=false;
                    if(!ok)geometryErrors++;
                    report.printf("%s\t%b\t%d\t%d\t%d\t%s\t%s\t%s%n",path,force,time,ani.frames().size()-1,0,
                            Arrays.toString(expected),Arrays.toString(actual),ok?"ok":"wrong loop interpolation");
                }
            }
        }
        if(cases==0)throw new IOException("找不到可验证零时长首帧回环插值的 ANI");
    }

    private static int atTime(int[] duration,long time,boolean loop){
        long sum=Arrays.stream(duration).asLongStream().sum();
        if(loop && sum>0)time%=sum;
        int i=0;
        while(i+1<duration.length && time>=duration[i])time-=duration[i++];
        return i;
    }

    private void checkIllusionMap()throws Exception{
        String map="map/amon/e1602.map";
        // The retail MAPs never place these skill summons directly. Add two in memory to exercise the real MAP entry.
        String placed=Objects.requireNonNull(read(map))+"\n[monster]\n60001 1 0 111 200 0 1 1 `[fixed]` `[normal]`\n"
                +"60040 1 0 333 200 0 1 1 `[fixed]` `[normal]`\n[/monster]\n";
        var scene=ScenePreview.load(map,placed,this::read,images,true);
        try(var report=writer("illusion-map","ms\tforceLoop\tid\tx\texpectedActiveFrames\tobservedDraws\tresult")){
            for(long time:List.of(0L,499L,500L,1399L,1400L,1699L,1700L,1701L,2299L,2300L,2899L,2900L,15109L))
                for(boolean loop:List.of(false,true)){
                    var pose=scene.render(time,loop,false,ScenePreview.ArmorMode.OFF);
                    for(int id:List.of(60001,60040)){
                        var pathsForId=registryIds.entrySet().stream().filter(e->e.getValue().contains(id)).findFirst().orElseThrow();
                        String owner=pathsForId.getKey();
                        var fields=GameScript.fields(read(owner));
                        var etc=GameScript.values(fields,"etc motion");
                        String ready=resolve(owner,GameScript.values(fields,"waiting motion").get(0));
                        long entry=Arrays.stream(delays(animation(ready))).asLongStream().sum();
                        int x=id==60001?111:333;
                        var expectedImages=new ArrayList<String>();
                        var expectedFrames=new ArrayList<String>();
                        boolean found=true;
                        for(String source:List.of(time<entry?ready:resolve(owner,etc.get(1)),resolve(owner,etc.get(time<entry?0:2)))){
                            var ani=animation(source);
                            int ordinal=atTime(delays(ani),time<entry?time:time-entry,ani.loop());
                            var frame=ani.frames().get(ordinal);
                            expectedImages.add(NpkResources.normalize(frame.image())+"#"+frame.index());
                            expectedFrames.add(source+"#"+ordinal);
                            found&=pose.activeFrames().entrySet().stream().anyMatch(e->e.getKey().endsWith(":"+source) && e.getValue()==ordinal);
                        }
                        var actual=pose.draws().stream().filter(d->d.x()==x && NpkResources.normalize(d.prepared().source().img()).startsWith("sprite/character/fighter/effect/illusion"))
                                .map(d->NpkResources.normalize(d.prepared().source().img())+"#"+d.prepared().source().requestedFrame()).toList();
                        boolean ok=found && actual.equals(expectedImages);
                        if(!ok)constructorErrors++;
                        report.printf("%d\t%b\t%d\t%d\t%s\t%s\t%s%n",time,loop,id,x,expectedFrames,actual,ok?"ok":"wrong map phase");
                    }
                }
        }
    }

    private void auditMotion(String path, String text, CompositionChoice choice, MonsterAppearance stage) throws Exception {
        var scene = ScenePreview.actor(path, text, choice, stage, true,
                candidate -> candidate.equals(REGISTRY) ? registryText.getOrDefault(path, "") : read(candidate), images);
        String who = key(path, choice, stage);
        Map<String,Integer> endFrames;
        try {
            checkConstructorLayers(path,choice,who,scene,stage);
            var ids=registryIds.getOrDefault(path,List.of());
            endFrames=checkBoundMotions(ids.size()==1?ids.get(0):-1,path,text,choice,who,scene);
        }
        catch(Exception failure){
            constructorErrors++;
            throw failure;
        }
        var numeric=registryIds.getOrDefault(path,List.of());
        if(numeric.size()==1 && (choice.tag().equals("attack motion")
                && (numeric.get(0)==251 && choice.ordinal()==5 || numeric.get(0)==1084 && choice.ordinal()==1)
                || choice.tag().equals("waiting motion") && Set.of(60001,60040).contains(numeric.get(0)))){
            phasedMotion(numeric.get(0),path,text,choice,stage,who,scene);
            return;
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
            addClock(clocks, points, field(track, "order") + ":" + ani, ani, role, expected, source.loop(), trigger, timeline, endFrames.getOrDefault(ani,-1));
            boundaries(points, original, 0, timeline.duration());
        }
        // Account for omitted delayed child tracks even when the old compositor never creates them.
        for (var missing : triggers.entrySet()) {
            ResourceScript.Animation source;
            try { source=animation(missing.getKey()); }
            catch(IOException emptyOrInvalid){warn(who,missing.getKey()+"："+emptyOrInvalid.getMessage());continue;}
            addClock(clocks, points, "absent:" + missing.getKey(), missing.getKey(), "fx", delays(source),
                    source.loop(), missing.getValue(), timeline, -1);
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
        var ids=registryIds.getOrDefault(path,List.of());
        int id=ids.size()==1?ids.get(0):-1;
        boolean platany=id==3001;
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
            double scale=sourceScale(id,source);
            if(scale!=1){
                // 0x97CB44/67 multiplies IMAGE RATE and leaves the two IMAGE POS fields as authored.
                sx*=scale;
                sy*=scale;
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
        {
            for (var clock:clocks){
                double scale=sourceScale(id,clock);
                if(scale==1)continue;
                int index=clock.expected(time,selected);
                if(index<0)continue;
                var authored=animation(clock.path()).frames().get(index).combat();
                var expected=new CombatFrame(authored.damageType(),scaledBoxes(authored.hurt(),scale),scaledBoxes(authored.attack(),scale));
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

    private static List<CombatFrame.Box> scaledBoxes(List<CombatFrame.Box> boxes,double scale){
        return boxes.stream().map(b->new CombatFrame.Box(scale*b.x(),scale*b.y(),scale*b.z(),
                scale*b.width(),scale*b.depth(),scale*b.height())).toList();
    }

    private void addClock(List<SourceClock> clocks, Set<Long> points, String key, String ani, String role,
                          int[] times, boolean loop, int trigger, AnimationTimeline body, int endFrame) {
        long offset = trigger < 0 ? 0 : trigger < body.frameCount() ? body.frameStart(trigger) : Long.MAX_VALUE;
        long end=Long.MAX_VALUE;
        if(endFrame>=0 && endFrame<body.frameCount())end=body.frameStart(endFrame);
        if(endFrame==-2){
            end=offset+Arrays.stream(times).asLongStream().sum();
            if(end>0 && end<body.duration()){
                points.add(end-1);
                points.add(end);
            }
        }
        clocks.add(new SourceClock(key,ani,role,times,loop,trigger,offset,endFrame,end));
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
