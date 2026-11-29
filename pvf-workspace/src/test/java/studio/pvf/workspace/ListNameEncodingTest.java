package studio.pvf.workspace;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ListNameEncodingTest {
    final Charset korean=Charset.forName("MS949"),trad=Charset.forName("Big5");
    byte[] script(int n){
        var b=ByteBuffer.allocate(2+10*n).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte)0xb0).put((byte)0xd0);
        for(int i=0;i<n;i++)b.put((byte)7).putInt(i).put((byte)2).putInt(i);
        return b.array();
    }
    BinaryScriptCodec.StringTable table(List<byte[]> names)throws Exception{
        var size=8+names.size()*4+names.stream().mapToInt(b->b.length).sum();
        var b=ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        int offset=4*(1+names.size());
        b.putInt(names.size()).putInt(offset);
        for(byte[] name:names)b.putInt(offset+=name.length);
        for(byte[] name:names)b.put(name);
        return new BinaryScriptCodec.StringTable(b.array(),korean);
    }
    @Test void usesStrictKoreanNameEvidenceEvenAcrossReversibleBig5Collisions() throws Exception {
        var names=List.of("만진".getBytes(korean),"로옌 레빈".getBytes(korean),"메모라이즈".getBytes(korean));
        assertEquals("詭賅塭檜鍔",TextCodec.decode(names.get(2),trad));
        assertEquals(korean,ListNameEncoding.detect("npcname.lst",script(3),table(names),trad));
        assertEquals(trad,ListNameEncoding.detect("town/town.lst",script(3),table(names),trad));
    }
    @Test void doesNotReinterpretTranslatedListsWithBorrowedKoreanNamesOrUnrelatedWordPairs() throws Exception {
        var names=List.of("만진".getBytes(korean),"도로시".getBytes(korean),"冒險任務".getBytes(trad),
                "地下城".getBytes(trad),"技能手冊".getBytes(trad),"魔法武器".getBytes(trad),"冒險家".getBytes(trad));
        assertEquals(trad,ListNameEncoding.detect("itemname.lst",script(names.size()),table(names),trad));
        var malformed=script(names.size());malformed[2]=2;
        assertEquals(trad,ListNameEncoding.detect("itemname.lst",malformed,table(names),trad));
        assertTrue(ListNameEncoding.matches("SKILLNAME3.LST"));
        assertFalse(ListNameEncoding.matches("extra/skillname3.lst"));
    }
}
