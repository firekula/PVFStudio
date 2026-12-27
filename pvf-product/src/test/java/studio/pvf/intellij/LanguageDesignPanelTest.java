package studio.pvf.intellij;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LanguageDesignPanelTest {
    @Test void luaBranchesAndLongCommentsBindEachLiteralToItsOwnScope() throws Exception {
        String lua="--[=[ local fake = 99 ]=]\r\nlocal function decide(x)\r\n if x > 10 then return 'go' else return [=[slow]=] end\r\nend";
        var doc=LanguageSourceDocument.parse(lua,true);
        assertEquals(3,doc.allFields().size());
        var field=doc.allFields().get(0);
        assertTrue(field.scope().contains("decide"));
        assertEquals("条件判断",field.statement());
        assertEquals(lua.replace("x > 10","x > 15"),doc.edit(field,"15").applyTo(lua));
        assertThrows(IOException.class,()->doc.edit(field,"0; return nil"));
        var other=doc.allFields().get(2);
        assertTrue(other.scope().contains("else"));
        assertEquals(lua.replace("slow","wait"),doc.edit(other,"wait").applyTo(lua));
        assertThrows(IOException.class,()->doc.edit(other,"]=]"));
    }
    @Test void squirrelPreservesCommentsEscapesAndNumericTypes() throws Exception {
        String source="/* local p = 3; */\nfunction choose(v) {\n if (v > 5) { local msg = @\"yes\"\"!\"; return msg; }\n return false;\n}";
        var doc=LanguageSourceDocument.parse(source,false);
        assertEquals(3,doc.allFields().size());
        var msg=doc.allFields().get(1);assertTrue(msg.scope().contains("choose"));
        assertEquals(source.replace("yes\"\"!","new\"\"word"),doc.edit(msg,"new\"\"word").applyTo(source));
        assertThrows(IOException.class,()->doc.edit(msg,"x\";return 4;"));
        assertThrows(IOException.class,()->doc.edit(doc.allFields().get(2),"yes"));
        assertEquals(source.replace("false","true"),doc.edit(doc.allFields().get(2),"true").applyTo(source));
    }
    @Test void incompleteStringsAndUnclosedScopesKeepTheirOwnSourceIntact() {
        assertThrows(IOException.class,()->LanguageSourceDocument.parse("function f() { return \"broken",false));
        assertThrows(IOException.class,()->LanguageSourceDocument.parse("if a then return 2",true));
    }
    @Test void changingALiteralCannotTurnThePrecedingMinusIntoALuaComment() throws Exception {
        var doc=LanguageSourceDocument.parse("function f(a) return a-2 end",true);
        assertThrows(IOException.class,()->doc.edit(doc.allFields().getFirst(),"-3"));
        assertEquals("function f(a) return a-3 end",doc.edit(doc.allFields().getFirst(),"3").applyTo("function f(a) return a-2 end"));
    }
}
