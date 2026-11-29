package studio.pvf.intellij;

import studio.pvf.preview.NpkResources;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

final class ButtonSkinDesignPanel extends ResourceDesignPanel<ButtonSkinDesignPanel.Skin> {
    private static final List<String> STATES = List.of("正常", "悬停", "按下", "禁用", "高亮");

    record Button(boolean indexed, Token sourceTag, Token image, List<Token> frames) {}
    record Skin(SourceDocument source, List<Button> buttons) {
        ScriptEdit frameEdit(int button, int state, String value) throws IOException {
            nonnegative(value);
            return source.replace("修改按钮" + STATES.get(state) + "帧",
                    buttons.get(button).frames().get(state).range(), value);
        }

        ScriptEdit imageEdit(int button, String value, boolean binaryScript) throws IOException {
            Button binding = buttons.get(button);
            return source.replace("修改按钮图像来源",binding.image().range(),imageLiteral(binding.indexed(),binding.image(),value,binaryScript));
        }
        ScriptEdit switchImage(int button,String value,boolean binaryScript)throws IOException{
            Button binding=buttons.get(button);
            boolean indexed=!binding.indexed();
            return new ScriptEdit("切换按钮图像来源",source.text(),List.of(
                    source.replacement(binding.sourceTag().range(),NativeField.literal(binding.sourceTag(),indexed?"[img index]":"[img path]",binaryScript)),
                    source.replacement(binding.image().range(),imageLiteral(indexed,binding.sourceTag(),value,binaryScript))));
        }
        private String imageLiteral(boolean indexed,Token tag,String value,boolean binaryScript)throws IOException{
            String encoded;
            if (indexed) {
                nonnegative(value);
                encoded = value;
            } else {
                if (value.isBlank() || value.indexOf('\0') >= 0 || value.contains("\r") || value.contains("\n"))
                    throw new IOException("请输入有效的 IMG 路径");
                char quote = tag.raw().charAt(0);
                if (!binaryScript && value.indexOf(quote) >= 0)
                    throw new IOException("IMG 路径不能含有字符串分隔符");
                encoded = quote + (binaryScript ? value.replace("\\", "\\\\").replace("\u0060", "\\\u0060") : value) + quote;
            }
            return encoded;
        }
    }

    private static int nonnegative(String value) throws IOException {
        try {
            int result = Integer.parseInt(value);
            if (result >= 0) return result;
        } catch (NumberFormatException ignored) { }
        throw new IOException("帧号与图像索引必须是非负整数");
    }

    static Skin read(String text) throws IOException {
        var source = SourceDocument.parse(text);
        if (!source.diagnostics().isEmpty()) throw new IOException(source.diagnostics().getFirst().message());
        List<Button> buttons = new ArrayList<>();
        var sections = source.sections();
        for (int i = 0; i < sections.size(); i++) {
            var section = sections.get(i);
            if (!section.tag().equals("changeable button")) continue;
            if (i + 1 == sections.size() || !sections.get(i + 1).tag().equals("/changeable button"))
                throw new IOException("按钮区段缺少结束标记或含未识别子段");
            var tokens = section.values();
            Token image = null;
            Token sourceTag = null;
            boolean indexed = false;
            List<Token> frames = List.of();
            Token highlight=null;
            for (int j = 0; j < tokens.size();) {
                Token label = tokens.get(j++);
                if (label.kind() != SourceDocument.Kind.STRING) throw new IOException("无法识别按钮字段 " + label.raw());
                switch (label.value().toLowerCase(java.util.Locale.ROOT)) {
                    case "[img path]", "[img index]" -> {
                        if (image != null || j >= tokens.size()) throw new IOException("按钮图像来源重复或不完整");
                        image = tokens.get(j++);
                        sourceTag=label;
                        indexed = label.value().equalsIgnoreCase("[img index]");
                        if (indexed) nonnegative(image.raw());
                        else if (image.kind() != SourceDocument.Kind.STRING) throw new IOException("IMG 路径应为字符串");
                    }
                    case "[button index]" -> {
                        if (!frames.isEmpty() || j + 4 > tokens.size()) throw new IOException("按钮应有四个状态帧");
                        frames = List.copyOf(tokens.subList(j, j + 4));
                        for (var frame : frames) nonnegative(frame.raw());
                        j += 4;
                    }
                    case "[highlight index]" -> {
                        if(highlight!=null || j==tokens.size())throw new IOException("高亮帧重复或缺失");
                        highlight=tokens.get(j++);nonnegative(highlight.raw());
                    }
                    default -> throw new IOException("未识别的按钮字段 " + label.raw());
                }
            }
            if (image == null || frames.size() != 4) throw new IOException("缺少图像来源或状态帧");
            if(highlight!=null){frames=new ArrayList<>(frames);frames.add(highlight);}
            buttons.add(new Button(indexed,sourceTag,image,List.copyOf(frames)));
        }
        if (buttons.isEmpty()) throw new IOException("未找到可解析的 CHANGEABLE BUTTON");
        return new Skin(source, List.copyOf(buttons));
    }

    private final Apply apply;
    private final boolean binaryScript;
    private final Supplier<NpkResources> resources;
    private final Executor worker;
    private final JComboBox<String> selector = new JComboBox<>();
    private final JLabel message = new JLabel("正在解析按钮…");
    private final JLabel[] swatches = new JLabel[STATES.size()];
    private final JTable frames;
    private final JTable images;
    private final JButton sourceButton=new JButton("切换图像来源…");
    private Skin skin;
    private long stamp, previewRequest;
    private boolean writable, updating, committing;

    ButtonSkinDesignPanel(Apply apply, boolean binaryScript, Supplier<NpkResources> resources, Executor worker) {
        this.apply = apply;
        this.binaryScript = binaryScript;
        this.resources = resources;
        this.worker = worker;
        setLayout(new BorderLayout(8, 8));
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        var top=new JPanel(new BorderLayout(6,0));top.add(selector);top.add(sourceButton,BorderLayout.EAST);add(top,BorderLayout.NORTH);
        sourceButton.setName("button-change-image-source");
        sourceButton.addActionListener(e->{
            if(!finishEditing()||!writable||skin==null||selector.getSelectedIndex()<0)return;
            int button=selector.getSelectedIndex();var original=skin;long version=stamp;
            String field=original.buttons().get(button).indexed()?"新的 IMG 路径":"新的图像索引";
            String value=JOptionPane.showInputDialog(this,field);
            if(value==null)return;
            try {
                if(skin!=original||version!=stamp||!writable)throw new IOException("按钮记录已变化，请重新选择");
                apply.apply(version,original.switchImage(button,value,binaryScript));
            }catch(IOException invalid){message.setText(invalid.getMessage());}
        });
        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        JPanel previews = new JPanel(new GridLayout(1, 0, 5, 0));
        for (int i = 0; i < swatches.length; i++) {
            JLabel tile = new JLabel("—", SwingConstants.CENTER);
            tile.setBorder(BorderFactory.createTitledBorder(STATES.get(i)));
            tile.setToolTipText(STATES.get(i));
            swatches[i] = tile;
            previews.add(tile);
        }
        previews.setPreferredSize(new Dimension(300, 108));
        content.add(previews);
        images = table(true);
        frames = table(false);
        for (JTable table : List.of(images, frames)) {
            content.add(Box.createVerticalStrut(8));
            content.add(table.getTableHeader());
            content.add(table);
        }
        content.add(Box.createVerticalGlue());
        add(new JScrollPane(content), BorderLayout.CENTER);
        add(message, BorderLayout.SOUTH);
        selector.addActionListener(e -> {
            if (!updating) {
                if (!finishEditing()) {
                    updating = true;
                    selector.setSelectedIndex(editingButton);
                    updating = false;
                    return;
                }
                reloadView();
            }
        });
    }

    private int editingButton;
    private JTable table(boolean imageTable) {
        var model = new AbstractTableModel() {
            public int getRowCount() {
                int index=selector.getSelectedIndex();
                return skin==null || index<0 || index>=skin.buttons().size()?0:imageTable?1:skin.buttons().get(index).frames().size();
            }
            public int getColumnCount() { return 2; }
            public String getColumnName(int c) { return imageTable ? (c == 0 ? "来源" : "值") : (c == 0 ? "按钮状态" : "帧号"); }
            public boolean isCellEditable(int row, int col) { return writable && col == 1; }
            public Object getValueAt(int r, int c) {
                int idx = selector.getSelectedIndex();
                if (skin == null || idx < 0 || idx >= skin.buttons().size()) return "";
                var b = skin.buttons().get(idx);
                if (!imageTable) return c == 0 ? STATES.get(r) : b.frames().get(r).raw();
                if (c == 0) return b.indexed() ? "图像索引" : "IMG 路径";
                String value = b.image().value();
                return binaryScript && !b.indexed() ? value.replace("\\\\", "\\").replace("\\\u0060", "\u0060") : value;
            }
        };
        var table = new JTable(model);
        table.setName(imageTable ? "button-image-value" : "resource-values");
        table.setRowHeight(28);
        table.setFillsViewportHeight(false);
        table.setDefaultEditor(Object.class, new DefaultCellEditor(new JTextField()) {
            int row, button;
            Skin original;
            long version;
            String before;
            @Override public Component getTableCellEditorComponent(JTable t, Object v, boolean sel, int r, int c) {
                row = r;
                editingButton = button = selector.getSelectedIndex();
                original = skin;
                version = stamp;
                before = String.valueOf(v);
                return super.getTableCellEditorComponent(t, v, sel, r, c);
            }
            @Override public boolean stopCellEditing() {
                if (committing) return false;
                String value = getCellEditorValue().toString();
                if (!value.equals(before)) {
                    committing = true;
                    try {
                        ScriptEdit edit = imageTable ? original.imageEdit(button, value, binaryScript)
                                : original.frameEdit(button, row, value);
                        apply.apply(version, edit);
                    } catch (IOException error) {
                        message.setText(error.getMessage());
                        return false;
                    } finally { committing = false; }
                }
                return super.stopCellEditing();
            }
        });
        return table;
    }

    @Override String designTitle() { return "按钮皮肤"; }
    @Override Skin parse(String text) throws IOException { return read(text); }

    @Override void install(Skin value, long version, boolean editable, String error) {
        writable = editable;
        if (!committing && version != stamp) {
            for (JTable t : List.of(frames, images)) if (t.isEditing()) t.getCellEditor().cancelCellEditing();
        }
        stamp = version;
        sourceButton.setEnabled(editable&&value!=null);
        if (value != skin) {
            int selected = selector.getSelectedIndex();
            skin = value;
            updating = true;
            selector.removeAllItems();
            if (skin != null) {
                for (int i = 0; i < skin.buttons().size(); i++) selector.addItem("按钮 " + (i + 1));
                selector.setSelectedIndex(Math.clamp(selected, 0, skin.buttons().size() - 1));
            }
            updating = false;
            reloadView();
        }
        message.setText(error == null || error.isBlank() ? "双击图像来源或帧号可修改。" : error);
    }

    private void reloadView() {
        for (JTable t : List.of(images, frames)) ((AbstractTableModel)t.getModel()).fireTableDataChanged();
        refreshSwatches();
    }

    void refreshSwatches() {
        long request = ++previewRequest;
        if (skin == null || selector.getSelectedIndex() < 0) return;
        var button = skin.buttons().get(selector.getSelectedIndex());
        var index = resources.get();
        for (int i = 0; i < swatches.length; i++) {
            swatches[i].setIcon(null);
            swatches[i].setVisible(i<button.frames().size());
            if(i>=button.frames().size())continue;
            swatches[i].setText("#" + button.frames().get(i).raw());
            swatches[i].setToolTipText(button.indexed() ? "该按钮使用图像索引 " + button.image().raw()
                    : index == null ? "选择同版本客户端资源目录后显示帧图像" : button.image().value());
        }
        if (index == null || button.indexed()) return;
        var img = images.getModel().getValueAt(0, 1).toString();
        worker.execute(() -> {
            for (int i = 0; i < button.frames().size(); i++) {
                int state = i;
                try {
                    var frame = index.sprite(img, Integer.parseInt(button.frames().get(i).raw())).image();
                    double scale = Math.min(1, Math.min(96.0 / frame.getWidth(), 62.0 / frame.getHeight()));
                    var icon = new ImageIcon(scale == 1 ? frame : frame.getScaledInstance(
                            Math.max(1,(int)(scale * frame.getWidth())), Math.max(1,(int)(scale * frame.getHeight())), Image.SCALE_FAST));
                    SwingUtilities.invokeLater(() -> {
                        if (request == previewRequest) { swatches[state].setIcon(icon); swatches[state].setText(""); }
                    });
                } catch (IOException error) {
                    SwingUtilities.invokeLater(() -> { if (request == previewRequest) swatches[state].setToolTipText(error.getMessage()); });
                }
            }
        });
    }

    @Override boolean finishEditing() {
        for (JTable t : List.of(images, frames))
            if (t.isEditing() && !t.getCellEditor().stopCellEditing()) return false;
        return true;
    }
}
