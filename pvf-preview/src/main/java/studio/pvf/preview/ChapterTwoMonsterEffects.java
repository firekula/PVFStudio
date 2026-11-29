package studio.pvf.preview;

import java.util.ArrayList;
import java.util.List;

/** Actor-attached animations in Chapter Two monster state handlers. Slots index the current MOB. */
final class ChapterTwoMonsterEffects {
    private ChapterTwoMonsterEffects() {}

    enum Lifetime {
        ACTION(-1), REMOVE_ON_END(-1), SPAWN(-1), FIRST_STAGE(0), SECOND_STAGE(1);
        final int stage;
        Lifetime(int stage) { this.stage=stage; }
    }

    record Layer(String path, int layer, int x, int y, int endBodyFrameExclusive, Lifetime lifetime) {
        Layer(String path, int layer, int x, int y) {
            this(path, layer, x, y, -1, Lifetime.ACTION);
        }
        Layer(String path, int layer, int x, int y, int endBodyFrameExclusive) {
            this(path, layer, x, y, endBodyFrameExclusive, Lifetime.ACTION);
        }
        static Layer once(String path, int layer, int x, int y) {
            return new Layer(path, layer, x, y, -1, Lifetime.REMOVE_ON_END);
        }
    }

    private record Attachment(int slot, int priority, int x, int y, int endFrame, Lifetime lifetime) {
        Attachment(int slot, int priority) { this(slot, priority, 0, 0, -1, Lifetime.ACTION); }
        Attachment(int slot, int priority, int x, int y, int endFrame) {
            this(slot, priority, x, y, endFrame, Lifetime.ACTION);
        }
        static Attachment onSpawn(int slot, int priority) {
            return new Attachment(slot, priority, 0, 0, -1, Lifetime.SPAWN);
        }
    }

    static List<Layer> forAction(int monsterId, CompositionChoice motion, String mobText) {
        // Opening an individual [etc motion] is a raw inspection of that ANI.
        if (motion != null && motion.tag().equals("etc motion")) return List.of();
        int ordinal = motion != null && motion.tag().equals("attack motion") ? motion.ordinal() : -1;
        if (monsterId == 60024) return casillas(ordinal);
        List<Attachment> attachments = switch (monsterId) {
            // CNSacrificeOfDrake 0x72A043 and CNRuneGhost 0x727613.
            case 1011, 60116, 1089 -> List.of(Attachment.onSpawn(0, -100));
            // CNColdHeart 0x7AB32B..0x7AB362 enters its healthy waiting state with Heart01.
            case 1034 -> motion == null || motion.tag().equals("waiting motion")
                    ? List.of(Attachment.onSpawn(0, 1050)) : List.of();
            case 60001, 60040 -> waiting(motion)
                    ? List.of(inStage(0,1,Lifetime.FIRST_STAGE),inStage(2,1,Lifetime.SECOND_STAGE)) : List.of();
            case 60004 -> robotCannon(motion,ordinal);
            case 60018 -> waiting(motion) ? List.of(new Attachment(9,-1)) :
                    ordinal>=0 ? List.of(new Attachment(14,-1)) : List.of();
            case 3002 -> lotus(ordinal, motion != null && motion.tag().equals("down motion"));
            default -> ordinal < 0 ? List.of() : attack(monsterId, ordinal);
        };
        if (attachments.isEmpty()) return List.of();
        List<Layer> layers = new ArrayList<>();
        for (var section : ResourceScript.sections(mobText)) {
            if (!section.tag().equals("etc motion")) continue;
            for (var part : attachments) {
                if (part.slot() >= section.values().size()) continue;
                String path = section.values().get(part.slot());
                if (!path.isBlank()) layers.add(new Layer(path, part.priority(), part.x(), part.y(),
                        part.endFrame(), part.lifetime()));
            }
            break;
        }
        return List.copyOf(layers);
    }

    private static boolean waiting(CompositionChoice motion) {
        return motion==null || motion.tag().equals("waiting motion");
    }
    private static Attachment inStage(int slot,int layer,Lifetime stage) {
        return new Attachment(slot,layer,0,0,-1,stage);
    }
    // CNRobotExs loads its gun's ANI slots at 0x714CE0..0x714D23; state changes replace
    // one gun at x0/y-60 behind the chassis. Smoke belongs to the exit from a shot.
    private static List<Attachment> robotCannon(CompositionChoice motion,int attack) {
        int slot;
        if (waiting(motion)) slot=1;
        else if (attack>=0) slot=2;
        else if (motion.tag().startsWith("damage motion")) slot=3;
        else return List.of();
        return List.of(new Attachment(slot,-1,0,-60,-1));
    }

    static boolean castsAtActorTop(int id) { return id==711 || id==50068; }

    // CNCasillas 0x71ADC9..0x71B1CA loads these paths relative to the MOB's directory.
    private static List<Layer> casillas(int attack) {
        return switch (attack) {
            case 0 -> List.of(Layer.once("Animation/Slash/Slash1-1.ani", 1, 0, 0),
                    Layer.once("Animation/Slash/Slash1-2.ani", 2, -8, -72));
            case 1 -> List.of(Layer.once("Animation/Slash/slash2-1.ani", 1, 0, 0),
                    Layer.once("Animation/Slash/slash2-2.ani", 2, -5, -58),
                    Layer.once("Animation/Slash/slash2-3.ani", 3, 0, 0));
            case 2 -> List.of(Layer.once("Animation/Slash/slash3-1.ani", 1, 0, 0),
                    Layer.once("Animation/Slash/slash3-2.ani", 2, -9, -62));
            default -> List.of();
        };
    }

    private static final List<Integer> LAIR_LAYERS = List.of(-500, -400, -300, -100, -100);
    private static final List<Integer> LEG_LAYERS = List.of(-600, -100, 200, 300);

    /** CNLotusBasic 0x765680 creates the lair. State entry 0x763460 replaces the active tentacles. */
    private static List<Attachment> lotus(int attack, boolean destroyed) {
        var parts = new ArrayList<Attachment>();
        for (int i = 0; i < LAIR_LAYERS.size(); i++)
            parts.add(Attachment.onSpawn((destroyed ? 5 : 0) + i, LAIR_LAYERS.get(i)));
        if (destroyed) {
            // The death handler at 0x7641D0 removes every idle leg and installs the death effect.
            parts.add(new Attachment(15, 100));
            return parts;
        }
        for (int leg = 0; leg < LEG_LAYERS.size(); leg++) {
            int priority = LEG_LAYERS.get(leg);
            if (attack >= 0 && attack < 8 && leg == attack / 2) {
                boolean longAttack = attack % 2 == 0;
                parts.add(new Attachment((longAttack ? 32 : 28) + leg, priority));
                parts.add(new Attachment((longAttack ? 24 : 20) + leg, priority + 10));
            } else if (attack == 9) {
                parts.add(new Attachment(32 + leg, priority));
            } else if (attack < 8 || attack == 10 || attack == 11) {
                parts.add(Attachment.onSpawn(10 + leg, priority));
            }
        }
        if (attack == 10 || attack == 11) parts.add(new Attachment(attack + 8, -200));
        if (attack == 16) {
            parts.add(new Attachment(17, -200));
            parts.add(new Attachment(16, 400));
        }
        return parts;
    }

    private static List<Attachment> attack(int id, int ordinal) {
        return switch (id) {
            // CNTauMetaCow 0x786FC3.
            case 17 -> ordinal == 2 ? List.of(new Attachment(1, 100)) : List.of();
            // Golem laser charge. Stone 0x74A4A1; Steel/Bronze share the ID branch at 0x74A579.
            case 31, 50008 -> {
                if (ordinal == 1) yield List.of(new Attachment(0, 1000, -40, -140, 3));
                yield id == 50008 && ordinal == 3 ? List.of(new Attachment(0, 1000, -40, -140, -1)) : List.of();
            }
            case 32 -> ordinal == 1 ? List.of(new Attachment(0, 1000, 85, -55, 3)) : List.of();
            case 34 -> ordinal == 1 ? List.of(new Attachment(0, 1000, -40, -140, -1)) : List.of();
            // Dogri's casting hands; separate attachment calls target the controlled actors.
            case 40 -> ordinal == 2 ? List.of(new Attachment(6, 100), new Attachment(7, 100)) : List.of();
            // CNDrakeSerimalion's grounded attack state, 0x747328..0x7473A4.
            case 50, 50005, 60110 -> ordinal > 0 ? List.of(new Attachment(8, 100)) : List.of();
            // CNDrakeSelionTheFireBreather 0x74820F / 0x74821F -> 0x747750.
            case 53 -> ordinal==1 || ordinal==2 ? List.of(new Attachment(0,100)) : List.of();
            // Bomb/Suriken Kagel: 0x791928/0x791BB8; the hand is released after frame 2.
            case 60, 61, 64, 65, 40004 -> ordinal == 0
                    ? List.of(new Attachment(0, 100, 0, 0, 3)) : List.of();
            // Shared Draconian dispatcher 0x74473C; the local MOB determines which slots exist.
            case 70, 71, 72, 50007, 55023 -> switch (ordinal) {
                case 1 -> List.of(new Attachment(4, 100), new Attachment(5, 100));
                case 3 -> List.of(new Attachment(3, 200));
                default -> List.of();
            };
            // CNSwordStatue 0x75C615, 0x75C63C.
            case 84 -> ordinal == 0 ? List.of(new Attachment(1, 20), new Attachment(2, 30)) : List.of();
            // CNStarFishKing 0x7752F6: remove the charge flash when the rolling ANI replaces the body.
            case 251 -> ordinal == 5 ? List.of(new Attachment(4, 100, 0, 0, -1, Lifetime.FIRST_STAGE)) : List.of();
            // CNVehicle's eye offset is initialized at 0x776715. The ram overrides it at
            // 0x776BDA; the flame variant clears it on every state change at 0x776823.
            case 270, 41005, 42004 -> ordinal <= 1 ? cannon(33, -62, -1) : List.of();
            case 271 -> cannon(76, -41, -1);
            case 272 -> ordinal <= 2 ? cannon(0, 0, -1) : List.of();
            // 0x775F37 internally redirects slot 3 to 4; both charge layers detach at frame 2.
            case 273 -> ordinal == 3 || ordinal == 4 ? cannon(0, 0, 2) : List.of();
            // An underground Ghoul cannot enter attack (0x72DE56). An actual throw detaches the
            // single skull at frame 3 or the double at frame 9 (0x72D190). Olrek overrides
            // that update with 0x72D340: both of his held item ANIs end on an empty image.
            case 401, 404, 3017, 50034 -> switch (ordinal) {
                case 0 -> List.of(new Attachment(3, 100, 0, 0, id==50034 ? -1 : 3));
                case 1 -> List.of(new Attachment(4, 100, 0, 0, id==50034 ? -1 : 9));
                default -> List.of();
            };
            // CNGhoulMorgan has a separate update: 0x72D285 removes both on hit/state exit;
            // the throw itself detaches the single or double bomb at frame 3 or 9.
            case 402 -> switch (ordinal) {
                case 2 -> List.of(new Attachment(4,100,0,0,3));
                case 3 -> List.of(new Attachment(5,100,0,0,9));
                default -> List.of();
            };
            case 711 -> ordinal==3 ? List.of(new Attachment(1,1)) : List.of();
            case 50068 -> ordinal==2 ? List.of(new Attachment(5,1)) : List.of();
            // CNSpikeKing 0x73ADB8..0x73AE35. The control-owner-only damage wave is separate.
            case 904 -> switch (ordinal) {
                case 0 -> List.of(new Attachment(3,1),new Attachment(4,2));
                case 1 -> List.of(new Attachment(5,2));
                case 5 -> List.of(new Attachment(7,1,30,-85,-1));
                default -> List.of();
            };
            // CNRobotRX78's per-ID robot type is initialized at 0x716110. Only types 0..2
            // attach the explosion to themselves on attack (0x717BCE..0x717C1E).
            case 60002,60013,60014 -> ordinal==0 ? List.of(new Attachment(0,1000)) : List.of();
            case 1084,1085 -> ordinal==1 ? List.of(inStage(12,100,Lifetime.SECOND_STAGE)) : List.of();
            // CNWraithSpectress 0x73E50A. Lilith has its own override.
            case 411 -> ordinal == 3 ? List.of(new Attachment(5, 1)) : List.of();
            // CNPoisonSpider and CNCursedSpider share 0x736570.
            case 421, 1092 -> ordinal == 0 ? List.of(new Attachment(1, 1000)) : List.of();
            // CNWisp 0x7705C7 and CNWaterSpiritHigher 0x76D061.
            case 603, 55017, 60009, 60115 -> ordinal == 1 ? List.of(new Attachment(3, 100)) : List.of();
            case 604, 60020 -> ordinal == 1 ? List.of(new Attachment(0, 1)) : List.of();
            // CNEvilEye's earthquake and other attacks use different flash slots at 0x745D8A.
            case 750, 751, 752, 55021 -> List.of(new Attachment(ordinal == 0 ? 5 : 1, 1));
            // The Hodor bomb takes off as the sixth-index attack reaches body frame 2.
            case 900 -> ordinal == 6 ? List.of(new Attachment(0, 100, 0, 0, 2)) : List.of();
            // CNNormalToy's eraser is released at body frame 3 (0x7AEB10).
            case 1032 -> ordinal == 1 ? List.of(new Attachment(0, 100, 0, 0, 3)) : List.of();
            // CNBraze 0x7B1630..0x7B1728: ground fire precedes the body, the upper flames follow it.
            case 1050 -> switch (ordinal) {
                case 2 -> List.of(new Attachment(0, 100));
                case 4 -> List.of(new Attachment(1, 100), new Attachment(2, -1), new Attachment(3, 200));
                default -> List.of();
            };
            // CNVapor: the attack-index jump table at 0x7B18B8 selects these three attachments.
            case 1051 -> switch (ordinal) {
                case 2 -> List.of(new Attachment(2, 100, 0, 0, -1, Lifetime.REMOVE_ON_END));
                case 3 -> List.of(new Attachment(1, 100, 0, 0, -1, Lifetime.REMOVE_ON_END));
                case 4 -> List.of(new Attachment(3, 100, 0, 0, -1, Lifetime.REMOVE_ON_END));
                default -> List.of();
            };
            // CNOvergrowth 0x7B11DC and 0x7B1203; attack slots 2 and 3 reuse the same body ANI.
            case 1052 -> ordinal == 3 ? List.of(new Attachment(1, 1), new Attachment(2, 2)) : List.of();
            // CNDog 0x7B5BB1.
            case 1073, 1074, 1075, 1076, 55006 -> ordinal == 0 ? List.of(new Attachment(0, 100)) : List.of();
            case 1093 -> List.of(new Attachment(1, 100)); // City Hall Gate 0x7B4F02.
            // CNLordofLight 0x74E3EB, 0x74E412, 0x74E439: stable insertion at the same priority.
            case 3000 -> ordinal == 2 ? List.of(new Attachment(4, 100), new Attachment(5, 100),
                    new Attachment(3, 100)) : List.of();
            // CNWraithLilith 0x73EB6F, 0x73EBF9, 0x73EC1D.
            case 50077, 50509 -> switch (ordinal) {
                case 4 -> List.of(new Attachment(6, 1, 0, -65, -1), new Attachment(7, 1, 0, -65, -1));
                case 5 -> List.of(new Attachment(8, 1));
                default -> List.of();
            };
            default -> List.of();
        };
    }

    private static List<Attachment> cannon(int x, int y, int releaseFrame) {
        return List.of(new Attachment(0, 100, 0, 0, releaseFrame), new Attachment(1, 200, x, y, releaseFrame));
    }
}
