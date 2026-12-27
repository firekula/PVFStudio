package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import studio.pvf.preview.*;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GameResourcesTest {
    @Test void repeatedParticlesShareTheJumpButDifferentSourceFramesAndVariationsDoNot() throws Exception {
        var a=draw("one",2,"same.img");
        var b=draw("two",2,"same.img");
        var c=draw("three",3,"same.img");
        var d=draw("four",2,"variation.img");
        var frame=new GamePreview.Rendered(List.of(a,b,c,d),new Rectangle2D.Double(),250,List.of());
        var rows=GameResourcePanel.visibleLayers(frame,Map.of());
        assertEquals(3,rows.size());
        assertEquals(2,rows.getFirst().count());
        assertEquals(a.layer(),rows.getFirst().layer());
        assertEquals(3,rows.get(1).layer().frameIndex());
        assertEquals("variation.img",rows.getLast().draw().prepared().source().img());
    }

    private static GamePreview.Draw draw(String key,int index,String image) throws Exception {
        var pixels=new BufferedImage(2,2,BufferedImage.TYPE_INT_ARGB);
        pixels.setRGB(0,0,0xff008800);
        var sprite=new NpkResources.Sprite(pixels,0,0,2,2,Path.of("sample.npk"),image,4,4);
        var source=ResourceScript.animation("[FRAME000] [IMAGE] `sample.img` 4").frames().getFirst();
        return new GamePreview.Draw(PreviewRenderer.prepare(source,sprite),0,0,false,"粒子",1,Double.NaN,false,
                new AnimationLayer(key,"粒子 "+key,"effect/test.ani",index));
    }

    @Test void missingArtworkDoesNotRemoveRealFileTargetsOrCreateImaginaryFiles(){
        var data=Map.of("character/gunner/gunner.chr","[waiting motion] `pose.ani`",
                "character/gunner/pose.ani","[FRAME000] [IMAGE] `pose.img` 1",
                "skill/gunner/wave.ani","[FRAME000] [IMAGE] `effect.img` 2",
                "skill/gunner/test.skl","[effect] `wave.ani` `broken.ani` [icon] `face.img` 42 `face.img` 43");
        String path="skill/gunner/test.skl";
        var refs=GameResources.collect(path,data.get(path),null,GamePreview.Options.defaults(),data.keySet(),
                data::get,null,List.of("bad.ani","skill/gunner/wave.ani"),List.of(),"");
        assertEquals(List.of(42,43),refs.files().stream().filter(GameResources.Target::image).map(GameResources.Target::imageIndex).toList());
        assertEquals(1,refs.files().stream().filter(r->r.path().equals("skill/gunner/wave.ani")).count());
        assertTrue(refs.files().stream().filter(f->!f.image()).allMatch(f->data.containsKey(f.path())));
        assertTrue(refs.files().stream().anyMatch(f->f.owner().equals("character/gunner/gunner.chr")));
        assertTrue(refs.notes().stream().anyMatch(s->s.contains("broken.ani")));
        assertNull(refs.thumbnail(refs.files().getFirst()).icon());
    }

    @Test void wideAndNarrowDescriptionUseTheSameDecodedContent() throws Exception {
        var info=GameItemInfo.read("sample/fixture.skl","[name] `기술` [name2] `Example` [command key explain] `커맨드 : → ← ⓩ` "
                +"[explain] `"+("这里是一段会换行的说明。".repeat(14))+"\\n第二行`",p->null,1);
        SwingUtilities.invokeAndWait(()->{
            var panel=new GameTooltipPanel(true);
            panel.showItem(info);
            var viewport=new JViewport();
            viewport.setView(panel);
            viewport.setSize(540,600);
            int wide=panel.getPreferredSize().height;
            viewport.setSize(216,600);
            int narrow=panel.getPreferredSize().height;
            assertTrue(narrow>wide,"Description must wrap on resize");
            panel.setSize(216,narrow);
            var result=new BufferedImage(216,narrow,BufferedImage.TYPE_INT_ARGB);
            var g=result.createGraphics();
            try{panel.paint(g);}finally{g.dispose();}
            assertEquals("기술",panel.item().name());
            for(int cp:"기술 文字 → ← ⓩ".codePoints().toArray()){
                Font glyph=GameTooltipPanel.glyphFont(panel.getFont(),cp);
                if(panel.getFont().canDisplay(cp))assertEquals(panel.getFont(),glyph);
                if(new Font("Malgun Gothic",Font.PLAIN,15).canDisplay(cp))assertTrue(glyph.canDisplay(cp));
            }
        });
    }
}
