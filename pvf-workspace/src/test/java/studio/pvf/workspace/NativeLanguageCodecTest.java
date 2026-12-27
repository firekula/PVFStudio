package studio.pvf.workspace;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativeLanguageCodecTest {
    @Test void mixedByteCommentMayShiftUtf16CodeAndLeaveShortFinalCharacterAtEvenFileLength() throws Exception {
        String prefix="function f()\r\n  -- ";
        byte[] opaque={(byte)0xef,(byte)0xbf,(byte)0xbd};
        String suffix="\r\n  return 7\r\nend";
        var raw=new java.io.ByteArrayOutputStream();
        raw.writeBytes(prefix.getBytes(StandardCharsets.UTF_16LE));
        raw.writeBytes(opaque);
        byte[] tail=suffix.getBytes(StandardCharsets.UTF_16LE);
        raw.write(tail,0,tail.length-1);
        var before=raw.toByteArray();
        assertEquals(0,before.length%2);
        String text=NativeLanguageCodec.decode("m.lua",before,StandardCharsets.UTF_8);
        assertTrue(text.contains("return 7"));
        assertTrue(text.endsWith("end"));
        var after=NativeLanguageCodec.encode("m.lua",text.replace("return 7","return 9"),before,StandardCharsets.UTF_8);
        assertEquals(before.length,after.length);
        assertEquals(1,java.util.stream.IntStream.range(0,before.length).filter(i->before[i]!=after[i]).count());
    }
    @Test void preservesRealLuaShortFinalCodeUnitAndBothLineEndings() throws Exception {
        String source="function f()\r\n local n = 7\nend";
        byte[] full=source.getBytes(StandardCharsets.UTF_16LE);
        for(int length:new int[]{full.length,full.length-1}){
            byte[] before=Arrays.copyOf(full,length);
            assertTrue(NativeLanguageCodec.matches("monster/demo.lua",before));
            assertEquals(source,NativeLanguageCodec.decode("monster/demo.lua",before,StandardCharsets.UTF_8));
            byte[] after=NativeLanguageCodec.encode("monster/demo.lua",source.replace("7","9"),before,StandardCharsets.UTF_8);
            assertEquals(length,after.length);
            assertEquals(1,java.util.stream.IntStream.range(0,length).filter(i->before[i]!=after[i]).count());
            assertEquals(source.replace("7","9"),NativeLanguageCodec.decode("monster/demo.lua",after,StandardCharsets.UTF_8));
        }
    }
    @Test void squirrelTextMayHaveNativeNullTrailerAndLanguageBytecodeDoesNotMatch() throws Exception {
        String source="function f() { return 8; }";
        byte[] bytes=(source+"\u0000\r\n").getBytes(StandardCharsets.US_ASCII);
        assertEquals(source,NativeLanguageCodec.decode("sqr/demo.nut",bytes,StandardCharsets.UTF_8));
        assertArrayEquals(bytes,NativeLanguageCodec.encode("sqr/demo.nut",source,bytes,StandardCharsets.UTF_8));
        assertFalse(NativeLanguageCodec.matches("sqr/demo.nut",new byte[]{(byte)0xfa,(byte)0xfa,0,1}));
        assertFalse(NativeLanguageCodec.matches("demo.lua",new byte[]{27,'L','u','a',0}));
        assertTrue(NativeLanguageCodec.isBytecode("sqr/demo.nut",new byte[]{(byte)0xfa,(byte)0xfa,'S','Q'}));
        assertTrue(NativeLanguageCodec.isBytecode("demo.lua",new byte[]{27,'L','u','a','Q'}));
    }
}
