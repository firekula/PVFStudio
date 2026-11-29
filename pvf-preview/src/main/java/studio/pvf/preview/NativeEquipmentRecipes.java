package studio.pvf.preview;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Native constructors can equip items in addition to those declared by the MOB. */
final class NativeEquipmentRecipes {
    private static final Map<Integer, List<Equipment>> RECIPES = read();
    private NativeEquipmentRecipes() {}
    record Equipment(String path, List<Integer> variation, double animationScale) {
        Equipment(String path,List<Integer> variation) { this(path,variation,1); }
    }
    record Outfit(List<Equipment> equipment,double bodyScale) {}
    static final Outfit EMPTY=new Outfit(List.of(),1);
    private static final Outfit PLATANY=new Outfit(List.of(
            new Equipment("monster/golem/light/pl_light.equ",List.of(),1.5)),1.5);
    private static final Outfit GREAT_GOLEM=new Outfit(List.of(
            new Equipment("monster/golem/light/great_light.equ",List.of())),1);

    static Outfit forMonster(int id, boolean chapterTwo) {
        if(chapterTwo){
            // Chapter Two factory dispatches by spawn ID, even when two IDs share a MOB.
            // 0x710C2E -> 0x7034C0 -> 0x74D3F0 scales the body and the new light separately.
            switch(id){
                case 3001: return PLATANY;
                case 76,78: return GREAT_GOLEM; // 0x703730 -> 0x74D4A0
                // Clay, Bronze and Big Golems declare lights in the MOB. 0x74CE6E skips
                // the Stone Golem's four native parts specifically for the Razor variant.
                case 33,34,75,77,50008: return EMPTY;
            }
        }
        // Includes both chapters' multipart Stone (31), Steel (32) and Gold (35) Golems.
        var parts=RECIPES.get(id);
        return parts==null?EMPTY:new Outfit(parts,1);
    }

    private static Map<Integer, List<Equipment>> read() {
        Map<Integer, List<Equipment>> recipes = new HashMap<>();
        try (var input = NativeEquipmentRecipes.class.getResourceAsStream("act1-equipment.tsv")) {
            if (input == null) throw new IOException("Missing ACT1 equipment recipes");
            try (var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null;) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    String[] columns = line.split("\t"); List<Equipment> parts = new ArrayList<>();
                    for (String raw : columns[2].split(";")) {
                        String[] part = raw.split("@"); List<Integer> variation = part.length == 1 ? List.of()
                                : Arrays.stream(part[1].split(",")).map(Integer::valueOf).toList();
                        parts.add(new Equipment(part[0], variation));
                    }
                    for (String id : columns[0].split(",")) {
                        if (recipes.put(Integer.valueOf(id), List.copyOf(parts)) != null) throw new IOException("Duplicate ACT1 recipe " + id);
                    }
                }
            }
        } catch (IOException | RuntimeException failure) { throw new ExceptionInInitializerError(failure); }
        return Map.copyOf(recipes);
    }
}
