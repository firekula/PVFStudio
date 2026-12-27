package studio.pvf.sceneedit;

import studio.pvf.core.PvfArchive;
import studio.pvf.preview.EntityScript;
import studio.pvf.preview.DungeonScript.Position;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Pure preparation for clone + map.lst registration + DGN binding; publishes nothing. */
public final class MapRegistration {
    private MapRegistration() {}
    public record Request(Set<String> paths, String sourcePath, String destinationPath, byte[] sourceBytes,
                          String sourceText, String mapListText, String dungeonPath, String dungeonText,
                          int maze, Position room, boolean boss, Integer requestedId, int maximumId,boolean hell) {
        public Request(Set<String> paths,String sourcePath,String destinationPath,byte[] sourceBytes,String sourceText,String mapListText,String dungeonPath,String dungeonText,int maze,Position room,boolean boss,Integer requestedId,int maximumId){this(paths,sourcePath,destinationPath,sourceBytes,sourceText,mapListText,dungeonPath,dungeonText,maze,room,boss,requestedId,maximumId,false);}
        public Request { paths = Set.copyOf(paths); sourceBytes = sourceBytes.clone(); }
        @Override public byte[] sourceBytes() { return sourceBytes.clone(); }
    }
    public record Prepared(int mapId, String destinationPath, byte[] mapBytes, String mapText, ScriptEdit listEdit, ScriptEdit dungeonEdit) {
        public Prepared { mapBytes = mapBytes.clone(); }
        @Override public byte[] mapBytes() { return mapBytes.clone(); }
    }
    public static Prepared prepare(Request request) throws IOException {
        String source = PvfArchive.normalizePath(request.sourcePath), destination = PvfArchive.normalizePath(request.destinationPath);
        EditSupport.reference(source,".map"); EditSupport.reference(destination,".map");
        if (!source.startsWith("map/") || !destination.startsWith("map/")) throw new IOException("MAP 必须在 map/ 下");
        if (!parent(source).equals(parent(destination))) throw new IOException("请复制到同目录，以保留 TIL/ANI 的相对引用");
        var paths = request.paths.stream().map(SceneCatalog::canonical).collect(java.util.stream.Collectors.toSet());
        if (!paths.contains(source)) throw new IOException("找不到要复制的源 MAP");
        if (paths.stream().anyMatch(p->p.equals(destination)||p.startsWith(destination+"/")||destination.startsWith(p+"/"))) throw new IOException("目标文件已存在或路径冲突");
        var catalog = EntityScript.catalog(request.mapListText); TreeSet<Integer> used = new TreeSet<>(catalog.keySet());
        var dungeon = DungeonDocument.parse(request.dungeonPath,request.dungeonText);
        // An unresolved binding is still a reference. Reusing its number would change an unrelated room.
        for(var entry:dungeon.mazes()){
            var layout=entry.layout();
            layout.maps().values().forEach(used::addAll);
            layout.bossMaps().values().forEach(used::addAll);
            if(layout.hell().mapId()>0)used.add(layout.hell().mapId());
        }
        int id;
        if (request.requestedId != null) id = request.requestedId;
        else {
            long next = 1;
            for (int candidate : used) { if (candidate < next) continue; if (candidate != next) break; next++; }
            if (next > request.maximumId) throw new IOException("没有可用的 MAP 编号"); id = (int)next;
        }
        if (id <= 0 || id > request.maximumId || used.contains(id)) throw new IOException("MAP 编号无效或已使用："+id);
        var list = SourceDocument.parse(request.mapListText);
        if (!list.diagnostics().isEmpty()) throw new IOException("map.lst 尚未完整解析");
        int at = request.mapListText.length(); String nl = list.newline();
        ScriptEdit listEdit = list.replace("注册 MAP",new SourceDocument.Range(at,at),EditSupport.leadingNewline(request.mapListText,at,nl)
                +id+"\t"+EditSupport.quote(destination.substring("map/".length()))+nl);
        ScriptEdit dungeonEdit;
        if(request.hell){var h=dungeon.hell(request.maze);if(!request.room.equals(h.position()))throw new IOException("请在深渊封印坐标克隆替换 MAP");dungeonEdit=dungeon.setHell(request.maze,new DungeonDocument.HellSettings(h.enabled(),h.excluded(),id,h.position(),h.hitCounts(),h.appearRate(),h.coinLimit()));}
        else {
            var layout = dungeon.mazes().get(request.maze).layout();
            var before = (request.boss ? layout.bossMaps() : layout.maps()).getOrDefault(request.room, List.of());
            List<Integer> after = List.of(id);
            if (before.size() > 1) {
                var index = SceneCatalog.build(paths, path -> path.equals("map/map.lst") ? request.mapListText : null);
                var matching = before.stream().filter(key -> source.equals(index.maps().get(key))).distinct().toList();
                if (matching.size() != 1) throw new IOException("无法唯一定位原候选，请核对所选地图与 map.lst");
                after = before.stream().map(key -> key.equals(matching.get(0)) ? id : key).toList();
            }
            dungeonEdit = dungeon.setCandidates(request.maze, request.room, request.boss, after);
        }
        return new Prepared(id,destination,request.sourceBytes,request.sourceText,listEdit,dungeonEdit);
    }
    private static String parent(String path) { return path.substring(0,path.lastIndexOf('/')+1); }
}
