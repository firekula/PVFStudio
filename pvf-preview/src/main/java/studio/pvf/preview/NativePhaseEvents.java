package studio.pvf.preview;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** ACT1 state-callback transitions. The table is keyed by resource, attack slot and ANI reference. */
final class NativePhaseEvents {
    private record Key(String path, int slot, String motion) {}
    private static final Map<Key, List<BattlePhase>> EVENTS = read();

    private NativePhaseEvents() {}

    private static String normalize(String s) {
        return s.replace((char) 92, '/').toLowerCase(Locale.ROOT);
    }

    static List<BattlePhase> select(String path, int slot, String motion) {
        return EVENTS.getOrDefault(new Key(normalize(path), slot, normalize(motion)), List.of());
    }

    private static Map<Key, List<BattlePhase>> read() {
        var table = new HashMap<Key, List<BattlePhase>>();
        try (var stream = NativePhaseEvents.class.getResourceAsStream("act1-phase-events.tsv")) {
            if (stream == null) return Map.of();
            var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            for (String row; (row = reader.readLine()) != null;) {
                if (row.isBlank() || row.startsWith("#")) continue;
                var r = row.split("\t", -1);
                if (!r[0].equals("PHASE") || r.length < 8) throw new IOException("阶段事件列数不足：" + row);
                var key = new Key(normalize(r[2]), Integer.parseInt(r[3]), normalize(r[4]));
                var kind = BattlePhase.Type.valueOf(r[6].toUpperCase(Locale.ROOT));
                BattlePhase event = switch (kind) {
                    case LIFT -> BattlePhase.lift(Integer.parseInt(r[7]), Integer.parseInt(r[8]));
                    case HOVER -> BattlePhase.hover(Integer.parseInt(r[7]), Integer.parseInt(r[8]));
                    case RAIN -> BattlePhase.rain(Integer.parseInt(r[7]), Integer.parseInt(r[8]), r[9],
                            Integer.parseInt(r[10]), Integer.parseInt(r[11]), Integer.parseInt(r[12]));
                    case FALL -> BattlePhase.fall(Arrays.stream(r).skip(7).mapToInt(Integer::parseInt).toArray());
                    case LAND -> BattlePhase.land(Integer.parseInt(r[7]), Integer.parseInt(r[8]));
                };
                table.computeIfAbsent(key, ignored -> new ArrayList<>()).add(event);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        table.replaceAll((k, v) -> List.copyOf(v));
        return Map.copyOf(table);
    }
}
