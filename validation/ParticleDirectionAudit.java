import studio.pvf.core.PvfArchive;
import studio.pvf.preview.*;

import java.io.PrintWriter;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Read-only ACT1 corpus check. Run the same probe against both packaged jars and compare the TSVs. */
public final class ParticleDirectionAudit {
    private static Object field(Object instance, String name) throws ReflectiveOperationException {
        var f = instance.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(instance);
    }

    private static void row(PrintWriter output, Object... values) {
        var line = new StringJoiner("\t");
        for (Object value : values) line.add(String.valueOf(value).replaceAll("[\\r\\n\\t]", " "));
        output.println(line);
    }

    private static final class Stats {
        int peak, directions, visible;
        long sample, positions, matrices;
        final Set<Long> angles = new HashSet<>();

        void add(long time, GamePreview.Draw draw) {
            var prepared = draw.prepared();
            var transform = draw.mirrored() ? prepared.mirroredTransform() : prepared.transform();
            if (time != sample) {
                angles.clear();
                visible = 0;
                sample = time;
            }
            visible++;
            peak = Math.max(peak, visible);
            double heading = Math.atan2(transform.getShearY(), transform.getScaleX());
            angles.add(100000 * Math.round(Math.cos(heading)*10000) + Math.round(Math.sin(heading)*10000));
            directions = Math.max(directions, angles.size());
            positions = 31 * positions + Objects.hash(time, draw.x(), draw.y(), draw.opacity(),
                    draw.mirrored(), draw.layer(), prepared.source().img(), prepared.source().requestedFrame());
            matrices = 31 * matrices + transform.hashCode();
        }
    }

    private static void inspect(String skill, String branch, GamePreview preview,
                                PrintWriter tracks, PrintWriter views) throws Exception {
        var all = (List<?>)field(preview, "particles");
        var times = new TreeSet<Long>();
        var stats = new LinkedHashMap<String, Stats>();
        // Raw IMG draws do not have an ANI layer key. Group repeated instances of a PTL
        // by source, rather than guessing their individual sequence from the draw order.
        var images = new TreeMap<String, String>();
        var direct = new TreeMap<String, Stats>();
        for (var track : all) {
            stats.put((String)field(track, "key"), new Stats());
            for (var clip : (List<?>)field(track,"animations")) {
                if (!field(clip,"path").equals("")) continue;
                var timeline=(AnimationTimeline)field(clip,"timeline");
                if (timeline.frameCount() == 0) continue;
                String source=(String)field(track,"path");
                String key=field(track,"label")+"|"+NpkResources.normalize(timeline.frame(0).image());
                String other=images.put(key,source);
                if(other!=null&&!other.equals(source))throw new AssertionError("Ambiguous direct IMG " + key);
            }
            long start = (long)field(track, "start"), end = (long)field(track, "end");
            for (long offset : new long[]{0, 1, 20, 60, 100, 150, (end-start)/3, (end-start)/2, end-start-1})
                if (start+offset >= 0 && start+offset < end && start+offset < preview.duration())
                    times.add(start+offset);
        }
        for (long time : times) {
            for (boolean left : new boolean[]{false, true}) {
                for (var draw : preview.render(time, left, false).draws()) {
                    if (draw.layer() == null) {
                        String source=images.get(draw.label()+"|"+NpkResources.normalize(draw.prepared().source().img()));
                        if(source!=null)direct.computeIfAbsent(source, p->new Stats()).add(2*time+(left?1:0),draw);
                        continue;
                    }
                    String id = draw.layer().key();
                    int sep = id.lastIndexOf('/');
                    if (sep < 0) continue;
                    var current = stats.get(id.substring(0, sep));
                    if (current != null) current.add(2*time + (left ? 1 : 0), draw);
                }
            }
        }
        for (var track : all) {
            String key = (String)field(track, "key");
            var stat = stats.get(key);
            row(tracks, skill, branch, key, field(track, "label"), field(track, "start"), field(track, "end"),
                    stat.peak, stat.directions, stat.positions, stat.matrices);
        }
        direct.forEach((path,stat)->row(tracks,skill,branch,path+"@IMG","IMG",0,preview.duration(),
                stat.peak,stat.directions,stat.positions,stat.matrices));
        row(views, skill, branch, all.size(), 2*times.size(), preview.unavailableReason(), String.join(" | ", preview.warnings()));
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createDirectory(Path.of(args[2]));
        var resources = NpkResources.scan(Path.of(args[1]));
        try (var archive = PvfArchive.open(Path.of(args[0]));
             var views = new PrintWriter(Files.newBufferedWriter(dir.resolve("views.tsv")));
             var tracks = new PrintWriter(Files.newBufferedWriter(dir.resolve("tracks.tsv")));
             var emitters = new PrintWriter(Files.newBufferedWriter(dir.resolve("emitters.tsv")))) {
            var paths = new TreeSet<String>();
            var cache = new HashMap<String, String>();
            archive.entries().forEach(e -> paths.add(e.path()));
            GameScript.Lookup lookup = p -> {
                if (!paths.contains(p)) return null;
                if (!cache.containsKey(p)) cache.put(p, new String(archive.readBytes(p), Charset.forName("MS949")));
                return cache.get(p);
            };
            row(views, "skill", "branch", "tracks", "samples", "unavailable", "notes");
            row(tracks, "skill", "branch", "track", "label", "start", "end", "peak", "directions", "poses", "matrices");
            row(emitters, "ptl", "type", "objects", "peak", "directions", "poses", "notes");
            int files = 0, branches = 0, failures = 0;
            for (var path : paths) {
                if (!ParticleScript.isResourcePath(path)) continue;
                try {
                    var script = ParticleScript.parse(lookup.read(path));
                    var origin = script.position();
                    var model = new ParticleTimeline(script, path.hashCode(), 0);
                    int peak = 0, angles = 0;
                    long poses = 0;
                    for (long ms : new long[]{0, 1, 30, 70, 100, 175, 250, 500, 750, 1000, 2000}) {
                        var sample = model.sample(ms, origin.x(), origin.y(), origin.z(), false);
                        peak = Math.max(peak, sample.particles().size());
                        var headings = new HashSet<Integer>();
                        for (var pt : sample.particles()) {
                            if (!Double.isFinite(pt.trailTurn())) throw new AssertionError("Invalid angle " + path);
                            headings.add((int)Math.round(pt.trailTurn()*10000));
                            poses = 31 * poses + Objects.hash(pt.sequence(), pt.age(), pt.x(), pt.y(), pt.z(), pt.alpha(), pt.object());
                        }
                        angles = Math.max(angles, headings.size());
                    }
                    row(emitters, path, script.passive() ? "passive" : "animation", script.objects().size(),
                            peak, angles, poses, String.join(" | ", script.warnings()));
                } catch (java.io.IOException ex) {
                    row(emitters, path, "unsupported", 0, 0, 0, 0, ex.getMessage());
                }
            }
            emitters.flush();
            for (String path : paths) {
                if (!path.startsWith("skill/") || !path.endsWith(".skl")) continue;
                String job = path.split("/")[1];
                var options = new GamePreview.Options(job, "waiting motion", Map.of(), 1, true, "");
                String script = lookup.read(path);
                try {
                    var model = GamePreview.load(path, script, lookup, paths, resources, options);
                    inspect(path, "", model, tracks, views);
                    branches++;
                    var keys = new LinkedHashSet<String>();
                    for (var effect : model.effects()) if (!effect.key().isEmpty() && !effect.key().equals("actor"))
                        keys.add(effect.key());
                    for (String key : keys) {
                        var selected = GamePreview.load(path, script, lookup, paths, resources, options.withEffect(key));
                        inspect(path, key, selected, tracks, views);
                        branches++;
                    }
                } catch (Exception ex) {
                    row(views, path, "error", -1, 0, ex.toString(), "");
                    System.err.println(path + " " + ex);
                    failures++;
                }
                files++;
                if (files%100 == 0) {
                    views.flush();
                    tracks.flush();
                    System.out.println(files + " skills, " + branches + " views, " + failures + " errors");
                }
            }
            archive.verifyUnchanged();
            if (views.checkError() || tracks.checkError() || emitters.checkError() || failures != 0)
                throw new AssertionError("Probe errors: " + failures);
            System.out.println(files + " skills, " + branches + " views, archive verified unchanged " + archive.sha256());
        }
    }
}
