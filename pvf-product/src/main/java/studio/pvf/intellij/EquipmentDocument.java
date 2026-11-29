package studio.pvf.intellij;

import static studio.pvf.intellij.ScriptPropertyDocument.*;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Section;
import studio.pvf.sceneedit.SourceDocument.Token;
import java.io.IOException;
import java.util.*;

final class EquipmentDocument {
    private EquipmentDocument() {}
    private static final String COMMON = "装备信息", CONDITIONS = "穿戴条件", STATS = "战斗属性",
            IMAGE = "图标与外观", AVATAR = "装扮属性";
    static final Map<String,String> TEXT_FIELDS = Map.of("name","名称","name2","第二名称","basic explain","基本效果",
            "detail explain","详细效果","explain","物品说明","flavor text","背景说明");
    private static final Map<String,String> UNSIGNED = Map.ofEntries(
            Map.entry("minimum level","需求等级"), Map.entry("rarity","稀有度"), Map.entry("grade","品级"),
            Map.entry("weight","重量（g）"), Map.entry("price","价格"), Map.entry("durability","耐久"),
            Map.entry("sub type","子类型"), Map.entry("cash","点券价格"), Map.entry("part set index","套装编号"));
    private static final Map<String,String> ATTRIBUTES = Map.ofEntries(
            Map.entry("equipment physical attack","物理攻击力"),Map.entry("equipment magical attack","魔法攻击力"),
            Map.entry("equipment physical defense","物理防御力"),Map.entry("equipment magical defense","魔法防御力"),
            Map.entry("physical attack","力量"),Map.entry("magical attack","智力"), Map.entry("physical defense","体力"),
            Map.entry("magical defense","精神"),Map.entry("hp max","HP 上限"),Map.entry("mp max","MP 上限"),
            Map.entry("attack speed","攻击速度"),Map.entry("move speed","移动速度"),Map.entry("cast speed","施放速度"),
            Map.entry("hit recovery","硬直"),Map.entry("jump power","跳跃力"),Map.entry("inventory limit","负重上限（g）"),
            Map.entry("cool time","冷却（ms）"),Map.entry("mp regen speed","MP 恢复速度"));
    static ScriptPropertyDocument parse(String text, boolean binary) throws IOException {
        return ScriptPropertyDocument.parse(text,binary,(sections,encoded) -> {
            boolean avatar=sections.stream().filter(s->s.tag().equals("equipment type"))
                .map(s->readFields(s,encoded)).filter(list->!list.isEmpty())
                .anyMatch(list->list.getFirst().value().toLowerCase(Locale.ROOT).endsWith(" avatar]"));
            return new Format(avatar ? "avatar" : "equip",s->readFields(s,encoded));
        });
    }
    static List<Cell> readFields(Section section, boolean binary) {
        var tokens = section.values();
        if (tokens.isEmpty()) return List.of();
        var specs = new ArrayList<Spec>();
        String tag = section.tag(), group;
        if (UNSIGNED.containsKey(tag)) {
            group = tag.equals("minimum level") ? CONDITIONS : COMMON;
            specs.add(field(UNSIGNED.get(tag),Kind.NONNEG));
        } else if (ATTRIBUTES.containsKey(tag) && tokens.size() <= 2) {
            group = STATS;
            for (int i=0;i<tokens.size();i++) specs.add(field(ATTRIBUTES.get(tag) +
                    (tokens.size() == 1 ? "" : " · 值 " + (i+1)),Kind.INT));
        } else {
            switch (tag) {
                case "need material" -> {
                    if(tokens.size()%2!=0)return List.of();
                    group="兑换费用";
                    for(int i=1;i<=tokens.size()/2;i++){
                        specs.add(field("材料 "+i+" · 物品编号",Kind.NONNEG));specs.add(field("材料 "+i+" · 数量",Kind.POSITIVE));
                    }
                }
                case "name", "name2", "basic explain", "detail explain", "explain", "flavor text" -> {
                    group = COMMON;
                    boolean link = tokens.getFirst().kind()==SourceDocument.Kind.ATOM;
                    specs.add(field(TEXT_FIELDS.get(tag)+(link ? "引用" : ""),link ? Kind.LINK : Kind.TEXT));
                }
                case "equipment type" -> {
                    group = COMMON; specs.add(field("装备部位",Kind.ENUM));
                    if (tokens.size() == 2) specs.add(field("部位参数",Kind.INT));
                }
                case "attach type" -> { group = COMMON; specs.add(field("绑定类型",Kind.ENUM)); }
                case "usable job" -> {
                    group = CONDITIONS;
                    for (int i=0;i<tokens.size();i++) specs.add(field("适用职业 " + (i+1),Kind.ENUM));
                }
                case "icon", "field image" -> {
                    group = IMAGE;
                    String name = tag.equals("icon") ? "图标" : "地面图像";
                    specs.add(field(name + "路径",Kind.PATH)); specs.add(field(name + "帧号",Kind.NONNEG));
                }
                case "variation" -> {
                    group = IMAGE;
                    specs.add(field("外观参数 1",Kind.INT)); specs.add(field("外观参数 2",Kind.INT));
                }
                case "layer variation" -> {
                    group = IMAGE;
                    specs.add(field("图层编号",Kind.INT)); specs.add(field("图层部件",Kind.TEXT));
                    if (tokens.size() == 4 && tokens.get(2).raw().equals("<include>")) {
                        specs.add(null); specs.add(field("图层模板",Kind.PATH));
                    }
                }
                case "avatar select ability" -> {
                    group = AVATAR;
                    if (tokens.size() % 3 != 0) return List.of();
                    for (int i=0;i<tokens.size()/3;i++) {
                        String row = "选项 " + (i+1);
                        specs.add(field(row+" · 属性",Kind.ENUM)); specs.add(field(row+" · 运算",Kind.OP));
                        specs.add(field(row+" · 数值",Kind.INT));
                    }
                }
                default -> { return List.of(); }
            }
        }
        return map(section,binary,group,specs);
    }
}
