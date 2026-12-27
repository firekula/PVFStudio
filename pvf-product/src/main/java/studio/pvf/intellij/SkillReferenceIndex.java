package studio.pvf.intellij;

import studio.pvf.preview.CharacterAppearance;
import studio.pvf.preview.GameScript;
import studio.pvf.preview.ResourceScript;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import studio.pvf.workspace.BinaryView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/** Skill numbers are local to the job registry. The same number can name a different skill in every job. */
final class SkillReferenceIndex {
    private record Job(String index, String name, Set<String> targetIds, Set<String> skillPaths) {}
    private final List<Job> jobs = new ArrayList<>();

    boolean load(String target, Set<String> paths, GameScript.Lookup lookup, BooleanSupplier cancelled) {
        String master = "skill/skilllist.lst";
        boolean incomplete = false;
        try {
            for (var entry : catalog(master, lookup).entrySet()) {
                if (cancelled.getAsBoolean()) break;
                String registry = resolve(master, entry.getValue(), paths);
                if (registry == null) {
                    incomplete = true;
                    continue;
                }
                try {
                    var ids = new HashSet<String>();
                    var owners = new HashSet<String>();
                    for (var skill : catalog(registry, lookup).entrySet()) {
                        String path = resolve(registry, skill.getValue(), paths);
                        if (path != null) owners.add(path);
                        if (target.equals(path)) ids.add(Integer.toString(skill.getKey()));
                    }
                    if (!ids.isEmpty()) jobs.add(new Job(Integer.toString(entry.getKey()), jobName(entry.getKey(), registry), ids, owners));
                } catch (IOException | IllegalArgumentException unreadable) {
                    incomplete = true;
                }
            }
        } catch (IOException | IllegalArgumentException unreadable) {
            incomplete = true;
        }
        return !incomplete;
    }

    private static Map<Integer, String> catalog(String path, GameScript.Lookup lookup) throws IOException {
        String text = lookup.read(path);
        if (text == null || BinaryView.isView(text)) throw new IOException("技能索引不可读 " + path);
        return GameScript.catalog(text);
    }

    private static String jobName(int index, String registry) {
        if (index >= 0 && index < CharacterAppearance.JOBS.size()) return CharacterAppearance.JOBS.get(index);
        String name = registry.substring(registry.lastIndexOf('/') + 1);
        return name.endsWith("skill.lst") ? name.substring(0, name.length() - "skill.lst".length()) : "";
    }

    private static String resolve(String owner, String ref, Set<String> paths) {
        for (String path : ResourceScript.animationCandidates(owner, ref)) if (paths.contains(path)) return path;
        return null;
    }

    boolean mayReference(String owner) {
        return !jobs.isEmpty() && (owner.endsWith(".skl") || owner.endsWith(".equ")
                || owner.endsWith(".chr") || owner.endsWith(".aic"));
    }

    void find(String owner, SourceDocument script, BiConsumer<Token, String> hit) {
        for (var job : jobs) {
            if (owner.endsWith(".equ")) {
                for (var section : script.sections("skill levelup")) {
                    var values = section.values();
                    if (values.size() % 3 != 0) continue;
                    for (int i = 0; i < values.size(); i += 3) {
                        if (matchesJob(values.get(i), job) && job.targetIds.contains(values.get(i + 1).value()))
                            hit.accept(values.get(i + 1), "装备技能加成");
                    }
                }
            } else if (owner.endsWith(".skl") && job.skillPaths.contains(owner)) {
                pairs(script, "pre required skill", job, "前置技能", hit);
            } else if (owner.endsWith(".chr") && script.sections("job").stream()
                    .anyMatch(s -> s.values().size() == 1 && matchesJob(s.values().getFirst(), job))) {
                pairs(script, "skill", job, "职业技能", hit);
            } else if (owner.endsWith(".aic") && script.sections("minimum info").stream()
                    .anyMatch(s -> s.values().size() >= 2 && s.values().get(1).value().equals(job.index))) {
                pairs(script, "skill", job, "AI 角色技能", hit);
                pairs(script, "quick skill", job, "AI 角色快捷技能", hit);
            }
        }
    }

    private static boolean matchesJob(Token token, Job job) {
        return !job.name.isEmpty() && token.value().toLowerCase(Locale.ROOT).equals("[" + job.name + "]");
    }

    private static void pairs(SourceDocument script, String tag, Job job, String kind, BiConsumer<Token, String> hit) {
        for (var section : script.sections(tag)) {
            var values = section.values();
            if (values.size() % 2 != 0) continue;
            for (int i = 0; i < values.size(); i += 2) {
                if (job.targetIds.contains(values.get(i).value())) hit.accept(values.get(i), kind);
            }
        }
    }
}
