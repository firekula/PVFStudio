package studio.pvf.intellij;

import studio.pvf.preview.*;
import javax.swing.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;
import static studio.pvf.intellij.VisualDungeonWorkbenchSmoke.named;

/** Isolated desktop verification against Chapter Two's original archive and image packs. */
final class MonsterStageSmoke {
    static void run(Path archive, Path output) throws Exception {
        var frame=ResourceDesignSmoke.open(archive,output.resolve("drafts"));
        var panel=edt(()->components(frame,ResourcePreviewPanel.class).getFirst());
        var lines=new ArrayList<String>();
        try {
            edt(()->{frame.setSize(1460,900);frame.openEntry("monster/soldier/axeexpeller.mob");return null;});
            awaitFrame(()->has(panel,"axeexpellerleg.img"),"斧之驱逐者完整装备");
            for(var stage:MonsterAppearance.forMonster(true, List.of(701))){
                edt(()->{for(var cb:components(panel,JComboBox.class))if("monster-appearance".equals(cb.getName()))cb.setSelectedItem(stage);return null;});
                BooleanSupplier pose = () -> named(panel, "monster-appearance", JComboBox.class).getSelectedItem() == stage && has(panel,"axeexpellerleftarm.img") &&
                        has(panel,"axeexpellerhead.img")== (stage==MonsterAppearance.FULL) &&
                        has(panel,"axeexpellerrightarm.img")== (stage==MonsterAppearance.FULL||stage==MonsterAppearance.HEAD) &&
                        has(panel,"axeexpellerleg.img")== (stage!=MonsterAppearance.LEGS);
                capture(frame,panel,output,stage.name(),lines,pose);
            }
            checkReplacementStages(frame, panel, output, lines, "monster/skeleton/skeletonhellgatekeeper.mob", 1006,
                    "animation_fallenguardian/move.ani", List.of("fallengadian_cloth.img"));
            checkReplacementStages(frame, panel, output, lines, "monster/lugaru/heart.mob", 50072,
                    "animation_heart/move.ani", List.of("heart_mask_1.img", "heart_mask_2.img"));
            checkReplacementStages(frame, panel, output, lines, "monster/crimebuffalo/crimebuffaloartifacter.mob", 1086,
                    "crimebuffaloartifacterani/move.ani", List.of("crimebuffaloartifacterblack.img",
                    "crimebuffaloartifacterblue.img", "crimebuffaloartifactergold.img"));
            checkRuneDraft(frame, panel, output, lines);
            edt(()->{frame.openEntry("monster/bantu/bantuamazones.mob");return null;});
            awaitFrame(()->has(panel,"bantuamazones.img"),"班图女战士身体");
            if (edt(() -> named(panel, "monster-appearance", JComboBox.class).isShowing()))
                throw new AssertionError("无此原生状态的 MOB 出现了符文选项");
            edt(()->{for(var cb:components(panel,JComboBox.class))for(int i=0;i<cb.getItemCount();i++){
                if(cb.getItemAt(i) instanceof CompositionChoice c && c.reference().toLowerCase(Locale.ROOT).endsWith("icebreath.ani")){
                    cb.setSelectedIndex(i);return null;
                }
            }throw new AssertionError("缺少冰息攻击");});
            awaitFrame(()->panel.renderedScene()!=null && panel.renderedScene().activeFrames().keySet().stream().anyMatch(p->p.endsWith("/icebreath.ani")),"选中冰息攻击");
            for(int ms:new int[]{240,460}){
                edt(()->{panel.seekMilliseconds(ms);return null;});
                capture(frame, panel, output, "icebreath-" + ms, lines, () -> {
                    var rendered = panel.renderedScene();
                    if (rendered.milliseconds() != ms || bodyFrame(panel, "/icebreath.ani") < 0) return false;
                    var breath = rendered.draws().stream().filter(d -> d.prepared().source().img()
                            .toLowerCase(Locale.ROOT).contains("icebreath")).toList();
                    if (breath.isEmpty() != (ms < 260)) throw new AssertionError("冰息释放时机错误 " + ms);
                    for (var draw : breath) {
                        var image = draw.prepared().bounds(draw.mirrored());
                        if (!rendered.bounds().contains(draw.x() + image.getCenterX(), draw.y() + image.getCenterY()))
                            throw new AssertionError("冰息位置超出画面 " + ms);
                    }
                    return true;
                });
            }
            edt(()->{frame.openEntry("monster/headlessknight/headlessknight.mob");return null;});
            awaitFrame(()->panel.renderedScene()!=null && panel.renderedScene().activeFrames().keySet().stream().anyMatch(p->p.endsWith("knight_animation/stay.ani")),"无头骑士待机");
            edt(()->{for(var cb:components(panel,JComboBox.class))for(int i=0;i<cb.getItemCount();i++){
                if(cb.getItemAt(i) instanceof CompositionChoice c && c.tag().equals("ready action") && c.ordinal()==2){
                    cb.setSelectedIndex(i);return null;
                }
            }throw new AssertionError("找不到旋风准备动作");});
            awaitFrame(()->panel.renderedScene()!=null && panel.renderedScene().activeFrames().keySet().stream().anyMatch(p->p.endsWith("/typhoondust3.ani")),"准备动作四层");
            edt(()->{panel.seekMilliseconds(160);return null;});
            capture(frame, panel, output, "knight-ready", lines, () -> panel.renderedScene().milliseconds() == 160
                    && List.of("/whirl_attack.ani", "/magic_effect.ani", "/typhoondust1.ani", "/typhoondust2.ani", "/typhoondust3.ani")
                    .stream().allMatch(path -> bodyFrame(panel, path) >= 0));
            Files.write(output.resolve("monster-states.tsv"),lines);
        } finally {ResourceDesignSmoke.close(frame);}
    }

    private static void checkReplacementStages(PvfStudioFrame frame, ResourcePreviewPanel panel, Path output,
                                               List<String> lines, String path, int id, String move, List<String> images) throws Exception {
        edt(() -> { frame.openEntry(path); return null; });
        awaitFrame(() -> has(panel, images.getFirst()), path + " 初始装备");
        edt(() -> {
            for (var cb : components(panel, JComboBox.class)) {
                for (int index = 0; index < cb.getItemCount(); index++) {
                    if (cb.getItemAt(index) instanceof CompositionChoice c && c.tag().equals("move motion")) {
                        cb.setSelectedIndex(index);
                        return null;
                    }
                }
            }
            throw new AssertionError("找不到移动动作 " + path);
        });
        awaitFrame(() -> bodyFrame(panel, move) >= 0, path + " 移动");
        edt(() -> {
            for (var slider : components(panel, JSlider.class))
                if ("resource-timeline".equals(slider.getName())) slider.setValue(3);
            return null;
        });
        awaitFrame(() -> bodyFrame(panel, move) == 2, path + " 移动帧 3");
        var stages = MonsterAppearance.forMonster(true, List.of(id));
        for (var stage : stages) {
            edt(() -> {
                var selector = components(panel, JComboBox.class).stream()
                        .filter(box -> "monster-appearance".equals(box.getName())).findFirst().orElseThrow();
                if (selector.getItemCount() != stages.size() || !selector.isShowing()) throw new AssertionError(path);
                selector.setSelectedItem(stage);
                return null;
            });
            String expected = stage == MonsterAppearance.GUARDIAN_UNCLOAKED ? "" : images.get(stages.indexOf(stage));
            BooleanSupplier pose = () -> named(panel, "monster-appearance", JComboBox.class).getSelectedItem() == stage && bodyFrame(panel, move) == 2 && images.stream().allMatch(img -> has(panel, img) == img.equals(expected))
                    && (id != 50072 || has(panel, "heart_glow_eyes.img") == (stage == MonsterAppearance.HEART_WOUNDED));
            capture(frame, panel, output, id + "-move-frame3-" + stage.name(), lines, pose);
        }
    }

    private static void checkRuneDraft(PvfStudioFrame frame, ResourcePreviewPanel panel, Path output, List<String> lines)
            throws Exception {
        String ani = "equipment/monster/crimebuffalo/buffaloartifacterrunegold/move.ani";
        String body = "crimebuffaloartifacterani/move.ani";
        double before = edt(() -> runeX(panel, ani));
        edt(() -> {
            var layers = named(panel, "resource-layers", JComboBox.class);
            for (int index = 0; index < layers.getItemCount(); index++) {
                if (layers.getItemAt(index) instanceof AnimationLayer layer && layer.path().equals(ani)
                        && layer.frameIndex() == 2) {
                    layers.setSelectedIndex(index);
                    named(panel, "resource-edit-layer", JButton.class).doClick();
                    return null;
                }
            }
            throw new AssertionError("金色符文当前帧无法定位");
        });
        awaitFrame(() -> runeTable(frame) != null && runeTable(frame).getSelectedRow() == 2, "金色符文 ANI 第3帧");
        edt(() -> {
            var table = runeTable(frame);
            int x = table.getColumnModel().getColumnIndex("X");
            int old = Integer.parseInt(table.getValueAt(2, x).toString());
            if (!table.editCellAt(2, x)) throw new AssertionError("符文帧位置不可编辑");
            var input = (JTextField)table.getEditorComponent();
            input.setText(Integer.toString(old + 7));
            input.postActionEvent();
            var tabs = components(frame, EditorTabs.class).getFirst();
            named((java.awt.Container)tabs.getSelectedComponent(), "animation-return-composition", JButton.class).doClick();
            return null;
        });
        capture(frame, panel, output, "1086-gold-frame3-returned-draft", lines,
                () -> bodyFrame(panel, body) == 2 && Math.abs(runeX(panel, ani) - before - 7) < 0.01
                        && named(panel, "monster-appearance", JComboBox.class).getSelectedItem() == MonsterAppearance.RUNE_GOLD);
        edt(() -> {
            for (var cb : components(panel, JComboBox.class)) {
                for (int i = 0; i < cb.getItemCount(); i++) {
                    if (cb.getItemAt(i) instanceof CompositionChoice c && c.tag().equals("waiting motion")) {
                        cb.setSelectedIndex(i);
                        return null;
                    }
                }
            }
            throw new AssertionError("未找到祭司待机动作");
        });
        awaitFrame(() -> bodyFrame(panel, "crimebuffaloartifacterani/stay.ani") >= 0
                && has(panel, "crimebuffaloartifactergold.img"), "切换待机保持金色符文");
    }

    private static JTable runeTable(PvfStudioFrame frame) {
        for (var editor : components(frame, AnimationDesignPanel.class)) if (editor.isShowing())
            for (var table : components(editor, JTable.class))
                if (table.isShowing() && "resource-values".equals(table.getName())) return table;
        return null;
    }

    private static double runeX(ResourcePreviewPanel panel, String ani) {
        if (panel.renderedScene() != null) for (var draw : panel.renderedScene().draws()) {
            var layer = draw.layer();
            if (layer != null && layer.path().equals(ani) && layer.frameIndex() == 2)
                return draw.x() + draw.prepared().transform().getTranslateX();
        }
        return Double.NaN;
    }

    private static int bodyFrame(ResourcePreviewPanel panel, String ani) {
        if (panel.renderedScene() == null) return -1;
        return panel.renderedScene().activeFrames().entrySet().stream().filter(entry -> entry.getKey().endsWith(ani))
                .mapToInt(Map.Entry::getValue).findFirst().orElse(-1);
    }

    private static boolean has(ResourcePreviewPanel p,String suffix){
        return p.renderedScene()!=null && p.renderedScene().draws().stream()
                .anyMatch(d->d.prepared().source().img().toLowerCase(Locale.ROOT).endsWith(suffix));
    }
    private static void capture(PvfStudioFrame frame, ResourcePreviewPanel p, Path out, String label,
                                List<String> lines, BooleanSupplier pose) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < end) {
            if (edt(() -> {
                var result = p.renderedScene();
                if (result == null || !pose.getAsBoolean()) return false;
                screenshot(frame, out.resolve(label + ".png"));
                if (result != p.renderedScene()) return false;
                lines.add(label+"\t"+result.milliseconds()+"\t"+result.draws().stream().map(d->d.prepared().source().img()).toList()+"\t"+result.warnings());
                return true;
            })) return;
            Thread.sleep(100);
        }
        String observed = edt(() -> {
            var state = named(p, "monster-appearance", JComboBox.class);
            var result = p.renderedScene();
            var visible = result == null ? "未加载" : result.draws().stream().map(d -> d.prepared().source().img()).toList().toString();
            return state.getSelectedItem() + " / " + state.getItemCount() + " 个状态，画面 " + visible;
        });
        throw new AssertionError(label + " 的状态和帧未就绪，观察到 " + observed);
    }
    private static void awaitFrame(BooleanSupplier condition,String label)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(60);
        while(System.nanoTime()<end){if(edt(condition::getAsBoolean))return;Thread.sleep(100);}
        throw new AssertionError(label);
    }
}
