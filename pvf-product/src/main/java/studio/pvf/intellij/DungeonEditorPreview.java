package studio.pvf.intellij;
import studio.pvf.preview.DungeonPreview;
/** One role decision feeds rendering, navigation choices and clone requests. */
final class DungeonEditorPreview {
    static DungeonPanel.Selection resolve(DungeonPreview dungeon,DungeonEditorPanel.Preview selected){
        var maze=dungeon.definition().mazes().get(selected.maze());
        var position=selected.position();
        var start=maze.starts().contains(position)?position:maze.starts().isEmpty()?null:maze.starts().getFirst();
        var boss=maze.bosses().contains(position)?position:maze.bosses().isEmpty()?null:maze.bosses().getFirst();
        var layout=dungeon.arrange(selected.maze(),start,boss,0,selected.hell());
        var room=layout.room(position);
        if(room==null){
            // A designer may have just bound a new cell. Keep it out of the simulated traversal until connected.
            if(!maze.maps().containsKey(position)&&!maze.bossMaps().containsKey(position))return null;
            boolean useBoss=maze.bosses().contains(position)||!maze.maps().containsKey(position);
            var choices=dungeon.candidates(selected.maze(),position,useBoss);
            room=new DungeonPreview.Room(position,maze.mask(position),false,useBoss,choices,0);
        }
        var map=room.map();
        if(!room.hell()&&selected.mapId()!=null)
            map=room.choices().stream().filter(m->m.id()==selected.mapId()).findFirst().orElse(map);
        return new DungeonPanel.Selection(dungeon,layout,room,map,true,true,0);
    }
}
