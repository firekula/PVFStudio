package studio.pvf.workspace;

import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HexFormat;
import static org.junit.jupiter.api.Assertions.*;

class StaticAttachmentCodecTest {
    @Test void retargetsExistingLocalShellItemListAndLinkInfoAndUpdatesFileTimes() throws Exception {
        // A synthetic D:\QA with a PIDL built by Windows SHSimpleIDListFromPath.
        byte[] original=java.util.Base64.getDecoder().decode("TAAAAAEUAgAAAAAAwAAAAAAAAEaDAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAQAAAAAAAAAAAAAAAAAAAHcAFAAfUOBP0CDqOmkQotgIACswMJ0ZAC9EOlwAAAAAAAAAAAAAAAAAAAAAAAAASAAyAAAAAAAAAAAAAABRQQAANgAJAAQA774AAAAAAAAAAC4AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAFEAQQAAABIAAAA0AAAAHAAAAAEAAAAcAAAALQAAAAAAAAAzAAAAEQAAAAMAAAA5MAAAEAAAAABEOlxRQQAAAAAAAA==");
        String old=StaticAttachmentCodec.decode("target.lnk",original);
        assertTrue(old.contains("+\t目标信息\t目标路径\tD:\\QA"));
        String next=old.replace("目标路径\tD:\\QA","目标路径\tE:\\试验\\item.dat")
                .replace("文件字节\t0","文件字节\t12345").replace("创建时间 UTC\t未设置","创建时间 UTC\t2026-11-29T08:09:10Z");
        byte[] output=StaticAttachmentCodec.encode("target.lnk",next,original);
        assertTrue(StaticAttachmentCodec.decode("target.lnk",output).contains("目标路径\tE:\\试验\\item.dat"));
        assertTrue(StaticAttachmentCodec.decode("target.lnk",output).contains("创建时间 UTC\t2026-11-29T08:09:10Z"));
        assertEquals(12345,ByteBuffer.wrap(output).order(ByteOrder.LITTLE_ENDIAN).getInt(52));
        assertArrayEquals(original,StaticAttachmentCodec.encode("target.lnk",old,original));
        assertThrows(java.io.IOException.class,()->StaticAttachmentCodec.encode("target.lnk",old.replace("目标路径\tD:\\QA","目标路径\t..\\other"),original));
    }

    @Test void ansiStringDataCountsNativeBytesAndPreservesUnknownTail() throws Exception {
        var cp=java.nio.charset.Charset.forName("GBK");byte[] label="说明".getBytes(cp);
        byte[] b=new byte[76+2+label.length+4];var header=ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(76).put(HexFormat.of().parseHex("0114020000000000c000000000000046"));
        header.putInt(20,4).putShort(76,(short)label.length);System.arraycopy(label,0,b,78,label.length);
        String source=StaticAttachmentCodec.decode("local.lnk",b,cp);
        assertTrue(source.contains("说明\t说明"));
        String changed=source.replace("说明\t说明","说明\t说明与测试").replace("工作目录\t\n","工作目录\t%25PVF%25\n");
        byte[] actual=StaticAttachmentCodec.encode("local.lnk",changed,b,cp);
        assertEquals("说明与测试".getBytes(cp).length,ByteBuffer.wrap(actual).order(ByteOrder.LITTLE_ENDIAN).getShort(76));
        assertTrue(StaticAttachmentCodec.decode("local.lnk",actual,cp).contains("工作目录\t%25PVF%25\n"));
        assertThrows(java.io.IOException.class,()->StaticAttachmentCodec.encode("local.lnk",source.replace("说明\t说明","说明\t🌀"),b,cp));
    }

    @Test void rarStoredReplacementRecomputesMemberAndHeaderCrcWithoutTouchingOtherHeaders() throws Exception {
        byte[] input=oneStoredMember();String src=StaticAttachmentCodec.decode("x.rar",input);
        String next=src.replace("成员名\ta.txt","成员名\tfolder/a.txt").replace("成员内容\t616263","成员内容\t42");
        byte[] changed=StaticAttachmentCodec.encode("x.rar",next,input);
        String reopened=StaticAttachmentCodec.decode("x.rar",changed);
        assertTrue(reopened.contains("压缩字节\t1\n"));
        assertTrue(reopened.contains("展开字节\t1\n"));
        assertTrue(reopened.contains("数据 CRC32\t4AD0CF31\n"));
        assertArrayEquals(new byte[]{66},StaticAttachmentCodec.member(changed,"成员 1").stored());
        assertArrayEquals(java.util.Arrays.copyOf(input,20),java.util.Arrays.copyOf(changed,20));
        assertArrayEquals(java.util.Arrays.copyOfRange(input,input.length-7,input.length),java.util.Arrays.copyOfRange(changed,changed.length-7,changed.length));
        String invalid=src.replace("成员内容\t616263","成员内容\tF");
        assertThrows(java.io.IOException.class,()->StaticAttachmentCodec.encode("x.rar",invalid,input));
    }
    private static byte[] oneStoredMember(){
        byte[] name="a.txt".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] body={97,98,99},header=new byte[32+name.length];
        var h=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        h.put(2,(byte)0x74).putShort(3,(short)0x8000).putShort(5,(short)header.length);
        h.putInt(7,3).putInt(11,3).putInt(16,0x352441C2).put(24,(byte)20).put(25,(byte)0x30).putShort(26,(short)name.length);
        System.arraycopy(name,0,header,32,name.length);
        var crc=new java.util.zip.CRC32();crc.update(header,2,header.length-2);h.putShort(0,(short)crc.getValue());
        var out=new java.io.ByteArrayOutputStream();
        out.writeBytes(HexFormat.of().parseHex("526172211A0700CF907300000D00000000000000"));
        out.writeBytes(header);out.writeBytes(body);out.writeBytes(HexFormat.of().parseHex("C43D7B00400700"));
        return out.toByteArray();
    }

    @Test void insertsAllUnicodeLinkStringsBeforeUntouchedExtraData() throws Exception {
        byte[] shortcut = new byte[80];
        var header = ByteBuffer.wrap(shortcut).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(76).put(HexFormat.of().parseHex("0114020000000000c000000000000046"));
        header.putInt(20,128).putInt(60,1);
        String source = StaticAttachmentCodec.decode("x.lnk",shortcut);
        assertTrue(source.contains("+\t字符串\t相对路径\t\n"));
        String changed = source.replace("相对路径\t\n","相对路径\t..\\武器\\测试\n")
                .replace("说明\t\n","说明\t说明\n").replace("工作目录\t\n","工作目录\tD:\\test\n")
                .replace("参数\t\n","参数\t-v\n").replace("图标位置\t\n","图标位置\ticon.ico\n")
                .replace("显示命令\t1","显示命令\t3").replace("热键\t0","热键\t577");
        byte[] output = StaticAttachmentCodec.encode("x.lnk",changed,shortcut);
        var actual=ByteBuffer.wrap(output).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(252,actual.getInt(20));assertEquals(3,actual.getInt(60));assertEquals(577,actual.getShort(64));
        assertArrayEquals(new byte[4],java.util.Arrays.copyOfRange(output,output.length-4,output.length));
        String reopen=StaticAttachmentCodec.decode("x.lnk",output);
        assertTrue(reopen.contains("相对路径\t..\\武器\\测试\n"));
        String shortened=reopen.replace("相对路径\t..\\武器\\测试","相对路径\tA");
        byte[] shorter=StaticAttachmentCodec.encode("x.lnk",shortened,output);
        assertTrue(shorter.length<output.length);
        assertTrue(StaticAttachmentCodec.decode("x.lnk",shorter).contains("相对路径\tA\n"));
    }

    @Test void peSectionNameAndTimestampUseRealOffsetsAndKeepSignedImagesReadOnly() throws Exception {
        byte[] bytes=new byte[512];var pe=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        pe.put(0,(byte)'M').put(1,(byte)'Z').putInt(60,64).putInt(64,0x4550).putShort(70,(short)1)
                .putShort(84,(short)136).putShort(88,(short)0x10b).putInt(180,5);
        System.arraycopy(".text".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,bytes,224,5);
        String source=StaticAttachmentCodec.decode("x.exe",bytes);
        assertTrue(source.contains("+\t节 1\t节名称\t.text"));
        String edit=source.replace("节名称\t.text","节名称\t.code").replace("COFF 时间戳\t0","COFF 时间戳\t4000000000");
        byte[] changed=StaticAttachmentCodec.encode("x.exe",edit,bytes);
        assertEquals(4000000000L,Integer.toUnsignedLong(ByteBuffer.wrap(changed).order(ByteOrder.LITTLE_ENDIAN).getInt(72)));
        assertEquals(".code",new String(changed,224,5,java.nio.charset.StandardCharsets.US_ASCII));
        pe.putInt(216,420).putInt(220,8);
        assertTrue(StaticAttachmentCodec.decode("x.exe",bytes).contains("-\t节 1\t节名称\t.text"));
    }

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
