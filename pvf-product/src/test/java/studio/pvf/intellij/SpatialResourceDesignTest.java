package studio.pvf.intellij;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpatialResourceDesignTest {
    @Test void movingASelectedStageChangesBothCoordinatesInOneUndoCommand() throws Exception {
        String text="[area] 0 [district] 1 [stage] 3511 97 398 0 [/stage] [/area]";
        var layout=new RegionDesignPanel("stage-map",(v,e)->{},false).parse(text);
        assertEquals(text.replace("97 398","100 397"),layout.move(layout.shapes().getFirst(),3,-1).applyTo(text));
    }
    @Test void effectPointsPreserveTokenTypeAndCameraTracksRemainIndependent() throws Exception {
        String points="[point count] 1 [is loop] 0 [point datas] 1 2 3 -0.0f -1.0f";
        var track=new TrackDesignPanel("effect-points",(v,e)->{},true).parse(points);
        assertEquals(points.replace("-1.0f","1.5f"),track.edit(6,"1.5").applyTo(points));
        assertThrows(IOException.class,()->track.edit(0,"5"));
        String text="[move camera] [pause] 600 [/move camera] [zoom camera] [pause] 600 [/zoom camera]";
        var camera=new TrackDesignPanel("camera",(v,e)->{},false).parse(text);
        assertEquals(text.replace("600 [/zoom","610 [/zoom"),camera.edit(1,"610").applyTo(text));
    }
    @Test void tileCellUsesTheFourteenColumnStride() throws Exception {
        String row = "0 ".repeat(14);
        String text = "[image] `map.img` 3\r\n[pass type]\r\n" + row + "\r\n" + row + "[/pass type]";
        var model = new TileDesignPanel((v,e)->{},false).parse(text);
        var edit = model.paint(1,2,2);
        assertEquals(text.replace(row+"[/pass type]","0 0 2 "+"0 ".repeat(11)+"[/pass type]"),edit.applyTo(text));
        assertThrows(IOException.class,()->model.paint(1,3,4));
    }
    @Test void chooseOneRectangleWithinRepeatedAreas() throws Exception {
        String text = "[town] [index] 1 [area] [index] 0 [real rect] 9 157 1557 355 "
                + "[project rect] 9 15 438 268 [/area] [/town]";
        var model = new RegionDesignPanel("minimap",(v,e)->{},false).parse(text);
        var lefts = model.fields().stream().filter(f->f.label().equals("左")).toList();
        assertEquals(2,lefts.size());
        assertEquals(text.replace("[project rect] 9","[project rect] 12"),
                model.edit(lefts.get(1),"12").applyTo(text));
        assertThrows(IOException.class,()->model.edit(lefts.get(0),"2000"));
    }
    @Test void repeatedNativeTownRectanglesAndWorldGatesKeepTheirOrder() throws Exception {
        String town = "[area] 0 `demo.map` `[minimap rect]` 40 50 80 90 `[/minimap rect]` `[normal]` [/area]";
        var panel = new RegionDesignPanel("town",(v,e)->{},false);
        var area = panel.parse(town);
        assertEquals(town.replace("40 50","42 50"),area.edit(area.fields().get(2),"42").applyTo(town));
        String wdm = "[dungeon] 21 -1 23 5 [/dungeon] [minimap points] 560 62 [/minimap points]";
        var world = new RegionDesignPanel("worldmap",(v,e)->{},false).parse(wdm);
        assertEquals(wdm.replace("21 -1","22 -1"),world.edit(world.fields().getFirst(),"22").applyTo(wdm));
        assertEquals(1,world.shapes().size());
    }
}
