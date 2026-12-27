package studio.pvf.intellij;

import studio.pvf.preview.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import javax.swing.*;

/** Field image comes from the STK. Movement is a diagram, not a recorded client effect. */
final class ItemStage extends JPanel {
    record Data(String name,int rgb,BufferedImage image,String use,String origin,List<Clip> clips){}
    record Clip(AnimationTimeline timeline,List<PreviewRenderer.Prepared> frames,String path){
        void paint(Graphics2D g,int x,int y,long ms,boolean thrown){
            int at=timeline.frameAt(ms,thrown);
            if(at>=0&&(thrown||ms<timeline.duration()))frames.get(at).paint(g,x,y,thrown?1:.65);
        }
    }
    private static void addClip(java.util.List<Clip> clips,String path,GameScript.Lookup lookup,NpkResources resources){
        if(path==null||resources==null)return;
        try{
            String text=lookup.read(path);if(text==null)return;
            var ani=ResourceScript.animation(text);
            if(ani.frames().size()>100||ani.frames().isEmpty())return;
            var frames=new java.util.ArrayList<PreviewRenderer.Prepared>();
            for(var frame:ani.frames()){
                if(frame.image().isEmpty())return;
                frames.add(PreviewRenderer.prepare(frame,resources.sprite(frame.image(),frame.index())));
            }
            clips.add(new Clip(new AnimationTimeline(ani),frames,path));
        }catch(IOException|IllegalArgumentException missing){/* Keep the labeled diagram. */}
    }
    static Data read(GameItemInfo info,List<GameScript.Field> fields,NpkResources resources,BufferedImage icon,GameScript.Lookup lookup){
        var field=GameScript.values(fields,"field image");
        BufferedImage image=null;
        if(resources!=null&&field.size()>=2)try{
            image=resources.sprite(field.get(0),GameScript.integer(field.get(1),-1)).image();
        }catch(IOException|IllegalArgumentException unavailable){}
        String use="";
        if(GameScript.flag(GameScript.value(fields,"stackable type")).equals("throw"))use="投掷";
        else {
            boolean hp=!GameScript.value(fields,"hp recovery").isEmpty(),mp=!GameScript.value(fields,"mp recovery").isEmpty();
            // Server-driven consumables can describe a recovery without local recovery numbers.
            boolean description=!hp&&!mp&&GameScript.flag(GameScript.value(fields,"stackable type")).equals("waste");
            if(description){
                String hint=info.explanation().replace(" ","").toUpperCase(java.util.Locale.ROOT);
                hp=hint.contains("恢复HP");mp=hint.contains("恢复MP");
            }
            if(hp||mp)use=hp&&mp?"HP / MP 恢复":hp?"HP 恢复":"MP 恢复";
            if(description&&!use.isEmpty())use+="（按说明）";
        }
        var clips=new java.util.ArrayList<Clip>();
        if(use.equals("投掷"))try{
            int id=GameScript.integer(GameScript.value(fields,"int data"),-1);
            String file=GameScript.catalog(lookup.read("passiveobject/passiveobject.lst")).get(id);
            if(file!=null){
                String obj="passiveobject/"+file;
                String ani=GameScript.value(GameScript.fields(lookup.read(obj)),"basic motion");
                if(!ani.isBlank())addClip(clips,GameScript.resolve(obj,ani,lookup),lookup,resources);
            }
        }catch(IOException ignored){}
        else {
            if(use.contains("HP"))addClip(clips,"common/commoneffect/animation/heal.ani",lookup,resources);
            if(use.contains("MP"))addClip(clips,"common/commoneffect/animation/mpup.ani",lookup,resources);
        }
        return new Data(info.name(),info.nameRgb(),image==null?icon:image,use,
            image!=null?field.getFirst()+"   #"+field.get(1):icon!=null?"缺少掉落贴图，显示背包图标":"未找到掉落贴图",List.copyOf(clips));
    }
    private final JLabel origin=new JLabel();
    private final JButton play=new JButton("重播掉落"),use=new JButton();
    private Data data;
    private long start;
    private boolean using;
    private final Timer timer=new Timer(25,e->repaint());
    ItemStage(){
        super(new BorderLayout(0,8));setPreferredSize(new Dimension(300,258));
        var tools=new JPanel(new FlowLayout(FlowLayout.LEFT));
        tools.add(play);tools.add(use);add(tools,BorderLayout.NORTH);add(origin,BorderLayout.SOUTH);
        play.addActionListener(e->restart(false));use.addActionListener(e->restart(true));
        addHierarchyListener(e->{if(!isShowing())timer.stop();});
    }
    void install(Data next){
        data=next;origin.setText(next.origin());origin.setToolTipText(next.origin());
        use.setVisible(!next.use().isEmpty());use.setText(next.use()+"示意");restart(false);
    }
    private void restart(boolean active){
        String label=active&&!data.clips().isEmpty()?String.join(" + ",data.clips().stream().map(Clip::path).toList()):data.origin();
        origin.setText(label);origin.setToolTipText(label);using=active;start=System.nanoTime();timer.restart();repaint();}
    @Override protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);
        if(data==null)return;
        var g=(Graphics2D)graphics.create();
        try{
            int w=getWidth(),h=getHeight(),x=w/2,y=h/2+34;
            double t=Math.min(1,(System.nanoTime()-start)/850000000.);
            if(t>=1||!isShowing())timer.stop();
            g.setColor(new Color(75,58,46));g.fillRect(0,0,w,h);
            for(int j=0;j<h+22;j+=22)for(int i=-60;i<w+60;i+=60){
                int k=i+(j/22%2)*30;
                g.setColor(new Color(133,98,70));g.fillPolygon(new int[]{k,k+30,k,k-30},new int[]{j-10,j,j+10,j},4);
            }
            boolean throwing=using&&data.use().equals("投掷");
            if(throwing)x=(int)(w*(.2+.6*t));
            g.setColor(new Color(0,0,0,120));g.fillOval(x-18,y-4,36,9);
            if(!using||throwing)y-=(int)(throwing?65*Math.sin(t*Math.PI):70*Math.abs(Math.cos(t*6))*(1-t)*(1-t));
            else{
                if(data.clips().isEmpty()){g.setColor(data.use().startsWith("MP")?Color.CYAN:Color.GREEN);
                for(int j=-2;j<=2;j++)g.drawString("+",x+j*16,y-(int)(72*t)-Math.abs(j)*5);}
            }
            var img=data.image();
            int height=img==null?0:img.getHeight();
            if(img!=null&&(!throwing||data.clips().isEmpty()||t>=1))g.drawImage(img,x-img.getWidth()/2,y-height,null);
            if(using&&t<1)for(var clip:data.clips())clip.paint(g,x,y,(long)(t*850),throwing);
            if(!using||t>=1){
                String name=data.name();
                int width=g.getFontMetrics().stringWidth(name);
                g.setColor(new Color(9,14,23,225));g.fillRoundRect(x-width/2-7,y-height-29,width+14,24,6,6);
                g.setColor(new Color(data.rgb()));g.drawString(name,x-width/2,y-height-12);
            }
        }finally{g.dispose();}
    }
}
