package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import studio.pvf.workspace.PvfWorkspace;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;
import static org.junit.jupiter.api.Assertions.*;

class NativeFallbackTest {
    @TempDir Path temp;

    @Test void editUnknownWordPreservesItsTypeAndTheRestOfTheSection() throws Exception {
        var panel = new NativeSectionsPanel((version, edit) -> {}, true);
        String source = "[future]\n@9(13) 2.25f\n";
        var outline = panel.parse(source);
        var word = outline.groups().getFirst().tokens().getFirst();
        assertEquals("13", outline.value(word));
        assertEquals("[future]\n@9(-14) 2.25f\n", outline.edit(word, "-14").applyTo(source));
        assertThrows(IOException.class, () -> outline.edit(word, "3.14"));
    }

    @Test void repeatedEditPast64KiBCanRestoreOriginalAndRejectsAStaleSave() throws Exception {
        var checksum = new CRC32();
        checksum.update(new byte[4]);
        int crc = (int) checksum.getValue();
        var source = temp.resolve("sample.pvf");
        Files.write(source, ByteBuffer.allocate(31).order(ByteOrder.LITTLE_ENDIAN)
                .put("DNF_SCRIPT_PACK".getBytes(StandardCharsets.US_ASCII)).putInt(4).putInt(crc).putInt(0).putInt(crc).array());
        byte[] baseline = new byte[65_541];
        int last = baseline.length - 1;
        baseline[last] = 17;
        var asset = new OpaqueBinaryAsset(baseline, "测试载荷");
        try (var workspace = PvfWorkspace.open(source, temp.resolve("draft"))) {
            var path = "future/opaque.bin";
            workspace.createFile(path, baseline);
            String text = asset.projection();
            text = asset.change(asset.parse(text), last, "ff").applyTo(text);
            text = asset.change(asset.parse(text), last, "8b").applyTo(text);
            assertEquals(1, asset.parse(text).bytes().size());
            asset.stage(workspace, path, text);
            var expected = baseline.clone();
            expected[last] = (byte) 0x8b;
            assertArrayEquals(expected, workspace.readBytes(path));
            asset.stage(workspace, path, asset.projection());
            assertArrayEquals(baseline, workspace.readBytes(path));
            expected[0] = 1;
            workspace.stageBytes(path, expected);
            String stale = text;
            assertThrows(IOException.class, () -> asset.stage(workspace, path, stale));
            assertArrayEquals(expected, workspace.readBytes(path));
        }
    }
}
