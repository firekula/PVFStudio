package studio.pvf.intellij;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.*;

/** Application mark for the window, about dialog and launcher. Content art comes from the client. */
final class StudioArt {
    private StudioArt(){}
    static Icon brand(int size){return new Mark(size);}
    static java.util.List<Image> windowIcons(){
        var icons=new java.util.ArrayList<Image>();
        for(int size:new int[]{16,20,24,32,40,48,64,128,256}){
            var image=new java.awt.image.BufferedImage(size,size,java.awt.image.BufferedImage.TYPE_INT_ARGB);
            var g=image.createGraphics();
            try{
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(EditorStyle.chrome());g.fillRoundRect(0,0,size,size,size/3,size/3);
                int margin=Math.max(1,size/10);
                brand(size-2*margin).paintIcon(null,g,margin,margin);icons.add(image);
            }finally{g.dispose();}
        }
        return java.util.List.copyOf(icons);
    }
    private record Mark(int size) implements Icon{
        public int getIconHeight(){return size;}
        public int getIconWidth(){return size;}
        public void paintIcon(Component c,Graphics graphics,int x,int y){
            Graphics2D g=(Graphics2D)graphics.create();
            try{
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.translate(x,y);g.scale(size/48d,size/48d);
                g.setColor(EditorStyle.jade());
                shape(g,5,2,30,2,43,15,43,46,33,46,33,24,24,19,15,24,15,46,5,46);
                g.setColor(EditorStyle.dark()?new Color(0x9cf7d5):new Color(0x20ad91));
                shape(g,32,2,44,14,32,14);
                g.setColor(new Color(0x2ab795));
                shape(g,19,27,24,24,29,27,29,40,19,45);
            }finally{g.dispose();}
        }
    }
    private static void shape(Graphics2D g,int... points){
        var p=new Path2D.Float();p.moveTo(points[0],points[1]);
        for(int i=2;i<points.length;i+=2)p.lineTo(points[i],points[i+1]);p.closePath();g.fill(p);
    }
}
