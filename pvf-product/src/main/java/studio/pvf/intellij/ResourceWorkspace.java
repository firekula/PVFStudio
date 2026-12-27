package studio.pvf.intellij;

import javax.swing.*;
import java.awt.*;

/** Keep the stage inside the selected document so its tab, name and mode span both halves. */
final class ResourceWorkspace extends JPanel {
    private final JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
    private final JPanel navigation=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));
    private final JToggleButton edit=new JToggleButton("编辑"),watch=new JToggleButton("预览");
    private final JComponent content;
    private final JPanel host=new JPanel(new BorderLayout());
    private final ResourceDesignPanel<?> panel;
    private boolean hasPreview,expanded,sideBySide,initial=true;

    ResourceWorkspace(ResourceDesignPanel<?> panel){
        super(new BorderLayout());
        this.panel=panel;
        setName("studio-resource-deck");
        setBackground(EditorStyle.surface());navigation.setBackground(EditorStyle.surface());
        content=panel instanceof ActorDesignPanel actor && actor.profile()!=null?actor.profile().pages():panel;
        var group=new ButtonGroup();
        for(var button:new JToggleButton[]{edit,watch}){
            group.add(button);navigation.add(button);EditorStyle.button(button,EditorStyle.Tone.QUIET);
            button.addActionListener(e->{
                if(button==watch&&!panel.finishEditing()){edit.setSelected(true);return;}
                layoutViews();
            });
        }
        edit.setSelected(true);
        navigation.setVisible(false);add(navigation,BorderLayout.NORTH);
        host.setName("resource-preview-host");host.setBackground(EditorStyle.surface());host.setVisible(false);
        EditorStyle.divider(split);split.setBackground(EditorStyle.surface());
        content.setMinimumSize(new Dimension(284,105));host.setMinimumSize(new Dimension(290,115));
        split.setMinimumSize(new Dimension(0,0));setMinimumSize(new Dimension(0,0));
        split.setLeftComponent(content);split.setRightComponent(host);split.setResizeWeight(.57);
        split.setDividerSize(0);add(split);
    }
    ResourceDesignPanel<?> editor(){return panel;}
    JPanel host(){return host;}
    void showPreview(boolean value){
        if(value==hasPreview)return;
        hasPreview=value;
        if(!value){expanded=false;edit.setSelected(true);}
        layoutViews();
    }
    void revealPreview(){
        if(navigation.isVisible()){watch.setSelected(true);layoutViews();}
    }
    void togglePreview(){
        if(!expanded&&!panel.finishEditing())return;
        if(navigation.isVisible()){edit.setSelected(true);layoutViews();return;}
        expanded=!expanded;layoutViews();
    }
    boolean fullPreview(){return expanded || navigation.isVisible() && watch.isSelected();}
    private void layoutViews(){
        boolean compact=hasPreview&&getWidth()>0&&getWidth()<628&&!expanded;
        boolean stage=hasPreview&&(!compact||watch.isSelected());
        boolean form=!hasPreview||!expanded&&(!compact||edit.isSelected());
        navigation.setVisible(compact);
        if(content.isVisible()!=form)content.setVisible(form);
        if(host.isVisible()!=stage)host.setVisible(stage);
        if(sideBySide!=(form&&stage)){
            sideBySide=form&&stage;initial=true;split.setDividerSize(sideBySide?5:0);
        }
        revalidate();repaint();
    }
    @Override public void doLayout(){
        boolean compact=hasPreview&&getWidth()>0&&getWidth()<628&&!expanded;
        if(compact!=navigation.isVisible())layoutViews();
        super.doLayout();
        if(sideBySide&&initial&&split.getWidth()>=628){
            initial=false;
            split.setDividerLocation(Math.min(split.getWidth()-300,(int)(split.getWidth()*.57)));
        }
    }
}
