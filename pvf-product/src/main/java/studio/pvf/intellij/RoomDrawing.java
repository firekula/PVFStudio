package studio.pvf.intellij;

import studio.pvf.preview.DungeonScript.Direction;
import studio.pvf.preview.SceneCoordinates;
import studio.pvf.sceneedit.EntryId;
import studio.pvf.sceneedit.MapEntry;
import studio.pvf.sceneedit.MapDocument;
import java.awt.*;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.Objects;

/** The fallback diagram uses the same world transform and anchor points as native scene hit testing. */
final class RoomDrawing {
    private static final Color MINT = new Color(94,230,194);
    private final SceneCanvas canvas;
    private final DungeonPanel.Selection room;
    private final List<MapEntry> entries;
    private final MapDocument document;
    private final java.util.Map<EntryId,String> names;

    RoomDrawing(SceneCanvas canvas,DungeonPanel.Selection room,RoomMapEdit.Target target,List<MapEntry> entries) {
        this(canvas,room,target.document(),target.names(),entries);
    }
    RoomDrawing(SceneCanvas canvas,DungeonPanel.Selection room,MapDocument document,
                java.util.Map<EntryId,String> names,List<MapEntry> entries) {
        this.canvas=canvas;this.room=room;this.entries=entries;this.document=document;this.names=names;
    }
    private String label(MapEntry entry){return label(names,entry);}
    static String label(RoomMapEdit.Target target,MapEntry entry) {
        return label(target.names(),entry);
    }
    static String type(MapEntry entry) {
        return switch(entry.type()){
            case NPC -> "NPC";
            case MONSTER -> entry.conditional()?"条件怪物":"怪物";
            case PASSIVE -> "被动对象";
            case SPECIAL -> "特殊对象";
            case ANIMATION -> "动画";
            case BACKGROUND -> "背景";
            case GATE -> Direction.values()[entry.id().recordOrdinal()].label+"门";
        };
    }
    static String label(java.util.Map<EntryId,String> names,MapEntry entry) {
        String type=type(entry);
        if(entry.type()==MapEntry.Type.GATE)return type;
        String ref=entry.reference()==null?"":entry.reference().replace('\\','/');
        String name=names.get(entry.id());
        if(name!=null)return type+" · "+name+"  #"+entry.definitionId();
        return type+" "+(ref.isBlank()?"#"+entry.definitionId():ref.substring(ref.lastIndexOf('/')+1));
    }
    Rectangle2D bounds() {
        var area=new Rectangle2D.Double(0,0,640,360);
        for(var e:entries) area.add(e.x(),SceneCoordinates.screenY(e.y(),e.z()));
        if(room!=null){
            for(var gate:room.map().info().gates())if(gate.x()>=0&&gate.y()>=0)area.add(gate.x(),gate.y());
        }else if(!document.tiles(false).isEmpty())area.add(document.tiles(false).size()*224.,480.);
        return new Rectangle2D.Double(area.x-55,area.y-65,area.width+110,area.height+105);
    }
    void paint(Graphics2D shared, EntryId selected, boolean preview, boolean grid) {
        Graphics2D g=(Graphics2D)shared.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            var displayed=canvas.displayedScene();
            boolean schematic=displayed==null;
            if(schematic){
                g.setPaint(new GradientPaint(0,0,new Color(23,34,47),0,canvas.getHeight(),new Color(17,26,36)));
                g.fillRect(0,0,canvas.getWidth(),canvas.getHeight());
            }
            if((grid&&!preview)||schematic)paintGrid(g);
            if(schematic) {
                g.setFont(g.getFont().deriveFont(Font.BOLD,12f));
                g.setColor(new Color(160,185,208));
                g.drawString("坐标示意图  /  "+entries.size()+" 个对象",15,23);
                if(entries.isEmpty()) {
                    String msg="这张地图还没有放置对象";
                    g.drawString(msg,(canvas.getWidth()-g.getFontMetrics().stringWidth(msg))/2,canvas.getHeight()/2);
                }
            }
            if(preview&&!schematic)return;
            var index=new SceneHitIndex(document,displayed);
            var visible=new java.util.HashSet<EntryId>();
            if(!schematic)for(var draw:displayed.draws())if(draw.opacity()>0&&draw.source()!=null)visible.add(SceneHitIndex.id(draw.source()));
            for(var entry:entries){
                boolean active=!preview&&entry.id().equals(selected);
                double scale=index.scroll(entry.id());
                var shift=canvas.placements.shift(entry.id());
                double a=entry.x()+shift.x(),b=entry.y()+shift.y(),height=entry.z()+shift.z();
                Point2D p=canvas.worldToView(a,SceneCoordinates.screenY(b,height),scale);
                int x=(int)Math.round(p.getX()),y=(int)Math.round(p.getY());
                if(schematic||!visible.contains(entry.id())){
                    Color color=switch(entry.type()){
                        case MONSTER -> new Color(255,160,129);
                        case NPC -> new Color(114,196,255);
                        case ANIMATION -> new Color(186,158,247);
                        default -> new Color(239,197,120);
                    };
                    if(active)color=MINT;
                    if(height!=0){
                        var ground=canvas.worldToView(a,SceneCoordinates.screenY(b,0),scale);
                        g.setColor(color);g.drawLine(x,y,x,(int)ground.getY());
                        g.drawOval(x-8,(int)ground.getY()-3,16,6);
                    }
                    g.setColor(new Color(color.getRed(),color.getGreen(),color.getBlue(),45));
                    g.fillOval(x-13,y-13,26,26);g.setColor(color);g.fillOval(x-5,y-5,10,10);
                    if(!active)tag(g,label(entry),x,y-21,color);
                }
                if(active) {
                    Rectangle frame=outline(entry.id(),x,y);
                    String caption=label(entry);
                    if(shift.moved()){
                        var old=canvas.worldToView(entry.x(),SceneCoordinates.screenY(entry.y(),entry.z()),scale);
                        g.setColor(new Color(94,230,194,155));g.setStroke(new BasicStroke(1.5f));
                        g.drawLine((int)old.getX(),(int)old.getY(),x,y);
                        g.drawOval((int)old.getX()-4,(int)old.getY()-4,8,8);
                        g.setColor(MINT);g.fillOval(x-4,y-4,8,8);
                        caption+="  ·  X "+coordinate(a)+"   Y "+coordinate(b)+"   Z "+coordinate(height);
                    }else if(!schematic){
                        g.setColor(new Color(15,30,39,150));g.fillOval(x-5,y-5,10,10);
                        g.setColor(MINT);g.drawOval(x-5,y-5,10,10);
                    }
                    g.setColor(MINT);g.setStroke(new BasicStroke(2));
                    for(int dx:new int[]{-1,1})for(int dy:new int[]{-1,1}){
                        int sx=dx<0?frame.x:frame.x+frame.width,sy=dy<0?frame.y:frame.y+frame.height;
                        g.drawLine(sx,sy,sx-dx*9,sy);g.drawLine(sx,sy,sx,sy-dy*9);
                    }
                    tag(g,caption,frame.x+frame.width/2,frame.y-6,MINT);
                }
            }
        } finally {g.dispose();}
    }
    private static String coordinate(double value){return value==Math.rint(value)?Long.toString((long)value):Double.toString(value);}
    private Rectangle outline(EntryId selected,int x,int y) {
        Rectangle rect=new Rectangle(x-12,y-12,24,24);
        if(canvas.scene!=null)for(var draw:canvas.displayedScene().draws()) {
            if(draw.opacity()<=0||draw.repeat()||!Objects.equals(SceneHitIndex.id(draw.source()),selected))continue;
            var b=draw.prepared().bounds(draw.mirrored());
            rect.add(canvas.worldToView(draw.x()+b.getMinX(),draw.y()+b.getMinY(),draw.scroll()));
            rect.add(canvas.worldToView(draw.x()+b.getMaxX(),draw.y()+b.getMaxY(),draw.scroll()));
        }
        rect.grow(4,4);return rect;
    }
    private void paintGrid(Graphics2D g) {
        var from=canvas.worldToView(0,0,1);
        double step=canvas.worldToView(64,0,1).getX()-from.getX();
        if(!(step>0)||!Double.isFinite(step))return;
        while(step<18)step*=2;
        g.setColor(new Color(151,182,211,32));
        for(double x=from.getX()%step;x<canvas.getWidth();x+=step)g.drawLine((int)x,0,(int)x,canvas.getHeight());
        for(double y=from.getY()%step;y<canvas.getHeight();y+=step)g.drawLine(0,(int)y,canvas.getWidth(),(int)y);
    }
    private void tag(Graphics2D g,String label,int x,int y,Color color) {
        var fm=g.getFontMetrics();
        int w=fm.stringWidth(label)+16,h=fm.getHeight()+4;
        int left=Math.max(3,Math.min(x-w/2,canvas.getWidth()-w-3)),top=Math.max(3,Math.min(y-h,canvas.getHeight()-h-3));
        g.setColor(new Color(13,23,33,222));g.fillRoundRect(left,top,w,h,7,7);
        g.setColor(color);g.drawRoundRect(left,top,w,h,7,7);
        g.drawString(label,left+8,top+fm.getAscent()+2);
    }
}
