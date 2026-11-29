package studio.pvf.intellij;

import studio.pvf.sceneedit.SourceDocument.Section;
import javax.swing.*;
import java.awt.BorderLayout;
import java.io.IOException;
import java.util.*;
import static studio.pvf.intellij.ScriptPropertyDocument.*;

final class ItemDesignPanel extends PropertySheetPanel {
    private static final Set<String> CRAFTS = Set.of("[weaving]","[machinary]","[craftmanship]","[chemistry]");
    private static final Set<String> SHARED = Set.of("name","name2","weight","minimum level","icon","field image",
            "usable job","price","grade","rarity","attach type","cool time","need material");
    private final DefaultListModel<String> summary = new DefaultListModel<>();
    private final JList<String> ingredients = new JList<>(summary);

    static String kind(String path) {
        String p=path.replace('\\','/').toLowerCase(Locale.ROOT);
        return p.endsWith(".stk") ? (p.contains("/recipe/") ? "recipe" : "consumable") : "";
    }
    ItemDesignPanel(String path,Apply apply,boolean binaryScript) {
        super(kind(path),apply,binaryScript);
        ingredients.setName("item-summary");
        ingredients.setLayoutOrientation(JList.HORIZONTAL_WRAP);
        ingredients.setVisibleRowCount(1);
        ingredients.setFixedCellHeight(26);
        ingredients.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        overview.add(ingredients,BorderLayout.CENTER);
    }
    @Override ScriptPropertyDocument parse(String text) throws IOException { return parseItem(text,binary).withNativeFields(); }
    static ScriptPropertyDocument parseItem(String text,boolean binary) throws IOException {
        return ScriptPropertyDocument.parse(text,binary,(sections,b) -> {
            var types=sections.stream().filter(s->s.tag().equals("stackable type")).toList();
            boolean recipe=types.size()==1 && types.getFirst().values().size()==2
                    && types.getFirst().values().getFirst().value().equals("[recipe]");
            boolean materialLayout=recipe && sections.stream().filter(s->s.tag().equals("string data"))
                    .flatMap(s->s.values().stream()).anyMatch(t->CRAFTS.contains(t.value().toLowerCase(Locale.ROOT)));
            return new Format(recipe?"recipe":"consumable",s->readItem(s,b,materialLayout));
        });
    }
    private static List<Cell> readItem(Section s,boolean binary,boolean materials) {
        if (SHARED.contains(s.tag()) || EquipmentDocument.TEXT_FIELDS.containsKey(s.tag())) {
            var shared=EquipmentDocument.readFields(s,binary);
            return shared.stream().map(c->new Cell(
                    c.group().equals("装备信息") ? "物品信息" : c.group().equals("穿戴条件") ? "使用条件" : c.group(),
                    c.label(),c.value(),c.spec(),c.token())).toList();
        }
        var v=s.values();
        var specs=new ArrayList<Spec>();
        String group="使用参数";
        switch(s.tag()) {
            case "stackable type" -> {
                group="物品信息";
                specs.add(field("物品类别",Kind.ENUM)); specs.add(field("类别参数",Kind.NONNEG));
            }
            case "stack limit" -> specs.add(field("叠放上限",Kind.POSITIVE));
            case "value" -> specs.add(field("价值",Kind.NONNEG));
            case "cooltime group" -> specs.add(field("冷却组",Kind.NONNEG));
            case "stat change" -> {
                if(v.isEmpty() || v.size()%3!=0) return List.of();
                group="使用效果";
                for(int i=1;i<=v.size()/3;i++) {
                    String label="属性 "+i+" · ";
                    specs.add(field(label+"运算",Kind.OP)); specs.add(field(label+"数值",Kind.INT));
                    specs.add(field(label+"目标属性",Kind.TEXT));
                }
            }
            case "stat change duration" -> {
                group="使用效果"; specs.add(field("持续时间（ms）",Kind.NONNEG)); specs.add(field("作用对象",Kind.TEXT));
            }
            case "int data" -> {
                if (!materials) return List.of();
                return readRecipe(s,binary);
            }
            default -> { return List.of(); }
        }
        return map(s,binary,group,specs);
    }
    private static List<Cell> readRecipe(Section section,boolean binary) {
        var values=section.values(); int offset=0;
        var specs=new ArrayList<Spec>();
        for(int phase=0;phase<3;phase++){
            if (offset==values.size() && phase==2) break;
            if (offset>=values.size()) return List.of();
            int count;
            try {count=Integer.parseInt(values.get(offset++).raw());}
            catch(NumberFormatException invalid){return List.of();}
            if(count<(phase==2?0:1)||count>64||offset+count*2>values.size())return List.of();
            specs.add(null); // The count follows the actual number of records and is never a free-standing field.
            for(int i=1;i<=count;i++) {
                boolean gold=phase==0 && values.get(offset).raw().matches("[+]?0+");
                String label=switch(phase){case 0 -> "材料 "; case 1 -> "成品 "; default -> "技能 ";};
                if (gold) {
                    specs.add(null); specs.add(field("金币费用",Kind.POSITIVE));
                } else {
                    specs.add(field(label+i+" · 编号",phase==2?Kind.SKILL_ID:Kind.RESULT_ID));
                    specs.add(field(label+i+ (phase==2?" · 等级":" · 数量"),phase==2?Kind.SKILL_LEVEL:Kind.POSITIVE));
                }
                offset+=2;
            }
        }
        // ACT1 may append one original grade word after its skill rows.
        if(offset+1==values.size() && values.get(offset).raw().matches("[+-]?[0-9]+")) specs.add(null);
        return map(section,binary,"制作配方",specs);
    }
    @Override void refreshOverview(ScriptPropertyDocument model) {
        summary.clear();
        if(model.kind().equals("recipe")) {
            for(int i=0;i<model.cells().size();i++) {
                var cell=model.cells().get(i);
                if(cell.group().equals("制作配方") && cell.label().endsWith("编号") && i+1<model.cells().size()){
                    String role=cell.label().split(" · ")[0];
                    summary.addElement(role+"  #"+cell.value()+" × "+model.cells().get(++i).value()+"   ");
                } else if(cell.label().equals("金币费用")) summary.addElement("金币 "+cell.value()+"   ");
            }
        } else {
            for(var cell:model.cells()) {
                if(Set.of("物品类别","叠放上限","持续时间（ms）","冷却（ms）").contains(cell.label()))
                    summary.addElement(cell.label()+"  "+cell.value()+"   ");
            }
        }
        ingredients.setVisible(!summary.isEmpty());
    }
}
