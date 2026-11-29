package studio.pvf.intellij;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

class RemainingVariantAssetsTest {
    @Test void resizedRepackedImagePreservesTransparentMarginsAndAllOtherRecords() throws IOException {
        var src=BinaryResourceAssetTest.image();
        var image=studio.pvf.preview.EmbeddedPvfImage.open(src);
        var resized=image.render(java.util.Map.of(
                new studio.pvf.preview.EmbeddedPvfImage.Field(0,4),2,
                new studio.pvf.preview.EmbeddedPvfImage.Field(0,6),15,
                new studio.pvf.preview.EmbeddedPvfImage.Field(0,7),6),java.util.Map.of());
        var changed=studio.pvf.preview.EmbeddedPvfImage.open(resized);
        assertEquals(2,changed.info(0).width());assertEquals(6,changed.info(0).mode());
        assertEquals(0xffeebb33,changed.pixels(1).getRGB(0,0));
        assertEquals(0,changed.pixels(1).getRGB(1,0));
        assertEquals(src[src.length-1],resized[resized.length-1]);
        assertThrows(IOException.class,()->image.render(java.util.Map.of(new studio.pvf.preview.EmbeddedPvfImage.Field(1,8),1),java.util.Map.of()));
    }
    @Test void resizingTheTimelineChangesCountAndCompleteTrailingFrameRecordsTogether() throws IOException {
        String original="[FRAME MAX] 2\r\n[FRAME000]\r\n[delay] 1\r\n[FRAME001]\r\n[delay] 2\r\n// footer\r\n";
        var ani=AnimationDesignPanel.read(original);
        String expanded=ani.resize(3).applyTo(original);
        assertEquals(original.replace("MAX] 2","MAX] 3").replace("// footer","[FRAME002]\r\n[delay] 2\r\n// footer"),expanded);
        assertEquals(original,AnimationDesignPanel.read(expanded).resize(2).applyTo(expanded));
        assertThrows(IOException.class,()->ani.resize(0));
    }
    @Test void exposesEveryTileParameterWithoutChangingItsNativeType() throws IOException {
        String source="[IMAGE] \u0060x.img\u0060 4\n[native mask] @9(77) 1.5F\n";
        var tile=new TileDesignPanel((v,e)->{},true).parse(source);
        assertEquals(4,tile.fields().size());
        assertEquals("77",tile.fields().get(2).display());
        assertEquals(source.replace("@9(77)","@9(78)"),tile.field(2,"78").applyTo(source));
        assertEquals(source.replace("1.5F","-1.5F"),tile.field(3,"-1.5").applyTo(source));
    }
    @Test void editsTypedFrameMetadataAndKeepsEscapedLiteralBoundaries() throws IOException {
        String src="[FRAME MAX] 1\n[FRAME000]\n[native] @9(13) \u0060a\\\\b\\t\\\u0060c\u0060\n";
        var ani=AnimationDesignPanel.read(src);
        var values=ani.frames().getFirst().sections().getFirst().values();
        assertEquals(src.replace("@9(13)","@9(14)"),ani.editValue(values.get(0),"14",true).applyTo(src));
        assertEquals(src.replace("a\\\\b\\t\\\u0060c","a\\\\b\\t\\\u0060d"),
                ani.editValue(values.get(1),"a\\b\t\u0060d",true).applyTo(src));
    }
    @Test void verifiesStatsDimensionsOrderingAndIsolatesTheChangedWord() throws IOException {
        var b=ByteBuffer.allocate(342).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte)0xb0).put((byte)0xd0);
        for(int i=0;i<68;i++)b.put((byte)2).putInt(i%34==0?10000+i:i);
        var stats=RemainingEquipmentStats.open("equipment/oldequipmentstatinfolist.dat",b.array());
        assertNotNull(stats);
        String before=stats.projection();
        var updated=stats.change(stats.parse(before),0,8,"500").applyTo(before);
        var expected=b.array().clone();
        ByteBuffer.wrap(expected).order(ByteOrder.LITTLE_ENDIAN).putInt(43,500);
        assertArrayEquals(expected,stats.render(updated));
        assertArrayEquals(b.array(),stats.render(before));
        assertThrows(IOException.class,()->stats.change(stats.parse(before),1,0,"10000"));
    }
    @Test void untouchedPlaceholderAndExplicitSquirrelSourceHaveDistinctBytes() throws IOException {
        byte[] empty={(byte)0xb0,(byte)0xd0};
        var repair=RemainingPayloadRepair.open(RemainingPayloadRepair.SQUIRREL,empty);
        assertNotNull(repair);String original=repair.projection();
        assertArrayEquals(empty,repair.render(original));
        String source="local msg = \"文本\";";
        assertArrayEquals(source.getBytes(StandardCharsets.UTF_8),repair.render(repair.change(original,source).applyTo(original)));
        assertNull(RemainingPayloadRepair.open("sqr/other.nut",empty));
    }
}
