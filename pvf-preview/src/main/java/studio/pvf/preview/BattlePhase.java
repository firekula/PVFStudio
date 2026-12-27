package studio.pvf.preview;

import java.util.List;

/** One reusable stage transition projected from a pinned ACT1 callback, never from a monster name. */
record BattlePhase(Type type, int frame, int height, int duration, int count, int objectId, String effect,
                   int spreadX, int spreadY, int spreadZ, List<Integer> motions, int landHeight) {
    enum Type { LIFT, HOVER, RAIN, FALL, LAND }

    static BattlePhase lift(int frame, int height) {
        return new BattlePhase(Type.LIFT, frame, height, 0, 0, 0, "", 0, 0, 0, List.of(), 0);
    }

    static BattlePhase hover(int height, int duration) {
        return new BattlePhase(Type.HOVER, 0, height, duration, 0, 0, "", 0, 0, 0, List.of(), 0);
    }

    static BattlePhase rain(int objectId, int count, String effect, int spreadX, int spreadY, int spreadZ) {
        return new BattlePhase(Type.RAIN, 0, 0, 0, count, objectId, effect, spreadX, spreadY, spreadZ, List.of(), 0);
    }

    static BattlePhase fall(int... motionOrdinals) {
        return new BattlePhase(Type.FALL, 0, 0, 0, 0, 0, "", 0, 0, 0,
                java.util.Arrays.stream(motionOrdinals).boxed().toList(), 0);
    }

    static BattlePhase land(int objectId, int height) {
        return new BattlePhase(Type.LAND, 0, 0, 0, 0, objectId, "", 0, 0, 0, List.of(), height);
    }
}
