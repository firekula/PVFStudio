package studio.pvf.preview;

import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.WeakHashMap;

/** Native IMG trim rectangles can still contain an entirely transparent frame or trailing empty rows. */
final class SpriteInkBounds {
    private final WeakHashMap<BufferedImage,Rectangle> cache=new WeakHashMap<>();
    Rectangle2D of(PreviewRenderer.Prepared sprite,boolean mirrored) {
        Rectangle pixels=cache.computeIfAbsent(sprite.image(),SpriteInkBounds::inspect);
        if(pixels.isEmpty())return new Rectangle2D.Double();
        return (mirrored?sprite.mirroredTransform():sprite.transform()).createTransformedShape(pixels).getBounds2D();
    }
    private static Rectangle inspect(BufferedImage image) {
        int width=image.getWidth(),height=image.getHeight(),left=width,top=height,right=-1,bottom=-1;
        if(!image.getColorModel().hasAlpha())return new Rectangle(0,0,width,height);
        int[] row=new int[width];
        for(int y=0;y<height;y++){
            image.getRGB(0,y,width,1,row,0,width);
            for(int x=0;x<width;x++)if((row[x]>>>24)!=0){
                left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=y;
            }
        }
        return right<left?new Rectangle():new Rectangle(left,top,right-left+1,bottom-top+1);
    }
}
