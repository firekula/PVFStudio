package studio.pvf.intellij;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.function.Consumer;

/** The six keyboard-accessible menus stay first in the component order. */
final class StudioBar extends JMenuBar {
    private final JButton source=new JButton("打开 PVF");
    private final JPanel commands=new JPanel(new FlowLayout(FlowLayout.RIGHT,5,0));
    private final JButton undo=new JButton(),redo=new JButton(),save=new JButton("保存草稿"),review=new JButton("核对并导出");
    private int menuCount;
    private boolean installed;
    private Path archive;
    static String productTitle(){
        var info=com.intellij.openapi.application.ApplicationInfo.getInstance();
        return  "PVF Studio V2.10  ·  "+info.getMajorVersion()+"."+info.getMinorVersion()+"."+info.getMicroVersion();
    }
    StudioBar(){
        setBorder(BorderFactory.createMatteBorder(0,0,1,0,EditorStyle.border()));setBackground(EditorStyle.chrome());setOpaque(true);
        commands.setOpaque(false);
    }
    void install(JMenuItem open,JMenuItem draft,JMenuItem export,Consumer<Boolean> history,Runnable check){
        menuCount=getComponentCount();installed=true;setLayout(null);
        for(int i=0;i<menuCount;i++){
            var menu=getMenu(i);menu.setForeground(EditorStyle.muted());menu.setOpaque(false);
        }
        add(source);add(commands);
        source.setName("studio-source");EditorStyle.button(source,EditorStyle.Tone.QUIET);
        source.setHorizontalAlignment(SwingConstants.LEFT);source.setIcon(EditorStyle.symbol("folder"));
        source.setToolTipText("打开 PVF    Ctrl+O");source.addActionListener(e->open.doClick(0));
        mirror(source,open);
        for(boolean next:new boolean[]{false,true}){
            var button=next?redo:undo;String action=next?"redo":"undo";
            button.setName("studio-"+action);button.setIcon(EditorStyle.symbol(action));
            button.setToolTipText(next?"重做   Ctrl+Y":"撤销   Ctrl+Z");
            button.getAccessibleContext().setAccessibleName(next?"重做":"撤销");
            EditorStyle.button(button,EditorStyle.Tone.QUIET);button.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
            button.addActionListener(e->history.accept(next));commands.add(button);
        }
        save.setName("studio-save");save.setIcon(EditorStyle.symbol("save"));EditorStyle.button(save,EditorStyle.Tone.NORMAL);
        save.setToolTipText("Ctrl+S  保存当前文档与本次编辑的房间地图");save.addActionListener(e->draft.doClick(0));
        review.setName("studio-export");review.setIcon(EditorStyle.symbol("export"));EditorStyle.button(review,EditorStyle.Tone.PRIMARY);
        review.setToolTipText("查看相对原包的改动，再选择新的 PVF 路径");review.addActionListener(e->check.run());
        mirror(save,draft);mirror(review,export);commands.add(save);commands.add(review);
    }
    private static void mirror(JButton button,JMenuItem item){
        item.addPropertyChangeListener("enabled",e->button.setEnabled(item.isEnabled()));button.setEnabled(item.isEnabled());
    }
    void archive(Path current){
        this.archive=current;
        source.setText(current==null?"打开 PVF":current.getFileName()+"   原包只读");
        source.setIcon(EditorStyle.symbol(current==null?"folder":"lock"));
        source.setToolTipText(current==null?"打开 PVF    Ctrl+O":current+"   ·   点击切换资源包");
        revalidate();
    }
    void state(boolean back,boolean forward,int changes){
        undo.setEnabled(back);redo.setEnabled(forward);
        String title=changes==0?"核对并导出":"核对并导出   "+changes;
        if(!title.equals(review.getText())){review.setText(title);revalidate();}
    }
    @Override public int getMenuCount(){return installed?menuCount:super.getMenuCount();}
    @Override public Dimension getPreferredSize(){
        int h=installed?Math.max(50,commands.getPreferredSize().height+16):50;
        return new Dimension(890,h);
    }
    @Override public Dimension getMinimumSize(){return new Dimension(600,getPreferredSize().height);}
    @Override public void doLayout(){
        int w=getWidth(),h=getHeight()-1;
        int pad=w>=1100?17:10;
        int x=pad;
        int menus=0;
        for(int i=0;i<menuCount;i++)menus+=getMenu(i).getPreferredSize().width;
        undo.setVisible(w>=915);redo.setVisible(w>=915);
        int width=commands.getPreferredSize().width;
        int space=w-x-width-pad-menus-15;
        boolean show=space>=(archive!=null?114:90);
        source.setVisible(show);
        if(show){int sw=Math.min(space,Math.min(280,source.getPreferredSize().width));source.setBounds(x,(h-34)/2,sw,34);x+=sw+pad;}
        for(int i=0;i<menuCount;i++){
            JMenu menu=getMenu(i);int mw=menu.getPreferredSize().width;
            menu.setBounds(x,(h-34)/2,mw,34);x+=mw;
        }
        int ch=commands.getPreferredSize().height;
        commands.setBounds(Math.max(x,w-width-pad+5),(h-ch)/2,width,ch);
    }
    @Override protected void paintComponent(Graphics graphics){
        graphics.setColor(EditorStyle.chrome());graphics.fillRect(0,0,getWidth(),getHeight());
    }
}
