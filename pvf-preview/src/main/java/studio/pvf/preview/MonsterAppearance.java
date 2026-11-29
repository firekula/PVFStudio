package studio.pvf.preview;

import java.util.List;
import java.util.Set;

/** Selectable Chapter Two appearances after the corresponding client state has taken effect. */
public enum MonsterAppearance {
    FULL("完整", Set.of(), 0),
    HEAD("体力 ≤75% · 头部脱落", Set.of("hat avatar", "hair avatar"), 0),
    ARM("体力 ≤50% · 右臂脱落", Set.of("hat avatar", "hair avatar", "wrist"), 0),
    LEGS("体力 ≤20% · 腿部脱落", Set.of("hat avatar", "hair avatar", "wrist", "shoes"), 40),
    HEART_WOUNDED("受击后体力 <50% · 发光双眼", Set.of(), 0,
            "monster/lugaru/heart_50down.equ", "monster/lugaru/heart_glow_eyes.equ"),
    GUARDIAN_UNCLOAKED("体力 ≤10% · 披风脱落", Set.of("breast avatar"), 0),
    RUNE_BLUE("蓝色符文", Set.of(), 0, "monster/crimebuffalo/buffaloartifacterruneblue.equ"),
    RUNE_GOLD("金色符文", Set.of(), 0, "monster/crimebuffalo/buffaloartifacterrunegold.equ");

    private static final Set<Integer> SOLDIERS = Set.of(700,701,702,704,705,50063,60108);
    private static final Set<String> BREAKABLE_SLOTS = Set.of("hat avatar","hair avatar","wrist","shoes");
    private final String label;
    private final Set<String> removed;
    private final int verticalShift;
    private final List<String> equipment;

    MonsterAppearance(String label, Set<String> removed, int verticalShift, String... equipment) {
        this.label = label;
        this.removed = removed;
        this.verticalShift = verticalShift;
        this.equipment = List.of(equipment);
    }

    static boolean supportsDispatch(boolean chapterTwo,List<Integer> registrations) {
        return forMonster(chapterTwo, registrations).size() > 1;
    }
    public static List<MonsterAppearance> forMonster(boolean chapterTwo, List<Integer> registrations) {
        if (!chapterTwo || registrations.size() != 1) return List.of(FULL);
        int id = registrations.get(0);
        if (SOLDIERS.contains(id)) return List.of(FULL, HEAD, ARM, LEGS);
        return switch (id) {
            case 1006 -> List.of(FULL, GUARDIAN_UNCLOAKED);   // 722E15 removes slot 6; 722FDC restores it
            case 50072 -> List.of(FULL, HEART_WOUNDED);        // 79C7CC, HP < 0.5 * max HP
            case 1086 -> List.of(FULL, RUNE_BLUE, RUNE_GOLD);  // 727BF5 starts at 0; 728080 accepts 0, 1, 2
            default -> List.of(FULL);
        };
    }
    static boolean hasRequiredParts(int id, Set<String> slots) {
        if (SOLDIERS.contains(id)) return slots.containsAll(BREAKABLE_SLOTS);
        return switch (id) {
            case 1006 -> slots.contains("breast avatar");
            case 1086 -> slots.contains("weapon");
            case 50072 -> slots.contains("waist avatar");
            default -> false;
        };
    }
    List<String> equipment() { return equipment; }
    boolean removed(String slot) {return removed.contains(slot);}
    int verticalShift() {return verticalShift;}
    @Override public String toString() {return label;}
}
