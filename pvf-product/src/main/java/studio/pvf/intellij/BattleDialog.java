package studio.pvf.intellij;

import studio.pvf.preview.Battle;
import studio.pvf.preview.NpkResources;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.Locale;
import java.util.concurrent.*;

final class BattleDialog extends JDialog {
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{
        Thread thread=new Thread(r,"pvf-battle");thread.setDaemon(true);return thread;
    });
    private final ResourcePreviewPanel.Source source;
    private final NpkResources sprites;
    private record Opponent(String path,String name){
        @Override public String toString(){return name;}
    }
    private final JComboBox<Opponent> opponents=new JComboBox<>();
    private final JButton pause=new JButton("暂停");
    private final JCheckBox extra=new JCheckBox("增加对手");
    private final JSlider speed=new JSlider(1,4,2);
    private final JLabel stats=new JLabel();
    private final Stage stage=new Stage();
    private final Timer timer=new Timer(16,e->advance());
    private Battle battle;
    private boolean busy,paused;
    private int generation,halfSteps;
    private long seed=42;

    BattleDialog(Component owner,ResourcePreviewPanel.Source source,NpkResources sprites){
        super(SwingUtilities.getWindowAncestor(owner),"自动战斗  /  "+source.path(),ModalityType.DOCUMENT_MODAL);
        this.source=source;this.sprites=sprites;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        var panel=new JPanel(new BorderLayout(0,10));
        panel.setBorder(BorderFactory.createEmptyBorder(12,14,12,14));
        var controls=new JPanel(new FlowLayout(FlowLayout.LEFT,8,0));
        var reset=new JButton("重新对战");
        var step=new JButton("下一帧");
        EditorStyle.button(pause,EditorStyle.Tone.ACCENT);
        EditorStyle.button(reset,EditorStyle.Tone.NORMAL);EditorStyle.button(step,EditorStyle.Tone.NORMAL);
        var rate=new JLabel("1.0×");
        speed.setPreferredSize(new Dimension(108,24));EditorStyle.slider(speed);
        speed.addChangeListener(e->rate.setText(speed.getValue()/2.0+"×"));
        opponents.addItem(new Opponent(source.path(),"同种怪物"));
        opponents.setPreferredSize(new Dimension(250,29));
        controls.add(new JLabel("对手"));controls.add(opponents);
        controls.add(pause);controls.add(step);controls.add(reset);controls.add(extra);
        controls.add(speed);controls.add(rate);
        stats.setForeground(EditorStyle.jade());
        var top=new JPanel(new BorderLayout(0,8));top.add(controls);top.add(stats,BorderLayout.SOUTH);
        panel.add(top,BorderLayout.NORTH);panel.add(stage);
        var note=new JLabel("离线对练  ·  平地，生命无限  ·  统计攻击框与受击框重叠，不结算伤害  ·  未还原的脚本行为可能缺失");
        note.setForeground(EditorStyle.muted());panel.add(note,BorderLayout.SOUTH);
        setContentPane(panel);
        pause.addActionListener(e->paused(!paused));
        step.addActionListener(e->{paused(true);request(1);});
        reset.addActionListener(e->{seed++;restart();});
        extra.addActionListener(e->restart());
        opponents.addActionListener(e->restart());
        worker.submit(()->{
            try{
                var entries=studio.pvf.preview.EntityScript.catalog(source.lookup().read("monster/monster.lst"));
                var options=entries.entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).map(entry->{
                    String path="monster/"+studio.pvf.preview.GameScript.normalize(entry.getValue());
                    return new Opponent(path,"#"+entry.getKey()+"  "+path.substring(path.lastIndexOf('/')+1));
                }).toList();
                SwingUtilities.invokeLater(()->options.forEach(opponents::addItem));
            }catch(java.io.IOException missing){
                SwingUtilities.invokeLater(()->opponents.setToolTipText(missing.getMessage()));
            }
        });
        getRootPane().registerKeyboardAction(e->dispose(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        var screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1050,screen.width-40),Math.min(680,screen.height-50));
        setLocationRelativeTo(owner);
        addWindowListener(new WindowAdapter(){
            @Override public void windowOpened(WindowEvent e){restart();}
            @Override public void windowClosed(WindowEvent e){timer.stop();generation++;worker.shutdownNow();}
        });
    }
    private void paused(boolean state){
        paused=state;pause.setText(state?"播放":"暂停");
    }
    private void restart(){
        generation++;busy=false;halfSteps=0;stage.frame=null;stage.repaint();paused(false);
        stats.setText("正在读取怪物动作和攻击事件…");
        request(0);timer.start();
    }
    private void advance(){
        if(paused||busy)return;
        halfSteps+=speed.getValue();
        int n=halfSteps/2;halfSteps%=2;
        if(n>0)request(n);
    }
    private void request(int n){
        if(busy||worker.isShutdown())return;
        String foe=((Opponent)opponents.getSelectedItem()).path();
        busy=true;int id=generation;boolean second=extra.isSelected();long initial=seed;
        worker.submit(()->{
            try{
                if(n==0)battle=new Battle(source.path(),source.text(),source.lookup()::read,sprites,initial,second,foe);
                for(int i=1;i<n;i++)battle.step();
                var frame=battle.step();
                SwingUtilities.invokeLater(()->{
                    if(id!=generation)return;
                    busy=false;stage.frame=frame;stage.repaint();
                    stats.setText(String.format(Locale.ROOT,"  %.2f 秒     攻击 %d     命中 %d     切换目标 %d     召唤 %d     落雷 %d",
                            frame.time()/1000.0,frame.attacks(),frame.hits(),frame.switches(),frame.summons(),frame.strikes()));
                });
            }catch(Exception ex){
                SwingUtilities.invokeLater(()->{
                    if(id!=generation)return;
                    timer.stop();paused(true);stats.setText("无法继续对战 · "+ex.getMessage());
                });
            }
        });
    }
    static final class Stage extends JPanel {
        Battle.Frame frame;
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);
            var g=(Graphics2D)graphics.create();
            int w=getWidth(),h=getHeight();
            try{
                g.setPaint(new GradientPaint(0,0,new Color(11,21,37),0,h,new Color(36,70,90)));
                g.fillRect(0,0,w,h);
                double maxZ=frame==null?0:frame.poses().stream().mapToDouble(Battle.Pose::z).filter(z->Double.isFinite(z)&&z>0).max().orElse(0);
                double scale=Math.min(w/760.0,h/(450.0+maxZ)),base=h*0.78;
                g.setColor(new Color(12,25,39));g.fillRect(0,(int)base-45,w,h);
                g.setColor(new Color(32,56,73));
                for(int i=-20;i<=20;i++)g.drawLine(w/2+i*50,(int)base-45,w/2+i*90,h);
                for(int i=(int)base-45;i<h;i+=24)g.drawLine(0,i,w,i);
                if(frame==null)return;
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                for(var pose:frame.poses()){
                    var layer=(Graphics2D)g.create();
                    try{
                        layer.translate(w/2.0+pose.x()*scale,base+(pose.y()-pose.z())*scale);
                        if(pose.left())layer.scale(-1,1);
                        for(var d:pose.picture().draws())
                            d.prepared().paint(layer,d.x()*scale,d.y()*scale,scale,d.mirrored(),d.opacity());
                    }finally{layer.dispose();}
                }
                for(var pose:frame.poses())if(!pose.label().isEmpty()){
                    String label=pose.label()+(pose.hit()?"  受击":"");
                    int size=g.getFontMetrics().stringWidth(label);
                    int x=(int)(w/2.0+pose.x()*scale)-size/2,y=(int)(base+(pose.y()-pose.z())*scale)+31+pose.team()*22;
                    g.setColor(new Color(8,18,30,225));g.fillRoundRect(x-7,y-15,size+14,21,7,7);
                    g.setColor(pose.hit()?Color.WHITE:pose.team()==0?new Color(99,229,189):new Color(255,186,104));
                    g.drawString(label,x,y);
                }
                int row=24;
                for(String line:frame.log()){
                    g.setColor(new Color(210,225,240));g.drawString(line,16,row);row+=19;
                }
            }finally{g.dispose();}
        }
    }
}
