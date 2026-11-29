package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import studio.pvf.sceneedit.ScriptEdit;
import javax.swing.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class ActorDesignPanelTest {
    @Test void markerOnlyNpcCanToggleItsNativeVisibilityFlag() throws Exception {
        String source="#PVF_File\n[set invisible on proc]\n";
        var doc=ActorDesignPanel.parseActor("npc/westcoastdummy.npc",source,true);
        var removed=ActorDesignPanel.invisibility(doc,false).applyTo(source);
        assertFalse(removed.contains("[set invisible on proc]"));
        var empty=ActorDesignPanel.parseActor("npc/westcoastdummy.npc",removed,true);
        assertTrue(ActorDesignPanel.invisibility(empty,true).applyTo(removed).contains("[set invisible on proc]"));
    }

    @Test void characterSwitchesToExactGrowthBranchWithoutEditingTheInitialHp() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            try {
                String text="[width] 40 10\n[initial value]\n[HP MAX] 160.0\n[growtype 1]\n[HP MAX] 40.0\n[growtype 2]\n[HP MAX] 41.0";
                AtomicReference<ScriptEdit> change=new AtomicReference<>();
                var panel=new ActorDesignPanel("character/test.chr",(stamp,e)->change.set(e),false);
                var doc=panel.parse(text);
                assertTrue(doc.unhandled().isEmpty(),doc.unhandled().toString());
                panel.install(doc,1,true,"");
                assertEquals("40",panel.values().getValueAt(0,2));
                panel.roleView().setSelectedItem("职业成长");
                assertEquals(2,panel.values().getRowCount());
                assertTrue(panel.values().editCellAt(0,2));
                ((JTextField)panel.values().getEditorComponent()).setText("42.5");
                assertTrue(panel.finishEditing());
                assertEquals(text.replace("40.0","42.5"),change.get().applyTo(text));
            } catch(Exception e){throw new AssertionError(e);}
        });
    }
    @Test void everyResourceUsesItsNativeFieldsAndProtectsAdjacentData() throws Exception {
        for(var item:List.of(
                List.of("a.lay","[LAYER] 0\n[waiting motion] `%s/Stay.ani`","0","25"),
                List.of("g.mob","[level] 46 46\n[ability category] `[HP MAX]` `*` 400 [/ability category]","46","45"),
                List.of("a.npc","[small face] `face.img` 11\n[role] `[item shop]` 24 [/role]","11","12"),
                List.of("test.cre","[skill recovery time] 6000", "6000","7000"),
                List.of("a.pet","[gravity] 1500\n[move speed] 286 238 114 95 70","1500","1400"),
                List.of("a.obj","[piercing power] 1000\n[attack info] `Fire.atk`","1000","900"),
                List.of("a.aic","[think term] 200\n[key stream] `key/a.key` [/key stream]","200","180"))) {
            String text=item.get(1);var doc=ActorDesignPanel.parseActor(item.get(0),text,false);
            int idx=0;while(!doc.cells().get(idx).value().equals(item.get(2)))idx++;
            assertEquals(text.replaceFirst(item.get(2),item.get(3)),doc.edit(idx,item.get(3)).applyTo(text));
        }
    }
    @Test void binaryFloatKeepsItsNativeTokenAndMalformedMobMultipliersStayUnmapped() throws Exception {
        String text="#PVF_File\n[growtype 2]\n[HP MAX] 41.0f\n[unknown] @6(367)";
        var doc=ActorDesignPanel.parseActor("gun.chr",text,true);
        assertEquals(text.replace("41.0f","42.5f"),doc.edit(0,"42.5").applyTo(text));
        var mob=ActorDesignPanel.parseActor("g.mob","[ability category] `[HP MAX]` 10 [/ability category]",false);
        assertTrue(mob.cells().isEmpty());
    }
}
