package studio.pvf.intellij;

import static studio.pvf.intellij.TabWorkbenchSmoke.*;
import java.nio.file.*;
import javax.swing.*;

final class CommerceSmoke {
    static final ResourceDesignSmoke.Case NAME=new ResourceDesignSmoke.Case("consumable","stackable/cash/bell_lethe2.stk","@名称引用",2,"","","");
    static final ResourceDesignSmoke.Case ATTACH=new ResourceDesignSmoke.Case("consumable",NAME.path(),"@绑定类型",2,"","","");
    static final ResourceDesignSmoke.Case FIELD_FRAME=new ResourceDesignSmoke.Case("consumable",NAME.path(),"@地面图像帧号",2,"","","");
    static final ResourceDesignSmoke.Case LEVEL=new ResourceDesignSmoke.Case("consumable",NAME.path(),"@需求等级",2,"","","");
    static final ResourceDesignSmoke.Case SHOP=new ResourceDesignSmoke.Case("shop","itemshop/recipe1.shp","0",1,"","","");
    static final ResourceDesignSmoke.Case DUNGEON_SHOP=new ResourceDesignSmoke.Case("shop","itemshop/equipmentshop_dungeon1.shp","0",1,"","","");
    static final String POTION="锐眼药剂",OGRE="食人魔药剂";
    static void run(Path source,Path out)throws Exception {
        if(Boolean.getBoolean("pvf.smoke.shopB0")){binaryName(source,out);return;}
        var frame=ResourceDesignSmoke.open(source,out.resolve("draft"));
        try{
            var name=open(frame,NAME);
            select(frame,name,NAME,"活动用，不使用/<13::name_109>",POTION+"/<13::name_1016>","name_1016",out.resolve("item.png"));
            select(frame,name,ATTACH,"可交易/[trade]","自由交易/[free]","free",out.resolve("binding.png"));
            select(frame,name,FIELD_FRAME,"21","22","22",out.resolve("sibling-values.png"));
            edt(()->{
                check(name.editCellAt(LEVEL.rowIn(name),2),"uneditable level");var box=(JComboBox<?>)name.getEditorComponent();
                ((JTextField)box.getEditor().getEditorComponent()).setText("67");
                check(name.getCellEditor().stopCellEditing(),"rejected custom scalar");return null;
            });
            await(()->"67".equals(label(name,LEVEL)));
            save(frame);
            var shop=open(frame,SHOP);
            // Use the same native NPK index and preference path as the directory picker.
            edt(()->{var panel=components(frame,ResourcePreviewPanel.class).getFirst();panel.scan(Path.of(System.getProperty("pvf.smoke.shopNpk")));return null;});
            await(()->goodsVisible(frame,shop,"700",POTION));
            edt(()->{screenshot(frame,out.resolve("shop.png"));return null;});
            select(frame,shop,SHOP,POTION+"/1016",OGRE+"/1026","1026",out.resolve("shop-choices.png"));
            await(()->goodsVisible(frame,shop,"2000",OGRE));
            save(frame);
            ResourceDesignSmoke.export(frame,out.resolve("edited.pvf"));
        }finally {ResourceDesignSmoke.close(frame);}
        var reopened=ResourceDesignSmoke.open(out.resolve("edited.pvf"),out.resolve("fresh"));
        try{
            var name=open(reopened,NAME);await(()->(POTION+"/<13::name_1016>").equals(label(name,NAME)));
            await(()->"自由交易/[free]".equals(label(name,ATTACH)));
            await(()->"22".equals(label(name,FIELD_FRAME))&&"67".equals(label(name,LEVEL)));
            var shop=open(reopened,SHOP);await(()->(OGRE+"/1026").equals(label(shop,SHOP))&&"2000".equals(shop.getValueAt(0,2)));
            edt(()->{screenshot(reopened,out.resolve("reopened.png"));return null;});
            String place=edt(()->components(reopened,JTextArea.class).stream().filter(t->"shop-location".equals(t.getName())&&t.isShowing()).findFirst().orElseThrow().getText());
            open(reopened,DUNGEON_SHOP);
            await(()->components(reopened,JTextArea.class).stream().anyMatch(t->"shop-location".equals(t.getName())&&t.isShowing()&&
                    t.getText().contains("/1000")&&t.getText().contains("map/sunderlandpoison/b801.map (0, 0)")));
            edt(()->{screenshot(reopened,out.resolve("dungeon-merchant.png"));return null;});
            Files.writeString(out.resolve("commerce-values.txt"),POTION+"/<13::name_1016>\n自由交易/[free]\n地面帧 22\n需求等级 67\n"+OGRE+"/1026\n2000\n"+place+"\n1000 map/sunderlandpoison/b801.map (0, 0)");
        }finally {ResourceDesignSmoke.close(reopened);}
    }
    private static void binaryName(Path source,Path out)throws Exception{
        var key=new ResourceDesignSmoke.Case("consumable","stackable/twdf/cash/avatar_roulette/avatar_roulette_coin.stk","@名称引用",2,"","","");
        var frame=ResourceDesignSmoke.open(source,out.resolve("draft"));
        String before="時裝代幣/<13::name_202>",after="運氣試煉/<13::name_7040>";
        try{
            select(frame,open(frame,key),key,before,after,"name_7040",out.resolve("item-b0.png"));
            save(frame);ResourceDesignSmoke.export(frame,out.resolve("edited.pvf"));
        }finally {ResourceDesignSmoke.close(frame);}
        var reopened=ResourceDesignSmoke.open(out.resolve("edited.pvf"),out.resolve("fresh"));
        try{
            var grid=open(reopened,key);await(()->after.equals(label(grid,key)));
            edt(()->{screenshot(reopened,out.resolve("reopened.png"));return null;});
            Files.writeString(out.resolve("commerce-values.txt"),before+"\n"+after);
        }finally {ResourceDesignSmoke.close(reopened);}
    }
    private static boolean goodsVisible(PvfStudioFrame frame,JTable table,String price,String name){
        if(!price.equals(table.getValueAt(0,2)))return false;
        var place=components(frame,JTextArea.class).stream().filter(t->"shop-location".equals(t.getName())&&t.isShowing()).findFirst();
        if(place.isEmpty()||!place.get().getText().contains("赫顿玛尔")||!place.get().getText().contains("/13"))return false;
        var detail=components(frame,JTextArea.class).stream().filter(t->"shop-description".equals(t.getName())&&t.isShowing()).findFirst();
        if(detail.isEmpty()||!detail.get().getText().contains(name)||!detail.get().getText().contains("stackable/"))return false;
        var cards=components(frame,JList.class).stream().filter(t->"shop-slot-grid".equals(t.getName())&&t.isShowing()).findFirst().orElse(null);
        if(cards==null)return false;
        @SuppressWarnings("unchecked") var rendered=cards.getCellRenderer().getListCellRendererComponent(cards,cards.getModel().getElementAt(0),0,false,false);
        return rendered instanceof JLabel l && l.getIcon()!=null;
    }
    private static JTable open(PvfStudioFrame f,ResourceDesignSmoke.Case row)throws Exception{
        ResourceDesignSmoke.openTree(f,row);await(()->ResourceDesignSmoke.visibleTable(f,row)!=null);
        return edt(()->ResourceDesignSmoke.visibleTable(f,row));
    }
    private static void save(PvfStudioFrame f)throws Exception{
        edt(()->{button(f,"保存草稿").doClick();return null;});await(()->button(f,"打开 PVF…").isEnabled());
    }
    private static String label(JTable table,ResourceDesignSmoke.Case c){
        int r=c.rowIn(table);if(r<0)return "";
        var component=table.prepareRenderer(table.getCellRenderer(r,c.col()),r,c.col());
        if(component instanceof JLabel label)return label.getToolTipText()==null?label.getText():label.getToolTipText();return "";
    }
    private static void select(PvfStudioFrame f,JTable table,ResourceDesignSmoke.Case c,String before,String after,String query,Path screenshot)throws Exception{
        await(()->before.equals(label(table,c)));
        var combo=edt(()->{
            check(table.editCellAt(c.rowIn(table),c.col()),"Uneditable field");
            var box=(JComboBox<?>)table.getEditorComponent();
            ((JTextField)box.getEditor().getEditorComponent()).setText(query);
            return box;
        });
        await(()->{
            for(int i=0;i<combo.getItemCount();i++)if(after.equals(String.valueOf(combo.getItemAt(i))))return true;
            return false;
        });
        edt(()->{combo.showPopup();screenshot(f,screenshot);
            for(int i=0;i<combo.getItemCount();i++)if(after.equals(String.valueOf(combo.getItemAt(i)))){combo.setSelectedIndex(i);return null;}
            throw new AssertionError("Choice vanished");
        });
        await(()->after.equals(label(table,c)));
    }
}
