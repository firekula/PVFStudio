package studio.pvf.preview;

import org.junit.jupiter.api.Test;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class LayerPickingTest {
    @Test void picksOnlyPaintedPixelsThroughRotationScaleTrimAndMirror() throws Exception {
        var frame=ResourceScript.animation("[FRAME000] [IMAGE] `body.img` 0 [IMAGE POS] -9 5 [IMAGE RATE] 2 1.5 [IMAGE ROTATE] 0.42").frames().get(0);
        var pixels=new BufferedImage(3,3,BufferedImage.TYPE_INT_ARGB);
        pixels.setRGB(2,1,0xff2244aa);
        var sprite=new NpkResources.Sprite(pixels,7,4,32,32,Path.of("fixture.npk"),"body.img",0,0);
        var prepared=PreviewRenderer.prepare(frame,sprite);
        for(boolean mirror:new boolean[]{false,true}){
            var transform=mirror?prepared.mirroredTransform():prepared.transform();
            var opaque=transform.transform(new Point2D.Double(2.5,1.5),null);
            var clear=transform.transform(new Point2D.Double(.5,1.5),null);
            assertTrue(prepared.contains(opaque.getX(),opaque.getY(),mirror));
            assertFalse(prepared.contains(clear.getX(),clear.getY(),mirror));
        }
    }
}
