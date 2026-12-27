package studio.pvf.intellij;

import studio.pvf.preview.GameItemInfo;
import studio.pvf.preview.NpkResources;
import studio.pvf.preview.GameScript;

import javax.swing.JPanel;
import javax.swing.Scrollable;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Compact ACT1 hover card and a wider, readable document view share the same supported glyph runs. */
final class GameTooltipPanel extends JPanel implements Scrollable {
    private static final int CARD_WIDTH=234;
    private static final int MARGIN=7;
    private static final List<Font> FALLBACKS=List.of("Malgun Gothic","Microsoft YaHei UI","Noto Sans CJK KR",
            "Segoe UI Symbol","Noto Sans Symbols 2",Font.DIALOG).stream().map(f->new Font(f,Font.PLAIN,16)).toList();
    static final int DISPLAY_FONT_SIZE=16;
    private static final int LINE_HEIGHT=17;
    private final boolean detail;
    private final int padding,iconSize,lineHeight;
    private static final Color NORMAL=new Color(250,250,250);
    private static final Color BONUS=new Color(106,221,249);
    private static final Color FLAVOR=new Color(177,177,177);

    private GameItemInfo item;
    private BufferedImage icon;
    private String status="";
    private Card layout;

    private record Text(TextLayout value,int x,int baseline,Color color){}
    private record Card(int width,int height,int divider,List<Text> text){}

    GameTooltipPanel(){this(false);}
    GameTooltipPanel(boolean detail) {
        this.detail=detail;
        padding=detail?18:7;
        iconSize=detail?40:28;
        lineHeight=detail?25:LINE_HEIGHT;
        setName("game-item-info");
        // Retain the original compact tooltip face. The document page uses the UI typeface.
        setFont(detail?new Font("Microsoft YaHei UI",Font.PLAIN,15):new Font("SimSun",Font.PLAIN,DISPLAY_FONT_SIZE));
        setOpaque(false);
    }

    void showItem(GameItemInfo value) {
        showItem(value,null);
    }

    void showItem(GameItemInfo value,BufferedImage image) {
        item=value;
        icon=image;
        status="";
        getAccessibleContext().setAccessibleName(value.tooltip().heading());
        invalidateCard();
    }

    void showStatus(String value) {
        item=null;
        icon=null;
        status=value;
        getAccessibleContext().setAccessibleName(value);
        invalidateCard();
    }

    GameItemInfo item(){return item;}

    static BufferedImage readIcon(String text,NpkResources resources) throws IOException {
        if(resources==null)return null;
        var ref=ContentImages.reference(GameScript.fields(text));
        if(ref==null||ref.animation())return null;
        return resources.sprite(ref.path(),ref.index()).image();
    }

    private void invalidateCard(){
        layout=null;
        revalidate();
        repaint();
    }

    private int cardWidth(){
        int available=getParent()==null?getWidth():getParent().getWidth();
        int limit=detail?740:CARD_WIDTH;
        return available<=0?limit:Math.min(limit,Math.max(80,available-2*MARGIN));
    }

    static Font glyphFont(Font base,int cp){
        if(base.canDisplay(cp))return base;
        for(Font candidate:FALLBACKS)if(candidate.canDisplay(cp))return candidate.deriveFont(base.getStyle(),base.getSize2D());
        return base;
    }

    private static AttributedString styled(String text,Font font){
        var result=new AttributedString(text);
        int start=0;
        Font last=null;
        for(int i=0;i<text.length();){
            int code=text.codePointAt(i);
            Font current=glyphFont(font,code);
            if(last!=null&&!last.equals(current)){
                result.addAttribute(TextAttribute.FONT,last,start,i);
                start=i;
            }
            last=current;
            i+=Character.charCount(code);
        }
        if(last!=null)result.addAttribute(TextAttribute.FONT,last,start,text.length());
        return result;
    }

    private Card card(){
        int width=cardWidth();
        if(layout!=null&&layout.width()==width)return layout;
        var lines=new Lines(width);
        int divider=0;
        if(item==null){
            lines.block(status,getFont(),padding,NORMAL);
        }else{
            var tip=item.tooltip();
            int start=padding;
            if(icon!=null){
                if(detail)start+=iconSize+12;
                else lines.y+=iconSize+4;
            }
            Color title=titleColor(item);
            String heading=tip.heading(),second=item.english().equals(item.name())?"":item.english();
            if(StudioContents.korean(item.name())&&!second.isBlank()&&!StudioContents.korean(second)
                    &&!second.startsWith("<")&&heading.startsWith(item.name())){
                heading=second+heading.substring(item.name().length());
                second=(detail?"韩文原名  ":"")+item.name();
            }
            lines.block(heading,detail?getFont().deriveFont(Font.BOLD,18f):getFont(),start,title);
            if(!second.isBlank()){
                lines.block(second,detail?getFont().deriveFont(13f):getFont(),start,detail&&tip.skill()?FLAVOR:title);
            }
            if(detail){
                if(icon!=null)lines.y=Math.max(lines.y,padding+iconSize);
                divider=lines.y+12;
                lines.y=divider+12;
            }else lines.y+=7;
            for(var row:tip.lines()){
                if(row.left().isEmpty()&&row.right().isEmpty()){lines.y+=detail?14:8;continue;}
                Color ink=switch(row.ink()){
                    case NORMAL -> NORMAL;
                    case BONUS -> BONUS;
                    case FLAVOR -> FLAVOR;
                };
                if(detail&&row.left().startsWith("操作指令："))ink=BONUS;
                if(!lines.pair(row.left(),row.right(),ink)){
                    lines.block(row.left(),getFont(),padding,ink);
                    lines.block(row.right(),getFont(),padding,ink);
                }
            }
            if(detail&&tip.skill()){
                // Some archives provide a brief description and a separate expanded one.
                var shown=new java.util.HashSet<String>();
                tip.lines().forEach(row->shown.add(row.left().strip()));
                for(String part:item.explanation().split("\n\n")){
                    var value=part.strip();
                    if(value.isEmpty()||!shown.add(value)||value.startsWith("配置触发条件")
                            ||value.matches("(?s)^(操作指令|操作命令|커맨드|Command)\\h*[:：].*")
                            ||shown.contains("操作指令："+value))continue;
                    lines.y+=10;
                    lines.block(value,getFont(),padding,FLAVOR);
                }
            }
        }
        layout=new Card(width,Math.max(28,lines.y+padding),divider,List.copyOf(lines.runs));
        return layout;
    }

    private final class Lines{
        final FontRenderContext context=getFontMetrics(getFont()).getFontRenderContext();
        final ArrayList<Text> runs=new ArrayList<>();
        final int end;
        int y=padding;
        Lines(int width){end=width-padding;}
        boolean pair(String left,String right,Color ink){
            if(right.isBlank()||left.contains("\n")||right.contains("\n")||left.length()+right.length()>256)return false;
            var l=left.isEmpty()?null:new TextLayout(styled(left,getFont()).getIterator(),context);
            var r=new TextLayout(styled(right,getFont()).getIterator(),context);
            int boundary=end-(int)Math.ceil(r.getAdvance());
            if(boundary<padding+(l==null?0:l.getAdvance()+6))return false;
            int baseline=y+(int)Math.ceil(Math.max(l==null?0:l.getAscent(),r.getAscent()));
            if(l!=null)runs.add(new Text(l,padding,baseline,ink));
            runs.add(new Text(r,boundary,baseline,right.startsWith("MP ")?BONUS:ink));
            y=Math.max(y+lineHeight,baseline+(int)Math.ceil(Math.max(l==null?0:l.getDescent(),r.getDescent())));
            return true;
        }
        void block(String value,Font font,int x,Color ink){
            if(value.isEmpty())return;
            if(end-x<24)x=padding;
            for(String paragraph:value.replaceAll("\\r+\\n","\n").replace('\r','\n').replace('\t',' ').split("\n",-1)){
                if(paragraph.isEmpty()){y+=lineHeight;continue;}
                var measure=new LineBreakMeasurer(styled(paragraph,font).getIterator(),
                        BreakIterator.getLineInstance(Locale.SIMPLIFIED_CHINESE),context);
                while(measure.getPosition()<paragraph.length()){
                    var line=measure.nextLayout(Math.max(1,end-x));
                    int baseline=y+(int)Math.ceil(line.getAscent());
                    runs.add(new Text(line,x,baseline,ink));
                    y=Math.max(y+lineHeight,baseline+(int)Math.ceil(line.getDescent()+line.getLeading()));
                }
            }
        }
    }

    private static Color titleColor(GameItemInfo item){
        if(item.tooltip().skill())return new Color(111,213,255);
        return new Color(item.nameRgb());
    }

    @Override protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);
        if(item==null&&status.isEmpty())return;
        var card=card();
        var g=(Graphics2D)graphics.create();
        try{
            g.translate(MARGIN,MARGIN);
            g.setFont(getFont());
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,detail?RenderingHints.VALUE_TEXT_ANTIALIAS_ON:RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
            g.setColor(detail?new Color(21,30,40):new Color(11,9,8,240));
            int radius=detail?12:0;
            g.fillRoundRect(0,0,card.width(),card.height(),radius,radius);
            g.setColor(detail?new Color(56,73,87):new Color(114,103,91));
            g.drawRoundRect(0,0,card.width()-1,card.height()-1,radius,radius);
            if(card.divider()>0)g.drawLine(padding,card.divider(),card.width()-padding,card.divider());
            if(icon!=null){
                double scale=Math.min(detail?2:1,(double)iconSize/Math.max(icon.getWidth(),icon.getHeight()));
                int width=Math.max(1,(int)Math.round(icon.getWidth()*scale));
                int height=Math.max(1,(int)Math.round(icon.getHeight()*scale));
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g.drawImage(icon,padding+(iconSize-width)/2,padding+(iconSize-height)/2,width,height,null);
            }
            var clip=g.getClipBounds();
            for(var line:card.text()){
                if(clip!=null&&(line.baseline()+8<clip.y||line.baseline()-lineHeight>clip.y+clip.height))continue;
                if(!detail){
                    g.setColor(Color.BLACK);
                    for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)if(dx!=0||dy!=0)
                        line.value().draw(g,line.x()+dx,line.baseline()+dy);
                }
                g.setColor(line.color());
                line.value().draw(g,line.x(),line.baseline());
            }
        }finally{g.dispose();}
    }

    @Override public Dimension getPreferredSize(){return new Dimension(CARD_WIDTH+2*MARGIN,card().height()+2*MARGIN);}
    @Override public Dimension getPreferredScrollableViewportSize(){return new Dimension(CARD_WIDTH+2*MARGIN,260);}
    @Override public int getScrollableUnitIncrement(Rectangle visible,int orientation,int direction){return LINE_HEIGHT;}
    @Override public int getScrollableBlockIncrement(Rectangle visible,int orientation,int direction){return Math.max(LINE_HEIGHT,visible.height-LINE_HEIGHT);}
    @Override public boolean getScrollableTracksViewportWidth(){return true;}
    @Override public boolean getScrollableTracksViewportHeight(){return false;}
}
