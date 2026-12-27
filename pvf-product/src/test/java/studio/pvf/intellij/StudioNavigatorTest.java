package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import javax.swing.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class StudioNavigatorTest{
    @Test void allEntriesRemainReachableWithoutReorderingAndOpenEditsUseTheSameIdentity()throws Exception{
        var data=new LinkedHashMap<String,String>();
        for(int i=0;i<70;i++)data.put("skill/fighter/skill"+i+".skl","[name] `招式"+i+"`");
        data.put("sample/dev.skl","[name] `기술` [name2] `Example`");
        data.put("npc/person.npc","[name] `居民`");
        data.put("monster/test.mob","[name] `怪物`");
        data.put("notes.bin","unknown");
        var library=new AtomicReference<StudioNavigator>();var selected=new AtomicReference<String>();
        var indexed=new CountDownLatch(1);
        SwingUtilities.invokeAndWait(()->{
            var nav=new StudioNavigator(new JPanel(),selected::set,c->indexed.countDown());library.set(nav);
            nav.mount(data::keySet,data::get);
        });
        try{
            assertTrue(indexed.await(5,TimeUnit.SECONDS));
            var info=studio.pvf.preview.GameItemInfo.read("skill/fighter/skill48.skl","[name] `新名称`",data::get,1);
            SwingUtilities.invokeAndWait(()->{
                var nav=library.get();
                nav.activate(73);assertNotNull(selected.get(),"Last entry must be accessible");
                nav.browse(StudioContents.Kind.SKILL);
                nav.activate(49);String path=selected.get();assertTrue(path.startsWith("skill/"));
                nav.selected(path,Set.of(path),Set.of());nav.showDocument(path,info,null);
                nav.activate(49);assertEquals(path,selected.get());assertEquals("新名称",nav.item(path).title());
                nav.browse(StudioContents.Kind.SAMPLE);nav.activate(0);assertEquals("sample/dev.skl",selected.get());
                nav.selected("sample/dev.skl",Set.of(),Set.of());assertNotEquals("新名称",nav.item(path).title());
                nav.browse(StudioContents.Kind.MONSTER);nav.activate(0);assertEquals("monster/test.mob",selected.get());
            });
        }finally{SwingUtilities.invokeAndWait(()->library.get().close());}
    }

    @Test void equipmentKeepsClientNameColorDuringSelectionAndUnsavedChanges()throws Exception{
        var data=new LinkedHashMap<String,String>();
        var colors=new LinkedHashMap<String,Integer>();
        String[] cases={"[rarity] 0","[rarity] 1","[rarity] 2 [icon mark] `mark.img` 5","[rarity] 3","[rarity] 4",
                "[rarity] 5","[rarity] 2 [set item] 12 13 [/set item]","[rarity] 1 [set item master] 10",
                "[rarity] 3 [set item master] -1 [set name] `孤立名称`","[rarity] 0 [equipment type] `[hat avatar]` 0",
                "[rarity] 2 [equipment type] `[creature]` 1 [set item master] 11","[rarity] 99"};
        int[] expected={0xffffff,0x68d5ed,0xb36bff,0xff00f0,0xffb100,0xff6666,0x78ff1e,0x78ff1e,
                0xff00f0,0xffb100,0xb36bff,0xffffff};
        for(int i=0;i<cases.length;i++){
            var path="equipment/item"+i+".equ";
            data.put(path,"[name] `装备"+i+"` "+cases[i]);colors.put(path,expected[i]);
        }
        var ref=new AtomicReference<StudioNavigator>();
        var loaded=new CountDownLatch(1);
        SwingUtilities.invokeAndWait(()->{
            var nav=new StudioNavigator(new JPanel(),path->{},counts->{});
            ref.set(nav);
            nav.selected("equipment/item0.equ",Set.of(),Set.of());
            nav.onActiveUpdated(loaded::countDown);
            nav.mount(data::keySet,data::get);
        });
        try{
            assertTrue(loaded.await(5,TimeUnit.SECONDS));
            var edited=studio.pvf.preview.GameItemInfo.read("equipment/item1.equ","[name] `修改后` [rarity] 3",data::get,1);
            SwingUtilities.invokeAndWait(()->{
                var nav=ref.get();
                nav.browse(StudioContents.Kind.EQUIPMENT);
                for(var e:colors.entrySet()){
                    assertEquals(e.getValue(),ink(nav,e.getKey()),e.getKey());
                    nav.selected(e.getKey(),Set.of(),Set.of());
                    assertEquals(e.getValue(),ink(nav,e.getKey()),"active "+e.getKey());
                }
                var path="equipment/item1.equ";
                nav.selected(path,Set.of(path),Set.of());
                nav.showDocument(path,edited,null);
                assertEquals(0xff00f0,ink(nav,path));
                nav.selected("equipment/item2.equ",Set.of(path),Set.of());
                assertEquals(0xff00f0,ink(nav,path));
            });
        }finally{SwingUtilities.invokeAndWait(()->ref.get().close());}
    }
    @SuppressWarnings("unchecked")
    private static int ink(StudioNavigator nav,String path){
        JList<String> list=DungeonEditorPanelTest.find(nav,"studio-content-list",JList.class);
        var cell=list.getCellRenderer().getListCellRendererComponent(list,path,0,false,false);
        return textLabel((java.awt.Container)cell,nav.item(path).title()).getForeground().getRGB()&0xffffff;
    }
    private static JLabel textLabel(java.awt.Container root,String name){
        for(var child:root.getComponents()){
            if(child instanceof JLabel label&&name.equals(label.getText()))return label;
            if(child instanceof java.awt.Container group){
                var label=textLabel(group,name);
                if(label!=null)return label;
            }
        }
        return null;
    }
    @Test void staleBackgroundReadsCannotPopulateTheNextArchive()throws Exception{
        var ref=new AtomicReference<StudioNavigator>();
        var hold=new CountDownLatch(1);var oldStarted=new CountDownLatch(1);var mounted=new CountDownLatch(1);
        var selected=new AtomicReference<String>();
        SwingUtilities.invokeAndWait(()->{
            var nav=new StudioNavigator(new JPanel(),selected::set,c->{if(c.getOrDefault(StudioContents.Kind.SKILL,0)==1)mounted.countDown();});
            ref.set(nav);
            nav.mount(()->Set.of("map/a.map","map/map.lst"),p->{
                oldStarted.countDown();
                try{hold.await(5,TimeUnit.SECONDS);}catch(InterruptedException error){throw new AssertionError(error);}
                return "80 `a.map`";
            });
        });
        try{
            assertTrue(oldStarted.await(5,TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(()->ref.get().mount(()->Set.of("skill/b.skl","skill/gunnerskill.lst"),p->
                    p.endsWith(".lst")?"9 `b.skl`":"[name] `风暴`"));
            hold.countDown();assertTrue(mounted.await(5,TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(()->{
                var nav=ref.get();assertNull(nav.item("map/a.map"));assertEquals("9",nav.item("skill/b.skl").number());
                nav.browse(StudioContents.Kind.SKILL);nav.activate(0);assertEquals("skill/b.skl",selected.get());
            });
        }finally{hold.countDown();SwingUtilities.invokeAndWait(()->ref.get().close());}
    }
}
