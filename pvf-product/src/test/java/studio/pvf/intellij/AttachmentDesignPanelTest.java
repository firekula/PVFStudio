package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import studio.pvf.workspace.NativeAttachmentCodec;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import static org.junit.jupiter.api.Assertions.*;

class AttachmentDesignPanelTest {
    @Test void toolPathsKeepFixedSlotAndOpaqueSuffix() throws Exception {
        byte[] input=new byte[1080];byte[] path="C:\\AI\\Tool".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(path,0,input,0,path.length);input[900]=(byte)187;
        String name="monster/demo/animation/config.dat";
        assertTrue(NativeAttachmentCodec.matches(name,input));
        String source=NativeAttachmentCodec.decode(name,input,StandardCharsets.UTF_8);
        var doc=AttachmentDocument.parse("tool-config",source);
        String edited=doc.edit(0,"D:\\Game").applyTo(source);
        byte[] result=NativeAttachmentCodec.encode(name,edited,input,StandardCharsets.UTF_8);
        assertArrayEquals(Arrays.copyOfRange(input,257,1080),Arrays.copyOfRange(result,257,1080));
        assertEquals("D:\\Game",new String(result,0,7,StandardCharsets.US_ASCII));
        assertEquals(0,result[7]);
        assertThrows(Exception.class,()->doc.edit(0,"../relative"));
    }

    @Test void xmlEditsOneOfSeveralAttributesAndPreservesEntities() throws Exception {
        String source="<settings>\r\n <!-- before -->\r\n <option value='10' gridwidth=\"20\" gridheight=\"20\" />\r\n</settings>";
        var doc=AttachmentDocument.parse("xml",source);
        int row=java.util.stream.IntStream.range(0,doc.rows().size()).filter(i->doc.rows().get(i).label().equals("@gridwidth")).findFirst().orElseThrow();
        assertEquals(source.replace("gridwidth=\"20\"","gridwidth=\"a&amp;b\""),doc.edit(row,"a&b").applyTo(source));
        assertThrows(Exception.class,()->AttachmentDocument.parse("xml","<!DOCTYPE ext SYSTEM 'file:x'><r/>"));
    }

    @Test void rtfUsesDeclaredCodepagePreservesFormattingAndTrailingNul() throws Exception {
        String rtf="{\\rtf1\\ansi\\ansicpg949\\b Hello\\b0\\par \\'c7\\'d1}";
        byte[] bytes=(rtf+"\0").getBytes(StandardCharsets.US_ASCII);
        var name="aicharacter/doc/test.rtf";
        assertEquals(rtf,NativeAttachmentCodec.decode(name,bytes,StandardCharsets.UTF_8));
        var doc=AttachmentDocument.parse("rich-text",rtf);
        assertTrue(doc.rows().stream().anyMatch(v->v.display().equals("한")));
        int row=java.util.stream.IntStream.range(0,doc.rows().size()).filter(i->doc.rows().get(i).display().equals("Hello")).findFirst().orElseThrow();
        String edited=doc.edit(row,"New").applyTo(rtf);
        assertEquals(rtf.replace("Hello","New"),edited);
        assertArrayEquals((edited+"\0").getBytes(StandardCharsets.US_ASCII),NativeAttachmentCodec.encode(name,edited,bytes,StandardCharsets.UTF_8));
    }

    @Test void plainTextPreservesEveryLineEnding() throws Exception {
        String source="alpha\r\n\r\nbeta\ngamma";
        var doc=AttachmentDocument.parse("plain-text",source);
        assertEquals(4,doc.rows().size());
        assertEquals("alpha\r\n\r\nchanged\ngamma",doc.edit(2,"changed").applyTo(source));
    }

    @Test void utf8DiagnosticLogsRemainUtf8InLegacyCodepageContainers() throws Exception {
        String name="equipment/demo.log", source="[找不到属性]\t<3::name>\r\n";
        byte[] bytes=source.getBytes(StandardCharsets.UTF_8);
        var fallback=java.nio.charset.Charset.forName("Big5");
        assertTrue(NativeAttachmentCodec.matches(name,bytes));
        assertEquals(source,NativeAttachmentCodec.decode(name,bytes,fallback));
        String next=source.replace("找不到属性","已复核");
        assertArrayEquals(next.getBytes(StandardCharsets.UTF_8),NativeAttachmentCodec.encode(name,next,bytes,fallback));
    }
}
