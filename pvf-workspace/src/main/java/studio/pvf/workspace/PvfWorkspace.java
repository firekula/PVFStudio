package studio.pvf.workspace;

import studio.pvf.core.PvfArchive;
import studio.pvf.core.PvfWriter;
import studio.pvf.core.ProgressListener;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.Charset;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/** Persistent drafts bound to an exact source archive. Original PVFs are never written. */
public final class PvfWorkspace implements AutoCloseable {
    private final PvfArchive archive;
    private final Path directory;
    private final String baseSha256;
    private final FileChannel lockChannel;
    private final FileLock lock;
    private final Map<String, String> drafts = new LinkedHashMap<>();
    private final Map<String, String> origins = new LinkedHashMap<>();
    private final Set<String> folders = new LinkedHashSet<>();
    private final Map<Charset, BinaryScriptCodec.StringTable> scriptTables = new LinkedHashMap<>();
    private final Map<Charset, BinaryScriptCodec.StringTable> originalScriptTables = new LinkedHashMap<>();
    private boolean closed;

    private PvfWorkspace(PvfArchive archive, Path directory, FileChannel lockChannel, FileLock lock, ProgressListener progress)
            throws IOException {
        this.archive = archive;
        this.directory = directory;
        this.lockChannel = lockChannel;
        this.lock = lock;
        this.baseSha256 = archive.sha256();
        for (var entry : archive.entries()) origins.put(entry.path(), entry.path());
        progress.update("workspace.drafts", 0, -1, directory.getFileName().toString());
        load(progress);
    }

    public static PvfWorkspace open(Path source, Path directory) throws IOException {
        return open(source, directory, ProgressListener.NONE);
    }

    public static PvfWorkspace open(Path source, Path directory, ProgressListener progress) throws IOException {
        Path root = directory.toAbsolutePath().normalize();
        Files.createDirectories(root);
        FileChannel lockChannel = FileChannel.open(root.resolve("workspace.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock = null;
        PvfArchive archive = null;
        try {
            try { lock = lockChannel.tryLock(); }
            catch (OverlappingFileLockException ex) {
                throw new IOException("Workspace is already open: " + root, ex);
            }
            if (lock == null) throw new IOException("Workspace is already open: " + root);
            archive = PvfArchive.open(source, progress);
            return new PvfWorkspace(archive, root, lockChannel, lock, progress);
        } catch (IOException | RuntimeException ex) {
            if (archive != null) try { archive.close(); } catch (IOException close) { ex.addSuppressed(close); }
            if (lock != null) try { lock.release(); } catch (IOException close) { ex.addSuppressed(close); }
            try { lockChannel.close(); } catch (IOException close) { ex.addSuppressed(close); }
            throw ex;
        }
    }

    public synchronized PvfArchive archive() { ensureOpen(); return archive; }
    public Path directory() { return directory; }

    public synchronized Set<String> dirtyPaths() {
        ensureOpen();
        Set<String> result = new LinkedHashSet<>(drafts.keySet());
        for (var entry : archive.entries()) if (!origins.containsKey(entry.path())) result.add(entry.path());
        origins.forEach((path, origin) -> { if (!path.equals(origin)) result.add(path); });
        return Collections.unmodifiableSet(result);
    }

    public synchronized Set<String> paths() { ensureOpen(); return new LinkedHashSet<>(origins.keySet()); }
    public synchronized Set<String> folders() { ensureOpen(); return new LinkedHashSet<>(folders); }
    public synchronized boolean contains(String path) throws IOException { ensureOpen(); return origins.containsKey(PvfArchive.normalizePath(path)); }
    public synchronized int length(String path) throws IOException {
        String canonical = canonical(path); String blob = drafts.get(canonical);
        return blob == null ? archive.entry(origins.get(canonical)).length() : readBlob(blob).length;
    }
    private String canonical(String path) throws IOException {
        String canonical = PvfArchive.normalizePath(path);
        if (!origins.containsKey(canonical)) throw new java.io.FileNotFoundException("PVF entry not found: " + canonical);
        return canonical;
    }

    public synchronized byte[] readBytes(String path) throws IOException {
        ensureOpen();
        String canonical = canonical(path);
        String blob = drafts.get(canonical);
        return blob == null ? archive.readBytes(origins.get(canonical)) : readBlob(blob);
    }

    public synchronized String readText(String path, Charset charset) throws IOException {
        return decodeText(path,readBytes(path),charset,false);
    }

    /** Search and the desktop tree use the same entry and shared-string evidence. */
    public synchronized String readText(String path, Charset requested, boolean automatic) throws IOException {
        byte[] bytes = readBytes(path);
        return decodeText(path, bytes, entryCharset(path, bytes, requested, automatic), false);
    }

    public synchronized Charset entryCharset(String path, byte[] bytes, Charset requested, boolean automatic) throws IOException {
        Charset selected = PvfTextEncoding.forEntry(archive.format(), path, bytes, requested, automatic);
        if (!automatic || !BinaryScriptCodec.isScript(bytes) || !ListNameEncoding.matches(path)
                || !origins.containsKey("stringtable.bin")) return selected;
        try {
            return ListNameEncoding.detect(path, bytes, scriptTable(Charset.forName("MS949"), false), selected);
        } catch (IOException unavailable) {
            // A broken string table still goes through the normal editor diagnostic for the resource.
            return selected;
        }
    }

    public synchronized Charset restoredEntryCharset(String path, byte[] bytes, Charset saved, Boolean automatic) throws IOException {
        if (!Boolean.FALSE.equals(automatic) && saved.equals(PvfTextEncoding.defaultCharset(archive.format()))
                && BinaryScriptCodec.isScript(bytes) && ListNameEncoding.matches(path))
            return entryCharset(path, bytes, saved, true);
        return PvfTextEncoding.restoredCharset(archive.format(), path, bytes, saved, automatic);
    }

    public synchronized String readOriginalText(String path, Charset charset) throws IOException {
        return decodeText(path,readOriginalBytes(path),charset,true);
    }
    private String decodeText(String path,byte[] bytes,Charset charset,boolean original) throws IOException {
        String codecPath=nativeEncodingPath(path,bytes);
        if (NativeLanguageCodec.matches(codecPath,bytes)) return NativeLanguageCodec.decode(codecPath,bytes,charset);
        if (NativeAttachmentCodec.matches(codecPath,bytes)) return NativeAttachmentCodec.decode(codecPath,bytes,charset);
        if (BinaryAniCodec.isBinary(codecPath,bytes)) return BinaryAniCodec.decode(bytes,charset);
        return BinaryScriptCodec.isScript(bytes) ? BinaryScriptCodec.decode(bytes, scriptTable(charset,original))
                : TextCodec.decode(bytes, charset);
    }
    /** The lookup key stays at its current path. A renamed native payload can still use its original wire codec. */
    public synchronized String nativeEncodingPath(String path,byte[] bytes) throws IOException {
        ensureOpen();
        String current=PvfArchive.normalizePath(path), original=origins.get(current);
        if(original!=null && !original.isEmpty() && !original.equals(current)
                && !hasNativeCodec(current,bytes) && hasNativeCodec(original,bytes)) return original;
        return current;
    }
    private static boolean hasNativeCodec(String path,byte[] bytes){
        return NativeLanguageCodec.matches(path,bytes) || NativeLanguageCodec.isBytecode(path,bytes)
                || NativeAttachmentCodec.matches(path,bytes) || BinaryAniCodec.isBinary(path,bytes);
    }
    public synchronized byte[] readOriginalBytes(String path) throws IOException {
        String origin = origins.get(canonical(path));
        return origin.isEmpty() ? new byte[0] : archive.readBytes(origin);
    }

    private BinaryScriptCodec.StringTable scriptTable(Charset charset, boolean original) throws IOException {
        Map<Charset, BinaryScriptCodec.StringTable> tables = original ? originalScriptTables : scriptTables;
        BinaryScriptCodec.StringTable found = tables.get(charset);
        if (found == null) {
            found = new BinaryScriptCodec.StringTable(original ? archive.readBytes("stringtable.bin") : readBytes("stringtable.bin"), charset);
            tables.put(charset, found);
        }
        return found;
    }

    public synchronized void stageText(String path, String text, Charset charset) throws IOException {
        byte[] before = readBytes(path);
        stageText(path,text,charset,before);
    }

    /** A desktop editor may retain an older projection while another tab changes shared slots. */
    public synchronized void stageEditorText(String path,String text,Charset charset,String expectedProjection)throws IOException {
        byte[] before=readBytes(path);
        if(BinaryScriptCodec.isScript(before))checkScriptProjection(path,expectedProjection,before,charset);
        stageText(path,text,charset,before);
    }
    /** Undoing a same-path rich-text import can restore the previous script and its original shared references. */
    public synchronized void stageRestoredScript(String path, byte[] expectedCurrent, byte[] priorScript,
                                                 String priorProjection,String next,Charset charset)throws IOException {
        if(!Arrays.equals(readBytes(path),expectedCurrent) || !BinaryScriptCodec.isScript(priorScript))
            throw new IOException("要还原的原生脚本已变化，请重新打开");
        checkScriptProjection(path,priorProjection,priorScript,charset);
        stageText(path,next,charset,priorScript);
    }
    /** Validate the existing B0 source tabs consumed by a multi-file workspace command. */
    public synchronized void requireScriptProjection(String path,String expected,Charset charset)throws IOException {
        byte[] before=readBytes(path);
        if(!BinaryScriptCodec.isScript(before))throw new IOException(path+"：脚本格式已变化，请重新打开此条目。");
        checkScriptProjection(path,expected,before,charset);
    }

    private void checkScriptProjection(String path,String expected,byte[] bytes,Charset charset)throws IOException {
        String message=path+"：共享字符串或脚本已变化。请保留当前编辑，再重新打开此条目。";
        boolean same;
        try {same=BinaryScriptCodec.sameProjection(expected,bytes,scriptTable(charset,false));}
        catch(IOException unreadable){throw new IOException(message,unreadable);}
        if(!same)throw new IOException(message);
    }
    private void stageText(String path,String text,Charset charset,byte[] before)throws IOException {
        if (restoreZeroLengthScript(path,before,text)) { stageBytes(path,new byte[0]); return; }
        before=emptyScriptCompilationBase(path,before,text);
        String codecPath=nativeEncodingPath(path,before);
        if (NativeLanguageCodec.matches(codecPath,before)) stageBytes(path,NativeLanguageCodec.encode(codecPath,text,before,charset));
        else if (NativeAttachmentCodec.matches(codecPath,before)) stageBytes(path,NativeAttachmentCodec.encode(codecPath,text,before,charset));
        else if (BinaryScriptCodec.isScript(before)) {
            BinaryScriptCodec.Compiled compiled = BinaryScriptCodec.encode(text, before, scriptTable(charset, false));
            stageBatch(Map.of(path, compiled.script(), "stringtable.bin", compiled.stringTable()));
        } else if (BinaryAniCodec.isBinary(codecPath,before)) stageBytes(path,BinaryAniCodec.encode(text,before,charset));
        else stageBytes(path, TextCodec.encode(text, charset));
    }

    public synchronized void stageBytes(String path, byte[] content) throws IOException {
        stageBatch(Map.of(path, content));
    }

    private static String emptyScriptPeer(String path) {
        if (IndependentDropEncoding.isPool(path)) return IndependentDropEncoding.INDEX;
        if (path.equals("ui/titlebook/normaltab.ui")) return "ui/titlebook/eventtab.ui";
        return null;
    }

    /** A zero-byte entry has no type marker. Check its known sibling before compiling the first row. */
    public synchronized boolean usesBinaryScriptDialect(String path, byte[] bytes) throws IOException {
        if (bytes.length != 0) return BinaryScriptCodec.isScript(bytes);
        String peer = emptyScriptPeer(path);
        return peer != null && origins.containsKey("stringtable.bin") && origins.containsKey(peer)
                && BinaryScriptCodec.isScript(readBytes(peer));
    }

    private byte[] emptyScriptCompilationBase(String path,byte[] before,String text) throws IOException {
        if (before.length == 0 && !text.isBlank() && usesBinaryScriptDialect(path,before))
            return new byte[]{(byte)0xb0,(byte)0xd0};
        return before;
    }

    private boolean restoreZeroLengthScript(String path,byte[] before,String text) throws IOException {
        if(!text.isEmpty() || !BinaryScriptCodec.isScript(before) || emptyScriptPeer(path)==null) return false;
        String origin=origins.get(PvfArchive.normalizePath(path));
        return origin!=null && (origin.isEmpty() || archive.entry(origin).length()==0);
    }

    public record TextChange(String path, String text, Charset charset, byte[] expectedBytes) {
        public TextChange {
            Objects.requireNonNull(path); Objects.requireNonNull(text); Objects.requireNonNull(charset);
            expectedBytes = expectedBytes == null ? null : expectedBytes.clone();
        }
        @Override public byte[] expectedBytes() { return expectedBytes == null ? null : expectedBytes.clone(); }
    }
    private record BatchState(boolean present, String origin, byte[] bytes) {
        private BatchState { bytes = bytes == null ? null : bytes.clone(); }
        boolean same(BatchState other) { return present == other.present && Objects.equals(origin,other.origin) && Arrays.equals(bytes,other.bytes); }
    }
    /** In-memory undo state, bound to the exact open workspace; no mutable byte arrays escape. */
    public static final class BatchSnapshot {
        private final PvfWorkspace owner;
        private final Map<String,BatchState> before, after;
        private BatchSnapshot(PvfWorkspace owner, Map<String,BatchState> before, Map<String,BatchState> after) {
            this.owner = owner; this.before = Map.copyOf(before); this.after = Map.copyOf(after);
        }
        public Set<String> paths() { return before.keySet(); }
    }

    /** Prepares all text/string-table bytes before publishing file structure and drafts together. */
    public synchronized BatchSnapshot applyTextBatch(Map<String,byte[]> createdFiles, List<TextChange> changes) throws IOException {
        ensureOpen(); Map<String,byte[]> created = new LinkedHashMap<>();
        for (var item : createdFiles.entrySet()) {
            String path = PvfArchive.normalizePath(item.getKey()); checkDestination(path,Set.of());
            if (created.putIfAbsent(path,Objects.requireNonNull(item.getValue()).clone()) != null) throw new IOException("重复的新建路径："+path);
        }
        List<String> createdPaths = new ArrayList<>(created.keySet()); createdPaths.sort(String::compareTo);
        for (int i=1;i<createdPaths.size();i++) if (createdPaths.get(i).startsWith(createdPaths.get(i-1)+"/")) throw new IOException("新建路径之间存在文件/目录冲突");
        Map<String,byte[]> prepared = new LinkedHashMap<>(created); Set<String> changed = new LinkedHashSet<>();
        byte[] table = created.get("stringtable.bin");
        if (table == null && origins.containsKey("stringtable.bin")) table = readBytes("stringtable.bin");
        for (TextChange change : changes) {
            String path = PvfArchive.normalizePath(change.path);
            if (path.equals("stringtable.bin")) throw new IOException("字符串表由二进制脚本编译器统一管理");
            if (!changed.add(path)) throw new IOException("批次中同一路径重复修改："+path);
            byte[] before;
            if (created.containsKey(path)) {
                if (change.expectedBytes != null) throw new IOException("新建文件不能带已有文件快照");
                before = created.get(path);
            } else {
                before = readBytes(path);
                if (change.expectedBytes == null || !Arrays.equals(before,change.expectedBytes)) throw new IOException("文件快照已变化："+path);
            }
            byte[] output;
            boolean restoreEmpty=restoreZeroLengthScript(path,before,change.text);
            before=emptyScriptCompilationBase(path,before,change.text);
            String codecPath=nativeEncodingPath(path,before);
            if (restoreEmpty) output=new byte[0];
            else if (NativeLanguageCodec.matches(codecPath,before))
                output = NativeLanguageCodec.encode(codecPath,change.text,before,change.charset);
            else if (NativeAttachmentCodec.matches(codecPath,before))
                output = NativeAttachmentCodec.encode(codecPath,change.text,before,change.charset);
            else if (BinaryScriptCodec.isScript(before)) {
                if (table == null) throw new IOException("二进制脚本缺少 stringtable.bin");
                var compiled = BinaryScriptCodec.encode(change.text,before,new BinaryScriptCodec.StringTable(table,change.charset));
                output = compiled.script();
                if (!Arrays.equals(table,compiled.stringTable())) { table = compiled.stringTable(); prepared.put("stringtable.bin",table); }
            } else if (BinaryAniCodec.isBinary(codecPath,before)) output = BinaryAniCodec.encode(change.text,before,change.charset);
            else output = TextCodec.encode(change.text,change.charset);
            prepared.put(path,output);
        }
        Map<String,BatchState> before = new LinkedHashMap<>(), after = new LinkedHashMap<>();
        for (var item : prepared.entrySet()) {
            String path = item.getKey(); BatchState previous = batchState(path);
            BatchState next = new BatchState(true,created.containsKey(path)?"":origins.get(path),item.getValue());
            if (!previous.same(next)) { before.put(path,previous); after.put(path,next); }
        }
        publishBatch(after); return new BatchSnapshot(this,before,after);
    }

    public synchronized void restoreBatch(BatchSnapshot snapshot, boolean toAfter) throws IOException {
        ensureOpen();
        if (snapshot.owner != this) throw new IOException("撤销快照不属于当前工作区");
        var expected = toAfter ? snapshot.before : snapshot.after;
        Map<String,BatchState> target = new LinkedHashMap<>(toAfter?snapshot.after:snapshot.before);
        for (var item : expected.entrySet()) {
            BatchState current = batchState(item.getKey());
            if (current.same(item.getValue())) continue;
            BatchState wanted = target.get(item.getKey());
            if (item.getKey().equals("stringtable.bin") && current.present && item.getValue().present && wanted.present
                    && Objects.equals(current.origin,item.getValue().origin)
                    && BinaryScriptCodec.preservesStringIndices(item.getValue().bytes,current.bytes)
                    && BinaryScriptCodec.preservesStringIndices(wanted.bytes,current.bytes)) {
                // Later drafts can refer to appended indices. Retain their table, including harmless unused strings.
                target.remove(item.getKey());
            } else throw new IOException("文件已变化，不能覆盖为旧快照："+item.getKey());
        }
        publishBatch(target);
    }
    private BatchState batchState(String path) throws IOException {
        return origins.containsKey(path) ? new BatchState(true,origins.get(path),readBytes(path)) : new BatchState(false,null,null);
    }
    private void publishBatch(Map<String,BatchState> target) throws IOException {
        if (target.isEmpty()) return;
        Map<String,String> nextDrafts = new LinkedHashMap<>(drafts), nextOrigins = new LinkedHashMap<>(origins);
        Set<String> preparedBlobs = new LinkedHashSet<>();
        try {
            for (var item : target.entrySet()) {
                String path = item.getKey(); BatchState state = item.getValue();
                if (!state.present) { nextDrafts.remove(path); nextOrigins.remove(path); continue; }
                nextOrigins.put(path,state.origin);
                if (!state.origin.isEmpty() && Arrays.equals(state.bytes,archive.readBytes(state.origin))) { nextDrafts.remove(path); continue; }
                String previous = drafts.get(path);
                if (previous != null && Arrays.equals(state.bytes,readBlob(previous))) continue;
                String blob = digest(state.bytes)+"-"+UUID.randomUUID()+".bin"; preparedBlobs.add(blob);
                try (FileChannel channel = FileChannel.open(directory.resolve(blob),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)) {
                    var buffer = java.nio.ByteBuffer.wrap(state.bytes); while (buffer.hasRemaining()) channel.write(buffer); channel.force(true);
                }
                nextDrafts.put(path,blob);
            }
            persist(nextDrafts,nextOrigins,folders);
        } catch (IOException | RuntimeException failure) {
            for (String blob : preparedBlobs) try { Files.deleteIfExists(directory.resolve(blob)); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
        Set<String> obsolete = new LinkedHashSet<>(drafts.values()); obsolete.removeAll(nextDrafts.values());
        drafts.clear(); drafts.putAll(nextDrafts); origins.clear(); origins.putAll(nextOrigins);
        if (target.containsKey("stringtable.bin")) scriptTables.clear();
        // Publication has succeeded. A locked obsolete blob must not turn success into a false rollback signal.
        for (String blob : obsolete) try { Files.deleteIfExists(directory.resolve(blob)); } catch (IOException ignored) { }
    }

    /** Publish related script/string-table drafts in a single manifest transaction. */
    private void stageBatch(Map<String, byte[]> changes) throws IOException {
        ensureOpen();
        Map<String, String> updated = new LinkedHashMap<>(drafts);
        Set<String> created = new LinkedHashSet<>();
        try {
            for (Map.Entry<String, byte[]> change : changes.entrySet()) {
                String canonical = canonical(change.getKey());
                byte[] bytes = change.getValue().clone();
                String previous = drafts.get(canonical);
                String origin = origins.get(canonical);
                if (!origin.isEmpty() && Arrays.equals(bytes, archive.readBytes(origin))) { updated.remove(canonical); continue; }
                if (previous != null && Arrays.equals(bytes, readBlob(previous))) continue;
                String blob = digest(bytes) + "-" + UUID.randomUUID() + ".bin";
                created.add(blob);
                try (FileChannel channel = FileChannel.open(directory.resolve(blob), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                    java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(bytes);
                    while (buffer.hasRemaining()) channel.write(buffer);
                    channel.force(true);
                }
                updated.put(canonical, blob);
            }
            if (!updated.equals(drafts)) persist(updated, origins, folders);
        } catch (IOException | RuntimeException ex) {
            for (String blob : created) try { Files.deleteIfExists(directory.resolve(blob)); }
            catch (IOException cleanup) { ex.addSuppressed(cleanup); }
            throw ex;
        }
        Set<String> obsolete = new LinkedHashSet<>(drafts.values()); obsolete.removeAll(updated.values());
        drafts.clear(); drafts.putAll(updated);
        if (changes.keySet().stream().anyMatch(path -> path.equalsIgnoreCase("stringtable.bin"))) scriptTables.clear();
        for (String blob : obsolete) Files.deleteIfExists(directory.resolve(blob));
    }

    public synchronized void revert(String path) throws IOException {
        ensureOpen();
        String origin = origins.get(canonical(path));
        if (origin.isEmpty()) { delete(path); return; }
        stageBytes(path, archive.readBytes(origin));
    }

    private void checkDestination(String path, Set<String> excluded) throws IOException {
        PvfArchive.encodeNewPath(path);
        if (archive.format() == studio.pvf.core.PvfFormat.LEGACY && PvfArchive.encodeNewPath(path).length > 1024) throw new IOException("Legacy 路径超过 1024 字节");
        for (String existing : origins.keySet()) if (!excluded.contains(existing)
                && (existing.equals(path) || existing.startsWith(path + "/") || path.startsWith(existing + "/")))
            throw new IOException("路径已存在或与文件冲突：" + path);
        if (folders.contains(path) && !excluded.contains(path)) throw new IOException("目录已存在：" + path);
    }
    public synchronized void createFile(String path, byte[] content) throws IOException {
        ensureOpen(); String target = PvfArchive.normalizePath(path); checkDestination(target, Set.of());
        // The blob and structural metadata are published by the same manifest replacement.
        Map<String,String> old = new LinkedHashMap<>(origins); origins.put(target, "");
        try { stageBytes(target, content); } catch (IOException | RuntimeException failure) { origins.clear(); origins.putAll(old); throw failure; }
    }
    public synchronized void createTextFile(String path, Charset charset) throws IOException {
        String target = PvfArchive.normalizePath(path);
        boolean binary = archive.format() == studio.pvf.core.PvfFormat.UUID;
        String extension = target.substring(target.lastIndexOf('.') + 1);
        byte[] content;
        if (binary && extension.equals("ani")) content = new byte[6];
        else if (binary && origins.containsKey("stringtable.bin") && Set.of("map", "til", "dgn", "equ", "stk", "obj", "mob", "npc", "chr", "lst", "etc", "ptl", "skl", "qst", "aic", "cre", "pet").contains(extension))
            content = new byte[]{(byte) 0xb0, (byte) 0xd0};
        else content = TextCodec.encode("#PVF_File\n", charset);
        createFile(target, content);
    }
    public synchronized void createDirectory(String path) throws IOException {
        ensureOpen(); String target = PvfArchive.normalizePath(path); checkDestination(target, Set.of());
        Set<String> updated = new LinkedHashSet<>(folders); updated.add(target);
        persist(drafts, origins, updated); folders.clear(); folders.addAll(updated);
    }
    /** Rename one file or an entire virtual directory without rewriting references inside scripts. */
    public synchronized void rename(String path, String destination) throws IOException {
        ensureOpen(); String from = PvfArchive.normalizePath(path), to = PvfArchive.normalizePath(destination);
        if (from.equals(to)) return;
        boolean subtree = !origins.containsKey(from);
        if (subtree && to.startsWith(from + "/")) throw new IOException("不能将目录移动到自身内部");
        Set<String> affected = new LinkedHashSet<>();
        for (String item : origins.keySet()) if (item.equals(from) || subtree && item.startsWith(from + "/")) affected.add(item);
        for (String item : folders) if (subtree && (item.equals(from) || item.startsWith(from + "/"))) affected.add(item);
        if (affected.isEmpty()) throw new IOException("路径不存在：" + from);
        checkDestination(to, affected);
        Map<String,String> updatedOrigins = new LinkedHashMap<>(), updatedDrafts = new LinkedHashMap<>();
        for (var item : origins.entrySet()) {
            String key = affected.contains(item.getKey()) ? to + item.getKey().substring(from.length()) : item.getKey();
            byte[] encoded = PvfArchive.encodeNewPath(key);
            if (archive.format() == studio.pvf.core.PvfFormat.LEGACY && encoded.length > 1024) throw new IOException("Legacy 路径超过 1024 字节：" + key);
            updatedOrigins.put(key, item.getValue());
        }
        for (var item : drafts.entrySet()) updatedDrafts.put(affected.contains(item.getKey()) ? to + item.getKey().substring(from.length()) : item.getKey(), item.getValue());
        Set<String> updatedFolders = new LinkedHashSet<>();
        for (String folder : folders) updatedFolders.add(affected.contains(folder) ? to + folder.substring(from.length()) : folder);
        persist(updatedDrafts, updatedOrigins, updatedFolders);
        drafts.clear(); drafts.putAll(updatedDrafts); origins.clear(); origins.putAll(updatedOrigins); folders.clear(); folders.addAll(updatedFolders); scriptTables.clear();
    }
    public synchronized void delete(String path) throws IOException {
        ensureOpen(); String target = PvfArchive.normalizePath(path);
        boolean subtree = !origins.containsKey(target);
        Map<String,String> updatedOrigins = new LinkedHashMap<>(origins), updatedDrafts = new LinkedHashMap<>(drafts);
        Set<String> updatedFolders = new LinkedHashSet<>(folders);
        java.util.function.Predicate<String> match = p -> p.equals(target) || subtree && p.startsWith(target + "/");
        boolean changed = updatedOrigins.keySet().removeIf(match); changed |= updatedFolders.removeIf(match);
        if (!changed) throw new IOException("路径不存在：" + target);
        updatedDrafts.keySet().removeIf(match);
        persist(updatedDrafts, updatedOrigins, updatedFolders);
        drafts.clear(); drafts.putAll(updatedDrafts); origins.clear(); origins.putAll(updatedOrigins); folders.clear(); folders.addAll(updatedFolders); scriptTables.clear();
    }

    /** A synchronized snapshot excludes edits made after export starts. */
    public void export(Path output) throws IOException {
        Map<String, byte[]> changes = new LinkedHashMap<>();
        Map<String, String> snapshot;
        synchronized (this) {
            ensureOpen();
            for (Map.Entry<String, String> draft : drafts.entrySet()) {
                changes.put(draft.getKey(), readBlob(draft.getValue()));
            }
            snapshot = new LinkedHashMap<>(origins);
        }
        PvfWriter.exportStructure(archive, snapshot, changes, output);
    }

    private void load(ProgressListener progress) throws IOException {
        Path manifest = directory.resolve("workspace.properties");
        if (!Files.exists(manifest)) {
            persist(drafts, origins, folders);
            return;
        }
        Properties properties = new Properties();
        try (InputStream stream = Files.newInputStream(manifest)) { properties.load(stream); }
        if (!Set.of("1", "2").contains(properties.getProperty("format"))) throw new IOException("Unsupported workspace format");
        if (!baseSha256.equals(properties.getProperty("archive.sha256"))) {
            throw new IOException("Workspace belongs to a different source archive; use a new workspace directory");
        }
        for (String key : properties.stringPropertyNames()) if (key.startsWith("delete.")) origins.remove(archive.entry(key.substring(7)).path());
        for (String key : properties.stringPropertyNames()) if (key.startsWith("origin.")) {
            String path = key.substring(7), origin = properties.getProperty(key);
            if (!path.equals(PvfArchive.normalizePath(path)) || origins.containsKey(path)) throw new IOException("Invalid structural path: " + path);
            PvfArchive.encodeNewPath(path); if (!origin.isEmpty()) archive.entry(origin);
            origins.put(path, origin);
        }
        for (String key : properties.stringPropertyNames()) if (key.startsWith("folder.")) folders.add(PvfArchive.normalizePath(key.substring(7)));
        var changes = properties.stringPropertyNames().stream().filter(p -> p.startsWith("change.")).sorted().toList();
        int completed = 0;
        for (String property : changes) {
            String path = property.substring("change.".length());
            String canonical = canonical(path);
            if (!path.equals(canonical) || drafts.containsKey(canonical)) {
                throw new IOException("Invalid or duplicate workspace path: " + path);
            }
            String blob = properties.getProperty(property);
            readBlob(blob);
            drafts.put(canonical, blob);
            progress.update("workspace.drafts", ++completed, changes.size(), canonical);
        }
        for (var item : origins.entrySet()) if (item.getValue().isEmpty() && !drafts.containsKey(item.getKey())) throw new IOException("New entry has no draft: " + item.getKey());
    }

    private byte[] readBlob(String name) throws IOException {
        if (name == null || !name.matches("[0-9a-f]{64}-[0-9a-f-]{36}\\.bin")) {
            throw new IOException("Invalid draft filename");
        }
        Path path = directory.resolve(name);
        if (Files.isSymbolicLink(path)) throw new IOException("Draft must not be a symbolic link: " + name);
        byte[] bytes = Files.readAllBytes(path);
        if (!digest(bytes).equals(name.substring(0, 64))) throw new IOException("Draft checksum mismatch: " + name);
        return bytes;
    }

    private void persist(Map<String, String> snapshot, Map<String,String> structure, Set<String> directories) throws IOException {
        Properties properties = new Properties();
        properties.setProperty("format", "2");
        properties.setProperty("archive.path", archive.sourcePath().toString());
        properties.setProperty("archive.sha256", baseSha256);
        for (Map.Entry<String, String> draft : snapshot.entrySet()) {
            properties.setProperty("change." + draft.getKey(), draft.getValue());
        }
        for (var entry : archive.entries()) if (!entry.path().equals(structure.get(entry.path()))) properties.setProperty("delete." + entry.path(), "true");
        structure.forEach((path, origin) -> { if (!path.equals(origin)) properties.setProperty("origin." + path, origin); });
        for (String folder : directories) properties.setProperty("folder." + folder, "true");
        Path temporary = Files.createTempFile(directory, "manifest-", ".tmp");
        try {
            try (OutputStream stream = Files.newOutputStream(temporary)) {
                properties.store(stream, "PVF Studio workspace - original archive is never modified");
            }
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) { channel.force(true); }
            try {
                Files.move(temporary, directory.resolve("workspace.properties"),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                throw new IOException("Workspace requires atomic file replacement on its filesystem", ex);
            }
        } finally { Files.deleteIfExists(temporary); }
    }

    private static String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException ex) { throw new AssertionError(ex); }
    }

    private void ensureOpen() { if (closed) throw new IllegalStateException("Workspace is closed"); }

    @Override public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        IOException error = null;
        try { archive.close(); } catch (IOException ex) { error = ex; }
        try { lock.release(); } catch (IOException ex) { if (error == null) error = ex; else error.addSuppressed(ex); }
        try { lockChannel.close(); } catch (IOException ex) { if (error == null) error = ex; else error.addSuppressed(ex); }
        if (error != null) throw error;
    }
}
