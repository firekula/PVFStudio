package studio.pvf.intellij;

import javax.swing.JCheckBox;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** One pair of playback choices for both desktop previews. The frame supplies its serial I/O queue. */
final class PreviewPlaybackPreferences {
    private record Controls(JCheckBox auto, JCheckBox loop) {}
    private record Choices(boolean auto, boolean loop) {
        static final Choices DEFAULT = new Choices(false, true);

        static Choices read(Path file) throws IOException {
            if (Files.notExists(file)) return DEFAULT;
            var properties = new Properties();
            try (var stream = Files.newInputStream(file)) { properties.load(stream); }
            return new Choices(Boolean.parseBoolean(properties.getProperty("autoPlay", "false")),
                    Boolean.parseBoolean(properties.getProperty("loop", "true")));
        }

        void write(Path file) throws IOException {
            Files.createDirectories(file.getParent());
            Path tmp = Files.createTempFile(file.getParent(), "playback-", ".tmp");
            try {
                Files.writeString(tmp, "autoPlay="+auto+"\nloop="+loop+"\n");
                try { Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
                catch (AtomicMoveNotSupportedException unsupported) { Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING); }
            } finally { Files.deleteIfExists(tmp); }
        }
    }

    private final List<Controls> controls = new ArrayList<>(2);
    private final Path file;
    private final Executor io;
    private final Consumer<String> warning;
    private Choices choices = Choices.DEFAULT;
    private boolean loaded, updating, changedAuto, changedLoop;

    PreviewPlaybackPreferences(Path file, Executor io, Consumer<String> warning) {
        this.file=file; this.io=io; this.warning=warning;
    }

    void bind(JCheckBox auto, JCheckBox loop) {
        auto.setSelected(choices.auto); loop.setSelected(choices.loop);
        controls.add(new Controls(auto,loop));
        auto.addItemListener(e -> change(true,auto.isSelected()));
        loop.addItemListener(e -> change(false,loop.isSelected()));
    }

    void load() {
        io.execute(() -> {
            Choices initial = Choices.DEFAULT;
            try { initial = Choices.read(file); }
            catch (IOException | IllegalArgumentException error) { report("读取",error); }
            Choices saved=initial;
            SwingUtilities.invokeLater(() -> {
                loaded=true;
                apply(new Choices(changedAuto ? choices.auto : saved.auto, changedLoop ? choices.loop : saved.loop));
                if (changedAuto || changedLoop) save();
            });
        });
    }

    private void change(boolean auto, boolean selected) {
        if (updating) return;
        if (auto) changedAuto=true; else changedLoop=true;
        apply(auto ? new Choices(selected,choices.loop) : new Choices(choices.auto,selected));
        if (loaded) save();
    }

    private void apply(Choices value) {
        choices=value; updating=true;
        try {
            for (var pair : controls) {
                pair.auto.setSelected(value.auto); pair.loop.setSelected(value.loop);
            }
        } finally { updating=false; }
    }

    private void save() {
        Choices snapshot=choices;
        io.execute(() -> {
            try { snapshot.write(file); }
            catch (IOException error) { report("保存",error); }
        });
    }

    private void report(String verb, Exception error) {
        SwingUtilities.invokeLater(() -> warning.accept("无法"+verb+"预览播放设置："+error.getMessage()));
    }
}
