package studio.pvf.preview;

import java.io.IOException;
import java.util.List;

/** CNNugol's second attack enters states 19, 20 and 21. The King calls the same parent handler. */
final class ChapterTwoNugolAttack {
    private ChapterTwoNugolAttack() {}

    static boolean matches(int id, CompositionChoice choice) {
        return (id == 1084 || id == 1085) && choice != null
                && choice.tag().equals("attack motion") && choice.ordinal() == 1 && !choice.reference().isBlank();
    }

    static ChapterTwoMonsterPhases.Plan plan(String mobText) throws IOException {
        List<String> motions = List.of();
        int spinMillis = 0;
        for (var section : ResourceScript.sections(mobText)) {
            if (section.tag().equals("etc motion")) motions = section.values();
            if (section.tag().equals("int data") && !section.values().isEmpty())
                spinMillis = Math.max(0, EntityScript.integer(section.values(), 0));
        }
        for (int slot = 5; slot <= 7; slot++) {
            if (motions.size() <= slot || motions.get(slot).isBlank())
                throw new IOException("努戈尔旋转攻击缺少 [etc motion] 槽 " + slot);
        }
        // 7331DE selects the extension, 733235 starts the spin timer, 732675 requests retraction.
        return new ChapterTwoMonsterPhases.Plan(List.of(
                new ChapterTwoMonsterPhases.Stage(motions.get(5), -1),
                new ChapterTwoMonsterPhases.Stage(motions.get(6), spinMillis),
                new ChapterTwoMonsterPhases.Stage(motions.get(7), -1)));
    }
}
