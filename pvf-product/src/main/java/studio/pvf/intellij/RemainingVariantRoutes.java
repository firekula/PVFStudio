package studio.pvf.intellij;

import java.util.Set;

/** Original entry names survive writeback; these aliases select the native editor for verified B0 variants. */
final class RemainingVariantRoutes {
    private RemainingVariantRoutes() {}
    private static final Set<String> EXTENSIONLESS_QUESTS = Set.of(
            "n_quest/alph(new)/marpissa1","n_quest/alph(new)/marpissa2","n_quest/alph(new)/marpissa3");
    private static final Set<String> EMPTY_MARKERS = Set.of(
            "character/mage/animation/zrr_ani/madbigbreak/a.a", "passiveobject/atwordman/animation/attimeslash/4.a",
            "passiveobject/atwordman/particle/1.a", "passiveobject/character/gunner/animation/g1/sdfsdfsdf");
    static boolean isEmptyMarker(String path) { return EMPTY_MARKERS.contains(path); }
    static String logicalPath(String path, boolean binaryScript) {
        if (!binaryScript) return path;
        if (EXTENSIONLESS_QUESTS.contains(path)) return path + ".qst";
        if (path.endsWith(".ui.bk")) return path.substring(0,path.length()-3);
        if (path.endsWith(".ani__") || path.endsWith(".als__")) return path.substring(0,path.length()-2);
        if (path.endsWith(".obj(diff)(diff)")) return path.substring(0,path.length()-12);
        if (path.endsWith(".equ(diff)") || path.endsWith(".skl(diff)") || path.endsWith(".til(diff)")
                || path.endsWith(".map(diff)") || path.endsWith(".dgn(diff)")) return path.substring(0,path.length()-6);
        return path;
    }
}
