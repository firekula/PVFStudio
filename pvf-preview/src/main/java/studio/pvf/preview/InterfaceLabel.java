package studio.pvf.preview;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Text controls use a width-limited box, alignment, style bits and RGB from the UI document. */
final class InterfaceLabel {
    private InterfaceLabel(){}
    static BufferedImage image(String text,List<String> params)throws IOException{
        int width=Math.max(1,Math.min(4096,EntityScript.integer(params,1)));
        int align=EntityScript.integer(params,2),maxLines=EntityScript.integer(params,5);
        boolean outline=EntityScript.integer(params,3)!=0,bold=EntityScript.integer(params,4)!=0;
        var rgb=new int[3];
        for(int i=0;i<3;i++)rgb[i]=Math.max(0,Math.min(255,EntityScript.integer(params,i+6)));
        Font font=new Font("SimSun",bold?Font.BOLD:Font.PLAIN,12);
        var probe=new BufferedImage(1,1,BufferedImage.TYPE_INT_ARGB);
        var metrics=probe.createGraphics();
        List<String> lines=new ArrayList<>();
        int lineHeight,ascent;
        try{
            var fm=metrics.getFontMetrics(font);
            lineHeight=fm.getHeight();ascent=fm.getAscent();
            int limit=maxLines<=0?64:Math.min(64,maxLines);
            StringBuilder line=new StringBuilder();int used=0;
            for(int i=0;i<text.length() && lines.size()<limit;i++){
                char c=text.charAt(i);
                if(c=='\r')continue;
                int advance=fm.charWidth(c);
                if(c=='\n'||used+advance>width && line.length()>0){
                    lines.add(line.toString());line.setLength(0);used=0;
                    if(c=='\n')continue;
                }
                line.append(c);used+=advance;
            }
            if(lines.size()<limit)lines.add(line.toString());
        }finally{metrics.dispose();}
        var image=new BufferedImage(width+2,2+Math.max(1,lines.size())*lineHeight,BufferedImage.TYPE_INT_ARGB);
        var g=image.createGraphics();
        try{
            g.setFont(font);g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
            int y=ascent+1;
            for(String line:lines){
                int advance=g.getFontMetrics().stringWidth(line);
                int x=1+(align==2?width-advance:align==1?(width-advance)/2:0);
                if(outline){
                    g.setColor(Color.BLACK);
                    for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++)if(dx!=0||dy!=0)g.drawString(line,x+dx,y+dy);
                }
                g.setColor(new Color(rgb[0],rgb[1],rgb[2]));g.drawString(line,x,y);y+=lineHeight;
            }
        }finally{g.dispose();}
        return image;
    }
}
