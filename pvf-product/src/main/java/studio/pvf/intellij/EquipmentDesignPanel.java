package studio.pvf.intellij;

import java.io.IOException;
import java.util.Locale;
import javax.swing.*;
import java.awt.*;

final class EquipmentDesignPanel extends PropertySheetPanel {
    private final JSlider trialLevel=new JSlider(1,100,1);
    private final JLabel trialResult=new JLabel(),trialValue=new JLabel(),minimum=new JLabel();
    private final JPanel stats=new JPanel(new GridLayout(0,1,0,3));
    private int required=-1;
    static String kind(String path) {
        String normalized=path.replace('\\','/').toLowerCase(Locale.ROOT);
        if (!normalized.endsWith(".equ")) return "";
        return normalized.contains("/avatar/") ? "avatar" : "equip";
    }

    EquipmentDesignPanel(String path, Apply apply, boolean binaryScript) {
        super(kind(path),apply,binaryScript);
        trialResult.setName("game-trial-result");trialLevel.setName("game-trial-level");
        EditorStyle.slider(trialLevel);
        trialLevel.addChangeListener(e->updateTrial());
        var title=new JLabel("穿戴试算");title.setFont(title.getFont().deriveFont(Font.BOLD));
        var top=new JPanel(new BorderLayout());top.add(title);top.add(minimum,BorderLayout.EAST);
        var level=new JPanel(new BorderLayout(5,0));
        level.add(new JLabel("角色等级"),BorderLayout.WEST);level.add(trialLevel);level.add(trialValue,BorderLayout.EAST);
        var check=new JPanel(new BorderLayout(0,2));check.add(level);check.add(trialResult,BorderLayout.SOUTH);
        overview.setBorder(BorderFactory.createEmptyBorder(9,0,3,0));
        overview.add(top,BorderLayout.NORTH);overview.add(stats);overview.add(check,BorderLayout.SOUTH);
        overview.setVisible(false);
    }
    @Override void refreshOverview(ScriptPropertyDocument model){
        int before=required;
        required=model.cells().stream().filter(c->c.label().equals("需求等级")).findFirst()
                .map(cell->Integer.parseInt(cell.value())).orElse(-1);
        overview.setVisible(required>=0);
        if(required<0)return;
        minimum.setText("需求等级  "+required+" 级");
        stats.removeAll();
        model.cells().stream().filter(cell->cell.group().equals("战斗属性")).limit(2).forEach(cell->{
            var line=new JPanel(new BorderLayout(6,0));
            line.add(new JLabel(cell.label()));line.add(new JLabel(cell.value()),BorderLayout.EAST);stats.add(line);
        });
        trialLevel.setMaximum(Math.max(100,required));
        if(before<0)trialLevel.setValue(Math.max(1,required));
        updateTrial();
    }
    private void updateTrial(){
        int current=trialLevel.getValue();
        trialValue.setText("Lv."+current);
        trialResult.setText((current<required?"还差 "+(required-current)+" 级":"已满足等级条件")+"  ·  仅预览");
        boolean dark=getBackground().getRed()<125;
        trialResult.setForeground(current<required?(dark?new Color(255,191,114):new Color(139,72,4))
                :(dark?new Color(102,225,184):new Color(15,113,84)));
    }
    @Override ScriptPropertyDocument parse(String text) throws IOException { return EquipmentDocument.parse(text,binary).withNativeFields(); }
}
