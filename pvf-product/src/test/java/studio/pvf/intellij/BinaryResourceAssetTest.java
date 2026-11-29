package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import studio.pvf.preview.EmbeddedPvfImage;
import studio.pvf.workspace.BinaryScriptCodec.StringTable;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BinaryResourceAssetTest {
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path temp;
    private static final java.nio.charset.Charset CS=StandardCharsets.UTF_8;
    static byte[] image() {
        var b=ByteBuffer.allocate(82).order(ByteOrder.LITTLE_ENDIAN);
        b.put("Neople Image Fil".getBytes(CS)); b.position(24);b.putInt(1).putInt(2);
        for(int value:new int[]{16,5,1,1,777,2,3,12,12})b.putInt(value);
        b.putInt(0xffeebb33).putInt(17).putInt(0).put((byte)19).put((byte)28);
        return b.array();
    }
    static byte[] table() {
        var b=ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(2).putInt(13).putInt(16).putInt(20).put((byte)24).put("onetwin".getBytes(CS)).put((byte)41).put((byte)42);
        return b.array();
    }
    @Test void tableUpdatesOneSlotPreservingUnrelatedBytesAndCanRebaseAppendedRows() throws Exception {
        var first=new StringTable(table(),CS);
        assertEquals(2,first.size()); assertEquals("one",first.get(0));
        var newer=new StringTable(first.replace(Map.of(1,"other")),CS);
        assertEquals("one",newer.get(0));assertEquals("other",newer.get(1));
        byte[] changed=first.replace(Map.of(0,"longer"));
        assertEquals(24,changed[16]);assertArrayEquals(new byte[]{41,42},Arrays.copyOfRange(changed,changed.length-2,changed.length));
        assertEquals("twin",new StringTable(changed,CS).get(1));
    }
    @Test void undecodableSlotCanBeEditedAsBytesAsTextAndRestoredAfterStaging() throws Exception {
        byte[] src=table();
        src[17]=(byte)0xff;
        var asset=BinaryResourceAsset.open("stringtable.bin",src,CS);
        String original=asset.projection();
        String raw=asset.change(original,"B 0","81 FF").applyTo(original);
        assertArrayEquals(new byte[]{(byte)0x81,(byte)0xff},new StringTable(asset.render(raw),CS).raw(0));
        assertTrue(new StringTable(asset.render(raw),CS).sameSlot(1,new StringTable(src,CS)));
        String asText=asset.change(raw,"S 0","valid").applyTo(raw);
        assertEquals("valid",new StringTable(asset.render(asText),CS).get(0));
        String empty=asset.change(asText,"B 0","").applyTo(asText);
        assertEquals(0,new StringTable(asset.render(empty),CS).length(0));
        assertThrows(java.io.IOException.class,()->asset.change(original,"B 0","F"));
        assertThrows(java.io.IOException.class,()->asset.parse(raw+"S 0\tchanged\n"));
        byte[] sample=ByteBuffer.allocate(31).order(ByteOrder.LITTLE_ENDIAN)
                .put("DNF_SCRIPT_PACK".getBytes(CS)).putInt(4).putInt(0x2144df1c).putInt(0).putInt(0x2144df1c).array();
        var archive=temp.resolve("raw.pvf");
        java.nio.file.Files.write(archive,sample);
        try(var ws=studio.pvf.workspace.PvfWorkspace.open(archive,temp.resolve("raw-draft"))){
            ws.createFile("stringtable.bin",src);
            asset.stage(ws,raw);
            asset.stage(ws,original);
            assertArrayEquals(src,ws.readBytes("stringtable.bin"));
        }
    }
    @Test void savingAnotherSlotCannotAdoptAnUnseenChangeAsTheBaselineForEditOrUndo() throws Exception {
        byte[] sample=ByteBuffer.allocate(31).order(ByteOrder.LITTLE_ENDIAN)
                .put("DNF_SCRIPT_PACK".getBytes(CS)).putInt(4).putInt(0x2144df1c).putInt(0).putInt(0x2144df1c).array();
        var archive=temp.resolve("overlap.pvf");
        java.nio.file.Files.write(archive,sample);
        try(var ws=studio.pvf.workspace.PvfWorkspace.open(archive,temp.resolve("overlap-draft"))){
            ws.createFile("stringtable.bin",table());
            var asset=BinaryResourceAsset.open("stringtable.bin",table(),CS);
            String first=asset.change(asset.projection(),"S 0","first").applyTo(asset.projection());
            ws.stageBytes("stringtable.bin",new StringTable(table(),CS).replace(Map.of(1,"external")));
            asset.stage(ws,first);
            String both=asset.change(first,"B 1","FF").applyTo(first);
            assertThrows(java.io.IOException.class,()->asset.stage(ws,both));
            assertEquals("external",new StringTable(ws.readBytes("stringtable.bin"),CS).read(1));
        }
    }

    @Test void imageReadsLinksAndEditsOnlyOneHeaderOrPixel() throws Exception {
        var bytes=image(); var img=EmbeddedPvfImage.open(bytes);
        assertEquals(2,img.size());assertEquals(0xffeebb33,img.pixels(1).getRGB(0,0));
        var moved=img.render(Map.of(new EmbeddedPvfImage.Field(0,0),5),Map.of());
        var expected=bytes.clone();expected[52]=5;assertArrayEquals(expected,moved);
        var key=new EmbeddedPvfImage.Pixel(0,0,0);
        byte[] recolored=img.render(Map.of(),Map.of(key,0x44332211));
        assertEquals(0x44332211,EmbeddedPvfImage.open(recolored).pixels(0).getRGB(0,0));
        assertThrows(java.io.IOException.class,()->img.render(Map.of(new EmbeddedPvfImage.Field(1,0),5),Map.of()));
        assertEquals(28,recolored[recolored.length-1]);
    }
    @Test void imageExtensionCannotStealB0AndProjectionOnlyStoresEdits() throws Exception {
        assertNull(BinaryResourceAsset.open("throwweb.img",new byte[]{(byte)0xb0,(byte)0xd0},CS));
        var asset=BinaryResourceAsset.open("stringtable.bin",table(),CS);
        assertTrue(asset.projection().length()<200);
        String next=asset.change(asset.projection(),"S 1","renamed").applyTo(asset.projection());
        assertEquals("renamed",new StringTable(asset.render(next),CS).get(1));
        assertTrue(BinaryResourceAsset.diff("stringtable.bin",table(),asset.render(next),CS).contains("renamed"));
    }
    @Test void registeredEmptyAttachmentSupportsExplicitPayloadAndLocaleRoutingKeepsItsBaseGrammar() throws Exception {
        String path="character/mage/animation/zrr_ani/doll_mad/a.a";
        var empty=BinaryResourceAsset.open(path,new byte[0],CS);
        assertEquals("empty",empty.kind());
        String text=empty.change(empty.projection(),"H","41 42").applyTo(empty.projection());
        byte[] output=empty.render(text);
        assertArrayEquals(new byte[]{65,66},output);
        assertEquals("empty",BinaryResourceAsset.open(path,output,CS).kind());
        assertNull(BinaryResourceAsset.open("object/some.a",output,CS));
        assertEquals("locale-index",LocaleIndexDesignPanel.kind("itemshop/itemshop.lst.jpn"));
        assertEquals("",LocaleIndexDesignPanel.kind("etc/newcashshop.etc.kor"));
        var panel=new LocaleIndexDesignPanel("itemshop/itemshop.lst.jpn",(v,e)->{},false,p->{});
        assertEquals("base.shp",panel.parse("12 `base.shp`\r\n").rows().getFirst().value());
    }
    @Test void workspaceSaveOrderAppendConflictAndUndoKeepGlobalIndices() throws Exception {
        var checksum=new java.util.zip.CRC32();checksum.update(new byte[4]);int crc=(int)checksum.getValue();
        var source=temp.resolve("sample.pvf");
        java.nio.file.Files.write(source,ByteBuffer.allocate(31).order(ByteOrder.LITTLE_ENDIAN)
                .put("DNF_SCRIPT_PACK".getBytes(CS)).putInt(4).putInt(crc).putInt(0).putInt(crc).array());
        try(var ws=studio.pvf.workspace.PvfWorkspace.open(source,temp.resolve("draft"))){
            ws.createFile("stringtable.bin",table());ws.createFile("map/a.map",new byte[]{(byte)0xb0,(byte)0xd0});
            var asset=BinaryResourceAsset.open("stringtable.bin",ws.readBytes("stringtable.bin"),CS);
            String first=asset.change(asset.projection(),"S 1","changed").applyTo(asset.projection());
            ws.stageText("map/a.map","[name] `first appended`",CS);
            asset.stage(ws,first);
            ws.stageText("map/a.map","[name] `second appended`",CS);
            assertTrue(ws.readText("map/a.map",CS).contains("second appended"));
            asset.stage(ws,asset.projection());
            var current=new StringTable(ws.readBytes("stringtable.bin"),CS);
            assertEquals("twin",current.read(1));assertTrue(current.size()>2);
            ws.stageBytes("stringtable.bin",current.replace(Map.of(1,"conflict")));
            assertThrows(java.io.IOException.class,()->asset.stage(ws,first));
            assertEquals("conflict",new StringTable(ws.readBytes("stringtable.bin"),CS).read(1));
        }
    }
    @Test void v2ZippedPixelChangePreservesSecondRecordAndOpaqueTrailer() throws Exception {
        var zip=new java.io.ByteArrayOutputStream();
        try(var z=new java.util.zip.DeflaterOutputStream(zip)){z.write(new byte[]{1,2,3,4});}
        byte[] packed=zip.toByteArray();
        var bytes=ByteBuffer.allocate(32+72+packed.length+4+1).order(ByteOrder.LITTLE_ENDIAN);
        bytes.put("Neople Img File\0".getBytes(CS)).putInt(72).putInt(134).putInt(2).putInt(2);
        for(int v:new int[]{16,6,1,1,packed.length,2,3,12,12,16,5,1,1,777,5,7,12,12})bytes.putInt(v);
        bytes.put(packed).putInt(0x11223344).put((byte)113);
        var base=EmbeddedPvfImage.open(bytes.array());
        var out=base.render(Map.of(),Map.of(new EmbeddedPvfImage.Pixel(0,0,0),0x01234567));
        var reopened=EmbeddedPvfImage.open(out);
        assertEquals(0x01234567,reopened.pixels(0).getRGB(0,0));assertTrue(base.samePayload(1,reopened));
        assertEquals(113,out[out.length-1]);assertEquals(base.info(1),reopened.info(1));
    }
}
