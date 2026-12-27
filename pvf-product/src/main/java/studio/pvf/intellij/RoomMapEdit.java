package studio.pvf.intellij;

import studio.pvf.preview.DungeonPreview;
import studio.pvf.preview.DungeonScript;
import studio.pvf.preview.DungeonScript.Position;
import studio.pvf.preview.EntityScript;
import studio.pvf.preview.GameScript;
import studio.pvf.preview.ResourceScript;
import studio.pvf.sceneedit.DungeonDocument;
import studio.pvf.sceneedit.EntryId;
import studio.pvf.sceneedit.MapDocument;
import studio.pvf.sceneedit.MapRegistration;
import studio.pvf.sceneedit.SceneCatalog;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** A proposed placement edit is tied to the exact role, room, DGN and displayed MAP. */
record RoomMapEdit(Target target, long version, ScriptEdit change) {
    record Target(String dungeonText, int maze, Position position, boolean boss, boolean hell,
                  int id, MapDocument document, boolean automatic, List<Integer> choices, List<String> uses,
                  Map<EntryId,String> names) {
        static Target resolve(String dungeonText, int maze, DungeonPanel.Selection selected, String raw) throws IOException {
            return resolve(dungeonText,maze,selected,raw,null);
        }
        static Target resolve(String dungeonText,int maze,DungeonPanel.Selection selected,String raw,GameScript.Lookup lookup) throws IOException {
            var room = selected.room();
            var map = selected.map();
            if (map == null || raw == null) throw new IOException("此房间缺少可读取的地图");
            var document = MapDocument.parse(map.path(), normalize(raw));
            if (!document.source().diagnostics().isEmpty())
                throw new IOException(document.source().diagnostics().getFirst().message());
            var layout = selected.layout().maze();
            var fixed = room.boss() ? layout.bossMaps() : layout.maps();
            var choices = room.choices().stream().map(DungeonPreview.MapChoice::id).toList();
            if (!choices.contains(map.id())) throw new IOException("所选地图不属于此房间");
            return new Target(dungeonText, maze, room.position(), room.boss(), room.hell(), map.id(), document,
                    !room.hell() && !fixed.containsKey(room.position()), choices, references(selected.dungeon(), map),
                    lookup==null?Map.of():names(document,lookup));
        }
        /** Labels are optional. A missing definition must not prevent editing a valid placement. */
        static Map<EntryId,String> names(MapDocument document,GameScript.Lookup source){
            var lookup=GameScript.boundedLookup(source,256,8L*1024*1024);
            var labels=new java.util.HashMap<EntryId,String>();
            var catalogs=new java.util.EnumMap<EntityScript.Kind,Map<Integer,String>>(EntityScript.Kind.class);
            var names=new java.util.HashMap<String,String>();
            var strings=new GameScript.Strings(lookup,new ArrayList<>());
            for(var entry:document.entries()){
                var kind=switch(entry.type()){
                    case NPC->EntityScript.Kind.NPC;
                    case MONSTER->EntityScript.Kind.MONSTER;
                    case PASSIVE->EntityScript.Kind.PASSIVE;
                    default->null;
                };
                if(kind==null)continue;
                try{
                    if(!catalogs.containsKey(kind)){
                        catalogs.put(kind,Map.of());
                        var list=lookup.read(kind.list());
                        if(list!=null)catalogs.put(kind,EntityScript.catalog(list));
                    }
                    String ref=catalogs.get(kind).get(entry.definitionId());
                    if(ref==null)continue;
                    for(String path:ResourceScript.animationCandidates(kind.list(),ref)){
                        if(!names.containsKey(path)){
                            var text=lookup.read(path);
                            String name=text==null?"":strings.resolve(GameScript.value(GameScript.fields(text),"name")).strip();
                            names.put(path,name.contains("::")?"":name);
                        }
                        String name=names.get(path);
                        if(name.isEmpty())continue;
                        if(name.length()<=80&&name.chars().noneMatch(Character::isISOControl))labels.put(entry.id(),name);
                        break;
                    }
                }catch(GameScript.LimitExceeded limit){break;}
                catch(IOException unavailable){ /* Show the native object number instead. */ }
            }
            return Map.copyOf(labels);
        }
        String path() { return document.path(); }
        private static List<String> references(DungeonPreview dungeon, DungeonPreview.MapChoice selected) {
            var result = new ArrayList<String>();
            var mazes = dungeon.definition().mazes();
            for (int i = 0; i < mazes.size(); i++) {
                var maze = mazes.get(i);
                for (int y = 0; y < maze.height(); y++) for (int x = 0; x < maze.width(); x++) {
                    var p = new Position(x, y);
                    boolean boss = maze.bosses().contains(p);
                    boolean seal = p.equals(maze.hell().position()) && maze.hell().mapId() == selected.id();
                    if (maze.mask(p) == 0 && maze.width() * maze.height() > 1 && !seal && !boss
                            && !maze.starts().contains(p) && !maze.maps().containsKey(p) && !maze.bossMaps().containsKey(p)) continue;
                    // A boss candidate can also be an ordinary room when another boss location wins.
                    boolean ordinary = !boss || maze.bosses().size() > 1 || maze.maps().containsKey(p);
                    if (seal || ordinary && contains(dungeon.candidates(i, p, false), selected)
                            || (boss || maze.bossMaps().containsKey(p)) && contains(dungeon.candidates(i, p, true), selected))
                        result.add("布局 " + (i + 1) + " " + p);
                }
            }
            return List.copyOf(result);
        }
        private static boolean contains(List<DungeonPreview.MapChoice> choices, DungeonPreview.MapChoice map) {
            return choices.stream().anyMatch(choice -> choice.path().equals(map.path()));
        }
    }

    static String normalize(String raw) { return raw.replace("\r\n", "\n").replace('\r', '\n'); }

    String privateText(String raw) throws IOException {
        String text = normalize(raw);
        if (!target.document().source().text().equals(text)) throw new IOException("地图内容已变化，请刷新房间后重试");
        String expected = change.applyTo(text);
        var endings = new PvfStudioFrame.Newlines(raw);
        long revision = 0;
        for (var part : change.replacements().stream().sorted(Comparator.comparingInt(ScriptEdit.Replacement::start).reversed()).toList()) {
            String next = text.substring(0, part.start()) + part.value() + text.substring(part.end());
            endings.recordChange(text, next, part.start(), part.expected(), part.value(), revision, revision + 1);
            text = next;
            revision++;
        }
        if (!expected.equals(text)) throw new IOException("地图修改范围不一致");
        return detachAutomaticMembership(endings.restore(text, revision));
    }

    // Remove only known tokens in the new file. Leave comments, spacing and unrelated sections untouched.
    private static String detachAutomaticMembership(String text) throws IOException {
        var source = SourceDocument.parse(text);
        if (!source.diagnostics().isEmpty()) throw new IOException("地图存在未解析的内容，无法复制");
        var edits = new ArrayList<ScriptEdit.Replacement>();
        boolean open = false;
        for (var section : source.sections()) {
            if (section.tag().equals("dungeon")) {
                open = true;
                edits.add(source.replacement(section.heading().range(), ""));
                for (var value : section.values()) {
                    try {
                        if (value.kind() != SourceDocument.Kind.ATOM) throw new NumberFormatException();
                        Integer.parseInt(value.raw());
                    } catch (NumberFormatException invalid) {
                        throw new IOException("地图的 [dungeon] 含有未知编号，无法安全创建独立副本");
                    }
                    edits.add(source.replacement(value.range(), ""));
                }
            } else if (section.tag().equals("/dungeon")) {
                if (!open || !section.values().isEmpty()) throw new IOException("地图的 [/dungeon] 结构不完整");
                edits.add(source.replacement(section.heading().range(), ""));
                open = false;
            } else open = false;
        }
        String result = new ScriptEdit("解除新地图的自动选图关联", text, edits).applyTo(text);
        if (!DungeonScript.map(result).dungeons().isEmpty()) throw new IOException("新地图仍在自动选图池内");
        return result;
    }

    MapRegistration.Prepared preparePrivate(MapRegistration.Request request) throws IOException {
        if (!target.path().equals(request.sourcePath()) || !target.dungeonText().equals(normalize(request.dungeonText()))
                || target.maze() != request.maze() || !target.position().equals(request.room())
                || target.hell() != request.hell() || target.boss() != request.boss())
            throw new IOException("房间或地图已切换，未写入草稿");
        var catalog = SceneCatalog.build(request.paths(), p -> p.equals("map/map.lst") ? request.mapListText() : null);
        if (!target.path().equals(catalog.maps().get(target.id()))) throw new IOException("地图索引已变化，请重新选择");
        String text = privateText(request.sourceText());
        var ready = MapRegistration.prepare(request);
        var binding = ready.dungeonEdit();
        if (target.automatic() && target.choices().size() > 1) {
            var others = target.choices().stream().map(id -> id == target.id() ? ready.mapId() : id).toList();
            var dungeon = DungeonDocument.parse(request.dungeonPath(), request.dungeonText());
            binding = dungeon.setCandidates(target.maze(), target.position(), target.boss(), others);
        }
        return new MapRegistration.Prepared(ready.mapId(), ready.destinationPath(), ready.mapBytes(), text, ready.listEdit(), binding);
    }
}
