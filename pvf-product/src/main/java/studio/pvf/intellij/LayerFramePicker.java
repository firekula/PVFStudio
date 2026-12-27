package studio.pvf.intellij;

import studio.pvf.preview.AnimationLayer;
import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Shared paused-pose control. The frontmost layer is first, including fully covered parts below it. */
final class LayerFramePicker extends JPanel {
    private final JComboBox<AnimationLayer> choices=new JComboBox<>();
    private final JButton edit=new JButton("编辑此层当前帧");
    private List<AnimationLayer> layers=List.of();
    private final Map<AnimationLayer,String> instanceLabels=new HashMap<>();
    private String preferred;
    private boolean updating;
    private Runnable changed=()->{};

    LayerFramePicker(String prefix, Consumer<AnimationLayer> open) {
        super(new BorderLayout(4,0));
        var label=new JLabel("图层");
        label.setLabelFor(choices);
        choices.setName(prefix+"-layers");
        choices.setMaximumRowCount(16);
        choices.setMinimumSize(new Dimension(60,choices.getPreferredSize().height));
        choices.setPrototypeDisplayValue(new AnimationLayer("","装备","attack.ani",11));
        choices.setRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focus){
                super.getListCellRendererComponent(list,value,index,selected,focus);
                if(value instanceof AnimationLayer layer){
                    setText(instanceLabels.getOrDefault(layer,layer.toString()));
                    setToolTipText(layer.path());
                }
                return this;
            }
        });
        if(prefix.equals("resource")){
            setOpaque(false);label.setForeground(EditorStyle.muted());
            edit.setText("编辑当前帧");EditorStyle.button(edit,EditorStyle.Tone.QUIET);
        }
        edit.setName(prefix+"-edit-layer");
        edit.setToolTipText("打开来源 ANI，定位到此图层正在显示的原始帧");
        choices.addActionListener(e->{
            if(!updating){
                var selected=selected();
                preferred=selected==null?null:selected.key();
                refresh();
                changed.run();
            }
        });
        edit.addActionListener(e->{var selected=selected();if(selected!=null)open.accept(selected);});
        add(label,BorderLayout.WEST);add(choices,BorderLayout.CENTER);add(edit,BorderLayout.EAST);
        setVisible(false);
    }

    void setLayers(List<AnimationLayer> drawsInPaintOrder, boolean paused) {
        var ordered=new ArrayList<>(drawsInPaintOrder);
        Collections.reverse(ordered);
        if(!layers.equals(ordered)){
            updating=true;
            try {
                layers=List.copyOf(ordered);
                instanceLabels.clear();
                var totals=new HashMap<String,Integer>();
                var seen=new HashMap<String,Integer>();
                for(var layer:layers)totals.merge(layer.toString(),1,Integer::sum);
                for(var layer:layers){
                    String name=layer.toString();
                    int total=totals.get(name);
                    if(total>1)instanceLabels.put(layer,name+" ("+seen.merge(name,1,Integer::sum)+"/"+total+")");
                }
                choices.setModel(new DefaultComboBoxModel<>(layers.toArray(AnimationLayer[]::new)));
                selectPreferred();
            } finally { updating=false; }
        }
        setVisible(paused && !layers.isEmpty());
        refresh();
    }

    void onSelectionChanged(Runnable listener){ changed=listener; }
    AnimationLayer selected(){ return (AnimationLayer)choices.getSelectedItem(); }
    void select(AnimationLayer layer){
        if(layer!=null && layers.contains(layer))choices.setSelectedItem(layer);
    }
    void prefer(String key){
        preferred=key;
        updating=true;
        try { selectPreferred(); }
        finally { updating=false; }
        refresh();
    }
    private void selectPreferred(){
        if(preferred!=null)for(var layer:layers)if(Objects.equals(preferred,layer.key())){
            choices.setSelectedItem(layer);break;
        }
    }
    private void refresh(){
        var selected=selected();
        choices.setToolTipText(selected==null?null:selected.path()+" · 第 "+(selected.frameIndex()+1)+" 帧");
        edit.setEnabled(isVisible() && selected!=null);
    }
}
