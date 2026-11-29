package studio.pvf.workspace;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class DeclaredRtfEncodingTest {
    private static final String PATH = "aicharacter/doc/apc bug report.rtf";
    private static final Charset KOREAN = Charset.forName("MS949");
    private static final Charset ARCHIVE = Charset.forName("Big5");

    @Test void directKoreanBytesUseDeclaredCodePageAndPreserveOptionalTerminator() throws IOException {
        String text = "{\\rtf1\\ansi\\ansicpg949 가한글}";
        for (String terminator : new String[]{"", "\0"}) {
            byte[] input = (text + terminator).getBytes(KOREAN);
            assertTrue(NativeAttachmentCodec.matches(PATH, input));
            assertEquals(text, NativeAttachmentCodec.decode(PATH, input, ARCHIVE));
            assertArrayEquals(input, NativeAttachmentCodec.encode(PATH, text, input, ARCHIVE));
            String updated = text.replace("한글", "안녕");
            assertArrayEquals((updated + terminator).getBytes(KOREAN),
                    NativeAttachmentCodec.encode(PATH, updated, input, ARCHIVE));
        }
    }

    @Test void rejectsUnrepresentableInputAndUsesOnlyOuterHeaderDeclaration() {
        byte[] prefix = "{\\rtf1\\ansi\\ansicpg949 ".getBytes(StandardCharsets.US_ASCII);
        byte[] invalid = Arrays.copyOf(prefix, prefix.length + 2);
        invalid[prefix.length] = (byte) 0xff;
        invalid[prefix.length + 1] = '}';
        assertThrows(IOException.class, () -> NativeAttachmentCodec.decode(PATH, invalid, ARCHIVE));
        byte[] original = "{\\rtf1\\ansi\\ansicpg949 가}".getBytes(KOREAN);
        assertThrows(IOException.class, () -> NativeAttachmentCodec.encode(PATH,
                "{\\rtf1\\ansi\\ansicpg949 🙂}", original, ARCHIVE));
        assertThrows(IOException.class, () -> NativeAttachmentCodec.rtfCharset("{\\rtf1\\ansi\\ansicpg99999 x}", ARCHIVE));
        assertDoesNotThrow(() -> assertEquals(ARCHIVE,
                NativeAttachmentCodec.rtfCharset("{\\rtf1\\ansi{\\ansicpg949 inside}}", ARCHIVE)));
    }
}
