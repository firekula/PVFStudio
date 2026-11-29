package studio.pvf.workspace;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceTest {
    @TempDir Path temporary;

    @Test void renamedLuaKeepsEncodingInOriginalReadsDraftsAndUndoableBatches() throws Exception {
        String name="scripts/demo.lua", renamed="docs/demo.txt", source="function f()\r\n return 1\r\nend";
        byte[] full=source.getBytes(StandardCharsets.UTF_16LE), original=java.util.Arrays.copyOf(full,full.length-1);
        var fallback=StandardCharsets.US_ASCII;
        Path archive=fixture(original,name), draft=temporary.resolve("lua-rename");
        try(var w=PvfWorkspace.open(archive,draft)) {
            w.rename(name,renamed);
            assertEquals(name,w.nativeEncodingPath(renamed,original));
            assertEquals(source,w.readText(renamed,fallback));
            assertEquals(source,w.readOriginalText(renamed,fallback));
            String changed=source.replace("1","2");
            w.stageText(renamed,changed,fallback);
            byte[] before=w.readBytes(renamed);
            assertEquals(original.length,before.length);
            String again=changed.replace("2","3");
            var change=new PvfWorkspace.TextChange(renamed,again,fallback,before);
            var batch=w.applyTextBatch(java.util.Map.of(),java.util.List.of(change));
            assertEquals(again,w.readText(renamed,fallback));assertFalse(w.contains(name));
            w.restoreBatch(batch,false);assertArrayEquals(before,w.readBytes(renamed));
            assertEquals(source,w.readOriginalText(renamed,fallback));
        }
        try(var reopened=PvfWorkspace.open(archive,draft)) {
            assertEquals(source.replace("1","2"),reopened.readText(renamed,fallback));
        }
    }

    @Test void renamedTerminatedRtfKeepsItsStaticEnvelope() throws Exception {
        byte[] original="{\\rtf1 original}\0".getBytes(StandardCharsets.US_ASCII);
        try(var w=PvfWorkspace.open(fixture(original,"help/note.rtf"),temporary.resolve("renamed-rtf"))) {
            w.rename("help/note.rtf","docs/help.txt");
            assertEquals("{\\rtf1 original}",w.readText("docs/help.txt",StandardCharsets.US_ASCII));
            w.stageText("docs/help.txt","{\\rtf1 edited}",StandardCharsets.US_ASCII);
            assertArrayEquals("{\\rtf1 edited}\0".getBytes(StandardCharsets.US_ASCII),w.readBytes("docs/help.txt"));
        }
    }

    @Test void zeroByteTitleBookUsesTheSiblingUiDialectAndRestoresItsEmptyBody() throws Exception {
        String path = "ui/titlebook/normaltab.ui";
        var cp = StandardCharsets.US_ASCII;
        String control = "[ui controls]\n`[text]` `label` 0 0 0 0\n[/ui controls]\n";
        try (var w = PvfWorkspace.open(fixture(new byte[0],path),temporary.resolve("titlebook"))) {
            w.stageText(path,control,cp);
            assertArrayEquals(control.getBytes(cp),w.readBytes(path));
            w.stageText(path,"",cp);
            w.createFile("stringtable.bin",ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(0).putInt(4).array());
            w.createFile("ui/titlebook/eventtab.ui",new byte[]{(byte)0xb0,(byte)0xd0});
            w.stageEditorText(path,control,cp,"");
            assertTrue(BinaryScriptCodec.isScript(w.readBytes(path)));
            String saved = w.readText(path,cp);
            assertTrue(saved.contains("label"));
            w.stageEditorText(path,"",cp,saved);
            assertArrayEquals(new byte[0],w.readBytes(path));
        }
    }

    @Test void zeroByteIndependentDropUsesItsOwnIndexDialectAndCanReturnToZeroAfterSaving() throws Exception {
        String path="etc/independentdrop/empty.etc", source="[list]\n7001\t1\n[/list]\n";
        try(var w=PvfWorkspace.open(fixture(new byte[0],path),temporary.resolve("pool-drafts"))) {
            var ascii=StandardCharsets.US_ASCII;
            w.stageText(path,source,ascii);
            assertArrayEquals(source.getBytes(ascii),w.readBytes(path));
            w.stageText(path,"",ascii);
            byte[] emptyScript={(byte)0xb0,(byte)0xd0};
            byte[] table=ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(0).putInt(4).array();
            w.createFile("stringtable.bin",table);w.createFile(IndependentDropEncoding.INDEX,emptyScript);
            w.stageText(path,source,ascii);
            assertTrue(BinaryScriptCodec.isScript(w.readBytes(path)));
            assertTrue(w.readText(path,ascii).contains("7001"));
            byte[] compiled=w.readBytes(path);
            var change=new PvfWorkspace.TextChange(path,"",ascii,compiled);
            var batch=w.applyTextBatch(java.util.Map.of(),java.util.List.of(change));
            assertArrayEquals(new byte[0],w.readBytes(path));
            w.restoreBatch(batch,false);
            assertArrayEquals(compiled,w.readBytes(path));
            w.stageText(path,"",ascii);
            assertArrayEquals(new byte[0],w.readBytes(path));
        }
    }

    @Test void structuralDraftsPersistRenameUnsavedContentAddDeleteAndExport() throws Exception {
        Path source = fixture("original".getBytes(StandardCharsets.US_ASCII)); byte[] untouched = Files.readAllBytes(source);
        Path drafts = temporary.resolve("structure-drafts");
        try (var workspace = PvfWorkspace.open(source, drafts)) {
            workspace.stageText("test/item.stk", "edited", StandardCharsets.US_ASCII);
            workspace.createDirectory("created/empty"); workspace.createTextFile("created/new.etc", StandardCharsets.US_ASCII);
            workspace.rename("test", "renamed/deep");
            assertFalse(workspace.contains("test/item.stk")); assertEquals("edited", workspace.readText("renamed/deep/item.stk", StandardCharsets.US_ASCII));
            assertEquals("original", workspace.readOriginalText("renamed/deep/item.stk", StandardCharsets.US_ASCII));
            assertThrows(IOException.class, () -> workspace.rename("renamed", "created"));
            assertThrows(IOException.class, () -> workspace.createTextFile("../bad", StandardCharsets.US_ASCII));
        }
        try (var workspace = PvfWorkspace.open(source, drafts)) {
            assertTrue(workspace.folders().contains("created/empty")); assertTrue(workspace.contains("created/new.etc"));
            workspace.delete("created"); assertFalse(workspace.contains("created/new.etc"));
            workspace.createFile("created/raw.bin", new byte[]{1, 2, 3});
            Path result = temporary.resolve("structured.pvf"); workspace.export(result);
            try (var archive = studio.pvf.core.PvfArchive.open(result)) {
                assertEquals(2, archive.fileCount()); assertEquals("edited", new String(archive.readBytes("renamed/deep/item.stk"), StandardCharsets.US_ASCII));
                assertEquals(11, archive.entry("renamed/deep/item.stk").fileNumber()); assertArrayEquals(new byte[]{1,2,3}, archive.readBytes("created/raw.bin"));
            }
            workspace.delete("renamed"); workspace.delete("created"); workspace.export(temporary.resolve("empty.pvf"));
            try (var empty = studio.pvf.core.PvfArchive.open(temporary.resolve("empty.pvf"))) { assertEquals(0, empty.fileCount()); }
        }
        assertArrayEquals(untouched, Files.readAllBytes(source));
    }

    @Test void binaryAniDraftsRestoreExportAndRejectInvalidEditsWithoutChangingTheDraft() throws Exception {
        byte[] bytes = BinaryAniCodecTest.fixture().bytes(); Path source = fixture(bytes, "test/preview.ani");
        Path drafts = temporary.resolve("ani-drafts"); String changed;
        try (PvfWorkspace workspace = PvfWorkspace.open(source, drafts)) {
            String original = workspace.readText("test/preview.ani", StandardCharsets.US_ASCII);
            workspace.stageText("test/preview.ani", original, StandardCharsets.US_ASCII); assertTrue(workspace.dirtyPaths().isEmpty());
            changed = original.replace("\t80\n", "\t81\n"); workspace.stageText("test/preview.ani", changed, StandardCharsets.US_ASCII);
            byte[] staged = workspace.readBytes("test/preview.ani");
            assertThrows(IOException.class, () -> workspace.stageText("test/preview.ani", changed.replace("[IMAGE POS]", "[UNKNOWN]"), StandardCharsets.US_ASCII));
            assertArrayEquals(staged, workspace.readBytes("test/preview.ani"));
            assertEquals(original, workspace.readOriginalText("test/preview.ani", StandardCharsets.US_ASCII));
        }
        try (PvfWorkspace workspace = PvfWorkspace.open(source, drafts)) {
            assertEquals(changed, workspace.readText("test/preview.ani", StandardCharsets.US_ASCII));
            Path exported = temporary.resolve("ani-edited.pvf"); workspace.export(exported);
            try (var archive = studio.pvf.core.PvfArchive.open(exported)) {
                assertEquals(changed, BinaryAniCodec.decode(archive.readBytes("test/preview.ani"), StandardCharsets.US_ASCII));
            }
        }
        try (var archive = studio.pvf.core.PvfArchive.open(source)) { assertArrayEquals(bytes, archive.readBytes("test/preview.ani")); }
    }

    @Test void persistedDraftSurvivesRestartAndCanBeExported() throws Exception {
        Path source = fixture("[name]\r\n`原始`\r\n".getBytes(Charset.forName("GBK")));
        byte[] originalArchive = Files.readAllBytes(source);
        Path drafts = temporary.resolve("drafts");
        String changed = "[name]\r\n`修改后的中文`\r\n";
        try (PvfWorkspace workspace = PvfWorkspace.open(source, drafts)) {
            workspace.stageText("TEST\\ITEM.STK", changed, Charset.forName("GBK"));
            assertEquals(Set.of("test/item.stk"), workspace.dirtyPaths());
        }
        try (PvfWorkspace workspace = PvfWorkspace.open(source, drafts)) {
            assertEquals(changed, workspace.readText("test/item.stk", Charset.forName("GBK")));
            Path output = temporary.resolve("export.pvf");
            workspace.export(output);
            try (var archive = studio.pvf.core.PvfArchive.open(output)) {
                assertEquals(changed, TextCodec.decode(archive.readBytes("test/item.stk"), Charset.forName("GBK")));
            }
            workspace.revert("test/item.stk");
            assertTrue(workspace.dirtyPaths().isEmpty());
        }
        assertArrayEquals(originalArchive, Files.readAllBytes(source));
        try (PvfWorkspace workspace = PvfWorkspace.open(source, drafts)) { assertTrue(workspace.dirtyPaths().isEmpty()); }
    }

    @Test void rejectsUnencodableTextWithoutChangingDraft() throws Exception {
        Path source = fixture("abc\r\n".getBytes(StandardCharsets.US_ASCII));
        try (PvfWorkspace workspace = PvfWorkspace.open(source, temporary.resolve("drafts"))) {
            workspace.stageText("test/item.stk", "preserved", StandardCharsets.US_ASCII);
            assertThrows(CharacterCodingException.class,
                    () -> workspace.stageText("test/item.stk", "无法写入", StandardCharsets.US_ASCII));
            assertEquals("preserved", workspace.readText("test/item.stk", StandardCharsets.US_ASCII));
        }
    }

    @Test void rejectsDifferentSourceAndConcurrentWorkspace() throws Exception {
        Path source = fixture(new byte[]{1, 2, 3});
        Path directory = temporary.resolve("drafts");
        try (PvfWorkspace ignored = PvfWorkspace.open(source, directory)) {
            assertThrows(IOException.class, () -> PvfWorkspace.open(source, directory));
        }
        Path other = fixture(new byte[]{4, 5, 6});
        assertThrows(IOException.class, () -> PvfWorkspace.open(other, directory));
    }

    @Test void detectsCorruptedDraft() throws Exception {
        Path source = fixture(new byte[]{1});
        Path directory = temporary.resolve("drafts");
        try (PvfWorkspace workspace = PvfWorkspace.open(source, directory)) {
            workspace.stageBytes("test/item.stk", new byte[]{9});
        }
        Path blob;
        try (var files = Files.list(directory)) { blob = files.filter(p -> p.toString().endsWith(".bin")).findFirst().orElseThrow(); }
        Files.write(blob, new byte[]{8});
        assertThrows(IOException.class, () -> PvfWorkspace.open(source, directory));
    }

    @Test void codecPreservesBomAndNewlinesAndRejectsBadInput() throws Exception {
        String text = "\ufeff你好\r\ntext\r\n";
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        assertEquals(text, TextCodec.decode(bytes, StandardCharsets.UTF_8));
        assertArrayEquals(bytes, TextCodec.encode(text, StandardCharsets.UTF_8));
        assertThrows(CharacterCodingException.class, () -> TextCodec.decode(new byte[]{(byte) 0xff}, StandardCharsets.UTF_8));
        assertThrows(CharacterCodingException.class, () -> TextCodec.encode("\u00a5", Charset.forName("windows-31j")));
    }

    @Test void firstBackupExportPreservesAnIndependentOriginalAndVerifiedOutput() throws Exception {
        Path source = fixture("original".getBytes(StandardCharsets.UTF_8));
        byte[] original = Files.readAllBytes(source);
        Path target = temporary.resolve("中文 导出.pvf");
        try (PvfWorkspace workspace = PvfWorkspace.open(source, temporary.resolve("drafts"))) {
            workspace.stageText("test/item.stk", "first version", StandardCharsets.UTF_8);
            PvfBackupExport.Result result = PvfBackupExport.export(workspace, target);
            assertEquals(target, result.output());
            assertEquals(temporary.resolve("backups"), result.backup().getParent());
            assertArrayEquals(original, Files.readAllBytes(result.backup()));
            assertFalse(Files.isSameFile(source, result.backup()));
            try (var exported = studio.pvf.core.PvfArchive.open(target)) {
                assertEquals("first version", TextCodec.decode(exported.readBytes("test/item.stk"), StandardCharsets.UTF_8));
            }
            Files.write(target, new byte[]{0});
            assertArrayEquals(original, Files.readAllBytes(result.backup()));
        }
        assertArrayEquals(original, Files.readAllBytes(source));
    }

    @Test void updatingAnExportKeepsEveryPriorVersionRecoverable() throws Exception {
        Path source = fixture("original".getBytes(StandardCharsets.UTF_8));
        byte[] original = Files.readAllBytes(source);
        Path target = temporary.resolve("export.pvf");
        try (PvfWorkspace workspace = PvfWorkspace.open(source, temporary.resolve("drafts"))) {
            workspace.stageText("test/item.stk", "version one", StandardCharsets.UTF_8);
            PvfBackupExport.Result first = PvfBackupExport.export(workspace, target);
            byte[] versionOne = Files.readAllBytes(target);
            workspace.stageText("test/item.stk", "version two", StandardCharsets.UTF_8);
            PvfBackupExport.Result second = PvfBackupExport.export(workspace, target);
            assertNotEquals(first.backup(), second.backup());
            assertArrayEquals(original, Files.readAllBytes(first.backup()));
            assertArrayEquals(versionOne, Files.readAllBytes(second.backup()));
            assertFalse(Files.isSameFile(target, second.backup()));
            try (var backup = studio.pvf.core.PvfArchive.open(second.backup());
                 var exported = studio.pvf.core.PvfArchive.open(target)) {
                assertEquals("version one", TextCodec.decode(backup.readBytes("test/item.stk"), StandardCharsets.UTF_8));
                assertEquals("version two", TextCodec.decode(exported.readBytes("test/item.stk"), StandardCharsets.UTF_8));
            }
        }
        assertArrayEquals(original, Files.readAllBytes(source));
    }

    @Test void metadataOnlySourceChangesAllowNewAndExistingBackupExports()throws Exception{
        Path source=fixture("original".getBytes(StandardCharsets.US_ASCII));byte[] original=Files.readAllBytes(source);Path target=temporary.resolve("result.pvf");
        try(var workspace=PvfWorkspace.open(source,temporary.resolve("metadata-drafts"))){
            workspace.stageText("test/item.stk","first",StandardCharsets.US_ASCII);Files.setLastModifiedTime(source,java.nio.file.attribute.FileTime.fromMillis(Files.getLastModifiedTime(source).toMillis()+10000));
            var first=PvfBackupExport.export(workspace,target);assertArrayEquals(original,Files.readAllBytes(first.backup()));
            Path replacement=temporary.resolve("same-source.pvf");Files.write(replacement,original);Files.move(replacement,source,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            workspace.stageText("test/item.stk","second",StandardCharsets.US_ASCII);var second=PvfBackupExport.export(workspace,target);
            try(var backup=studio.pvf.core.PvfArchive.open(second.backup());var result=studio.pvf.core.PvfArchive.open(target)){
                assertEquals("first",new String(backup.readBytes("test/item.stk"),StandardCharsets.US_ASCII));assertEquals("second",new String(result.readBytes("test/item.stk"),StandardCharsets.US_ASCII));
            }
        }
        assertArrayEquals(original,Files.readAllBytes(source));
    }

    @Test void backupFailureNeverChangesAnExistingOrNewDestination() throws Exception {
        Path source = fixture(new byte[]{1, 2, 3});
        Path target = temporary.resolve("export.pvf");
        byte[] old = new byte[]{9, 8, 7};
        Files.write(target, old);
        Files.writeString(temporary.resolve("backups"), "not a directory");
        try (PvfWorkspace workspace = PvfWorkspace.open(source, temporary.resolve("drafts"))) {
            assertThrows(IOException.class, () -> PvfBackupExport.export(workspace, target));
            assertArrayEquals(old, Files.readAllBytes(target));
            Path newTarget = temporary.resolve("new.pvf");
            assertThrows(IOException.class, () -> PvfBackupExport.export(workspace, newTarget));
            assertFalse(Files.exists(newTarget));
        }
    }

    @Test void backupExportStillRejectsTheSourceAndItsHardLinkAlias() throws Exception {
        Path source = fixture(new byte[]{1, 2, 3});
        byte[] original = Files.readAllBytes(source);
        Path alias = temporary.resolve("source-alias.pvf");
        Files.createLink(alias, source);
        try (PvfWorkspace workspace = PvfWorkspace.open(source, temporary.resolve("drafts"))) {
            assertThrows(IOException.class, () -> PvfBackupExport.export(workspace, source));
            assertThrows(IOException.class, () -> PvfBackupExport.export(workspace, alias));
            assertFalse(Files.exists(temporary.resolve("backups")));
        }
        assertArrayEquals(original, Files.readAllBytes(source));
    }

    @Test void failedExportRetainsTheDestinationAndCompletedBackup() throws Exception {
        Path source = fixture(new byte[]{1, 2, 3});
        Path target = temporary.resolve("export.pvf");
        byte[] old = new byte[]{9, 8, 7};
        Files.write(target, old);
        Path drafts = temporary.resolve("drafts");
        try (PvfWorkspace workspace = PvfWorkspace.open(source, drafts)) {
            workspace.stageText("test/item.stk", "changed", StandardCharsets.UTF_8);
            Path blob;
            try (var files = Files.list(drafts)) {
                blob = files.filter(path -> path.toString().endsWith(".bin")).findFirst().orElseThrow();
            }
            Files.write(blob, new byte[]{0});
            assertThrows(IOException.class, () -> PvfBackupExport.export(workspace, target));
            assertArrayEquals(old, Files.readAllBytes(target));
            try (var backups = Files.list(temporary.resolve("backups"))) {
                var saved = backups.toList();
                assertEquals(1, saved.size());
                assertArrayEquals(old, Files.readAllBytes(saved.get(0)));
            }
            try (var files = Files.list(temporary)) {
                assertTrue(files.noneMatch(path -> path.getFileName().toString().startsWith(".pvf-version-export-")));
            }
        }
    }

    private Path fixture(byte[] content) throws IOException {
        return fixture(content, "test/item.stk");
    }
    private Path fixture(byte[] content, String virtualPath) throws IOException {
        byte[] path = virtualPath.getBytes(StandardCharsets.US_ASCII);
        int treeSize = (20 + path.length + 3) & ~3;
        ByteBuffer tree = ByteBuffer.allocate(treeSize).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer body = ByteBuffer.allocate((content.length + 3) & ~3).order(ByteOrder.LITTLE_ENDIAN);
        body.put(content);
        int entryKey = crc32(body.array(), 0);
        tree.putInt(11).putInt(0).putInt(content.length).putInt(entryKey).putInt(path.length).put(path);
        int treeKey = crc32(tree.array(), 1);
        encrypt(tree.array(), treeKey);
        encrypt(body.array(), entryKey);
        ByteBuffer archive = ByteBuffer.allocate(27 + treeSize + body.capacity()).order(ByteOrder.LITTLE_ENDIAN);
        archive.put("DNF_SCRIPT_PACK".getBytes(StandardCharsets.US_ASCII));
        archive.putInt(treeSize).putInt(treeKey).putInt(1).put(tree.array()).put(body.array());
        Path result = Files.createTempFile(temporary, "source-", ".pvf");
        Files.write(result, archive.array());
        return result;
    }

    private static void encrypt(byte[] bytes, int key) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int offset = 0; offset < bytes.length; offset += 4) {
            buffer.putInt(offset, Integer.rotateLeft(buffer.getInt(offset), 6) ^ key);
        }
    }

    private static int crc32(byte[] bytes, int seed) {
        int state = ~seed;
        for (byte value : bytes) {
            state ^= value & 0xff;
            for (int bit = 0; bit < 8; bit++) state = (state >>> 1) ^ ((state & 1) != 0 ? 0xedb88320 : 0);
        }
        return ~state;
    }
}
