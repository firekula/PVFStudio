package studio.pvf.preview;

import studio.pvf.core.PvfArchive;
import studio.pvf.core.PvfFormat;
import studio.pvf.workspace.PvfTextEncoding;
import studio.pvf.workspace.TextCodec;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.TexturePaint;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Capture identical pinned desktop poses with two separately packaged versions of the renderer. */
public final class ChapterTwoMonsterFrameCapture {
    // Additive sprites must blend with the viewport before cropping. Rendering them
    // onto transparency and compositing later turns opaque black source pixels into boxes.
    private static final TexturePaint BACKDROP = backdrop();

    private static TexturePaint backdrop() {
        var tile = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        var g = tile.createGraphics();
        try {
            g.setColor(new Color(54,57,62));
            g.fillRect(0,0,32,32);
            g.setColor(new Color(63,66,72));
            g.fillRect(16,0,16,16);
            g.fillRect(0,16,16,16);
        } finally { g.dispose(); }
        return new TexturePaint(tile, new Rectangle(0,0,32,32));
    }

    private final PvfArchive archive;
    private final NpkResources images;
    private final Set<String> paths = new HashSet<>();
    private final Map<String,String> scripts = new HashMap<>();

    private ChapterTwoMonsterFrameCapture(PvfArchive archive, NpkResources images) {
        this.archive = archive;
        this.images = images;
        for (var entry : archive.entries()) paths.add(entry.path());
    }

    private String read(String path) throws IOException {
        if (!paths.contains(path)) return null;
        if (!scripts.containsKey(path)) {
            var bytes = archive.readBytes(path);
            var charset = PvfTextEncoding.forEntry(PvfFormat.UUID, path, bytes, Charset.forName("Big5"), true);
            scripts.put(path, TextCodec.decode(bytes, charset));
        }
        return scripts.get(path);
    }

    private int capture(Path output, int id, String tag, int action, int frame, String state, boolean baseline) throws IOException {
        String registry = "monster/monster.lst";
        String reference = EntityScript.catalog(read(registry)).get(id);
        String path = ResourceScript.animationCandidates(registry, reference).stream()
                .filter(paths::contains).findFirst().orElseThrow();
        String mob = read(path);
        var choices = CompositionChoice.forSource(path, mob).stream().filter(c -> c.tag().equals(tag)).toList();
        var choice = choices.stream().filter(c -> c.ordinal() == action).findFirst().orElse(null);
        if (tag.endsWith(" motion")) {
            var slots = ResourceScript.sections(mob).stream().filter(s -> s.tag().equals(tag))
                    .findFirst().orElseThrow().values();
            if (action >= 0 && action < slots.size()) {
                String target = slots.get(action);
                if (choice == null || !choice.reference().equalsIgnoreCase(target)) {
                    // Older editors collapsed empty slots. Select the same actual ANI as their UI would.
                    long occurrence = slots.subList(0,action).stream().filter(target::equalsIgnoreCase).count();
                    choice = choices.stream().filter(c -> c.reference().equalsIgnoreCase(target))
                            .skip(occurrence).findFirst().orElseThrow();
                }
            }
        }
        if (choice == null) throw new IOException(path + " missing " + tag + "[" + action + "]");
        var appearance = MonsterAppearance.FULL;
        if (!state.isEmpty()) {
            try { appearance = MonsterAppearance.valueOf(state); }
            catch (IllegalArgumentException unavailable) { if (!baseline) throw unavailable; }
        }
        var scene = ScenePreview.actor(path, mob, choice, appearance, true, this::read, images);
        var displayClock = scene.playbackTimeline();
        var clock = displayClock;
        if (choice.reference().toLowerCase(Locale.ROOT).endsWith(".ani")) {
            var body = ResourceScript.animationCandidates(path, choice.reference()).stream().filter(paths::contains).findFirst();
            if (body.isPresent()) clock = new AnimationTimeline(ResourceScript.animation(read(body.get())));
        }
        if (clock == null || frame < 1 || frame > clock.frameCount()) throw new IOException(path + " frame " + frame);
        long time = clock.frameStart(frame-1);
        int pin = displayClock != null && frame <= displayClock.frameCount() && displayClock.frameStart(frame-1) == time ? frame-1 : -1;
        var rendered = scene.render(time, false, false, ScenePreview.ArmorMode.OFF, 0, 100, -1, pin);
        String key = id + "-" + tag.replace(' ','-') + "-" + action + "-" + frame;
        if (!state.isEmpty()) key += "-" + state;
        int width = id == 3002 ? 1600 : 900;
        int height = id == 3002 ? 1000 : 640;
        int originY = id == 3002 ? 720 : 450;
        var bitmap = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var canvas = bitmap.createGraphics();
        canvas.setPaint(BACKDROP);
        canvas.fillRect(0,0,width,height);
        var layers = new ArrayList<String>();
        layers.add(path + "\t" + choice.reference() + "\t" + frame + "/" + clock.frameCount() + "\t" + time + "ms");
        if (!state.isEmpty()) layers.add("外观\t" + appearance);
        try {
            for (var draw : rendered.draws()) {
                draw.prepared().paint(canvas, width / 2.0 + draw.x(), originY + draw.y(), 1, draw.mirrored(), draw.opacity());
                var layer = draw.layer();
                var sprite = draw.prepared().source();
                layers.add((layer == null ? "derived" : layer.label() + "\t" + layer.path() + "\t" + (1+layer.frameIndex()))
                        + "\t" + sprite.img() + "\t" + sprite.requestedFrame() + "\t" + sprite.pack().getFileName());
            }
        } finally { canvas.dispose(); }
        if (rendered.draws().isEmpty()) layers.add("NO_VISIBLE_LAYERS");
        layers.addAll(rendered.warnings());
        ImageIO.write(bitmap, "png", output.resolve(key + ".png").toFile());
        Files.write(output.resolve(key + ".tsv"), layers);
        return rendered.draws().size();
    }

    private void captureRegistry(Path out) throws IOException {
        var report = new ArrayList<String>();
        report.add("id\tkey\tresult");
        String registry = "monster/monster.lst";
        for (var entry : new TreeMap<>(EntityScript.catalog(read(registry))).entrySet()) {
            String key = "";
            try {
                String path = ResourceScript.animationCandidates(registry, entry.getValue()).stream()
                        .filter(paths::contains).findFirst().orElseThrow();
                var choices = CompositionChoice.forSource(path, read(path));
                if (choices.isEmpty()) throw new IOException("no actor action");
                var action = choices.get(0);
                key = entry.getKey() + "-" + action.tag().replace(' ', '-') + "-" + action.ordinal() + "-1";
                int count = capture(out, entry.getKey(), action.tag(), action.ordinal(), 1, "", false);
                report.add(entry.getKey() + "\t" + key + "\t" + (count > 0 ? "OK" : "NO_VISIBLE_LAYERS"));
            } catch (IOException | RuntimeException failure) {
                report.add(entry.getKey() + "\t" + key + "\t" + failure.toString().replace('\n',' '));
            }
        }
        Files.write(out.resolve("registry-frames.tsv"), report);
    }

    public static void main(String[] args) throws Exception {
        boolean baseline = args.length == 5 && args[4].equals("--baseline-appearances");
        if (args.length != 4 && !baseline) throw new IllegalArgumentException("Script.pvf ImagePacks2 output-directory cases.tsv|--registry [--baseline-appearances]");
        var out = Files.createDirectories(Path.of(args[2]));
        try (var archive = PvfArchive.open(Path.of(args[0]))) {
            var capture = new ChapterTwoMonsterFrameCapture(archive, NpkResources.scan(Path.of(args[1])));
            if (args[3].equals("--registry")) {
                capture.captureRegistry(out);
                return;
            }
            for (String line : Files.readAllLines(Path.of(args[3]))) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] f = line.split("\t");
                capture.capture(out, Integer.parseInt(f[0]), f[1], Integer.parseInt(f[2]), Integer.parseInt(f[3]),
                        f.length == 5 ? f[4] : "", baseline);
            }
        }
    }
}
