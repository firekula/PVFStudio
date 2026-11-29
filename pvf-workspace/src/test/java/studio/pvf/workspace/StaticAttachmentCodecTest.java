package studio.pvf.workspace;

import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HexFormat;
import static org.junit.jupiter.api.Assertions.*;

class StaticAttachmentCodecTest {
    @Test void shortcutIconIndexPreservesTheTargetAndExtraBlocks() throws Exception {
        byte[] head=new byte[83];var b=ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(76).put(HexFormat.of().parseHex("0114020000000000c000000000000046"));
        b.putInt(60,1);head[79]=33;
        String projection=StaticAttachmentCodec.decode("x.lnk",head);
        byte[] changed=StaticAttachmentCodec.encode("x.lnk",projection.replace("图标索引\t0","图标索引\t2"),head);
        byte[] expected=head.clone();expected[56]=2;assertArrayEquals(expected,changed);
        assertThrows(Exception.class,()->StaticAttachmentCodec.encode("x.lnk",projection.replace("图标索引\t0","图标索引\tgarbled"),head));
    }

    @Test void rejectsTruncatedExecutablesAndInvalidArchiveSignatures() {
        assertFalse(StaticAttachmentCodec.matches("x.exe",new byte[]{77,90,63,3}));
        assertFalse(StaticAttachmentCodec.matches("x.rar",new byte[]{77,90,63,3}));
    }
}
