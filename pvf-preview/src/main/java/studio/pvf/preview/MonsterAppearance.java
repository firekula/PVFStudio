package studio.pvf.preview;

import java.util.List;
import java.util.Set;

/** Chapter Two CNSoldier 0x74F1F0 and 0x753640. The removal state is cumulative. */
public enum MonsterAppearance {
    FULL("完整", Set.of(), 0),
    HEAD("体力 ≤75% · 头部脱落", Set.of("hat avatar", "hair avatar"), 0),
    ARM("体力 ≤50% · 右臂脱落", Set.of("hat avatar", "hair avatar", "wrist"), 0),
    LEGS("体力 ≤20% · 腿部脱落", Set.of("hat avatar", "hair avatar", "wrist", "shoes"), 40);

    private static final Set<Integer> SOLDIERS = Set.of(700,701,702,704,705,50063);
    private static final Set<String> BREAKABLE_SLOTS = Set.of("hat avatar","hair avatar","wrist","shoes");
    private final String label;
    private final Set<String> removed;
    private final int verticalShift;

    MonsterAppearance(String label, Set<String> removed, int verticalShift) {
        this.label = label;
        this.removed = removed;
        this.verticalShift = verticalShift;
    }

    static boolean supportsDispatch(boolean chapterTwo,List<Integer> registrations) {
        return chapterTwo && registrations.size()==1 && SOLDIERS.contains(registrations.get(0));
    }
    static boolean hasRequiredParts(Set<String> slots) {return slots.containsAll(BREAKABLE_SLOTS);}
    boolean removed(String slot) {return removed.contains(slot);}
    int verticalShift() {return verticalShift;}
    @Override public String toString() {return label;}
}
