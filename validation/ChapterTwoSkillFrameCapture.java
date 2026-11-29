import studio.pvf.core.PvfArchive;
import studio.pvf.preview.*;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Render real Chapter Two skill poses at fixed times. Use the same input and clock with each product JAR. */
public final class ChapterTwoSkillFrameCapture {
    public static void main(String[] args) throws Exception {
        if (args.length < 5)
            throw new IllegalArgumentException("PVF ImagePacks2 output-dir skill/path.skl ms[,ms...] [equipment/path.equ ...]");
        var output = Files.createDirectories(Path.of(args[2]));
        String skill = args[3];
        var resources = NpkResources.scan(Path.of(args[1]));
        try (var archive = PvfArchive.open(Path.of(args[0]))) {
            var paths = new HashSet<String>();
            archive.entries().forEach(entry -> paths.add(entry.path()));
            var decoded = new HashMap<String, String>();
            GameScript.Lookup lookup = path -> {
                if (!paths.contains(path)) return null;
                if (!decoded.containsKey(path))
                    decoded.put(path, new String(archive.readBytes(path), Charset.forName("x-windows-949")));
                return decoded.get(path);
            };
            var outfit = new LinkedHashMap<String,String>();
            for (int index=5; index<args.length; index++)
                outfit.put(CharacterAppearance.slot(Objects.requireNonNull(lookup.read(args[index]),args[index])), args[index]);
            var model = GamePreview.load(skill, Objects.requireNonNull(lookup.read(skill),skill), lookup, paths, resources,
                    new GamePreview.Options(skill.split("/")[1], "", outfit, 1, false, "", true));
            var lines = new ArrayList<String>();
            lines.add("ms\tpreview_frame_1based\tpath\tsource_frame_1based");
            for (String value : args[4].split(",")) {
                long time = Long.parseLong(value);
                var frame = model.render(time, false, false, false);
                var image = new BufferedImage(512, 320, BufferedImage.TYPE_INT_RGB);
                var graphics = image.createGraphics();
                try {
                    graphics.setColor(new Color(39,42,47));
                    graphics.fillRect(0,0,image.getWidth(),image.getHeight());
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                    for (var draw : frame.draws()) {
                        draw.paint(graphics,180,238,1);
                        var layer = draw.layer();
                        if (layer != null)
                            lines.add(time+"\t"+(model.frameAtTime(time)+1)+"\t"+layer.path()+"\t"+(layer.frameIndex()+1));
                    }
                } finally {
                    graphics.dispose();
                }
                ImageIO.write(image,"png",output.resolve(value+".png").toFile());
            }
            Files.write(output.resolve("sources.tsv"),lines);
        }
    }
}
