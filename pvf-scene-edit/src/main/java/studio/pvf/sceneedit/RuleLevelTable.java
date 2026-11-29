package studio.pvf.sceneedit;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The level/value pairs in the native gold and SP tables. B0 projections may place all pairs on one line. */
public final class RuleLevelTable {
    public record Row(int level, int value, SourceDocument.Range levelRange, SourceDocument.Range valueRange) { }

    private final SourceDocument document;
    private final List<Row> rows;
    private final int closingOffset;

    private RuleLevelTable(SourceDocument document, List<Row> rows, int closingOffset) {
        this.document = document;
        this.rows = List.copyOf(rows);
        this.closingOffset = closingOffset;
    }

    public static RuleLevelTable parse(String text, String tag) throws IOException {
        SourceDocument document = SourceDocument.parse(text);
        if (!document.diagnostics().isEmpty()) throw new IOException(document.diagnostics().get(0).message());
        var groups = document.sections(tag);
        var ends = document.sections("/" + tag);
        boolean terminal=tag.equals("sp table") && groups.size()==1 && ends.isEmpty() && document.sections().size()==1;
        if (!terminal && (groups.size() != 1 || ends.size() != 1 || groups.get(0).end() != ends.get(0).heading().range().start()))
            throw new IOException("需要唯一且完整的 [" + tag + "] 区段。");
        var values = groups.get(0).values();
        if (values.size() % 2 != 0) throw new IOException("最后一条等级记录缺少对应数值。");
        var rows = new ArrayList<Row>(values.size() / 2);
        for (int i = 0; i < values.size(); i += 2) {
            var level = values.get(i);
            var value = values.get(i + 1);
            rows.add(new Row(number(level.raw()), number(value.raw()), level.range(), value.range()));
        }
        return new RuleLevelTable(document,rows,terminal?text.length():ends.get(0).heading().range().start());
    }

    public List<Row> rows() { return rows; }

    public ScriptEdit change(int rowIndex, int column, String text) throws IOException {
        int value = number(text.strip());
        var row = rows.get(rowIndex);
        if (column == 0 && value != row.level()) requireUnusedLevel(value);
        var range = switch (column) {
            case 0 -> row.levelRange();
            case 1 -> row.valueRange();
            default -> throw new IOException("等级表中没有该列。");
        };
        return document.replace(column == 0 ? "修改等级" : "修改等级对应数值", range, Integer.toString(value));
    }

    public ScriptEdit append(int level, int value) throws IOException {
        if (level < 0 || value < 0) throw new IOException("等级与数值必须是非负整数。");
        requireUnusedLevel(level);
        var position = new SourceDocument.Range(closingOffset, closingOffset);
        String source = document.text();
        String prefix = closingOffset > 0 && !Character.isWhitespace(source.charAt(closingOffset - 1))
                ? document.newline() : "";
        return document.replace("添加等级记录", position, prefix + level + "\t" + value + document.newline());
    }

    public ScriptEdit remove(int rowIndex) {
        var row = rows.get(rowIndex);
        return new ScriptEdit("删除等级记录", document.text(), List.of(
                document.replacement(row.levelRange(), ""), document.replacement(row.valueRange(), "")));
    }

    private void requireUnusedLevel(int level) throws IOException {
        if (rows.stream().anyMatch(row -> row.level == level))
            throw new IOException("等级 " + level + " 已有记录。");
    }

    private static int number(String text) throws IOException {
        try {
            int value = Integer.parseInt(text);
            if (value >= 0) return value;
        } catch (NumberFormatException invalid) {
            // The same diagnostic covers overflow, token type and incomplete cell input.
        }
        throw new IOException("请输入 0 到 2147483647 之间的整数。");
    }
}
