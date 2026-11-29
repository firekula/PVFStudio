package studio.pvf.preview;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Monster constructors can equip and resize parts after reading the MOB. */
final class NativeEquipmentRecipes {
    private static final Map<Integer,List<Equipment>> ACT_ONE = read("act1-equipment.tsv");
    private static final Map<Integer,List<Equipment>> CHAPTER_TWO = read("chapter-two-equipment.tsv");

    private NativeEquipmentRecipes() {}

    record Equipment(String path, List<Integer> variation, double animationScale) {
        Equipment(String path, List<Integer> variation) { this(path, variation, 1); }
        Equipment withScale(double scale) { return new Equipment(path, variation, scale); }
    }

    record Outfit(List<Equipment> equipment, double bodyScale, double declaredGearScale) {}
    static final Outfit EMPTY = new Outfit(List.of(), 1, 1);

    static Outfit forMonster(int id, boolean chapterTwo) {
        if (!chapterTwo) return new Outfit(ACT_ONE.getOrDefault(id, List.of()), 1, 1);
        return chapterTwoOutfit(id, 0);
    }

    static Outfit forMonster(int id, boolean chapterTwo, String script) throws IOException {
        if (!chapterTwo) return forMonster(id, false);
        int index = switch (id) {
            case 11, 16, 1083 -> 0;
            case 17 -> 13;
            case 1085 -> 4;
            default -> -1;
        };
        if (index >= 0) {
            for (var section : ResourceScript.sections(script)) {
                if (section.tag().equals("int data") && section.values().size() > index)
                    return chapterTwoOutfit(id, EntityScript.integer(section.values(), index));
            }
        }
        return chapterTwoOutfit(id, 0);
    }

    private static Outfit chapterTwoOutfit(int id, int sizeParameter) {
        List<Equipment> parts = CHAPTER_TWO.getOrDefault(id, List.of());
        // TauArmy and TauMini share 0x781820. A nonzero int data[0] equips the
        // third piece and resizes every occupied slot, including script-declared gear.
        if ((id == 11 || id == 16) && sizeParameter == 0)
            parts = parts.stream().filter(p -> !p.path().equals("monster/tau/hair01.equ")).toList();
        double scale = switch (id) {
            case 11, 16 -> sizeParameter == 0 ? 0.8 : sizeParameter / 100.0;
            case 12, 908 -> 1.55;                // 0x782C3C
            case 13, 50002 -> 0.95;              // 0x7824DA, inherited by Rock Moud
            case 14 -> 0.8;                      // 0x785AA3
            case 17 -> sizeParameter / 100.0;    // 0x788018, int data[13]
            case 53, 251, 3001 -> 1.5;           // Selion, StarFishKing self-entry, Platany
            case 1083, 1085 -> sizeParameter / 100.0; // 0x732254 and 0x734B91 resize the body
            case 1030 -> 1.3;                    // 0x7AA826
            case 42001 -> 1.1;                   // first update -> 0x78F980
            case 43002 -> 1.2;                   // first update -> 0x78F700
            default -> 1;
        };
        if (parts.isEmpty() && scale == 1) return EMPTY;
        double declaredScale = id == 1030 || (id == 11 || id == 16) && sizeParameter != 0 ? scale : 1;
        var scaled = scale == 1 ? parts : parts.stream().map(p -> p.withScale(scale)).toList();
        return new Outfit(scaled, scale, declaredScale);
    }

    private static Map<Integer,List<Equipment>> read(String resource) {
        var recipes = new HashMap<Integer,List<Equipment>>();
        try (var input = NativeEquipmentRecipes.class.getResourceAsStream(resource)) {
            if (input == null) throw new IOException("Missing equipment table " + resource);
            try (var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null;) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    String[] columns = line.split("\t");
                    var parts = new ArrayList<Equipment>();
                    for (String raw : columns[2].split(";")) {
                        String[] part = raw.split("@");
                        List<Integer> variation = part.length == 1 ? List.of()
                                : Arrays.stream(part[1].split(",")).map(Integer::valueOf).toList();
                        parts.add(new Equipment(part[0], variation));
                    }
                    var immutable = List.copyOf(parts);
                    for (String id : columns[0].split(",")) {
                        if (recipes.put(Integer.valueOf(id), immutable) != null)
                            throw new IOException("Duplicate monster " + id + " in " + resource);
                    }
                }
            }
        } catch (IOException | RuntimeException failure) { throw new ExceptionInInitializerError(failure); }
        return Map.copyOf(recipes);
    }
}
